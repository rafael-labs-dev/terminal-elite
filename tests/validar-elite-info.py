#!/usr/bin/env python3
"""Exercise the unprivileged CLI, including inaccessible kernel metrics."""
import json
import pathlib
import subprocess
import sys
import tempfile
import time

root = pathlib.Path(__file__).resolve().parent.parent
script = (root / "android/product/assets/linux-elite/elite-info").read_bytes()
count = 0

def invoke(image, args, mounts=()):
    cmd = ["docker", "run", "--rm", "-i", "--network", "none",
           "--user", "1000:1000", "--cap-drop", "ALL",
           "--security-opt", "no-new-privileges"]
    for source, target in mounts:
        cmd += ["--mount", f"type=bind,src={source},dst={target},readonly"]
    start = time.monotonic()
    p = subprocess.run(cmd+[image, "/bin/sh", "-s", "--", *args],
                       input=script, stdout=subprocess.PIPE,
                       stderr=subprocess.PIPE, timeout=15)
    return p, time.monotonic()-start

def check(image, label, ok):
    global count
    assert ok, (image, label)
    count += 1
    print("ELITE_INFO_CASE_OK", image, label, flush=True)

for image in sys.argv[1:]:
    p, elapsed = invoke(image, ["--json"])
    assert p.returncode == 0, p.stderr
    d = json.loads(p.stdout)
    metrics = d["metrics"]
    check(image, "schema", d["schema"] == 1 and len(metrics)==10 and
          d["android_native"]["state"]=="not_integrated")
    check(image, "memory", 0<=metrics["memory_available"]["value"]<=metrics["memory_total"]["value"])
    check(image, "cpu", metrics["cpu_available"]["value"]>=1 and
          (metrics["cpu_busy"]["value"] is None or 0<=metrics["cpu_busy"]["value"]<=100))
    check(image, "disk", 0<=metrics["filesystem_available"]["value"]<=metrics["filesystem_total"]["value"])
    check(image, "provenance", all(m["state"]==("unavailable" if m["value"] is None else "available")
          and m["source"] and m["scope"] and m["unit"] for m in metrics.values()))
    check(image, "advisory", d["recommendation"]["advisory"] is True and
          1<=d["recommendation"]["jobs"]<=metrics["cpu_available"]["value"])
    print("ELITE_INFO_END_TO_END_SECONDS", image, round(elapsed, 3), flush=True)
    p, _ = invoke(image, [])
    check(image, "human", p.returncode==0 and "Elite System Monitor" in p.stdout.decode() and
          "heurística" in p.stdout.decode())
    p, _ = invoke(image, ["--help"])
    check(image, "help", p.returncode==0 and all(x in p.stdout.decode() for x in
          ("elite-info --json", "elite-info --help", "schema 1", "orientativa", "indisponíveis")))
    p, _ = invoke(image, ["--bad"])
    check(image, "bad_argument", p.returncode==2 and not p.stdout)
    with tempfile.TemporaryDirectory() as tmp:
        blank=pathlib.Path(tmp)/"unavailable"
        blank.write_bytes(b"")
        blank.chmod(0o644)
        p, _ = invoke(image, ["--json"], [(blank,"/proc/meminfo"),(blank,"/proc/stat"),(blank,"/proc/uptime")])
        assert p.returncode==0, p.stderr
        d=json.loads(p.stdout)
        check(image, "unavailable_proc", all(d["metrics"][k]["value"] is None and
              d["metrics"][k]["state"]=="unavailable" for k in
              ("memory_total","memory_available","swap_total","swap_free","cpu_busy","uptime")))
        check(image, "safe_fallback", d["recommendation"]["jobs"]==1 and
              d["metrics"]["filesystem_available"]["value"] is not None)
print("ELITE_INFO_REGRESSION_OK",count)
