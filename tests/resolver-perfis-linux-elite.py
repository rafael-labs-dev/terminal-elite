#!/usr/bin/env python3
"""Resolve optional tool profiles with native APT in a disposable ARM64 container.

The report is a reference simulation, not a package lock, installation, or
Android compatibility claim. SHA256 values describe authenticated APT metadata,
not downloaded archives. Costs apply only to the actual inventory in this run.
"""
import hashlib
import json
import pathlib
import re
import subprocess
import sys

image, java, report_path = sys.argv[1:]
root = pathlib.Path(__file__).resolve().parents[1]
spec_path = root / "scripts/linux-elite-profiles.json"
spec_bytes = spec_path.read_bytes()
spec = json.loads(spec_bytes)
assert spec["schema"] == 1 and spec["architecture"] == "arm64"
assert spec["mode"] == "optional" and spec["automatic_install"] is False
assert spec["install_recommends"] is False
package_pattern = re.compile(r"[a-z0-9][a-z0-9+.-]{1,127}")
version_pattern = re.compile(r"[0-9][0-9A-Za-z.+:~\-]{0,255}")
profiles = spec["profiles"]
assert len(profiles) == len({p["id"] for p in profiles}) and profiles
for p in profiles:
    assert re.fullmatch(r"[a-z0-9-]+", p["id"])
    assert p["packages"] and len(p["packages"]) == len(set(p["packages"]))
    assert all(package_pattern.fullmatch(n) for n in p["packages"])

def call(args, timeout=90):
    result = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            text=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError(str(args[-12:]) + ": " + result.stderr[-3000:] + "\n" + result.stdout[-3000:])
    return result.stdout

def docker(*args, timeout=90):
    return call(["docker", *args], timeout)

cid = docker("run", "-d", "--rm", "--network", "bridge",
             "--security-opt", "no-new-privileges", image, "/bin/sleep", "480").strip()

def guest(*args, timeout=90):
    return docker("exec", cid, "/usr/bin/env", "LC_ALL=C", *args, timeout=timeout)

def installed():
    data = guest("dpkg-query", "-W", "-f=${db:Status-Status}\\t${Package}\\t${Architecture}\\t${Version}\\t${Installed-Size}\\n")
    result = {}
    for row in data.splitlines():
        status, name, arch, version, size = row.split("\t")
        if status in ("not-installed", "config-files"):
            continue
        assert status == "installed" and package_pattern.fullmatch(name)
        assert arch in ("arm64", "all") and version_pattern.fullmatch(version)
        assert size.isdecimal() and name not in result
        result[name] = {"architecture": arch, "version": version, "installed_kib": int(size)}
    assert result
    return result

def metadata(selectors):
    if not selectors:
        return {}
    result = {}
    for start in range(0, len(selectors), 32):
        raw = guest("apt-cache", "show", *selectors[start:start+32])
        for stanza in re.split(r"\n\s*\n", raw.strip()):
            fields = {}
            for line in stanza.splitlines():
                if not line or line[0].isspace():
                    continue
                key, sep, value = line.partition(":")
                assert sep
                fields[key] = value.strip()
            if not {"Package", "Version", "Architecture", "Size", "Installed-Size", "SHA256", "Filename"} <= fields.keys():
                continue
            name, version, arch = fields["Package"], fields["Version"], fields["Architecture"]
            assert package_pattern.fullmatch(name) and version_pattern.fullmatch(version)
            assert arch in ("arm64", "all") and re.fullmatch(r"[0-9a-f]{64}", fields["SHA256"])
            source = re.fullmatch(r"([a-z0-9][a-z0-9+.-]+)(?: \(([^)]+)\))?", fields.get("Source", name))
            assert source
            item = {"package": name, "version": version, "architecture": arch,
                    "source": source.group(1), "source_version": source.group(2) or version,
                    "download_bytes": int(fields["Size"]), "installed_kib": int(fields["Installed-Size"]),
                    "index_sha256": fields["SHA256"], "filename": fields["Filename"]}
            key = (name, version)
            assert key not in result or result[key] == item, ("ambiguous metadata", key)
            result[key] = item
    return result

def candidate(name):
    policy = guest("apt-cache", "policy", name)
    versions = re.findall(r"(?m)^  Candidate: (\S+)$", policy)
    if len(versions) != 1 or not version_pattern.fullmatch(versions[0]):
        raise RuntimeError("No unambiguous candidate: " + name)
    return versions[0], policy

def resolve(profile, before, holds):
    targets = profile["packages"]
    selected = {}
    policy = {}
    for name in targets:
        selected[name], policy[name] = candidate(name)
        if name in before:
            call(["dpkg", "--compare-versions", selected[name], "ge", before[name]["version"]])
        if name in holds and before.get(name, {}).get("version") != selected[name]:
            raise RuntimeError("Held target would change: " + name)
    # Native APT owns the plan. Never execute a plan from this report.
    argv = ["apt-get", "-s", "--no-install-recommends", "--no-remove",
            "-o", "APT::Get::AutomaticRemove=false",
            "-o", "APT::Get::Allow-Remove-Essential=false",
            "-o", "APT::Get::Allow-Change-Held-Packages=false",
            "-o", "APT::Get::Allow-Downgrades=false",
            "-o", "APT::Get::AllowUnauthenticated=false",
            "-o", "APT::Ignore-Hold=false",
            "-o", "Acquire::AllowInsecureRepositories=false",
            "-o", "Acquire::AllowDowngradeToInsecureRepositories=false",
            "install", *[n + "=" + selected[n] for n in targets]]
    plan = guest(*argv)
    changes = {}
    for line in plan.splitlines():
        if line.startswith(("Remv ", "Purg ")):
            raise RuntimeError("Removal rejected: " + line)
        if not line.startswith("Inst "):
            continue
        match = re.fullmatch(r"Inst (\S+)(?: \[([^\]]+)\])? \((\S+) .* \[([a-z0-9-]+)\]\)(?: \[\])?", line)
        if not match:
            # APT may use only a version and architecture in a local repository.
            match = re.fullmatch(r"Inst (\S+)(?: \[([^\]]+)\])? \((\S+) \[([a-z0-9-]+)\]\)(?: \[\])?", line)
        assert match, line
        selector, previous, version, arch = match.groups()
        name = selector.split(":")[0]
        assert package_pattern.fullmatch(name) and version_pattern.fullmatch(version)
        assert arch in ("arm64", "all") and name not in changes
        assert name not in holds and (selector == name or selector == name+":arm64")
        actual = before.get(name)
        assert previous == (actual["version"] if actual else None), line
        if actual:
            call(["dpkg", "--compare-versions", version, "ge", actual["version"]])
        changes[name] = (version, previous)
    for name, version in selected.items():
        assert (changes.get(name, (before.get(name, {}).get("version"), None))[0]) == version, name
    packages = metadata([n+"="+v for n,(v,_) in sorted(changes.items())])
    items = []
    for name, (version, previous) in sorted(changes.items()):
        record = dict(packages[(name, version)])
        record["previous_version"] = previous
        record["installed_delta_kib"] = record["installed_kib"] - before.get(name, {}).get("installed_kib", 0)
        items.append(record)
    result = {"profile": profile["id"], "status": "simulation-resolved",
              "requested_versions": selected, "requested_policy": policy,
              "packages": items, "new_packages": sum(x["previous_version"] is None for x in items),
              "changed_packages": len(items), "download_bytes": sum(x["download_bytes"] for x in items),
              "installed_delta_kib": sum(x["installed_delta_kib"] for x in items),
              "native_plan": plan}
    print("ELITE_PROFILE_PLAN_OK", profile["id"], result["changed_packages"],
          result["download_bytes"], result["installed_delta_kib"], flush=True)
    return result

try:
    assert guest("dpkg", "--print-architecture").strip() == "arm64"
    assert guest("cat", "/etc/debian_version").strip() == "13.8"
    refresh = call(["java", "-cp", java, "com.terminal.elite.debian.DebianAptPolicySmoke",
                    "refresh-background"]).rstrip("\0").split("\0")
    guest(*refresh, timeout=150)
    assert not guest("dpkg", "--audit").strip()
    before = installed()
    holds = {s.split(":")[0] for s in guest("apt-mark", "showhold").splitlines()}
    status_hash = guest("sha256sum", "/var/lib/dpkg/status").split()[0]
    indices = guest("/bin/sh", "-ec", "sha256sum /var/lib/apt/lists/*InRelease")
    assert indices.strip()
    results = []
    for profile in profiles:
        results.append(resolve(profile, before, holds))
    combined = {"id": "combined-reference", "packages": sorted({n for p in profiles for n in p["packages"]})}
    combined_result = resolve(combined, before, holds)
    assert installed() == before
    assert guest("sha256sum", "/var/lib/dpkg/status").split()[0] == status_hash
    assert not guest("dpkg", "--audit").strip()
    guest("apt-get", "check")
    report = {"schema": 1, "scope": "native-debian-arm64-minimal-reference-simulation",
              "architecture": "arm64", "debian_version": "13.8",
              "spec_sha256": hashlib.sha256(spec_bytes).hexdigest(),
              "baseline_packages": len(before), "baseline_inventory": before,
              "baseline_status_sha256": status_hash, "authenticated_inrelease_hashes": indices,
              "profiles": results, "combined": combined_result,
              "limitations": ["No optional package installed", "Not an Android/PRoot compatibility test",
                              "Metadata hashes are not downloaded archive hashes",
                              "Costs exclude transaction peak and user-specific state"]}
    pathlib.Path(report_path).write_text(json.dumps(report, indent=2, sort_keys=True)+"\n")
    print("ELITE_OPTIONAL_PROFILE_REFERENCE_OK", len(results), "DPKG_UNCHANGED", flush=True)
finally:
    docker("rm", "-f", cid)
