#!/usr/bin/env bash
# Reconstruction from the exact archived inputs on a standard Linux x86-64 runner.
# No production keys, no server paths, no package installation in global directories.
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."
repo="$PWD"
input_root="$(cd "${ELITE_INPUT_ROOT:?Checkout privado de recuperacao}" && pwd)"
(cd "$input_root" && sha256sum -c INSUMOS-MIGRACAO.sha256)
: "${ANDROID_SDK_ROOT:?SDK Android 35 required}"
tools="$ANDROID_SDK_ROOT/build-tools/35.0.0"
test -f "$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
printf '%s  %s\n' 00ef9948f843fe395d2440ae3ef41405b8040a6d5d46493bd1902ac0ee6deae7 "$tools/lib/apksigner.jar" | sha256sum -c -
export ELITE_LAB="$input_root/insumos-migracao"
export ELITE_DEBIAN_PROBE_APK="$ELITE_LAB/apks/debian-probe4.apk"
export ELITE_TEST_BASE_APK="$ELITE_LAB/apks/terminal-elite-engine-test-arm64.apk"
export ELITE_ANDROID_BUILD_TOOLS="$tools"
export ELITE_TEST_KEY_DIR="$(mktemp -d "${RUNNER_TEMP:-/tmp}/elite-test-signing.XXXXXX")"
export ELITE_TEST_BUILD_PARENT="$(mktemp -d "${RUNNER_TEMP:-/tmp}/elite-build.XXXXXX")"
keytool -genkeypair -keystore "$ELITE_TEST_KEY_DIR/test-only.p12" -storetype PKCS12 -storepass android -keypass android -alias elite-test -dname 'CN=Terminal Elite Disposable Test' -keyalg RSA -keysize 2048 -validity 3650 -noprompt
bash scripts/build-debian-pty-probe.sh audit
# The key is disposable, never uploaded; the runner is ephemeral.
