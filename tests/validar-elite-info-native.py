#!/usr/bin/env python3
"""Exercise exact CLI and compiled client using synthetic Unix socket replies.

This is a Linux test, not an Android device or real Android metrics test.
"""
import copy
import json
import os
import pathlib
import socket
import struct
import statistics
import subprocess
import tempfile
import threading
import time

root = pathlib.Path(__file__).resolve().parent.parent
script = root / "android/product/assets/linux-elite/elite-info"
client = pathlib.Path("/usr/lib/terminal-elite/elite-monitor-client")
assert client.is_file() and os.access(client, os.X_OK)
assert os.getuid() != 0
count = 0
request = b"EPQ1\x02\x04info\x11system-monitor-v1"

def check(label, ok):
    global count
    assert ok, label
    count += 1
    print("ELITE_INFO_NATIVE_CASE_OK", label, flush=True)

def metric(value,source,scope,unit="bytes"):
    return {"value":value,"state":"available" if value is not None else "unavailable",
            "source":source,"scope":scope,"unit":unit}

def snapshot():
    return {"schema":1,"collected_unix_millis":int(time.time()*1000),"metrics":{
        "memory_total":metric(8<<30,"ActivityManager.MemoryInfo","device"),
        "memory_available":metric(2<<30,"ActivityManager.MemoryInfo","device"),
        "memory_threshold":metric(512<<20,"ActivityManager.MemoryInfo","device"),
        "memory_low":False,
        "cpu_available":metric(4,"Runtime.availableProcessors","app_process","count"),
        "thermal_status":metric(3,"PowerManager.getCurrentThermalStatus","device","android_thermal_status"),
        "filesystem_total":metric(64<<30,"StatFs","app_private_filesystem"),
        "filesystem_available":metric(16<<30,"StatFs","app_private_filesystem"),
        "app_process_pss":metric(100<<20,"Debug.getPss","app_process_only")},
        "recommendation":{"jobs":1,"basis":"memory_or_thermal_pressure","advisory":True}}

def invoke(args,path=None,uid=None):
    env=dict(os.environ)
    env.pop("ELITE_MONITOR_SOCKET",None)
    env.pop("ELITE_MONITOR_UID",None)
    if path is not None:
        env["ELITE_MONITOR_SOCKET"]=path
        env["ELITE_MONITOR_UID"]=str(os.getuid() if uid is None else uid)
    p=subprocess.run(["/bin/sh",str(script),*args],env=env,capture_output=True,timeout=8)
    assert p.returncode==0, p.stderr.decode(errors="replace")
    return p.stdout.decode()

def exchange(response,args=("--json",),status=0,uid=None,expect_request=True):
    with tempfile.TemporaryDirectory(prefix="elite-info-") as tmp:
        path=str(pathlib.Path(tmp)/"s")
        with socket.socket(socket.AF_UNIX) as listener:
            listener.bind(path)
            os.chmod(path,0o600)
            listener.listen(1)
            listener.settimeout(5)
            received=[]
            errors=[]
            def serve():
                try:
                    peer,_=listener.accept()
                    with peer:
                        peer.settimeout(5)
                        buf=b""
                        while True:
                            data=peer.recv(128)
                            if not data:break
                            buf+=data
                            assert len(buf)<=128
                        received.append(buf)
                        if expect_request:
                            peer.sendall(struct.pack("!BI",status,len(response))+response)
                except Exception as exc:errors.append(str(exc))
            t=threading.Thread(target=serve,daemon=True)
            t.start()
            result=invoke(args,path,uid)
            t.join(5)
            assert not errors and not t.is_alive() and received==([request] if expect_request else [b""]), errors
            return result

def encoded(x):
    return json.dumps(x,separators=(",",":")).encode()

def rejected(label,reply,**kwargs):
    d=json.loads(exchange(reply,**kwargs))
    check(label,d["android_native"]=={"state":"unavailable"} and len(d["metrics"])==10 and d["recommendation"]["advisory"] is True)

d=json.loads(invoke(["--json"]))
check("not_integrated",d["android_native"]=={"state":"not_integrated"})
s=snapshot()
d=json.loads(exchange(encoded(s)))
check("combined_schema",d["android_native"]["state"]=="available" and d["android_native"]["snapshot"]==s)
check("thermal_recommendation",d["recommendation"]["jobs"]==1 and d["recommendation"]["basis"]=="combined_linux_android_heuristic")
check("human_native","PSS do processo Android" in exchange(encoded(s),args=()) and "RAM disponível" in invoke([]))
s2=copy.deepcopy(s)
s2["metrics"]["app_process_pss"]=metric(None,"Debug.getPss","app_process_only")
d=json.loads(exchange(encoded(s2)))
check("partial_metrics",d["android_native"]["snapshot"]["metrics"]["app_process_pss"]["state"]=="unavailable")
rejected("invalid_json",b"not-json")
rejected("multiple_objects",encoded(s)+b"\n"+encoded(s))
bad=copy.deepcopy(s);bad["schema"]=2
rejected("unknown_schema",encoded(bad))
bad=copy.deepcopy(s);bad["metrics"]["memory_total"]["scope"]="other-app"
rejected("invalid_scope",encoded(bad))
bad=copy.deepcopy(s);bad["metrics"]["memory_available"]["value"]=9<<30
rejected("invalid_range",encoded(bad))
bad=copy.deepcopy(s);bad["recommendation"]["jobs"]=8
rejected("invalid_jobs",encoded(bad))
rejected("backend_error",b"refused",status=2)
rejected("wrong_peer",b"",uid=os.getuid()+1,expect_request=False)
with tempfile.TemporaryDirectory() as tmp:
    d=json.loads(invoke(["--json"],str(pathlib.Path(tmp)/"absent")))
    check("missing_endpoint",d["android_native"]=={"state":"unavailable"} and len(d["metrics"])==10)
print("ELITE_INFO_NATIVE_REGRESSION_OK",count,flush=True)

# Descriptive Linux runner timings, not Android performance or PSS.
for label, call in (("linux_only", lambda: invoke(["--json"])),
                    ("synthetic_native", lambda: exchange(encoded(snapshot())))):
    samples=[]
    for _ in range(10):
        started=time.monotonic()
        result=json.loads(call())
        samples.append((time.monotonic()-started)*1000)
        assert result["schema"]==1
        assert result["android_native"]["state"]==("available" if label=="synthetic_native" else "not_integrated")
    print("ELITE_INFO_LINUX_TIMING", label, "samples=10",
          "median_ms=%.1f"%statistics.median(samples),
          "max_ms=%.1f"%max(samples), flush=True)

