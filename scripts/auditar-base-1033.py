#!/usr/bin/env python3
"""Read-only reproducible source inventory; no binary execution or extraction."""
import argparse
import collections
import hashlib
import json
import re
import subprocess

BASE = "1973e8f8bbbe720efab1c06930708dd1a7b01301"
MODULES = {"app", "terminal-view", "terminal-emulator", "termux-shared"}
PATTERNS = {
    "reference_termux": re.compile(rb"termux", re.I),
    "original_private_path": re.compile(rb"/data/(?:data|user/0)/com\.termux"),
    "original_java_namespace": re.compile(rb"\bcom\.termux(?:\.|\b)"),
    "termux_infrastructure_url": re.compile(rb"https?://[^\s\"'<>]*(?:termux|packages\.termux)", re.I),
}
def audit(repo):
    def git(*args):
        return subprocess.check_output(["git", "-C", repo, *args])
    paths = git("ls-tree", "-r", "--name-only", "-z", BASE).decode("utf-8").rstrip("\0").split("\0")
    modules = collections.Counter()
    hits = []
    assets = []
    binary = []
    for path in paths:
        module = path.split("/")[0]
        if module not in MODULES:
            continue
        modules[module] += 1
        data = git("show", BASE + ":" + path)
        if path.startswith("app/src/main/res/") or path.startswith("app/src/main/assets/fonts/"):
            assets.append({"path": path, "sha256": hashlib.sha256(data).hexdigest(), "bytes": len(data)})
        if b"\x00" in data:
            binary.append({"path": path, "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()})
            continue
        matches = {name: [i for i, line in enumerate(data.splitlines(), 1) if pattern.search(line)]
                   for name, pattern in PATTERNS.items()}
        matches = {k: v for k, v in matches.items() if v}
        if matches:
            hits.append({"path": path, "findings": matches})
    return {"baseline": BASE, "tracked_files": len(paths), "module_files": dict(sorted(modules.items())),
            "text_file_counts": {key: sum(key in hit["findings"] for hit in hits) for key in PATTERNS},
            "findings": hits, "visual_resource_baseline": assets, "binary_inventory": binary,
            "limitations": "Lexical findings include comments, strings and notices; binaries hashed, not recursively inspected; no runtime or license clearance claimed."}
if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("repo")
    args = parser.parse_args()
    print(json.dumps(audit(args.repo), ensure_ascii=False, indent=2, sort_keys=True))
