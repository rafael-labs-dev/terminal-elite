#!/usr/bin/env bash
# Alternative cross-link check for a Linux ARM64 host. Not a production build.
set -euo pipefail
if [[ $# != 1 ]]; then
    echo "Uso: $0 /caminho/android-ndk-r27c" >&2
    exit 2
fi
ndk=$(realpath "$1")
grep -qx 'Pkg.Revision = 27.2.12479018' "$ndk/source.properties"
p="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
sysroot="$p/sysroot"
lib="$sysroot/usr/lib/aarch64-linux-android/21"
builtins="$p/lib/clang/18/lib/linux/libclang_rt.builtins-aarch64-android.a"
cd "$(dirname "$0")/.."
out=$(mktemp -d /tmp/elite-bionic21-XXXXXX)
echo "BUILD_DIR=$out"
clang --version
for unit in elite_pty elite_screen elite_session elite_jni; do
    clang --target=aarch64-linux-android21 --sysroot="$sysroot" -std=c11 -O2 -DNDEBUG \
        -fPIC -fstack-protector-strong -Wall -Wextra -Werror -fvisibility=hidden \
        -c "native/$unit.c" -o "$out/$unit.o"
done
# SysV hash is necessary on Android releases prior to API 23.
ld -m aarch64linux -shared --no-undefined --fatal-warnings --hash-style=both \
    -z max-page-size=16384 -z common-page-size=16384 -z relro -z now -z noexecstack \
    -soname libelite_jni.so --build-id=sha1 -o "$out/libelite_jni.so" \
    "$lib/crtbegin_so.o" "$out/elite_pty.o" "$out/elite_screen.o" "$out/elite_session.o" \
    "$out/elite_jni.o" "$builtins" -L"$lib" -lc -lm -ldl "$lib/crtend_so.o"
python3 - "$out/libelite_jni.so" <<'PY'
import re, subprocess, sys
from pathlib import Path
elf=sys.argv[1]
def read(*flags):
    return subprocess.check_output(['readelf',*flags,elf],text=True,env={'LC_ALL':'C','PATH':'/usr/bin:/bin'})
header=read('-h')
assert re.search(r'Class:\s+ELF64',header)
assert re.search(r'Machine:\s+AArch64',header)
assert re.search(r'Type:\s+DYN',header)
segments=read('-lW')
loads=[line.split() for line in segments.splitlines() if line.strip().startswith('LOAD ')]
assert loads
for fields in loads:
    assert int(fields[-1],16)>=16384
    assert int(fields[1],16)%16384==int(fields[2],16)%16384
    flags=''.join(fields[6:-1])
    assert not ('W' in flags and 'E' in flags)
assert not any('E' in ''.join(line.split()[6:-1]) for line in segments.splitlines() if 'GNU_STACK' in line)
assert 'GNU_RELRO' in segments
dynamic=read('-dW')
assert '(HASH)' in dynamic and '(GNU_HASH)' in dynamic
assert 'BIND_NOW' in dynamic and '(TEXTREL)' not in dynamic
assert set(re.findall(r'Shared library: \[([^\]]+)\]',dynamic))=={'libc.so','libm.so','libdl.so'}
assert 'Library soname: [libelite_jni.so]' in dynamic
assert '15 00 00 00 72 32 37 63' in read('-n')
symbols=read('--dyn-syms','-W')
expected=set(re.findall(r'\bnative\s+\S+\s+(\w+)\(',Path('java/com/terminal/elite/engine/NativeSession.java').read_text()))
actual=set(re.findall(r'Java_com_terminal_elite_engine_NativeSession_(\w+)',symbols))
assert expected and actual==expected,(expected,actual)
print('ELF64 AArch64, API 21 note, 16 KiB LOAD, SysV+GNU hash, RELRO/NOW/NX, Bionic dependencies and JNI exports:',len(actual),'verified')
PY
readelf -h -lW -dW -n "$out/libelite_jni.so"
sha256sum "$out/libelite_jni.so"
echo BIONIC_ARM64_LINK_OK
