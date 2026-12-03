#!/usr/bin/env python3
"""Join audited package records to historical declared provenance, without certifying redistribution."""
import argparse
import collections
import hashlib
import json
import subprocess
from pathlib import Path

BASE = '1973e8f8bbbe720efab1c06930708dd1a7b01301'
ORIGIN = '1dbf46c659c1db2ccc8c809898ae4fad46d9c7ba'
LEGACY = 'docs/evidencias/inventario-etapa-1.json'
def build(repo, inventory):
    def git(*args):
        return subprocess.check_output(['git', '-C', repo, *args])
    raw = git('show', BASE + ':' + LEGACY)
    old = json.loads(raw)
    index = {}
    for a in old['archives']:
        key = (a['package'], a['version'], a['architecture'])
        if key in index:
            raise ValueError('Duplicate historical package: ' + str(key))
        index[key] = a
    result = []
    for installed in inventory['bootstrap']['packages']:
        key = tuple(installed[k] for k in ('Package', 'Version', 'Architecture'))
        a = index.get(key)
        name = key[0]
        if name.startswith('termux-') or name in {'command-not-found'}:
            policy = 'replace_legacy_or_reimplement'
        elif name.startswith('libandroid-') or name in {'apt', 'dpkg', 'apt-ftparchive', 'apt-utils'}:
            policy = 'evaluate_independent_android_port'
        else:
            policy = 'candidate_upstream_rebuild'
        item = {'name': name, 'version': key[1], 'architecture': key[2],
                'status': installed['Status'], 'depends': installed['Depends'], 'policy': policy,
                'historical_provenance': None}
        if a:
            item['historical_provenance'] = {k: a.get(k) for k in ('sha256','recipe','recipe_sha256','subrecipe','declared_license','source_expression','source_hash_expression','mapping')}
        result.append(item)
    visual = []
    for a in json.loads(Path('docs/evidencias/inventario-integracao-1033.json').read_text())['visual_resource_baseline']:
        path = a['path']
        proc = subprocess.run(['git','-C',repo,'show',ORIGIN+':'+path],capture_output=True)
        origin_sha = hashlib.sha256(proc.stdout).hexdigest() if proc.returncode == 0 else None
        relation = 'absent_at_original_path' if origin_sha is None else ('identical' if origin_sha == a['sha256'] else 'changed')
        last = git('log','-1','--format=%H',BASE,'--',path).decode().strip()
        visual.append({'path':path,'sha256':a['sha256'],'origin_sha256':origin_sha,'relation_to_origin':relation,'last_change_commit':last,
                       'reuse_status':'license_and_authorship_review_required'})
    return {'baseline':BASE,'historical_inventory_sha256':hashlib.sha256(raw).hexdigest(),
            'historical_recipe_commit':old['package_recipe_commit'],'packages':result,
            'historical_android_dependencies':old['sdk_dependencies'],'visual_origin_baseline':ORIGIN,'visual':visual,
            'limitations':'Version/architecture match is historical metadata, not proof of identical installed bytes. Visual comparison at same path does not establish authorship or license. Android dependency list is historical, not a fresh resolved graph. Every candidate needs official source, license, reproducible build and device tests; no clearance for distribution.'}
if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('legacy_repo')
    p.add_argument('binary_inventory',type=Path)
    a=p.parse_args()
    print(json.dumps(build(a.legacy_repo,json.loads(a.binary_inventory.read_text())),ensure_ascii=False,indent=2,sort_keys=True))
