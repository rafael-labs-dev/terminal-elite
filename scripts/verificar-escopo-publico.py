#!/usr/bin/env python3
"""Reject tracked internal documentation in the public source repository."""
import subprocess
from pathlib import PurePosixPath

ROOT_FILES = {".gitignore", "CMakeLists.txt", "LICENSE", "README.md",
              "CONTRIBUTING.md", "SECURITY.md"}
DOCS = {"docs/insumos/README.md", "docs/insumos/debian-security-debs.json",
        "docs/insumos/debian-security-sources.json",
        "docs/insumos/workmanager-dependencias.json", "docs/insumos/fontes-v1.0.0.json"}

def allowed(path):
    p = PurePosixPath(path)
    if any(x.lower() in {"agents.md", "continuidade.md", "arquivo-interno", "evidencias",
                         "checkpoints", "auditorias", "governanca", "planejamento"} for x in p.parts):
        return False
    if path in ROOT_FILES or path in DOCS or path.startswith("docs/licencas/"):
        return True
    if p.parts[0] not in {".github", "android", "java", "native", "scripts", "terminfo", "tests"}:
        return False
    if path.endswith((".log", ".pdf", ".docx", ".xlsx", ".pptx")):
        return False
    if path.lower().endswith(".md"):
        return path == "scripts/debian-native/README.md" or path.startswith("android/product/assets/licencas/")
    return True

def main():
    files = subprocess.check_output(["git", "ls-files", "-z"]).decode().split("\0")
    bad = [p for p in files if p and not allowed(p)]
    if bad:
        raise SystemExit("Public scope rejected: " + str(len(bad)) + " unauthorized paths")
    print("ELITE_PUBLIC_SCOPE_OK")

if __name__ == "__main__":
    main()
