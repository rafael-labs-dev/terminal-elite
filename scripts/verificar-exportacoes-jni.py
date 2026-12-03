#!/usr/bin/env python3
"""Verify the JNI ABI and reject public engine functions in a shared ELF."""
import re
import subprocess
import sys
from pathlib import Path

if len(sys.argv)!=2:
    raise SystemExit("Usage: verificar-exportacoes-jni.py libelite_jni.so")
root=Path(__file__).resolve().parent.parent
java=(root/"java/com/terminal/elite/engine/NativeSession.java").read_text()
expected={"Java_com_terminal_elite_engine_NativeSession_"+name
          for name in re.findall(r"\bnative\s+\S+\s+(\w+)\(",java)}
symbols=subprocess.check_output(["readelf","--dyn-syms","-W",sys.argv[1]],text=True)
actual=set()
for line in symbols.splitlines():
    cols=line.split()
    if len(cols)>=8 and cols[0].endswith(":") and cols[6]!="UND" and cols[4] in ("GLOBAL","WEAK") and cols[5] in ("DEFAULT","PROTECTED"):
        name=cols[7].split("@",1)[0]
        # ELF data/linker bookkeeping is not callable engine API.
        if cols[3] in ("FUNC","IFUNC") or name.startswith("elite_") or name.startswith("Java_"):
            actual.add(name)
if not expected or actual!=expected:
    raise SystemExit("JNI exports mismatch: unexpected="+str(sorted(actual-expected))+
                     ", missing="+str(sorted(expected-actual)))
print(f"JNI exports: exactly {len(actual)} public callable methods, no internal engine exports.")
