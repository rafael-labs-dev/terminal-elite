#!/usr/bin/env python3
"""Audit actual APK metadata, archive contents and Debian copyright coverage.
An inventory is not a license clearance or a vulnerability assessment."""
import argparse
import hashlib
import io
import json
import posixpath
import re
import subprocess
import tarfile
from pathlib import Path
from zipfile import ZipFile

NS = "http://schemas.android.com/apk/res/android:"
PERMISSIONS = {
    "android.permission.FOREGROUND_SERVICE", "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE", "android.permission.POST_NOTIFICATIONS",
    "android.permission.WAKE_LOCK", "android.permission.MANAGE_EXTERNAL_STORAGE",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE", "android.permission.RECEIVE_BOOT_COMPLETED", "android.permission.REQUEST_INSTALL_PACKAGES",
}
PACKAGES = {"offline": "com.terminal.elite.debian.test", "ui": "com.terminal.elite.debian.test",
            "preview": "com.terminal.elite.debian.test",
            "audit": "com.terminal.elite.debian.audit",
            "review": "com.terminal.elite"}
LIBRARIES = {"libprobe_proot.so", "libprobe_loader.so", "libtalloc.so",
             "libandroid-shmem.so", "libelite_jni.so"}
NOTICES = {"AVISOS.txt", "ORIGEM-1033.md", "GPL-3.0.txt",
           "PRoot-COPYING.txt", "libandroid-shmem-COPYRIGHT.txt",
           "Unicode-3.0.txt", "COMPONENTES-DEBIAN.txt", "libtalloc-LGPL-3.0.txt", "Android-build-tools-35-NOTICE.txt"}

def require(condition, message):
    if not condition:
        raise ValueError(message)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def manifest_tree(text):
    root, stack = None, []
    for line in text.splitlines():
        m = re.match(r"^(\s*)E: (\S+) \(line=", line)
        if m:
            depth = len(m[1])
            while stack and stack[-1][0] >= depth:
                stack.pop()
            node = {"tag": m[2], "attrs": {}, "children": []}
            if stack:
                stack[-1][1]["children"].append(node)
            else:
                require(root is None, "Multiple manifest roots")
                root = node
            stack.append((depth, node))
        else:
            m = re.match(r"^\s*A: ([^(=]+)(?:\(0x[0-9a-fA-F]+\))?=(.*)$", line)
            if m and stack:
                key, value = m[1], m[2]
                if key.startswith(NS):
                    key = key[len(NS):]
                if value.startswith('"'):
                    value = value.split('"', 2)[1]
                stack[-1][1]["attrs"][key] = value
    require(root is not None and root["tag"] == "manifest", "Manifest unavailable")
    return root

def verify_manifest(root, variant):
    attrs, children = root["attrs"], root["children"]
    require(attrs.get("package") == PACKAGES[variant], "Unexpected package")
    permissions = [n["attrs"].get("name") for n in children if n["tag"] == "uses-permission"]
    expected = PERMISSIONS - {"android.permission.INTERNET"} if variant == "offline" else PERMISSIONS
    expected=expected|{PACKAGES[variant]+".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}
    require(len(permissions) == len(expected) and set(permissions) == expected,
            "Permission inventory changed; review explicitly")
    allowed = {"uses-sdk", "uses-permission", "permission", "application", "instrumentation"}
    require(all(n["tag"] in allowed for n in children), "Unexpected manifest element")
    apps = [n for n in children if n["tag"] == "application"]
    require(len(apps) == 1, "Unexpected application count")
    app = apps[0]
    require(app["attrs"].get("allowBackup") == "false", "Backup policy changed")
    require(app["attrs"].get("debuggable", "false") == "false", "Debuggable application")
    require(app["attrs"].get("name", "").endswith(".DebianTestApplication"), "Unexpected application")
    dynamic=[n["attrs"] for n in children if n["tag"]=="permission"]
    require(len(dynamic)==1 and dynamic[0].get("name")==PACKAGES[variant]+".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
            and dynamic[0].get("protectionLevel") in ("0x00000002","0x2","signature"),"Dynamic receiver permission changed")
    workers={
        "com.terminal.elite.debian.update.UpdateInstallReceiver":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.SystemAlarmService":("service","false",None),
        "androidx.work.impl.background.systemjob.SystemJobService":("service","true","android.permission.BIND_JOB_SERVICE"),
        "androidx.work.impl.foreground.SystemForegroundService":("service","false",None),
        "androidx.work.impl.utils.ForceStopRunnable$BroadcastReceiver":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.ConstraintProxy$BatteryChargingProxy":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.ConstraintProxy$BatteryNotLowProxy":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.ConstraintProxy$StorageNotLowProxy":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.ConstraintProxy$NetworkStateProxy":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.RescheduleReceiver":("receiver","false",None),
        "androidx.work.impl.background.systemalarm.ConstraintProxyUpdateReceiver":("receiver","false",None),
        "androidx.room.MultiInstanceInvalidationService":("service","false",None),
    }
    seen=set(); own=set()
    for n in app["children"]:
        name=n["attrs"].get("name","")
        if name in workers:
            require(name not in seen,"Duplicate WorkManager component")
            seen.add(name);tag,exported,permission=workers[name]
            require(n["tag"]==tag and n["attrs"].get("exported")==exported and n["attrs"].get("permission")==permission,"WorkManager export policy changed")
            continue
        service = n["tag"] == "service"
        expected_name = ".DebianTestService" if service else ".DebianTestActivity"
        require(n["tag"] in ("service","activity") and name.endswith(expected_name) and expected_name not in own,"Unexpected component name")
        own.add(expected_name)
        require(n["attrs"].get("exported") == ("false" if service else "true"), "Export policy changed")
        if service:
            require(all(x["tag"] == "property" for x in n["children"]), "Unexpected service filter")
        else:
            filters = n["children"]
            require(len(filters) == 1 and filters[0]["tag"] == "intent-filter", "Unexpected launcher filter")
            require(sorted((x["tag"], x["attrs"].get("name")) for x in filters[0]["children"]) ==
                    [("action", "android.intent.action.MAIN"), ("category", "android.intent.category.LAUNCHER")],
                    "Unexpected launcher action")
    require(seen==set(workers) and own=={".DebianTestService",".DebianTestActivity"},"Component inventory changed")
    instr = [n for n in children if n["tag"] == "instrumentation"]
    if variant in ("preview", "review"):
        require(not instr, "Instrumentation leaked into owner/release variant")
    else:
        require(all(n["attrs"].get("targetPackage") == PACKAGES[variant] for n in instr), "Unexpected test target")
    return {"package": attrs["package"], "permissions": sorted(permissions),
            "exported_components": ["DebianTestActivity","androidx.work.impl.background.systemjob.SystemJobService"], "instrumentation_count": len(instr)}

def verify_archive(t):
    """Absolute guest symlinks are valid Debian metadata, not extraction paths.
    Never permit a later member to write through any symlink or non-directory."""
    members = {}
    total = 0
    root_seen = False
    for m in t.getmembers():
        if m.name == ".":
            require(not root_seen and m.isdir() and not m.mode & 0o6000, "Invalid archive root")
            root_seen = True
            continue
        name = m.name.removeprefix("./")
        require(not m.name.startswith("/") and ".." not in name.split("/")
                and name == posixpath.normpath(name) and name not in ("", "."),
                "Noncanonical archive path")
        require(name not in members, "Duplicate archive member")
        require(m.isfile() or m.isdir() or m.issym(), "Unsupported archive entry")
        require(not m.mode & 0o6000, "Set-ID archive entry")
        if m.isfile():
            total += m.size
        if m.issym():
            require(bool(m.linkname) and len(m.linkname) <= 4096, "Invalid symlink")
        members[name] = m
    require(len(members) < 5000 and total <= 160 * 1024 * 1024,
            "Archive size or entry limit")
    for name in members:
        parent = posixpath.dirname(name)
        while parent:
            require(parent not in members or members[parent].isdir(),
                    "Archive member below non-directory")
            parent = posixpath.dirname(parent)
    return members

def native_legacy_paths(z):
    # Report actual embedded absolute paths, not names used in legal notices.
    findings = {}
    for name in sorted(LIBRARIES):
        data = z.read("lib/arm64-v8a/" + name)
        paths = sorted(set(x.decode("ascii") for x in re.findall(
            rb"/data/(?:data|user/[0-9]+)/com\.termux(?:/[A-Za-z0-9_./%+-]*)?", data)))
        if paths:
            findings[name] = paths
    return findings

def inventory(z):
    names = z.namelist()
    require(len(names) == len(set(names)), "Duplicate ZIP member")
    libs = {n.rsplit("/", 1)[-1] for n in names if n.startswith("lib/arm64-v8a/")}
    require(libs == LIBRARIES, "Native library set changed")
    require(all(not n.startswith("lib/") or n.startswith("lib/arm64-v8a/") for n in names),
            "Unexpected native ABI")
    require(all("assets/licencas/" + name in names for name in NOTICES), "Missing legal notice")
    require("assets/fonts/LICENSE-DejaVu.txt" in names, "Missing font notice")
    security = json.loads((Path(__file__).resolve().parent.parent/"docs/evidencias/debian-security-debs-etapa11.json").read_text())
    require(set(security)=={"libzstd1","login.defs","passwd"},"Security package set changed")
    expected_debs={"assets/security/"+n+".deb" for n in security}
    require({n for n in names if n.endswith(".deb")}==expected_debs,"Unexpected offline package")
    require(not any(n.endswith(".apk") for n in names),"Nested APK")
    for name,record in security.items():
        data=z.read("assets/security/"+name+".deb")
        require(len(data)==int(record["Size"]) and sha(data)==record["SHA256"],"Security package hash mismatch")
    bootstrap = z.read("assets/rootfs.tar.gz")
    require(sha(bootstrap) == "f4174763674745d5aa978ea067da5da0c9d9bf0d9e780f3a5d12d6379f99de0a", "Unapproved rootfs digest")
    with tarfile.open(fileobj=io.BytesIO(bootstrap), mode="r:gz") as t:
        members = verify_archive(t)
        status = t.extractfile(members["var/lib/dpkg/status"]).read().decode()
        packages = []
        for block in status.split("\n\n"):
            fields = dict(line.split(": ", 1) for line in block.splitlines()
                          if line and not line[0].isspace() and ": " in line)
            if "Package" not in fields:
                continue
            name = fields["Package"]
            parent = "usr/share/doc/" + name
            directory = members.get(parent)
            if directory and directory.issym():
                parent = posixpath.normpath(posixpath.join(posixpath.dirname(parent), directory.linkname))
            notice = parent + "/copyright"
            m = members.get(notice)
            require(m is not None and m.isfile(), "Missing package copyright: " + name)
            packages.append({"name": name, "version": fields["Version"],
                             "architecture": fields["Architecture"], "source": fields.get("Source", name),
                             "copyright": notice, "copyright_sha256": sha(t.extractfile(m).read())})
        require(len(packages) == 78 and len({p["name"] for p in packages}) == 78,
                "Bootstrap inventory changed")
    return {"offline_security_packages":security,"legacy_native_paths": native_legacy_paths(z), "rootfs_sha256": sha(bootstrap), "debian_packages": sorted(packages, key=lambda x: x["name"]),
            "native_sha256": {n: sha(z.read("lib/arm64-v8a/" + n)) for n in sorted(libs)},
            "notice_sha256": {n: sha(z.read(n)) for n in sorted(names)
                              if n.startswith("assets/licencas/") or n == "assets/fonts/LICENSE-DejaVu.txt"}}

def verify_no_test_instrumentation(z):
    # A dependency references the JDK agent API. Permit only its complete DEX string.
    jdk_type = b"Ljava/lang/instrument/Instrumentation;"
    jdk_string = bytes([len(jdk_type)]) + jdk_type + b"\0"
    names = [name for name in z.namelist() if re.fullmatch(r"classes(?:\d+)?\.dex", name)]
    require("classes.dex" in names, "Missing classes.dex")
    for name in names:
        dex = z.read(name).replace(jdk_string, b"")
        require(b"Instrumentation;" not in dex, f"Instrumentation class present in {name}")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("apk", type=Path)
    p.add_argument("--aapt2", required=True)
    p.add_argument("--variant", required=True, choices=PACKAGES)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--require-independent", action="store_true", help="Reject embedded legacy native paths")
    a = p.parse_args()
    raw = subprocess.check_output([a.aapt2, "dump", "xmltree", str(a.apk), "--file", "AndroidManifest.xml"],
                                  timeout=60).decode()
    data = verify_manifest(manifest_tree(raw), a.variant)
    with ZipFile(a.apk) as z:
        data.update(inventory(z))
        if a.variant in ("preview", "review"):
            verify_no_test_instrumentation(z)
    data["apk_sha256"] = sha(a.apk.read_bytes())
    a.output.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    if data["legacy_native_paths"]:
        print("ELITE_NATIVE_LEGACY_PATHS_REMAIN", ",".join(data["legacy_native_paths"]))
    if a.require_independent:
        require(not data["legacy_native_paths"], "Legacy native paths require source-level remediation")
    print("ELITE_APK_SECURITY_INVENTORY_OK", a.variant, len(data["debian_packages"]), "packages")

if __name__ == "__main__":
    main()
