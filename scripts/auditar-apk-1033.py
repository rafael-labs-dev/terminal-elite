#!/usr/bin/env python3
"""Inspect the verified 1033 artifact without executing or extracting its payload."""
import argparse
import hashlib
import io
import json
import re
import struct
import subprocess
import tarfile
import tempfile
import zipfile
from pathlib import Path

PATTERNS = {
    "legacy_reference": re.compile(rb"termux", re.I),
    "legacy_private_path": re.compile(rb"/data/(?:data|user/0)/com\.termux(?:/|\x00|$)"),
    "legacy_namespace": re.compile(rb"(?:com\.termux|Lcom/termux)(?:[./;]|\x00|$)"),
    "legacy_service_url": re.compile(rb"https?://[^\s\"'<>\x00]{0,300}(?:termux|packages\.termux)", re.I),
}
MAX_MEMBER = 256 * 1024 * 1024
MAX_TOTAL = 2 * 1024 * 1024 * 1024
EXPECTED = {
    "6aea5baa73b654f349107fafeb9717cb00dec1644ee253be0deae9b58894633e",
    "1acad741e538f30e84ac3882e7c9278c9222dcc9495dc399dae3de3f2eace619",
}

def digest(data):
    return hashlib.sha256(data).hexdigest()

def classify(path, data):
    keys = [k for k, p in PATTERNS.items() if p.search(data)]
    if PATTERNS["legacy_reference"].search(path.encode("utf-8")):
        keys.append("legacy_filename")
    return keys

def zip_scan(z, skip=()):
    hits, hashes = [], []
    total = 0
    seen = set()
    for member in z.infolist():
        name = member.filename
        if name in seen:
            raise ValueError("Duplicate ZIP member: " + name)
        seen.add(name)
        if member.is_dir() or name in skip:
            continue
        if member.file_size > MAX_MEMBER or total + member.file_size > MAX_TOTAL:
            raise ValueError("ZIP exceeds audit budget")
        data = z.read(member)
        total += len(data)
        hashes.append([name, len(data), digest(data)])
        keys = classify(name, data)
        if keys:
            hits.append({"path": name, "categories": keys})
    return {"entries": len(z.infolist()), "files_scanned": len(hashes), "bytes_scanned": total,
            "findings": hits, "content_manifest_sha256": digest(json.dumps(sorted(hashes), separators=(",", ":")).encode())}

def payload_identity(z):
    manifest = []
    for m in z.infolist():
        if m.is_dir() or re.fullmatch(r"META-INF/[^/]+\.(?:SF|RSA|DSA|EC)|META-INF/MANIFEST\.MF", m.filename, re.I):
            continue
        if m.file_size > MAX_MEMBER:
            raise ValueError("APK member too large")
        manifest.append([m.filename, m.file_size, digest(z.read(m))])
    return digest(json.dumps(sorted(manifest), separators=(",", ":")).encode()), len(manifest)

def embedded_zip(data):
    off = data.rfind(b"PK\x05\x06")
    if off < 0:
        raise ValueError("ZIP end not found")
    fields = struct.unpack_from("<4s4H2LH", data, off)
    if fields[1] or fields[2] or fields[3] != fields[4]:
        raise ValueError("Unexpected split ZIP")
    start, end = off - fields[-3] - fields[-2], off + 22 + fields[-1]
    if start < 0 or end > len(data) or data[start:start+4] != b"PK\x03\x04":
        raise ValueError("Invalid embedded ZIP boundary")
    return data[start:end], start, end

def package_status(data):
    entries = []
    for record in data.decode("utf-8", errors="replace").split("\n\n"):
        fields = {}
        for line in record.splitlines():
            if line and not line[0].isspace() and ":" in line:
                key, value = line.split(":", 1)
                fields[key] = value.strip()
        if "Package" in fields:
            entries.append({k: fields.get(k, "") for k in ("Package", "Version", "Architecture", "Status", "Depends")})
    return entries

def deb_scan(name, data):
    result = {"path": name, "sha256": digest(data), "archives": {}}
    with tempfile.TemporaryDirectory(prefix="elite-deb-audit-") as tmp:
        p = Path(tmp) / "package.deb"
        p.write_bytes(data)
        for option in ("--ctrl-tarfile", "--fsys-tarfile"):
            raw = subprocess.check_output(["dpkg-deb", option, str(p)], timeout=60)
            if len(raw) > MAX_TOTAL:
                raise ValueError("DEB archive too large")
            hits = []
            n = 0
            with tarfile.open(fileobj=io.BytesIO(raw), mode="r:") as t:
                for m in t:
                    if m.isfile():
                        if m.size > MAX_MEMBER:
                            raise ValueError("DEB member too large")
                        f = t.extractfile(m)
                        keys = classify(m.name, f.read())
                        n += 1
                    elif m.issym() or m.islnk():
                        keys = classify(m.name, m.linkname.encode())
                    else:
                        continue
                    if keys:
                        hits.append({"path": m.name, "categories": keys})
            result["archives"][option] = {"files_scanned": n, "findings": hits}
    return result

def audit(apk, identity_only=False):
    with apk.open("rb") as f:
        sha = hashlib.file_digest(f, "sha256").hexdigest()
    if sha not in EXPECTED:
        raise ValueError("APK differs from verified 1033")
    with zipfile.ZipFile(apk) as z:
        identity, n = payload_identity(z)
        result = {"apk_sha256": sha, "payload_manifest_sha256": identity, "payload_files": n}
        if identity_only:
            return result
        bootstrap_name = "lib/arm64-v8a/libtermux-bootstrap.so"
        catalog_name = "assets/elite_packages/repo.zip"
        packages = [m.filename for m in z.infolist() if m.filename.endswith(".deb")]
        result["apk"] = zip_scan(z, skip=(bootstrap_name, catalog_name, *packages))
        result["native_libraries"] = [{"path": n, "sha256": digest(z.read(n))} for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
        boot, start, end = embedded_zip(z.read(bootstrap_name))
        with zipfile.ZipFile(io.BytesIO(boot)) as b:
            result["bootstrap"] = zip_scan(b)
            result["bootstrap"].update({"embedded_zip_sha256": digest(boot), "elf_zip_start": start, "elf_zip_end": end,
                                        "packages": package_status(b.read("var/lib/dpkg/status"))})
        result["debs"] = [deb_scan(n, z.read(n)) for n in packages]
        catalog = z.read(catalog_name)
        with zipfile.ZipFile(io.BytesIO(catalog)) as c:
            names = [n for n in c.namelist() if n.endswith(".deb")]
            result["catalog"] = zip_scan(c, skip=names)
            result["catalog"]["sha256"] = digest(catalog)
            result["debs"].extend(deb_scan(catalog_name + "!" + n, c.read(n)) for n in names)
        result["limitations"] = "Lexical byte matching only; no execution, extraction to user paths, complete nested archive recursion, runtime proof or legal clearance. ZIP symlink payloads scanned as stored; compressed formats inside bootstrap may conceal further matches. DEB control/data streams inspected, not executed. Signature must be verified separately."
        return result

if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("apk", type=Path)
    p.add_argument("--identity-only", action="store_true")
    args = p.parse_args()
    print(json.dumps(audit(args.apk, args.identity_only), indent=2, ensure_ascii=False, sort_keys=True))
