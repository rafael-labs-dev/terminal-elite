#!/usr/bin/env python3
"""Produce metadata only from a verified, permanently signed product APK.

This does not sign, publish, upload or read any private key. The release
pipeline must approve source compatibility and migration before invoking it.
"""
import argparse
import hashlib
import json
import re
import runpy
import subprocess
from pathlib import Path

identity = runpy.run_path(str(Path(__file__).with_name("verificar-identidade-produto.py")))
PACKAGE, CERT = identity["PACKAGE"], identity["CERT"]
MAX_APK_BYTES = 256 * 1024 * 1024

def require(ok, message):
    if not ok:
        raise ValueError(message)

def create(apk, output, aapt2, apksigner, min_source):
    require(apk.is_file() and not apk.is_symlink(), "APK must be a regular file")
    require(output.name == "terminal-elite-release.json", "Unexpected manifest name")
    require(not output.exists() and not output.is_symlink(), "Refusing to overwrite manifest")
    require(0 < apk.stat().st_size <= MAX_APK_BYTES, "APK size limit")
    def digest():
        h = hashlib.sha256()
        size = 0
        with apk.open("rb") as f:
            for part in iter(lambda: f.read(1024 * 1024), b""):
                size += len(part)
                require(size <= MAX_APK_BYTES, "APK size limit")
                h.update(part)
        return size, h.hexdigest()
    size, sha = digest()
    badging = identity["run"](aapt2, "dump", "badging", str(apk)).decode()
    manifest = identity["run"](aapt2, "dump", "xmltree", str(apk), "--file", "AndroidManifest.xml").decode()
    code = identity["check_identity"](badging, manifest)
    identity["run"](apksigner, "verify", str(apk))
    identity["check_signature"](identity["run"](apksigner, "verify", "--min-sdk-version", "24", "--verbose", "--print-certs", str(apk)).decode())
    name = re.search(r"(?m)^package: .*versionName='([^']+)'", badging)
    sdk = re.search(r"(?m)^sdkVersion:'([0-9]+)'", badging)
    require(name and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]{0,79}", name[1]), "Invalid versionName")
    require(sdk and 29 <= int(sdk[1]), "Invalid minSdk")
    require(1033 <= min_source < code <= 2100000000, "Source version not supported")
    require(digest() == (size, sha), "APK changed during verification")
    data = dict(schema=1, packageName=PACKAGE, sharedUserId=PACKAGE,
                certificateSha256=CERT, abi="arm64-v8a", versionCode=code,
                versionName=name[1], minSdk=int(sdk[1]), environmentSchema=1,
                minSourceVersionCode=min_source, size=size, sha256=sha)
    with output.open("x", encoding="utf-8") as f:
        json.dump(data, f, indent=2)
        f.write("\n")
    print("ELITE_RELEASE_MANIFEST_GENERATED", code, sha)

def main():
    p = argparse.ArgumentParser()
    p.add_argument("apk", type=Path)
    p.add_argument("output", type=Path)
    p.add_argument("--aapt2", required=True)
    p.add_argument("--apksigner", required=True)
    p.add_argument("--min-source", required=True, type=int)
    a = p.parse_args()
    try:
        create(a.apk, a.output, a.aapt2, a.apksigner, a.min_source)
    except (ValueError, OSError, subprocess.SubprocessError) as e:
        print("FAIL:", str(e) if isinstance(e, ValueError) else type(e).__name__)
        return 1
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
