#!/usr/bin/env python3
"""Build and audit the managed Linux monitor payload; no guest activation."""
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path
from zipfile import ZipFile

ASSET = "assets/linux-elite/"
TARGETS = {"elite-info": "/usr/bin/elite-info",
           "elite-monitor-client": "/usr/lib/terminal-elite/elite-monitor-client"}
LIMITS = {"elite-info": 65536, "elite-monitor-client": 262144}

def require(ok, message):
    if not ok:
        raise ValueError(message)

def record(name, data):
    require(0 < len(data) <= LIMITS[name], "Monitor asset size: " + name)
    if name == "elite-info":
        require(data.startswith(b"#!/bin/sh\n"), "Invalid CLI")
    else:
        require(data[:6] == b"\x7fELF\x02\x01" and int.from_bytes(data[18:20], "little") == 183,
                "Expected ELF64 little-endian AArch64")
    return {"guest_path": TARGETS[name], "size": len(data),
            "sha256": hashlib.sha256(data).hexdigest(), "mode": "0755"}

def manifest(data):
    return {"schema": 1, "component": "elite-system-monitor", "architecture": "arm64",
            "activation": "not-activated-by-this-payload",
            "files": {n: record(n, data[n]) for n in sorted(TARGETS)}}

def output(*args):
    return subprocess.check_output(args, text=True, env={"PATH": "/usr/bin:/bin", "LC_ALL": "C"})

def build(directory, cc):
    source = Path(__file__).resolve().parent.parent / "android/testapp/native/elite-monitor-client.c"
    binary = directory / "elite-monitor-client"
    meta = directory / "monitor-manifest.json"
    require(directory.is_dir() and not directory.is_symlink() and
            not binary.exists() and not binary.is_symlink() and
            not meta.exists() and not meta.is_symlink(), "Unexpected payload collision")
    subprocess.run([cc, "-std=c11", "-O2", "-Wall", "-Wextra", "-Werror",
                    "-D_FORTIFY_SOURCE=2", "-fstack-protector-strong", "-fPIE", "-pie",
                    "-Wl,-z,relro,-z,now,-z,noexecstack,-z,max-page-size=16384",
                    str(source), "-o", str(binary)], check=True)
    header = output("readelf", "-h", str(binary))
    program = output("readelf", "-lW", str(binary))
    dynamic = output("readelf", "-dW", str(binary))
    versions = output("readelf", "-V", str(binary))
    require(re.search(r"Type:\s+DYN", header) and "AArch64" in header, "Expected ARM64 PIE")
    require("Requesting program interpreter: /lib/ld-linux-aarch64.so.1" in program,
            "Expected Debian-compatible glibc loader")
    needed = re.findall(r"\(NEEDED\).*?\[([^]]+)\]", dynamic)
    print("ELITE_MONITOR_ELF_NEEDED", needed, flush=True)
    require(len(needed) == len(set(needed)) and "libc.so.6" in needed and
            set(needed) <= {"libc.so.6", "ld-linux-aarch64.so.1"}, "Unexpected runtime dependency")
    require(not any(x in dynamic for x in ("(TEXTREL)", "(RPATH)", "(RUNPATH)")), "Unsafe ELF dynamic metadata")
    loads = [l.split() for l in program.splitlines() if l.strip().startswith("LOAD ")]
    require(loads and all(int(l[-1], 16) >= 16384 and int(l[1], 16) % 16384 == int(l[2], 16) % 16384
                          and not ("W" in "".join(l[6:-1]) and "E" in "".join(l[6:-1])) for l in loads),
            "Invalid ELF LOAD alignment or W+X")
    require("GNU_RELRO" in program and "BIND_NOW" in dynamic, "Missing RELRO/NOW")
    glibc = {tuple(map(int, v.split("."))) for v in re.findall(r"GLIBC_(\d+\.\d+(?:\.\d+)?)", versions)}
    require(glibc and max(glibc) <= (2, 41), "Unsupported glibc requirement")
    data = {n: (directory/n).read_bytes() for n in TARGETS}
    with meta.open("x", encoding="utf-8") as f:
        json.dump(manifest(data), f, sort_keys=True, indent=2)
        f.write("\n")
    print("ELITE_MONITOR_PAYLOAD_ARM64_OK", json.dumps(manifest(data), sort_keys=True))

def verify(apk):
    with ZipFile(apk) as z:
        names = z.namelist()
        expected = {ASSET+n for n in (*TARGETS, "monitor-manifest.json")}
        actual = {n for n in names if n.startswith(ASSET) and not n.endswith("/")}
        require(actual == expected and all(names.count(n) == 1 for n in expected), "Unexpected or duplicate monitor asset")
        data = {n: z.read(ASSET+n) for n in TARGETS}
        require(json.loads(z.read(ASSET+"monitor-manifest.json")) == manifest(data), "Monitor manifest mismatch")
    print("ELITE_MONITOR_APK_PAYLOAD_HASH_OK")

if __name__ == "__main__":
    if len(sys.argv) == 4 and sys.argv[1] == "build":
        build(Path(sys.argv[2]), sys.argv[3])
    elif len(sys.argv) == 3 and sys.argv[1] == "verify":
        verify(Path(sys.argv[2]))
    else:
        raise SystemExit("Usage: preparar-monitor-elite.py build ASSET_DIR CC | verify APK")
