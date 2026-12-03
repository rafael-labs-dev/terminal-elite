#!/usr/bin/env bash
set -euo pipefail
lab=/home/rafa/terminal-elite-lab
ndk="$lab/toolchains/android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64"
lld="$lab/toolchains/host-lld-21/usr/lib/llvm-21/bin"
compiler=/usr/bin/clang
extra=()
case "${0##*/}" in
  *clang++) compiler=/usr/bin/clang++; extra=(-stdlib=libc++);;
esac
link=1
for arg in "$@"; do
  case "$arg" in -c|-S|-E|-M|-MM|-fsyntax-only|--version|-v|-dump*) link=0;; esac
done
if [[ "$compiler" == /usr/bin/clang++ && "$link" == 1 ]]; then extra+=(--unwindlib=libunwind); fi
# Keep the compiler's intrinsic headers in the driver's normal search
# order; use the NDK's target-specific compiler-rt libraries.
resource="$lab/toolchains/clang-resource-21-android"
test "$(readlink -f "$resource/include")" = "$(readlink -f "$("$compiler" -print-resource-dir)/include")"
test "$(readlink -f "$resource/lib")" = "$(readlink -f "$ndk/lib/clang/18/lib")"
exec "$compiler" --target=aarch64-linux-android29 --sysroot="$ndk/sysroot" \
    -resource-dir="$resource" -B"$lld" --rtlib=compiler-rt "${extra[@]}" "$@"
