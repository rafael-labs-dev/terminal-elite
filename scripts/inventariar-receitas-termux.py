#!/usr/bin/env python3
"""Inventory Termux recipes as reference data without sourcing their shell code."""

import argparse
import collections
import json
import re
import subprocess
from pathlib import Path

GROUPS = ("packages", "root-packages", "x11-packages", "disabled-packages")
ASSIGNMENT = re.compile(
    r"^TERMUX_PKG_(DEPENDS|PRE_DEPENDS|RECOMMENDS|SUGGESTS|BUILD_DEPENDS|PROVIDES|"
    r"CONFLICTS|BREAKS|REPLACES|LICENSE|VERSION|HOMEPAGE|EXCLUDED_ARCHES)="
    r"""(?:"([^"\n]*)"|'([^'\n]*)'|([^ \t#\n]*))[ \t]*(?:#.*)?$""",
    re.MULTILINE,
)
RELATION = re.compile(r"^([a-zA-Z0-9][a-zA-Z0-9+.-]*)(?:\s+\([^()]+\))?$")


def read_recipe(path, group):
    source = path.read_text(encoding="utf-8", errors="replace")
    fields = {}
    manual = set()
    for match in ASSIGNMENT.finditer(source):
        key, *values = match.groups()
        value = next(part for part in values if part is not None)
        if key in fields or any(char in value for char in ("$", "\u0060", "\\")):
            manual.add(key)
        fields[key] = value
    for key in ASSIGNMENT_KEYS:
        occurrences = re.findall(rf"\bTERMUX_PKG_{key}\+?=", source)
        if len(occurrences) != int(key in fields):
            manual.add(key)
    return {
        "name": path.parent.name,
        "group": group,
        "fields": fields,
        "requires_review": sorted(manual),
    }


ASSIGNMENT_KEYS = (
    "DEPENDS", "PRE_DEPENDS", "BUILD_DEPENDS", "RECOMMENDS", "SUGGESTS",
    "PROVIDES", "CONFLICTS", "BREAKS", "REPLACES", "LICENSE", "VERSION",
    "HOMEPAGE", "EXCLUDED_ARCHES",
)
REQUIRED = ("PRE_DEPENDS", "DEPENDS")


def relations(recipe, key):
    if key in recipe["requires_review"]:
        return [], []
    names, unresolved = [], []
    for clause in recipe["fields"].get(key, "").split(","):
        clause = clause.strip()
        if not clause:
            continue
        match = RELATION.fullmatch(clause)
        if match:
            names.append(match[1])
        else:
            unresolved.append(clause)
    return names, unresolved


def closure(start, graph):
    seen = {start}
    pending = list(graph[start])
    while pending:
        dependency = pending.pop()
        if dependency not in seen:
            seen.add(dependency)
            pending.extend(graph.get(dependency, ()))
    return sorted(seen - {start})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("checkout", type=Path)
    parser.add_argument("-o", "--output", required=True, type=Path)
    args = parser.parse_args()
    root = args.checkout.resolve()
    revision = subprocess.check_output(["git", "-C", str(root), "rev-parse", "HEAD"], text=True).strip()
    dirty = subprocess.check_output(
        ["git", "-C", str(root), "status", "--porcelain", "--", *GROUPS], text=True,
    )
    if dirty:
        parser.error("Use um checkout limpo das receitas para obter um inventário reproduzível.")

    recipes = [read_recipe(path, group) for group in GROUPS
               for path in sorted((root / group).glob("*/build.sh"))]
    if not recipes:
        parser.error("Nenhuma receita encontrada.")
    identities = collections.defaultdict(list)
    for recipe in recipes:
        identity = f'{recipe["group"]}/{recipe["name"]}'
        identities[recipe["name"]].append(identity)

    graph = {}
    for recipe in recipes:
        matches, unresolved = set(), []
        for key in REQUIRED:
            names, complex_clauses = relations(recipe, key)
            unresolved.extend(complex_clauses)
            for name in names:
                if len(identities[name]) == 1:
                    matches.add(identities[name][0])
                else:
                    unresolved.append(name)
        identity = f'{recipe["group"]}/{recipe["name"]}'
        graph[identity] = sorted(matches)
        recipe["unresolved_required_clauses"] = sorted(set(unresolved))

    for recipe in recipes:
        identity = f'{recipe["group"]}/{recipe["name"]}'
        recipe["direct_literal_dependencies"] = graph[identity]
        recipe["transitive_literal_dependencies"] = closure(identity, graph)

    summary = {
        "upstream_revision": revision,
        "recipes_by_group": dict(collections.Counter(row["group"] for row in recipes)),
        "metadata_review_count": sum(bool(row["requires_review"]) for row in recipes),
        "unresolved_relation_count": sum(bool(row["unresolved_required_clauses"]) for row in recipes),
        "recipes": recipes,
    }
    args.output.write_text(json.dumps(summary, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps({key: value for key, value in summary.items() if key != "recipes"}, indent=2))


if __name__ == "__main__":
    main()
