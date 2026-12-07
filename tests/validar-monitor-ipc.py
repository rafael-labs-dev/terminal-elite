#!/usr/bin/env python3
"""Linux AF_UNIX protocol fixture; not an Android/PRoot endpoint test."""
import json
import os
import pathlib
import socket
import struct
import subprocess
import sys
import tempfile
import threading
import time

client = sys.argv[1]
request = b"EPQ1\x02\x04info\x11system-monitor-v1"
payload = b'{"schema":1,"fixture":true}\n'
cases = 0

def check(label, ok):
    global cases
    assert ok, label
    cases += 1
    print("ELITE_MONITOR_CLIENT_CASE_OK", label, flush=True)

def invoke(path, uid, args=()):
    env = dict(os.environ, ELITE_MONITOR_SOCKET=path, ELITE_MONITOR_UID=str(uid))
    return subprocess.run([client,*args],env=env,capture_output=True,timeout=5)

def exchange(label, response, code, uid=None, delay=0, expected=b"", check_request=True):
    with tempfile.TemporaryDirectory(prefix="elite-ipc-") as folder:
        path = str(pathlib.Path(folder)/"s")
        with socket.socket(socket.AF_UNIX) as server:
            server.bind(path)
            os.chmod(path,0o600)
            server.listen(1)
            server.settimeout(4)
            received=[]
            errors=[]
            def run():
                try:
                    peer,_=server.accept()
                    with peer:
                        peer.settimeout(4)
                        data=b""
                        while True:
                            part=peer.recv(128)
                            if not part: break
                            data+=part
                            if len(data)>128: raise AssertionError("unbounded request")
                        received.append(data)
                        if delay: time.sleep(delay)
                        if response is not None:
                            try: peer.sendall(response)
                            except BrokenPipeError: pass
                except Exception as e:
                    errors.append(str(e))
            worker=threading.Thread(target=run,daemon=True)
            worker.start()
            start=time.monotonic()
            p=invoke(path,os.getuid() if uid is None else uid)
            elapsed=time.monotonic()-start
            worker.join(4)
            check(label,p.returncode==code and p.stdout==expected and
                  not errors and not worker.is_alive() and
                  (received==[request] if check_request else received==[b""]))
            if delay:
                check("bounded_timeout",elapsed<3.5)
    return p

def frame(status, body):
    return struct.pack("!BI",status,len(body))+body

p=exchange("valid",frame(0,payload),0,expected=payload)
check("json",json.loads(p.stdout)["schema"]==1)
exchange("wrong_uid",None,3,uid=os.getuid()+1,check_request=False)
exchange("oversize",struct.pack("!BI",0,8193),3)
exchange("bad_status",frame(99,b""),3)
exchange("truncated_header",b"\x00\x00",3)
exchange("truncated_body",struct.pack("!BI",0,10)+b"a",3)
exchange("backend_refusal",frame(2,b"refused"),2)
exchange("timeout",None,3,delay=3)
with tempfile.TemporaryDirectory() as folder:
    missing=str(pathlib.Path(folder)/"absent")
    check("missing_endpoint",invoke(missing,os.getuid()).returncode==3)
    check("invalid_uid",invoke(missing,"-1").returncode==3)
    check("invalid_arguments",invoke(missing,os.getuid(),["help"]).returncode==2)
print("ELITE_MONITOR_CLIENT_OK",cases,flush=True)
