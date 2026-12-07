#!/usr/bin/env python3
"""Keep legacy package backends out of Debian APKs; allow only the reused IPC transport."""
import re
import sys
from pathlib import Path
from zipfile import ZipFile

PREFIX = b"Lcom/terminal/elite/packages/"
TRANSPORT = PREFIX + b"PackageQuerySocket"
MONITOR = b"Lcom/terminal/elite/debian/EliteMonitorEndpoint;"
QUERY = b"Lcom/terminal/elite/debian/EliteMonitorQuery;"
LEGACY = (
    b"Lcom/terminal/elite/product/RuntimeEnvironment;",
    b"Lcom/terminal/elite/testapp/EliteToolTestActivity;",
)
PACKAGE_DESCRIPTOR = re.compile(rb"Lcom/terminal/elite/packages/[A-Za-z0-9_$]+;")
SYNTHETIC_TRANSPORT = re.compile(re.escape(TRANSPORT) + rb"\$\$ExternalSyntheticLambda[0-9]+;")
VARIANTS = {"pty", "offline", "ui", "preview", "audit", "review"}

def verify(dex, variant):
    if variant not in VARIANTS:
        raise ValueError("Unknown Debian build variant")
    if any(item in dex for item in LEGACY):
        raise ValueError("Legacy backend descriptor present")
    descriptors = set(PACKAGE_DESCRIPTOR.findall(dex))
    # Only the reviewed generic transport, its callback and D8-generated lambdas.
    # Do not allow the package namespace or arbitrary descendants.
    allowed = {TRANSPORT + b";", TRANSPORT + b"$Backend;"}
    unexpected = {d for d in descriptors if d not in allowed and not SYNTHETIC_TRANSPORT.fullmatch(d)}
    if unexpected:
        raise ValueError("Legacy package descriptors: " + repr(sorted(unexpected)))
    if variant == "pty":
        if descriptors or MONITOR in dex or QUERY in dex:
            raise ValueError("Unexpected monitor transport in minimal PTY variant")
    elif not allowed.issubset(descriptors) or MONITOR not in dex or QUERY not in dex:
        raise ValueError("Missing reviewed monitor transport or fixed query")

def read_dex(path):
    if path.is_dir():
        parts = sorted(path.glob("classes*.dex"))
        if not parts:
            raise ValueError("No DEX files")
        return b"\x00".join(p.read_bytes() for p in parts)
    with ZipFile(path) as z:
        parts = [n for n in z.namelist() if re.fullmatch(r"classes(?:[0-9]+)?\.dex", n)]
        if not parts or len(parts) != len(set(parts)):
            raise ValueError("Missing or duplicate DEX files")
        return b"\x00".join(z.read(n) for n in parts)

def self_test():
    good = b"\x00".join((TRANSPORT+b";", TRANSPORT+b"$Backend;", MONITOR, QUERY))
    cases = [
        (good, "audit", True),
        (good+b"\x00"+TRANSPORT+b"$$ExternalSyntheticLambda0;", "review", True),
        (b"unrelated", "pty", True),
        (good, "pty", False),
        (good.replace(QUERY, b""), "audit", False),
        (good+b"\x00"+PREFIX+b"ToolInstall;", "audit", False),
        (good+b"\x00"+PREFIX+b"InstalledTool;", "review", False),
        (good+b"\x00"+PREFIX+b"UnknownBackend;", "offline", False),
        (good+b"\x00"+TRANSPORT+b"$Unexpected;", "review", False),
        (good+b"\x00"+LEGACY[0], "audit", False),
        (good+b"\x00"+LEGACY[1], "audit", False),
    ]
    for data, variant, expected in cases:
        try:
            verify(data, variant)
            passed = True
        except ValueError:
            passed = False
        if passed != expected:
            raise RuntimeError("Unexpected DEX isolation test result")
    print("ELITE_DEBIAN_DEX_GUARD_CASES_OK", len(cases))

if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    elif len(sys.argv) == 3:
        verify(read_dex(Path(sys.argv[1])), sys.argv[2])
        print("ELITE_DEBIAN_NO_LEGACY_BACKEND_OK")
    else:
        raise SystemExit("Usage: verificar-dex-debian.py APK_OR_DEX_DIR VARIANT | --self-test")
