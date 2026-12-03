#!/usr/bin/env bash
# Rebuild in a new laboratory directory; never install into a global prefix.
set -euo pipefail
umask 077
: "${ELITE_LAB:?}"
repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
spec="$repo/scripts/debian-native"
archives=$(cd "${1:?directory containing the three verified archives}" && pwd)
work=$(mktemp -d "$ELITE_LAB/builds/debian-native-rebuild.XXXXXX")
printf 'WORK=%s\n' "$work"
(
 cd "$archives"
 sha256sum -c "$spec/sources.sha256"
)
toolchain_bin="${ELITE_NATIVE_TOOLCHAIN_BIN:-$ELITE_LAB/toolchains/android-host-wrappers}"
test -x "$toolchain_bin/aarch64-linux-android29-clang"
export PATH="$toolchain_bin:/usr/bin:/bin"
python3 - "$archives" "$work" <<'PY'
from pathlib import Path
import sys,tarfile,zipfile
src,out=map(Path,sys.argv[1:])
for name in ("libandroid-shmem-0.7.tar.gz","talloc-2.5.0.tar.gz"):
    with tarfile.open(src/name) as t:
        assert all(not m.name.startswith("/") and ".." not in m.name.split("/") and (m.isfile() or m.isdir()) for m in t.getmembers())
        t.extractall(out,filter="data")
with zipfile.ZipFile(src/"proot-5.1.107.104.zip") as z:
    assert all(not n.startswith("/") and ".." not in n.split("/") for n in z.namelist())
    z.extractall(out)
PY
prefix="$work/elite-prefix"
mkdir -p "$prefix/lib" "$prefix/include/sys" "$work/candidate"
cc="$toolchain_bin/aarch64-linux-android29-clang"
(
 cd "$work/libandroid-shmem-0.7"
 patch --batch -p1 < "$spec/elite-libandroid-shmem.patch"
 "$cc" -D_GNU_SOURCE -fPIC -O2 -Wall -Wextra -shared -Wl,-z,max-page-size=16384 -Wl,-z,relro,-z,now -Wl,-soname,libandroid-shmem.so -Wl,--version-script=exports.txt shmem.c -o "$prefix/lib/libandroid-shmem.so" -llog -landroid
 cp shm.h "$prefix/include/sys/shm.h"
)
(
 cd "$work/talloc-2.5.0"
 export CC=aarch64-linux-android29-clang AR=llvm-ar
 export CFLAGS="-O2 -fPIC" LDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,relro,-z,now"
 cp "$spec/cross-answers.txt" "$work/cross-answers.txt"
 ./configure --prefix="$prefix" --disable-rpath --disable-python --cross-compile --cross-answers="$work/cross-answers.txt"
 make -j2
 cp bin/default/libtalloc.so "$prefix/lib/libtalloc.so"
 cp talloc.h "$prefix/include/talloc.h"
)
(
 cd "$work/proot-5.1.107.104"
 patch --batch -p1 < "$spec/elite-proot.patch"
 cd src
 make -j2 CC="$cc" STRIP="${ELITE_NATIVE_STRIP:-llvm-strip-21}" OBJCOPY="${ELITE_NATIVE_OBJCOPY:-llvm-objcopy-21}" OBJDUMP="${ELITE_NATIVE_OBJDUMP:-llvm-objdump-21}" PROOT_WITH_LIBANDROID_SHMEM=1 PROOT_UNBUNDLE_LOADER=/nonexistent/terminal-elite-loader CPPFLAGS="-D_FILE_OFFSET_BITS=64 -D_GNU_SOURCE -I. -I./ -I$prefix/include" LDFLAGS="-L$prefix/lib -ltalloc -landroid-shmem -Wl,-z,noexecstack,-z,max-page-size=16384,-z,relro,-z,now"
 cp proot "$work/candidate/libprobe_proot.so"
 cp loader/loader "$work/candidate/libprobe_loader.so"
)
cp "$prefix/lib/"*.so "$work/candidate/"
(
 cd "$work/candidate"
 sha256sum *.so > SHA256SUMS
 sha256sum -c SHA256SUMS
)
echo "CANDIDATE=$work/candidate"
echo "Unapproved rebuild: compare hashes and repeat Android validation before replacing approved artifacts."
