#!/usr/bin/env python3
"""Recover exact upstream inputs pinned in the published inventories.

Downloads only; no global installation or execution of downloaded files.
Every artifact is verified before it is written to the new directory.
"""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
MAX_BYTES = 32 * 1024 * 1024
HOSTS = {"dl.google.com", "repo.maven.apache.org", "security.debian.org",
         "github.com", "codeload.github.com", "www.samba.org", "download.samba.org"}
NATIVE_URLS = {
    "libandroid-shmem-0.7.tar.gz": "https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz",
    "talloc-2.5.0.tar.gz": "https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz",
    "proot-5.1.107.104.zip": "https://github.com/termux/proot/archive/v5.1.107.104.zip",
}

def require(condition, message):
    if not condition:
        raise ValueError(message)

def trusted_url(url):
    parsed = urllib.parse.urlsplit(url)
    require(parsed.scheme == "https" and parsed.hostname in HOSTS
            and not parsed.username and not parsed.password and parsed.port in (None, 443),
            "Unapproved upstream URL")

class Redirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        trusted_url(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)

def fetch(url, path, sha256, size=None):
    trusted_url(url)
    require(re.fullmatch("[0-9a-f]{64}", sha256), "Invalid hash pin")
    if size is not None:
        require(0 < size <= MAX_BYTES, "Invalid size")
    opener = urllib.request.build_opener(Redirect())
    with opener.open(urllib.request.Request(url, headers={"User-Agent": "Terminal-Elite-pinned-inputs"}), timeout=60) as response:
        trusted_url(response.geturl())
        data = response.read((size if size is not None else MAX_BYTES) + 1)
    require(len(data) <= MAX_BYTES and (size is None or len(data) == size),
            "Unexpected size: " + path.name)
    require(hashlib.sha256(data).hexdigest() == sha256, "Unexpected SHA256: " + path.name)
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("xb") as output:
        output.write(data)
    print("VERIFIED", path.name, sha256, flush=True)

def safe_name(name):
    p = PurePosixPath(name)
    require(len(p.parts) == 1 and p.name == name and name not in (".", ".."), "Invalid filename")
    return name

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("destination", type=Path)
    args = p.parse_args()
    dest = args.destination
    dest.mkdir(parents=True, exist_ok=False)
    docs = ROOT / "docs/evidencias"
    records = json.loads((docs / "workmanager-dependencias-etapa14.json").read_text())
    require(len(records) == 35 and len({r["name"] for r in records}) == 35,
            "Unexpected WorkManager inventory")
    for r in records:
        name = safe_name(r["name"])
        target = dest / "artifacts/workmanager-2.10.5" / name
        require(urllib.parse.urlsplit(r["url"]).path.endswith("/" + name), "Filename/URL mismatch")
        fetch(r["url"], target, r["sha256"], int(r["size"]))
        fetch(r["url"].rsplit(".", 1)[0] + ".pom", target.with_suffix(".pom"), r["pom_sha256"])
    security = json.loads((docs / "debian-security-debs-etapa11.json").read_text())
    source = json.loads((docs / "debian-security-sources-etapa11.json").read_text())
    require(set(security) == {"libzstd1", "login.defs", "passwd"}, "Unexpected security inventory")
    for name, r in security.items():
        f = PurePosixPath(r["Filename"])
        require(not f.is_absolute() and ".." not in f.parts and r["Filename"].startswith("pool/updates/main/"),
                "Invalid package path")
        fetch(source["repository"] + "/" + r["Filename"],
              dest / "artifacts/debian-security-20261202" / (safe_name(name) + ".deb"),
              r["SHA256"], int(r["Size"]))
    for name, package in source["source_packages"].items():
        for record in package["files"]:
            fetch(record["url"], dest / "fontes-seguranca/sources" / safe_name(name) / safe_name(record["name"]),
                  record["sha256"], int(record["size"]))
    pins = {}
    for line in (ROOT / "scripts/debian-native/sources.sha256").read_text().splitlines():
        sha, name = line.split()
        pins[safe_name(name)] = sha
    require(set(pins) == set(NATIVE_URLS), "Unexpected native source inventory")
    for name, url in NATIVE_URLS.items():
        fetch(url, dest / "fontes-nativas" / name, pins[name])
    print("ELITE_UPSTREAM_INPUTS_VERIFIED", 70 + len(security) + sum(len(x["files"]) for x in source["source_packages"].values()) + len(pins))

if __name__ == "__main__":
    main()
