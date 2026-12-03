#!/usr/bin/env python3
"""Build a public, directed motorway reference for the exploration ledger."""

import argparse
import gzip
import hashlib
import json
import re
from pathlib import Path

import osmium


class Motorways(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.ways = {}

    def way(self, way):
        tags = way.tags
        ref = tags.get("ref", "")
        if (tags.get("highway") != "motorway"
                or not re.fullmatch(r"(M\d+|A\d+\(M\))", ref)
                or tags.get("access") in {"private", "no"}
                or not all(node.location.valid() for node in way.nodes)):
            return
        nodes = [(node.ref, node.lon, node.lat) for node in way.nodes]
        oneway = tags.get("oneway", "yes")
        if oneway == "-1":
            nodes.reverse()
        grade = tuple(tags.get(k, "0" if k == "layer" else "no")
                      for k in ("layer", "bridge", "tunnel"))
        self.ways[way.id] = (ref, oneway in {"yes", "1", "true", "-1"}, grade, nodes)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--region", choices=["GB", "NI"], required=True)
    parser.add_argument("extracts", nargs="+", type=Path)
    args = parser.parse_args()

    handler = Motorways()
    sources = []
    for extract in args.extracts:
        handler.apply_file(str(extract), locations=True)
        with extract.open("rb") as source:
            sources.append({"name": extract.name, "sha256": hashlib.file_digest(source, "sha256").hexdigest()})

    roads = {}
    for way_id, (ref, oneway, grade, nodes) in sorted(handler.ways.items()):
        roads.setdefault(f"{args.region}:{ref}", []).append([way_id, oneway, grade, nodes])
    data = {"version": 1, "source": "OpenStreetMap contributors", "extracts": sources, "roads": roads}
    args.output.write_bytes(gzip.compress(json.dumps(data, separators=(",", ":")).encode(), mtime=0))


if __name__ == "__main__":
    main()
