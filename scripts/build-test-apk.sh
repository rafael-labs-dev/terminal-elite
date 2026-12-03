#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
sdk="${ANDROID_SDK_ROOT:-/tmp/elite-independent-sdk}"
platform="$sdk/platforms/android-35/android.jar"
tools="${ELITE_ANDROID_BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
ndk="$sdk/ndk/27.2.12479018"
for required in "$platform" "$tools/aapt2" "$tools/d8" "$tools/zipalign" "$tools/apksigner" "$ndk/build/cmake/android.toolchain.cmake"; do
    test -f "$required" || { echo "Missing Android tool: $required" >&2; exit 1; }
done
out=$(mktemp -d "${ELITE_TEST_BUILD_PARENT:-/tmp}/elite-test-apk.XXXXXX")
echo "BUILD_DIR=$out"
# For test-only Java/catalog regressions, optionally reuse the native pair
# from a previously verified, hash-pinned minimal experimental APK.
# This is not a fresh native build and cannot establish production provenance.
if [[ -n "${ELITE_TEST_BASE_APK:-}" ]]; then
    base=$(realpath "$ELITE_TEST_BASE_APK")
    [[ "${ELITE_TEST_BASE_APK_SHA256:?}" =~ ^[0-9a-f]{64}$ ]]
    printf '%s  %s\n' "$ELITE_TEST_BASE_APK_SHA256" "$base" | sha256sum -c -
    "$tools/apksigner" verify "$base"
    "$tools/aapt2" dump badging "$base" > "$out/prebuilt-badging.txt"
    grep -q "^package: name='com.terminal.elite.engine.testapp'" "$out/prebuilt-badging.txt"
    mkdir "$out/native" "$out/dash"
    python3 - "$base" "$out" <<'PREBUILT'
from pathlib import Path
import sys
from zipfile import ZipFile
base, out = Path(sys.argv[1]), Path(sys.argv[2])
jni = "lib/arm64-v8a/libelite_jni.so"
dash = "lib/arm64-v8a/libelite_dash.so"
with ZipFile(base) as archive:
    names = archive.namelist()
    assert len(names) == len(set(names)), "Duplicate APK entries"
    assert not any(n.startswith(("assets/tool-test/", "assets/node-smoke/")) or n.lower().endswith((".apk", ".deb")) for n in names)
    native = {n for n in names if n.startswith("lib/") and not n.endswith("/")}
    assert {jni, dash} <= native <= {jni, dash, "lib/arm64-v8a/libelite_pkg.so"}
    (out / "native/libelite_jni.so").write_bytes(archive.read(jni))
    (out / "dash/libelite_dash.so").write_bytes(archive.read(dash))
    for name in ("Dash-COPYING.txt", "Libedit-COPYING.txt", "Ncurses-COPYING.txt"):
        entry = "assets/licencas/" + name
        if entry in names:
            (out / "dash" / name).write_bytes(archive.read(entry))
PREBUILT
    dashhash=$(sha256sum "$out/dash/libelite_dash.so" | cut -d' ' -f1)
    bash scripts/preparar-assets-runtime.sh "$out/dash" "$dashhash" "$out/runtime"
    sha256sum "$out/native/libelite_jni.so" "$out/dash/libelite_dash.so"
    echo TEST_ONLY_PINNED_NATIVE_REUSE
else
    : "${ELITE_DASH_SOURCE:?Set pinned Dash 0.5.13.5 source archive}"
    bash scripts/build-dash-android.sh "$ndk" "$ELITE_DASH_SOURCE" > "$out/dash.log"
    dashbuild=$(sed -n 's/^BUILD_DIR=//p' "$out/dash.log")
    grep -q DASH_BUILD_OK "$out/dash.log"
    dashhash=$(sha256sum "$dashbuild/artifacts/libelite_dash.so" | cut -d' ' -f1)
    bash scripts/preparar-assets-runtime.sh "$dashbuild/artifacts" "$dashhash" "$out/runtime"
    cmake -S . -B "$out/native" -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-21 \
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DELITE_BUILD_JNI=ON -DBUILD_TESTING=OFF
    cmake --build "$out/native" -j2
fi
mkdir -p "$out/classes" "$out/dex" "$out/stage/lib/arm64-v8a"
llvm="${ELITE_ANDROID_LLVM_BIN:-$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin}"
"$llvm/aarch64-linux-android29-clang" -O2 -Wall -Wextra -Werror -fPIE -pie \
    -Wl,-z,relro,-z,now,-z,max-page-size=16384 android/testapp/native/elite-pkg.c \
    -o "$out/stage/lib/arm64-v8a/libelite_pkg.so"
sha256sum "$out/stage/lib/arm64-v8a/libelite_pkg.so" | cut -d' ' -f1 > "$out/runtime/assets/runtime/pkg.sha256"

mapfile -t sources < <(find java android/java android/testapp/java -name '*.java' -print | sort)
javac --release 8 -encoding UTF-8 -Xlint:all,-options -Werror -cp "$platform" -d "$out/classes" "${sources[@]}"
mapfile -t classes < <(find "$out/classes" -name '*.class' -print | sort)
"$tools/d8" --release --min-api 24 --lib "$platform" --output "$out/dex" "${classes[@]}"
"$tools/aapt2" compile --dir android/product/res -o "$out/visual.zip"
manifest=android/testapp/AndroidManifest.xml
if [[ -n "${ELITE_TOOL_TEST_ASSETS:-}" ]]; then
    manifest="$out/tool-manifest.xml"
    sed '/<uses-sdk/i\    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>\n    <uses-permission android:name="android.permission.REQUEST_DELETE_PACKAGES"/>\n    <queries><package android:name="com.terminal.elite.engine.fixture"/></queries>' android/testapp/AndroidManifest.xml > "$manifest"
    mkdir "$out/runtime/assets/tool-test"
    for file in catalog.der certificate.bin index-1 index-1.sig index-2 index-2.sig tool-1.apk tool-2.apk; do
        cp "$ELITE_TOOL_TEST_ASSETS/$file" "$out/runtime/assets/tool-test/$file"
    done
    if [[ ! -f "$ELITE_TOOL_TEST_ASSETS/git-ca.pem" && ! -f "$ELITE_TOOL_TEST_ASSETS/npm.sha256" ]]; then
        sed -i '/<uses-sdk/i\    <instrumentation android:name="com.terminal.elite.testapp.EliteTreeInstrumentation" android:targetPackage="com.terminal.elite.engine.testapp"/>' "$manifest"
    fi
    if [[ -f "$ELITE_TOOL_TEST_ASSETS/git-ca.pem" ]]; then
        cp "$ELITE_TOOL_TEST_ASSETS/git-ca.pem" "$out/runtime/assets/tool-test/git-ca.pem"
    fi
    if [[ -f "$ELITE_TOOL_TEST_ASSETS/npm.sha256" ]]; then
        cp "$ELITE_TOOL_TEST_ASSETS/npm.sha256" "$out/runtime/assets/tool-test/npm.sha256"
        mkdir "$out/runtime/assets/node-smoke"
        for file in package.json package-lock.json server.cjs server.test.cjs; do
            cp "tests/fixtures/node-android-smoke/$file" "$out/runtime/assets/node-smoke/$file"
        done
        sed -i '/<uses-sdk/i\    <instrumentation android:name="com.terminal.elite.testapp.EliteNodeInstrumentation" android:targetPackage="com.terminal.elite.engine.testapp"/>' "$manifest"
    fi
    if [[ -f "$ELITE_TOOL_TEST_ASSETS/git-ca.pem" || -f "$ELITE_TOOL_TEST_ASSETS/npm.sha256" ]]; then
        sed -i '/<uses-sdk/i\    <uses-permission android:name="android.permission.INTERNET"/>' "$manifest"
    fi
fi
"$tools/aapt2" link -o "$out/base.apk" --manifest "$manifest" -I "$platform" -A "$out/runtime/assets" "$out/visual.zip"
cp "$out/dex/classes.dex" "$out/stage/"
cp "$out/native/libelite_jni.so" "$out/stage/lib/arm64-v8a/"
cp "$out/runtime/lib/arm64-v8a/libelite_dash.so" "$out/stage/lib/arm64-v8a/"
(cd "$out/stage" && zip -q -0 "$out/base.apk" classes.dex lib/arm64-v8a/libelite_jni.so lib/arm64-v8a/libelite_dash.so lib/arm64-v8a/libelite_pkg.so)
"$tools/zipalign" -P 16 -f 4 "$out/base.apk" "$out/aligned.apk"
# This key is explicitly test-only, outside the repository and separate from production.
keydir="${ELITE_TEST_KEY_DIR:-$HOME/.local/share/terminal-elite-engine-test}"
mkdir -p "$keydir"
key="$keydir/test-only.p12"
if ! test -f "$key"; then
    keytool -genkeypair -keystore "$key" -storetype PKCS12 -storepass android -keypass android \
        -alias elite-test -dname "CN=Terminal Elite Engine Test ONLY" -keyalg RSA -keysize 2048 -validity 3650
fi
apk="$out/terminal-elite-engine-test-arm64.apk"
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --key-pass pass:android \
    --ks-key-alias elite-test --out "$apk" "$out/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$apk"
"$tools/zipalign" -c -P 16 -v 4 "$apk"
"$tools/aapt2" dump badging "$apk"
if [[ -z "${ELITE_TOOL_TEST_ASSETS:-}" ]]; then
    # Keep the base APK free of embedded tool packages and optional executables.
    python3 - "$apk" <<'PY'
import sys
from zipfile import ZipFile

essential_native = {
    "lib/arm64-v8a/libelite_jni.so",
    "lib/arm64-v8a/libelite_dash.so",
    "lib/arm64-v8a/libelite_pkg.so",
}
with ZipFile(sys.argv[1]) as apk:
    for name in apk.namelist():
        if name.startswith(("assets/tool-test/", "assets/node-smoke/")) or name.lower().endswith((".apk", ".deb")):
            raise SystemExit(f"Optional tool package in the base APK: {name}")
        if name.startswith("lib/") and not name.endswith("/") and name not in essential_native:
            raise SystemExit(f"Unexpected native executable or library in the base APK: {name}")
PY
fi
unzip -l "$apk"
readelf -h "$out/native/libelite_jni.so"
readelf -lW "$out/native/libelite_jni.so"
readelf -dW "$out/native/libelite_jni.so"
sha256sum "$apk" "$out/native/libelite_jni.so"
echo "APK=$apk"
echo APK_BUILD_OK
