#!/usr/bin/env python3
"""Reconstruct the approved Debian ARM64 bootstrap from the pinned OCI layer.

No extraction to the host filesystem, no host packages, no APK input.
The original and both output digests are fixed; reject any different result.
"""
import argparse
import copy
import gzip
import hashlib
import io
from pathlib import Path, PurePosixPath
import tarfile

LAYER_SHA256 = "48fb00926fe468d83ca04ee6775f36350d17e0f328dfcb03aadb5de0c52ae3f6"
TAR_SHA256 = "0f94a5284279d511c63a2aaa492de07cc47fc67941be492c96e8b90181722557"
ROOTFS_SHA256 = "f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a"

def require(condition, message):
    if not condition:
        raise ValueError(message)

def digest(data):
    return hashlib.sha256(data).hexdigest()

def reconstruct(source):
    layer = source.read_bytes()
    require(len(layer) == 30198034 and digest(layer) == LAYER_SHA256, "Unexpected OCI layer")
    result = io.BytesIO()
    with tarfile.open(fileobj=io.BytesIO(layer), mode="r:gz") as original:
        members = original.getmembers()
        require(len(members) == 3264 and len({m.name for m in members}) == len(members),
                "Unexpected member inventory")
        links = {m.name for m in members if m.issym()}
        by_name = {m.name: m for m in members}
        for m in members:
            p = PurePosixPath(m.name)
            require(not p.is_absolute() and ".." not in p.parts, "Unsafe member path")
            require(not any(str(parent) in links for parent in p.parents), "Symlink ancestor")
            require(m.isfile() or m.isdir() or m.issym() or m.islnk(), "Unsupported member")
        ordered = [m for m in members if not m.issym()] + [m for m in members if m.issym()]
        hardlinks = 0
        with tarfile.open(fileobj=result, mode="w", format=tarfile.PAX_FORMAT) as target:
            for original_member in ordered:
                m = copy.copy(original_member)
                m.mode &= ~0o6000
                data = None
                if m.islnk():
                    require(m.name == "usr/bin/perl5.40.1" and m.linkname == "usr/bin/perl",
                            "Unexpected hardlink")
                    require(by_name[m.linkname].isfile(), "Unexpected hardlink target")
                    raw = original.extractfile(original_member).read()
                    m.type = tarfile.REGTYPE
                    m.linkname = ""
                    m.size = len(raw)
                    data = io.BytesIO(raw)
                    hardlinks += 1
                elif m.isfile():
                    data = original.extractfile(original_member)
                target.addfile(m, data)
        require(hardlinks == 1, "Unexpected hardlink count")
    raw_tar = result.getvalue()
    require(digest(raw_tar) == TAR_SHA256, "Normalized tar differs from approved bootstrap")
    compressed = io.BytesIO()
    # Preserve the historical gzip header and compression settings as part of the pin.
    with gzip.GzipFile(filename="rootfs.tar", mode="wb", fileobj=compressed,
                       compresslevel=1, mtime=1796221862) as output:
        output.write(raw_tar)
    payload = compressed.getvalue()
    require(len(payload) == 34003932 and digest(payload) == ROOTFS_SHA256,
            "Compressed rootfs differs: do not change the runtime pin")
    return payload

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("oci_layer", type=Path)
    p.add_argument("output", type=Path)
    args = p.parse_args()
    payload = reconstruct(args.oci_layer)
    with args.output.open("xb") as output:
        output.write(payload)
    print("ELITE_DEBIAN_ROOTFS_RECONSTRUCTED_EXACT", ROOTFS_SHA256)

if __name__ == "__main__":
    main()
