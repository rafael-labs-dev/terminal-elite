#!/usr/bin/env bash
# Test-only ADB shell harness. No APK installation or application data access.
set -euo pipefail
if [[ $# != 4 && $# != 6 ]]; then
    echo "Uso: $0 SERIAL /caminho/android-ndk-r27c /caminho/android.jar /caminho/r8.jar [build-NDK-oficial SHA256-da-lib]" >&2
    exit 2
fi
serial=$1
ndk=$(realpath "$2")
platform=$(realpath "$3")
r8=$(realpath "$4")
official=
if [[ $# == 6 ]]; then
    official=$(realpath "$5")
    [[ "$6" =~ ^[0-9a-f]{64}$ ]]
    printf '%s  %s\n' "$6" "$official/libelite_jni.so" | sha256sum -c -
    test -f "$official/libelite_engine.a"
    echo "OFFICIAL_NATIVE_SHA256=$6"
fi
cd "$(dirname "$0")/.."
ad() { adb -s "$serial" "$@" </dev/null; }
[[ $(ad get-state) == device ]]
grep -qx 'Pkg.Revision = 27.2.12479018' "$ndk/source.properties"
p="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
sysroot="$p/sysroot"
lib="$sysroot/usr/lib/aarch64-linux-android/21"
builtins="$p/lib/clang/18/lib/linux/libclang_rt.builtins-aarch64-android.a"
out=$(mktemp -d /tmp/elite-adb-stage3-XXXXXX)
echo "BUILD_DIR=$out"
mkdir "$out/src" "$out/classes" "$out/dex"
r=$(ad shell 'umask 077; mktemp -d /data/local/tmp/elite-stage3-XXXXXX' | tr -d '\r')
[[ "$r" =~ ^/data/local/tmp/elite-stage3-[a-zA-Z0-9]{6}$ ]]
native='pty screen session vt history unicode reflow sgr query process_group screen_stress'
cleanup() {
    local status=$?
    trap - EXIT
    local files="$r/libelite_jni.so $r/classes.dex" name
    for name in $native; do files="$files $r/$name"; done
    if ad shell "rm -f $files; rmdir $r" && ad shell "test ! -e $r"; then
        echo DEVICE_FIXTURE_REMOVED
    else
        echo "Falha na limpeza do diretorio de teste: $r" >&2
        status=1
    fi
    exit "$status"
}
trap cleanup EXIT
echo "DEVICE_FIXTURE=$r"
ad shell 'getprop ro.build.version.sdk; getprop ro.product.cpu.abi; getconf PAGESIZE'
if [[ -z "$official" ]]; then
for n in elite_pty elite_screen elite_session; do
    clang --target=aarch64-linux-android21 --sysroot="$sysroot" -std=c11 -O2 -fPIE \
        -Wall -Wextra -Werror -c "native/$n.c" -o "$out/$n.o"
done
fi
for t in $native; do
    if [[ "$t" == screen_stress ]]; then src=tests/screen_stress.c; else src="tests/$t"_smoke.c; fi
    sed -e 's@"/bin/sh"@"/system/bin/sh"@g' -e 's@PATH=/usr/bin:/bin@PATH=/system/bin@g' \
        -e "s@\"/proc/self/exe\"@\"$r/$t\"@g" -e "s@\"/tmp\"@\"$r\"@g" "$src" > "$out/src/$t.c"
    if [[ -n "$official" ]]; then
        "$p/bin/clang" --target=aarch64-none-linux-android21 --sysroot="$sysroot" -no-canonical-prefixes \
            -std=c11 -O2 -UNDEBUG -Wall -Wextra -Werror -I native -I tests -fPIE -c "$out/src/$t.c" -o "$out/test.o"
        "$p/bin/clang" --target=aarch64-none-linux-android21 --sysroot="$sysroot" -no-canonical-prefixes \
            -fPIE -pie -Wl,-z,max-page-size=16384 "$out/test.o" "$official/libelite_engine.a" -o "$out/$t"
    else
    clang --target=aarch64-linux-android21 --sysroot="$sysroot" -std=c11 -O2 -fPIE \
        -Wall -Wextra -Werror -I native -I tests -c "$out/src/$t.c" -o "$out/test.o"
    ld -m aarch64linux -pie --no-undefined --hash-style=both -z max-page-size=16384 \
        -z relro -z now -z noexecstack --dynamic-linker /system/bin/linker64 -o "$out/$t" \
        "$lib/crtbegin_dynamic.o" "$out/test.o" "$out/elite_pty.o" "$out/elite_screen.o" \
        "$out/elite_session.o" "$builtins" -L"$lib" -lc -lm -ldl "$lib/crtend_android.o"
    fi
    ad push "$out/$t" "$r/$t"
    ad shell "chmod 500 $r/$t; cd $r && timeout 25 ./$t"
    echo "MOTO_NATIVE_PASS $t"
done
for t in InputSmoke JniSmoke JniMemorySmoke ControllerSmoke RegistrySmoke HistoryBridgeSmoke SelectionSmoke KeyboardBridgeSmoke QueryBridgeSmoke PasteBridgeSmoke; do
    sed -e 's@"/bin/sh"@"/system/bin/sh"@g' -e 's@PATH=/usr/bin:/bin@PATH=/system/bin@g' \
        -e "s@\"/tmp\"@\"$r\"@g" "tests/$t.java" > "$out/src/$t.java"
done
# GNU Bash is deliberately not part of the Android shell fixture.
sed -i '/if(args.length!=2) throw new IllegalArgumentException/d;s/; realBash(Paths.get(args\[0\]),Paths.get(args\[1\]))/;/' "$out/src/PasteBridgeSmoke.java"
sed -i 's/stale-mode rejection and Bash explicit-enter protection/stale-mode rejection/' "$out/src/PasteBridgeSmoke.java"
javac --release 8 -Xlint:all,-options -Werror -d "$out/classes" java/com/terminal/elite/engine/*.java "$out/src/"*.java
find "$out/classes" -name '*.class' -print0 | xargs -0 java -cp "$r8" com.android.tools.r8.D8 \
    --release --min-api 24 --lib "$platform" --output "$out/dex"
if [[ -n "$official" ]]; then
    n="$official"
else
    bash scripts/validar-arm64-bionic.sh "$ndk" >"$out/bionic.log"
    n=$(sed -n 's/^BUILD_DIR=//p' "$out/bionic.log")
    grep -q BIONIC_ARM64_LINK_OK "$out/bionic.log"
fi
ad push "$n/libelite_jni.so" "$r/libelite_jni.so"
ad push "$out/dex/classes.dex" "$r/classes.dex"
ad shell "chmod 500 $r/libelite_jni.so $r/classes.dex"
remote_hash=$(ad shell -n "sha256sum $r/libelite_jni.so" | tr -d '\r' | cut -d ' ' -f 1)
test "$remote_hash" = "$(sha256sum "$n/libelite_jni.so" | cut -d ' ' -f 1)"
echo "DEVICE_NATIVE_SHA256=$remote_hash"
for t in InputSmoke JniSmoke com.terminal.elite.engine.ControllerSmoke com.terminal.elite.engine.RegistrySmoke \
    com.terminal.elite.engine.HistoryBridgeSmoke com.terminal.elite.engine.SelectionSmoke \
    com.terminal.elite.engine.KeyboardBridgeSmoke com.terminal.elite.engine.PasteBridgeSmoke; do
    ad shell "cd $r && timeout 30 dalvikvm64 -Xcheck:jni -Djava.library.path=$r -cp $r/classes.dex $t"
    echo "MOTO_ART_PASS $t"
done
ad shell "cd $r && timeout 30 dalvikvm64 -Xcheck:jni -Djava.library.path=$r -cp $r/classes.dex com.terminal.elite.engine.QueryBridgeSmoke $r/query"
echo MOTO_ART_PASS QueryBridgeSmoke
ad shell "cd $r && timeout 30 dalvikvm64 -Xmx12m -Xcheck:jni -Djava.library.path=$r -cp $r/classes.dex JniMemorySmoke"
echo MOTO_ART_PASS JniMemorySmoke
sha256sum "$n/libelite_jni.so" "$out/dex/classes.dex"
echo MOTO_STAGE3_TESTS_OK
