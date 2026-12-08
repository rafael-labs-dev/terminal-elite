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
import time
import threading

image, java, report_path = sys.argv[1:4]
mode = sys.argv[4] if len(sys.argv)==5 else 'reference'
assert mode in ('reference','candidate-exercise')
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
             "--security-opt", "no-new-privileges", image, "/bin/sleep", "900").strip()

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


# Runner-only transactions. No device data, mounts, credentials or host writes.
safe_install = ["apt-get", "--yes", "--no-install-recommends", "--no-remove",
                "-o", "APT::Get::AllowUnauthenticated=false",
                "-o", "APT::Get::Allow-Downgrades=false",
                "-o", "APT::Get::Allow-Change-Held-Packages=false",
                "-o", "APT::Get::AutomaticRemove=false",
                "-o", "Acquire::AllowInsecureRepositories=false",
                "-o", "Acquire::AllowDowngradeToInsecureRepositories=false"]

def archives():
    rows = guest("/bin/sh", "-ec", '''for f in /var/cache/apt/archives/*.deb; do
        test -f "$f" || continue
        printf '%s\t%s\t%s\t%s\t%s\n' "$(dpkg-deb -f "$f" Package)" "$(dpkg-deb -f "$f" Version)" "$(dpkg-deb -f "$f" Architecture)" "$(sha256sum "$f" | cut -d' ' -f1)" "$(stat -c %s "$f")"
    done''', timeout=120)
    data = {}
    for line in rows.splitlines():
        n,v,a,h,size = line.split("\t")
        assert n not in data
        data[n] = (v,a,h,int(size))
    return data

def acquire(targets):
    guest("apt-get", "clean")
    guest("/usr/bin/env", "DEBIAN_FRONTEND=noninteractive", *safe_install,
          "--download-only", "install", *targets, timeout=240)
    return archives()

def allocated_bytes(path):
    # Allocated blocks in the merged guest view, excluding other mounts.
    # This is not the host overlay's physical allocation or Android storage.
    output = guest("du", "-s", "-x", "-B1", "--", path, timeout=30)
    return int(output.split()[0])

def measure_storage(action, label):
    samples = []
    failures = []
    done = threading.Event()
    start = time.monotonic()
    def sample():
        t = time.monotonic()
        try:
            size = allocated_bytes("/")
            samples.append({"seconds":round(t-start,3),"allocated_bytes":size})
        except (RuntimeError, subprocess.TimeoutExpired, ValueError) as exc:
            # Concurrent package changes may remove a file while du scans it.
            failures.append(str(exc)[-400:])
    def monitor():
        while not done.wait(2):
            sample()
    sample()
    assert samples, "initial storage sample unavailable"
    thread = threading.Thread(target=monitor, daemon=True)
    thread.start()
    try:
        value = action()
    finally:
        done.set()
        thread.join(35)
        assert not thread.is_alive(), "storage sampler failed to stop"
    sample()
    assert len(samples)>=2, "insufficient storage samples"
    initial = samples[0]["allocated_bytes"]
    peak = max(x["allocated_bytes"] for x in samples)
    final = samples[-1]["allocated_bytes"]
    result = {"scope":"allocated blocks in merged guest root; excludes other mounts",
              "sampling_interval_seconds":2,"initial_bytes":initial,
              "observed_peak_bytes":peak,"observed_peak_delta_bytes":peak-initial,
              "final_bytes":final,"samples":samples,"failed_samples":len(failures),
              "sample_errors":failures,
              "limitations":"Sampled lower bound, not continuous peak, host overlay allocation, or Android free-space guarantee"}
    print("ELITE_PROFILE_STORAGE_SAMPLE",label,initial,peak,final,len(samples),len(failures),flush=True)
    return value,result

def trim_cache_for_profile(names):
    # Only remove unused archives from this disposable standalone child.
    # Keep the plan's exact identities already verified in the parent.
    guest("/bin/sh","-ec",'''
        for archive in /var/cache/apt/archives/*.deb; do
            test -f "$archive" || continue
            name=$(dpkg-deb -f "$archive" Package)
            case " $* " in
                *" $name "*) ;;
                *) rm -- "$archive";;
            esac
        done
    ''',"elite-cache",*sorted(names),timeout=120)
    return archives()

def transaction(targets):
    # Preserve any original service policy in this disposable guest.
    guest("/bin/sh", "-ec", '''
        if test -e /usr/sbin/policy-rc.d; then
            test -f /usr/sbin/policy-rc.d && test ! -L /usr/sbin/policy-rc.d
            mv /usr/sbin/policy-rc.d /tmp/elite-profile-policy-original
        fi
        printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d
        chmod 0755 /usr/sbin/policy-rc.d
    ''')
    try:
        started = time.monotonic()
        guest("/usr/bin/env", "DEBIAN_FRONTEND=noninteractive", *safe_install,
              "--no-download", "-o", "Dpkg::Options::=--force-confold",
              "install", *targets, timeout=420)
        return round(time.monotonic()-started, 3)
    finally:
        guest("/bin/sh", "-ec", '''
            rm /usr/sbin/policy-rc.d
            if test -e /tmp/elite-profile-policy-original; then
                mv /tmp/elite-profile-policy-original /usr/sbin/policy-rc.d
            fi
        ''')

def candidate_baseline():
    lock = json.loads((root / "scripts/linux-elite-package-lock.json").read_text())
    source = json.loads((root / "scripts/linux-elite-source-lock.json").read_text())
    manifest = json.loads((root / "scripts/linux-elite-image-manifest.json").read_text())
    assert lock["architecture"] == source["architecture"] == manifest["architecture"] == "arm64"
    assert lock["base_rootfs_sha256"] == source["base_rootfs_sha256"] == manifest["base_rootfs_sha256"]
    assert len(lock["packages"]) == 65 and len(source["packages"]) == manifest["packages"] == 138
    targets = [p["package"]+"="+p["version"] for p in lock["packages"]]
    expected = {p["package"]: (p["version"],p["architecture"],p["sha256"]) for p in lock["packages"]}
    actual = acquire(targets)
    assert {n: v[:3] for n,v in actual.items()} == expected, "candidate archive lock mismatch"
    transaction(targets)
    guest("apt-get", "clean")
    now = installed()
    expected_versions = {p["binary"].split(":")[0]: p["version"] for p in source["packages"]}
    assert {n: v["version"] for n,v in now.items()} == expected_versions, "candidate package inventory mismatch"
    assert not guest("dpkg", "--audit").strip()
    guest("apt-get", "check")
    print("ELITE_PROFILE_CANDIDATE_INVENTORY_OK",len(now),len(actual),flush=True)
    return {"locked_archives_verified":len(actual),"packages":len(now),
            "scope":"reconstructed exact package inventory; not byte-identical rootfs archive"}

# Small, offline, non-root programs. No npm registry, pip index or Cargo/Go
# remote modules. Network commands are version/local checks, not Android claims.
smokes = {
    "javascript-typescript": '''
        node --version; npm --version; npx --version; tsc --version
        test "$(node -e 'console.log(6*7)')" = 42
        printf 'const answer: number = 42; console.log(answer);\\n' > test.ts
        tsc --skipLibCheck test.ts
        test "$(node test.js)" = 42
        printf '{"name":"elite-profile-smoke","version":"1.0.0","scripts":{"test":"node test.js"}}\\n' > package.json
        test "$(npm --offline --silent test)" = 42
    ''',
    "python": '''
        python3 --version; pip3 --version
        python3 -m venv env
        env/bin/python -m pip --version
        test "$(env/bin/python -c 'print(6*7)')" = 42
    ''',
    "c-cpp": '''
        gcc --version; g++ --version; make --version; cmake --version
        ninja --version; gdb --version; pkgconf --version
        printf '#include <stdio.h>\\nint main(void){puts("42");return 0;}\\n' > hello.c
        printf '#include <iostream>\\nint main(){std::cout<<42<<"\\\\n";}\\n' > hello.cpp
        printf 'cmake_minimum_required(VERSION 3.16)\\nproject(EliteSmoke C CXX)\\nadd_executable(c-smoke hello.c)\\nadd_executable(cpp-smoke hello.cpp)\\n' > CMakeLists.txt
        cmake -S . -B build -G Ninja
        cmake --build build -j2
        test "$(build/c-smoke)" = 42
        test "$(build/cpp-smoke)" = 42
    ''',
    "java": '''
        java -version; javac -version
        printf 'class Main { public static void main(String[] args) { System.out.println(42); } }\\n' > Main.java
        javac Main.java
        test "$(java Main)" = 42
    ''',
    "rust": '''
        rustc --version; cargo --version
        mkdir src
        printf '[package]\\nname="elite-smoke"\\nversion="0.1.0"\\nedition="2021"\\n' > Cargo.toml
        printf 'fn main(){println!("42");}\\n' > src/main.rs
        cargo build --offline -j2
        test "$(target/debug/elite-smoke)" = 42
    ''',
    "go": '''
        go version
        printf 'package main\\nimport "fmt"\\nfunc main(){fmt.Println(42)}\\n' > main.go
        GOTOOLCHAIN=local GOPROXY=off GOSUMDB=off GO111MODULE=off go build -p 2 -o go-smoke main.go
        test "$(./go-smoke)" = 42
    ''',
    "sqlite": '''
        sqlite3 --version
        test "$(sqlite3 :memory: 'CREATE TABLE t(x); INSERT INTO t VALUES(42); SELECT x FROM t;')" = 42
    ''',
    "network-diagnostics": '''
        ip -Version; ss -V; ping -V; dig -v
        ip link show lo
        command -v nslookup
        python3 - <<'PY_NET'
import socket, struct, subprocess, threading
# All sockets are confined to loopback in the disconnected fixture.
# The previous generic ss -n -l query also enumerated Netlink sockets
# and returned EINVAL. Test TCP/UDP explicitly without concealing it.
with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as tcp, socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as dns:
    tcp.bind(("127.0.0.1", 0))
    tcp.listen(1)
    dns.bind(("127.0.0.1", 0))
    port = dns.getsockname()[1]
    def check(*args):
        output = subprocess.check_output(args, text=True, stderr=subprocess.STDOUT, timeout=15)
        print(output.strip(), flush=True)
        return output
    assert str(tcp.getsockname()[1]) in check("ss", "-ltn")
    assert str(port) in check("ss", "-lun")
    check("ping", "-c", "1", "-W", "2", "127.0.0.1")
    dns.settimeout(12)
    errors = []
    def answer():
        try:
            for _ in range(2):
                req, peer = dns.recvfrom(4096)
                assert len(req) >= 17
                end = 12
                labels = []
                while req[end]:
                    length = req[end]
                    assert 0 < length <= 63
                    labels.append(req[end+1:end+1+length].decode("ascii"))
                    end += length + 1
                assert ".".join(labels) == "elite.invalid"
                end += 1
                qtype, qclass = struct.unpack("!HH", req[end:end+4])
                assert (qtype, qclass) == (1, 1)
                response = req[:2] + struct.pack("!HHHHH", 0x8180, 1, 1, 0, 0)
                response += req[12:end+4] + bytes.fromhex("c00c000100010000003c0004")
                response += socket.inet_aton("192.0.2.42")
                dns.sendto(response, peer)
        except Exception as exc:
            errors.append(str(exc))
    worker = threading.Thread(target=answer, daemon=True)
    worker.start()
    try:
        assert check("dig", "@127.0.0.1", "-p", str(port), "elite.invalid.", "A",
                     "+short", "+time=2", "+tries=1").strip() == "192.0.2.42"
        assert "192.0.2.42" in check("nslookup", "-type=A", "-port="+str(port),
                                      "elite.invalid.", "127.0.0.1")
    finally:
        worker.join(13)
    assert not worker.is_alive() and not errors, errors
print("ELITE_LOCAL_TCP_UDP_ICMP_DNS_OK", flush=True)
PY_NET
    ''',
    "btop": '''
        btop --version
    ''',
}

def run_smoke(profile, independent=False):
    pid = profile["id"]
    smoke = smokes[pid]
    if independent and pid == "network-diagnostics":
        # The full DNS/socket fixture needs Python as test infrastructure;
        # do not silently add Python to the standalone network profile.
        smoke = '''
            ip -Version; ss -V; ping -V; dig -v
            ip link show lo
            ss -ltn; ss -lun
            ping -c 1 -W 2 127.0.0.1
            command -v nslookup
        '''
    prelude = 'set -eu; test "$(id -u)" -ge 1000; d=$(mktemp -d); cd "$d"; export HOME="$d" TERM=xterm LC_ALL=C; '
    prelude += " ".join("command -v "+c+" >/dev/null;" for c in profile["commands"])
    started = time.monotonic()
    r = subprocess.run(["docker","exec","--user","elite-profile",cid,"/bin/sh","-ec",prelude+smoke],
                       stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=180)
    result = {"profile":pid,"exit_code":r.returncode,"seconds":round(time.monotonic()-started,3),
              "output":r.stdout[-8000:],"status":"passed" if r.returncode==0 else "failed"}
    print("ELITE_PROFILE_STANDALONE_EXECUTION" if independent else "ELITE_PROFILE_EXECUTION",
          pid,result["status"],result["seconds"],flush=True)
    if r.returncode: print(result["output"],flush=True)
    return result

def verify_standalone(snapshot, plans, before, cached):
    global cid
    parent = cid
    results = []
    for profile, plan in zip(profiles, plans):
        assert profile["id"] == plan["profile"]
        child = None
        try:
            child = docker("run","-d","--rm","--network","none",
                           "--security-opt","no-new-privileges",snapshot,"/bin/sleep","900").strip()
            cid = child
            assert installed() == before
            expected = {x["package"]:x for x in plan["packages"]}
            # No fallback to online downloads or silently substituted versions.
            assert all(cached.get(n)==(x["version"],x["architecture"],x["index_sha256"],x["download_bytes"])
                       for n,x in expected.items()), "Standalone plan differs from verified combined archives"
            pins = dict(plan["requested_versions"])
            pins.update({n:x["version"] for n,x in expected.items()})
            targets = [n+"="+v for n,v in sorted(pins.items())]
            selected_cache = trim_cache_for_profile(expected)
            assert selected_cache == {n:cached[n] for n in expected}, "standalone cache mismatch"
            cache_bytes = allocated_bytes("/var/cache/apt/archives")
            elapsed, storage = measure_storage(lambda: transaction(targets),profile["id"])
            after = installed()
            versions = {n:x["version"] for n,x in before.items()}
            versions.update({n:x["version"] for n,x in expected.items()})
            assert {n:x["version"] for n,x in after.items()} == versions
            assert not guest("dpkg","--audit").strip()
            guest("apt-get","check")
            guest("apt-get","clean")
            guest("useradd","-m","-s","/bin/sh","elite-profile")
            result = run_smoke(profile, independent=True)
            result["installed_packages"] = len(after)
            result["install_seconds"] = elapsed
            result["archive_count"] = len(expected)
            result["cache_allocated_bytes_before_install"] = cache_bytes
            result["storage"] = storage
            # A fixture with exactly one newly introduced optional package is
            # the only case in which we demonstrate actual profile removal.
            # This is not an ownership mechanism or bulk removal feature.
            if profile["id"] == "btop" and result["exit_code"] == 0:
                assert set(expected)=={"btop"} and "btop" not in before
                remove = ["apt-get","-o","APT::Get::AutomaticRemove=false",
                          "-o","APT::Get::Allow-Remove-Essential=false",
                          "-o","APT::Get::Allow-Change-Held-Packages=false","remove","btop"]
                simulation = guest(remove[0],"-s",*remove[1:])
                removed = [l.split()[1] for l in simulation.splitlines() if l.startswith("Remv ")]
                assert removed == ["btop"] and not any(l.startswith(("Inst ","Purg ")) for l in simulation.splitlines())
                guest("/usr/bin/env","DEBIAN_FRONTEND=noninteractive",remove[0],"--yes",*remove[1:])
                assert installed()==before, "Fixture removal changed baseline"
                assert not guest("dpkg","--audit").strip()
                guest("apt-get","check")
                result["fixture_removal_preserves_baseline"] = True
                print("ELITE_PROFILE_FIXTURE_REMOVAL_OK btop",flush=True)
            results.append(result)
        except (AssertionError, RuntimeError, subprocess.TimeoutExpired) as exc:
            results.append({"profile":profile["id"],"status":"failed","exit_code":1,"error":str(exc)[-3000:]})
            print("ELITE_PROFILE_STANDALONE_FAILURE",profile["id"],str(exc)[-3000:],flush=True)
        finally:
            cid = parent
            if child is not None:
                docker("rm","-f",child)
    return results

profile_snapshot = None

def exercise(combined, before, plans):
    global profile_snapshot
    expected = {p["package"]: p for p in combined["packages"]}
    assert expected
    # Pin all changed versions as well as requested versions. Verify complete
    # archives against authenticated index metadata before any installation.
    pins = dict(combined["requested_versions"])
    pins.update({n:p["version"] for n,p in expected.items()})
    targets = [n+"="+v for n,v in sorted(pins.items())]
    t = time.monotonic()
    actual, download_storage = measure_storage(lambda: acquire(targets),"combined-download")
    download_seconds = round(time.monotonic()-t,3)
    assert actual == {n:(p["version"],p["architecture"],p["index_sha256"],p["download_bytes"])
                      for n,p in expected.items()}, "resolved archive identities/hashes differ"
    print("ELITE_PROFILE_ARCHIVES_VERIFIED",len(actual),sum(x[3] for x in actual.values()),flush=True)
    # Snapshot only the disposable runner guest with verified archive cache,
    # before any optional package is installed. No host volumes or credentials.
    profile_snapshot = docker("commit",cid,timeout=180).strip()
    # Disconnection enforces offline package configuration and all smoke tests.
    docker("network", "disconnect", "bridge", cid)
    elapsed, install_storage = measure_storage(lambda: transaction(targets),"combined-install")
    after = installed()
    expected_versions = {n:p["version"] for n,p in before.items()}
    expected_versions.update({n:p["version"] for n,p in expected.items()})
    assert {n:p["version"] for n,p in after.items()} == expected_versions, "unapproved inventory change"
    assert not guest("dpkg", "--audit").strip()
    guest("apt-get", "check")
    guest("apt-get", "clean")
    guest("useradd", "-m", "-s", "/bin/sh", "elite-profile")
    results = [run_smoke(profile) for profile in profiles]
    # Only sampled ELF binaries; alignment is an observation, not a runtime
    # proof on a kernel using 16 KiB pages. Scripts are explicitly not ELF.
    elf = []
    for name in sorted({c for p in profiles for c in p["commands"]}):
        path = guest("/bin/sh","-ec",'command -v "$1"',"elite-profile",name).strip()
        fmt = guest("file","-Lb",path).strip()
        item = {"command":name,"path":path,"format":fmt}
        if fmt.startswith("ELF"):
            headers = guest("readelf","-lW",path)
            align = [int(row.split()[-1],16) for row in headers.splitlines() if row.strip().startswith("LOAD ")]
            assert align
            item["minimum_load_alignment"] = min(align)
            item["all_load_segments_at_least_16k"] = all(v>=16384 for v in align)
        elf.append(item)
    copyright = {}
    for name in sorted(expected):
        # A Debian package may use a symlink to shared copyright documentation.
        result = subprocess.run(["docker","exec",cid,"sha256sum","/usr/share/doc/"+name+"/copyright"],
                                stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,text=True,timeout=10)
        copyright[name] = result.stdout.split()[0] if result.returncode==0 else None
    assert installed() == after
    print("ELITE_PROFILE_INSTALL_INVENTORY_OK",len(after),"PAGESIZE",guest("getconf","PAGESIZE").strip(),flush=True)
    standalone = verify_standalone(profile_snapshot, plans, before, actual)
    return {"scope":"native ARM64 Docker, disconnected network, non-root tool execution",
            "archives_verified":len(actual),"download_bytes":sum(x[3] for x in actual.values()),
            "download_seconds":download_seconds,"install_seconds":elapsed,
            "download_storage":download_storage,"install_storage":install_storage,
            "observed_combined_peak_delta_bytes":max(download_storage["observed_peak_bytes"],install_storage["observed_peak_bytes"])-download_storage["initial_bytes"],
            "installed_packages":len(after),"installed_delta_kib":sum(x["installed_kib"] for x in after.values())-sum(x["installed_kib"] for x in before.values()),
            "kernel_page_bytes":int(guest("getconf","PAGESIZE").strip()),"elf_samples":elf,
            "copyright_sha256":copyright,"smokes":results,"standalone":standalone}

try:
    assert guest("dpkg", "--print-architecture").strip() == "arm64"
    assert guest("cat", "/etc/debian_version").strip() == "13.8"
    refresh = call(["java", "-cp", java, "com.terminal.elite.debian.DebianAptPolicySmoke",
                    "refresh-background"]).rstrip("\0").split("\0")
    guest(*refresh, timeout=150)
    assert not guest("dpkg", "--audit").strip()
    baseline = candidate_baseline() if mode == "candidate-exercise" else None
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
    print("ELITE_OPTIONAL_PROFILE_REFERENCE_OK", len(results), "DPKG_UNCHANGED", flush=True)
    if baseline is not None:
        report["scope"] = "native-debian-arm64-candidate-inventory-reference"
        report["baseline_reconstruction"] = baseline
        report["limitations"] = ["Candidate package inventory reconstructed, not byte-identical rootfs",
                                 "Native Linux is not Android/PRoot or 16 KiB runtime proof",
                                 "Generic ss Netlink query failed in E308; TCP/UDP loopback and local DNS tested separately",
                                 "Installed-Size is metadata; measured peaks are sampled lower bounds in native Linux only",
                                 "No user profile or production image changed"]
        report["exercise"] = exercise(combined_result,before,results)
    pathlib.Path(report_path).write_text(json.dumps(report, indent=2, sort_keys=True)+"\n")
    if baseline is not None:
        assert all(x["exit_code"]==0 for x in report["exercise"]["smokes"]), "one or more tool smokes failed"
        assert all(x["exit_code"]==0 for x in report["exercise"]["standalone"]), "one or more standalone profiles failed"
        print("ELITE_OPTIONAL_PROFILE_EXECUTION_OK",len(results),flush=True)
        print("ELITE_OPTIONAL_PROFILE_STANDALONE_OK",len(results),flush=True)
finally:
    try:
        docker("rm", "-f", cid)
    finally:
        if profile_snapshot is not None:
            docker("image","rm",profile_snapshot,timeout=180)
