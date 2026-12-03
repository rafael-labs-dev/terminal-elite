#!/usr/bin/env bash
set -euo pipefail
lab=/home/rafa/terminal-elite-lab
sdk="$lab/toolchains/android-sdk/build-tools/35.0.0"
qemu="$lab/toolchains/qemu-user/usr/bin/qemu-x86_64"
root="$lab/toolchains/x86_64-runtime"
case "${0##*/}" in
    aapt2|zipalign) exec "$qemu" -L "$root" "$sdk/${0##*/}" "$@";;
    apksigner) exec java -jar "$sdk/lib/apksigner.jar" "$@";;
    d8) exec java -cp "$sdk/lib/d8.jar" com.android.tools.r8.D8 "$@";;
    *) exit 2;;
esac
