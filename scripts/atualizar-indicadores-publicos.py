#!/usr/bin/env python3
"""Refresh public README indicators from GitHub and the Android source manifest.

No signing, release creation, uploads or access to private repositories.
"""
import argparse
import json
import os
import re
import urllib.error
import urllib.request
from pathlib import Path
from xml.etree import ElementTree as ET
from xml.sax.saxutils import escape, quoteattr

REPO = "rafael-labs-dev/terminal-elite"
API = "https://api.github.com/repos/" + REPO
APK = "Terminal-Elite.apk"
MANIFEST = "terminal-elite-release.json"
ROOT = Path(__file__).resolve().parents[1]

def request(path, absent=False):
    headers = {"Accept": "application/vnd.github+json",
               "X-GitHub-Api-Version": "2022-11-28",
               "User-Agent": "terminal-elite-public-badges"}
    token = os.getenv("GH_TOKEN")
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(API + path, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=20) as response:
            if not response.geturl().startswith(API):
                raise ValueError("Unexpected API response origin")
            return json.loads(response.read(8 * 1024 * 1024))
    except urllib.error.HTTPError as exc:
        if absent and exc.code == 404:
            return None
        raise

def stable(release):
    return not release.get("draft") and not release.get("prerelease") and bool(release.get("published_at"))

def official_assets(release):
    return {a["name"]: a for a in release.get("assets", []) if a.get("state") == "uploaded"}

def release_values(releases, latest):
    count = sum(int(official_assets(r)[APK]["download_count"])
                for r in releases if stable(r) and APK in official_assets(r))
    if count < 0:
        raise ValueError("Invalid download count")
    version = "Sem release pública"
    if latest and stable(latest):
        assets = official_assets(latest)
        if APK in assets and MANIFEST in assets:
            tag = latest["tag_name"]
            if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", tag):
                raise ValueError("Unexpected release tag")
            version = tag
        else:
            version = "Sem APK oficial"
    return version, count

def badge(label, value, minimum):
    w = max(minimum, 24 + 8 * len(label) + 8 * len(value))
    l, v = escape(label), escape(value)
    aria = quoteattr(label + ": " + value)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="34" viewBox="0 0 {w} 34" role="img" aria-label={aria}>'
            f'<rect x="0.5" y="0.5" width="{w-1}" height="33" rx="7" fill="#101c29" stroke="#256783"/>'
            f'<text x="12" y="22" fill="#c7d8e6" font-family="system-ui, sans-serif" font-size="12">{l}</text>'
            f'<text x="{w-12}" y="22" text-anchor="end" fill="#62dbff" font-family="system-ui, sans-serif" font-size="12" font-weight="700">{v}</text></svg>')

def self_test():
    asset = {"name": APK, "state": "uploaded", "download_count": 7}
    manifest = {"name": MANIFEST, "state": "uploaded", "download_count": 99}
    live = {"draft": False, "prerelease": False, "published_at": "2026-01-01", "tag_name": "v1.0.0", "assets": [asset, manifest]}
    assert release_values([], None) == ("Sem release pública", 0)
    assert release_values([live, dict(live, draft=True), dict(live, prerelease=True)], live) == ("v1.0.0", 7)
    assert release_values([], dict(live, assets=[])) == ("Sem APK oficial", 0)
    ET.fromstring(badge("Licença", "GPL-3.0", 168))
    print("ELITE_PUBLIC_BADGE_TESTS_OK")

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--self-test", action="store_true")
    if p.parse_args().self_test:
        self_test()
        return
    meta = request("")
    if meta["full_name"] != REPO or meta["private"]:
        raise ValueError("Unexpected repository")
    releases = []
    for page in range(1, 101):
        data = request(f"/releases?per_page=100&page={page}")
        if not isinstance(data, list):
            raise ValueError("Invalid releases response")
        releases.extend(data)
        if len(data) < 100:
            break
    else:
        raise ValueError("Incomplete release pagination")
    version, downloads = release_values(releases, request("/releases/latest", absent=True))
    manifest = ET.parse(ROOT / "android/debiantest/AndroidManifest.xml")
    sdk = int(manifest.getroot().find("uses-sdk").attrib["{http://schemas.android.com/apk/res/android}minSdkVersion"])
    if sdk < 29 or sdk > 99:
        raise ValueError("Unexpected minSdk")
    # API 29 is Android 10; report the actual minimum API for other versions.
    platform = ("Android 10+" if sdk == 29 else f"API {sdk}+") + " / ARM64"
    if "arm64-v8a" not in (ROOT / "scripts/build-debian-pty-probe.sh").read_text():
        raise ValueError("ARM64 build not verified")
    license_id = meta["license"]["spdx_id"]
    if not re.fullmatch(r"[A-Za-z0-9.+-]{1,40}", license_id):
        raise ValueError("Invalid license identifier")
    values = {
        "versao.svg": ("Versão", version, 220),
        "downloads.svg": ("Downloads", f"{downloads} oficiais", 172),
        "licenca.svg": ("Licença", license_id, 168),
        "plataforma.svg": ("Plataforma", platform, 246),
    }
    media = ROOT / ".github/media"
    for name, args in values.items():
        path = media / name
        data = badge(*args)
        ET.fromstring(data)
        if path.read_text() != data:
            path.write_text(data, encoding="utf-8")
    print(f"ELITE_PUBLIC_BADGES_OK version={version} apk_downloads={downloads} license={license_id} minSdk={sdk}")

if __name__ == "__main__":
    main()
