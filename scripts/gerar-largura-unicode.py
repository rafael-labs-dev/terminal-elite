#!/usr/bin/env python3
"""Generate deterministic cell-width and emoji property tables (Unicode 16.0)."""
import hashlib
import sys
from pathlib import Path
import unicodedata as u
assert u.unidata_version == '16.0.0', u.unidata_version
# https://www.unicode.org/Public/16.0.0/ucd/emoji/emoji-data.txt
if len(sys.argv) != 3:
    raise SystemExit('Usage: gerar-largura-unicode.py emoji-data.txt emoji-variation-sequences.txt')
data=Path(sys.argv[1]).read_bytes()
if hashlib.sha256(data).hexdigest() != 'f1365a5173eee18e1f98b240cdc492e84a25f1ce7e0c9d1094eb29c41a22696a':
    raise SystemExit('Unexpected Unicode 16.0 emoji-data digest')
props={name:set() for name in ('Emoji_Modifier_Base','Extended_Pictographic')}
for raw in data.decode('utf-8').splitlines():
    line=raw.split('#',1)[0].strip()
    if not line: continue
    span,prop=(part.strip() for part in line.split(';'))
    if prop not in props: continue
    limits=span.split('..')
    props[prop].update(range(int(limits[0],16),int(limits[-1],16)+1))

# https://www.unicode.org/Public/16.0.0/ucd/emoji/emoji-variation-sequences.txt
variations=Path(sys.argv[2]).read_bytes()
if hashlib.sha256(variations).hexdigest() != '71d93ec015011371a027ba2bc0a63155d381c6e0b94a586c1a88a49400cd6864':
    raise SystemExit('Unexpected Unicode 16.0 emoji-variation-sequences digest')
emoji_vs16=set()
for raw in variations.decode('utf-8').splitlines():
    line=raw.split('#',1)[0].strip()
    if not line: continue
    sequence,style,_=(part.strip() for part in line.split(';'))
    base,selector=(int(part,16) for part in sequence.split())
    if selector==0xfe0f and style=='emoji style':
        emoji_vs16.add(base)

def ranges(predicate):
    start = None
    for cp in range(0x110000):
        if predicate(chr(cp)):
            if start is None: start = cp
        elif start is not None:
            yield start, cp-1
            start = None
    if start is not None: yield start,0x10ffff
print('/* Generated from Unicode 16.0.0 UCD, emoji-data.txt and emoji-variation-sequences.txt by scripts/gerar-largura-unicode.py.')
print(' * Unicode data license: docs/licencas/Unicode-3.0.txt. Do not edit. */')
for name, test in (
    ('marks', lambda c:u.category(c) in ('Mn','Me')),
    ('format_controls',lambda c:u.category(c)=='Cf' or 0x80<=ord(c)<=0x9f),
    ('wide',lambda c:u.category(c) not in ('Cn','Cs','Mn','Me','Cf') and u.east_asian_width(c) in ('W','F')),
    ('emoji_modifier_base',lambda c:ord(c) in props['Emoji_Modifier_Base']),
    ('extended_pictographic',lambda c:ord(c) in props['Extended_Pictographic']),
    ('emoji_vs16',lambda c:ord(c) in emoji_vs16)):
    print('static const struct interval '+name+'[] = {')
    for a,b in ranges(test): print('    {0x%x, 0x%x},'%(a,b))
    print('};')
