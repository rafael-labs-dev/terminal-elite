#!/usr/bin/env bash
# Isolated experimental APK for ARM64 Linux using official NDK sysroot.
# NOT a production build. Default: alternative compiler. Optional: pinned official library.
set -euo pipefail
umask 077
if [[ $# != 6 && $# != 8 ]]; then
    echo "Usage: $0 NDK_DIR android.jar framework-res.apk aapt2 r8.jar apksigner.jar [libelite_jni.so SHA256]" >&2
    exit 2
fi
ndk=$(realpath "$1")
platform=$(realpath "$2")
framework=$(realpath "$3")
aapt=$(realpath "$4")
r8=$(realpath "$5")
signer=$(realpath "$6")
cd "$(dirname "$0")/.."
out=$(mktemp -d /tmp/elite-view-host-XXXXXX)
echo "BUILD_DIR=$out"
if [[ $# == 8 ]]; then
    [[ "$8" =~ ^[0-9a-f]{64}$ ]]
    source_lib=$(realpath "$7")
    mkdir "$out/native"
    cp "$source_lib" "$out/native/libelite_jni.so"
    native="$out/native"
    printf '%s  %s\n' "$8" "$native/libelite_jni.so" | sha256sum -c -
    echo "PREBUILT_NATIVE_SHA256=$8"
else
    bash scripts/validar-arm64-bionic.sh "$ndk" >"$out/native.log"
    native=$(sed -n 's/^BUILD_DIR=//p' "$out/native.log")
    grep -q BIONIC_ARM64_LINK_OK "$out/native.log"
fi
# The product-shaped test must run the packaged, independently compiled shell.
: "${ELITE_DASH_ARTIFACTS:?Set verified Dash artifact directory}"
: "${ELITE_DASH_SHA256:?Set verified Dash executable SHA256}"
bash scripts/preparar-assets-runtime.sh "$ELITE_DASH_ARTIFACTS" "$ELITE_DASH_SHA256" "$out/runtime"
mkdir "$out/classes" "$out/dex"
find java android/java android/testapp/java -name '*.java' -print0 | xargs -0 javac --release 8 -encoding UTF-8 -Xlint:all,-options -Werror -cp "$platform" -d "$out/classes"
find "$out/classes" -name '*.class' -print0 | xargs -0 java -cp "$r8" com.android.tools.r8.D8 \
    --release --min-api 24 --lib "$platform" --output "$out/dex"
"$aapt" compile --dir android/product/res -o "$out/visual.zip"
manifest=android/testapp/AndroidManifest.xml
if [[ "${ELITE_TEST_SHARED_STORAGE:-0}" == 1 ]]; then
    manifest="$out/shared-manifest.xml"
    sed '/<uses-sdk/i\    <uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/>' android/testapp/AndroidManifest.xml > "$manifest"
fi
if [[ -n "${ELITE_TOOL_TEST_ASSETS:-}" ]]; then
    tool_manifest="$out/tool-manifest.xml"
    sed '/<uses-sdk/i\    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>\n    <uses-permission android:name="android.permission.REQUEST_DELETE_PACKAGES"/>\n    <queries><package android:name="com.terminal.elite.engine.fixture"/></queries>' "$manifest" > "$tool_manifest"
    manifest="$tool_manifest"
    mkdir "$out/runtime/assets/tool-test"
    for file in catalog.der certificate.bin index-1 index-1.sig index-2 index-2.sig tool-1.apk tool-2.apk; do
        cp "$ELITE_TOOL_TEST_ASSETS/$file" "$out/runtime/assets/tool-test/$file"
    done
fi
"$aapt" link -o "$out/base.apk" --manifest "$manifest" -I "$framework" -A "$out/runtime/assets" "$out/visual.zip"
python3 - "$out" "$native" <<'PY'
import os,pathlib,struct,sys,zipfile
b,l=map(pathlib.Path,sys.argv[1:])
with zipfile.ZipFile(b/'base.apk') as source,zipfile.ZipFile(b/'aligned.apk','w') as z:
    entries=[(i.filename,source.read(i),i.compress_type) for i in source.infolist()]
    entries += [('classes.dex',(b/'dex/classes.dex').read_bytes(),zipfile.ZIP_STORED),
                ('lib/arm64-v8a/libelite_jni.so',(l/'libelite_jni.so').read_bytes(),zipfile.ZIP_STORED),
                ('lib/arm64-v8a/libelite_dash.so',(b/'runtime/lib/arm64-v8a/libelite_dash.so').read_bytes(),zipfile.ZIP_STORED)]
    if os.environ.get("ELITE_TREE_TEST_DIR"):
        import hashlib
        tree = pathlib.Path(os.environ["ELITE_TREE_TEST_DIR"])
        binary = (tree/"tree").read_bytes()
        if hashlib.sha256(binary).hexdigest() != os.environ["ELITE_TREE_TEST_SHA256"]:
            raise ValueError("Unexpected tree executable digest")
        entries.extend([
            ("lib/arm64-v8a/libelite_tree.so", binary, zipfile.ZIP_STORED),
            ("assets/licenses/tree-LICENSE", (tree/"LICENSE").read_bytes(), zipfile.ZIP_DEFLATED),
        ])
    for name,data,typ in entries:
        i=zipfile.ZipInfo(name)
        i.compress_type=typ
        if typ==zipfile.ZIP_STORED:
            alignment=16384 if name.endswith('.so') else 4
            pad=(-(z.start_dir+30+len(name.encode())+6))%alignment
            i.extra=struct.pack('<HHH',0xd935,pad+2,alignment)+bytes(pad)
        z.writestr(i,data)
PY
# Test-only ephemeral key, generated within this build directory.
keytool -genkeypair -keystore "$out/test-only.p12" -storetype PKCS12 -storepass android \
    -keypass android -alias elite-test -dname "CN=Terminal Elite Isolated Instrumentation Test ONLY" \
    -keyalg RSA -keysize 2048 -validity 30
java -jar "$signer" sign --ks "$out/test-only.p12" --ks-pass pass:android \
    --key-pass pass:android --ks-key-alias elite-test --v1-signing-enabled false \
    --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
    --out "$out/test.apk" "$out/aligned.apk"
java -jar "$signer" verify --verbose --print-certs "$out/test.apk" | tee "$out/signature.txt"
"$aapt" dump badging "$out/test.apk" | tee "$out/badging.txt"
"$aapt" dump xmltree --file AndroidManifest.xml "$out/test.apk" > "$out/manifest.txt"
grep -q "package: name='com.terminal.elite.engine.testapp'" "$out/badging.txt"
grep -q "sdkVersion:'24'" "$out/badging.txt"
grep -q 'Verified using v2 scheme .*: true' "$out/signature.txt"
! grep -q 'sharedUserId' "$out/manifest.txt"
python3 - "$out/badging.txt" "${ELITE_TEST_SHARED_STORAGE:-0}" <<'PERMISSIONS'
import re,sys
found=set(re.findall(r"uses-permission[^:]*: name='([^']+)'",open(sys.argv[1]).read()))
expected={"android.permission.FOREGROUND_SERVICE","android.permission.FOREGROUND_SERVICE_SPECIAL_USE"}
if sys.argv[2]=="1": expected.add("android.permission.MANAGE_EXTERNAL_STORAGE")
import os
if os.environ.get("ELITE_TOOL_TEST_ASSETS"):
    expected.update({"android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.REQUEST_DELETE_PACKAGES"})
assert found==expected,found
PERMISSIONS
! grep -q '9f543792feed96f5b7d95c83372744caf96bf2de47cd60194e4902438fb9d86d' "$out/signature.txt"
python3 - "$out/test.apk" <<'PY'
import zipfile,struct,sys
with zipfile.ZipFile(sys.argv[1]) as z,open(sys.argv[1],'rb') as f:
    for name,alignment in [('classes.dex',4),('resources.arsc',4),('lib/arm64-v8a/libelite_jni.so',16384),('lib/arm64-v8a/libelite_dash.so',16384)]:
        i=z.getinfo(name);f.seek(i.header_offset+26);n,x=struct.unpack('<HH',f.read(4))
        off=i.header_offset+30+n+x
        print(name,off,alignment)
        assert i.compress_type==zipfile.ZIP_STORED and off%alignment==0
PY
sha256sum "$out/test.apk"
echo "APK=$out/test.apk"
echo ELITE_ISOLATED_APK_READY
