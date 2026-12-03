#!/usr/bin/env python3
"""Generate a pinned Unicode 16.0 RGI emoji ZWJ regression corpus."""
import hashlib
import sys
from pathlib import Path

if len(sys.argv) != 2:
    raise SystemExit("Usage: gerar-teste-emoji-zwj.py emoji-zwj-sequences.txt")
data=Path(sys.argv[1]).read_bytes()
if hashlib.sha256(data).hexdigest() != "9423ec235474356f970a696506737e2d5d65453a67f45df66b8bbe920c3fab83":
    raise SystemExit("Unexpected Unicode 16.0 emoji ZWJ corpus digest")
seq=[]
for raw in data.decode("utf-8").splitlines():
    line=raw.split("#",1)[0].strip()
    if not line:
        continue
    values,kind,_=(x.strip() for x in line.split(";"))
    assert kind=="RGI_Emoji_ZWJ_Sequence"
    seq.append(tuple(int(x,16) for x in values.split()))
assert len(seq)==1468 and len(set(seq))==1468 and max(map(len,seq))==10
print("/* Generated from https://www.unicode.org/Public/emoji/16.0/emoji-zwj-sequences.txt")
print(" * Unicode data license: docs/licencas/Unicode-3.0.txt. Do not edit. */")
print("static const struct { unsigned count; uint32_t cp[10]; } emoji_zwj_cases[]={")
for value in seq:
    print("    {%d,{%s}},"%(len(value),",".join("0x%x"%x for x in value)))
print("};")
