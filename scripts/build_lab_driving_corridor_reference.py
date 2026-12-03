#!/usr/bin/env python3
"""Build a public, directed major-road reference for the exploration ledger."""

import argparse
import gzip
import hashlib
import json
import re
from pathlib import Path

import osmium


class Corridors(osmium.SimpleHandler):
    def __init__(self, dual_only):
        super().__init__()
        self.ways = {}
        self.dual_only = dual_only

    def way(self, way):
        tags = way.tags
        ref = tags.get("ref", "")
        kind = tags.get("highway")
        motorway = kind == "motorway" and re.fullmatch(r"(M\d+|A\d+\(M\))", ref)
        a_road = kind in {"trunk", "primary", "secondary"} and re.fullmatch(r"A\d+", ref)
        oneway = tags.get("oneway", "yes" if motorway else "no")
        if self.dual_only and not motorway and oneway not in {"yes", "1", "true", "-1"}:
            return
        if (not (motorway or a_road) or tags.get("junction") in {"roundabout", "circular"}
                or tags.get("access") in {"private", "no"}
                or not all(node.location.valid() for node in way.nodes)):
            return
        nodes = [(node.ref, node.lon, node.lat) for node in way.nodes]
        if oneway == "-1":
            nodes.reverse()
        grade = tuple(tags.get(k, "0" if k == "layer" else "no")
                      for k in ("layer", "bridge", "tunnel"))
        self.ways[way.id] = (ref, oneway in {"yes", "1", "true", "-1"}, grade, nodes)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True, help="Reference tile directory")
    parser.add_argument("--region", choices=["GB", "NI"], required=True)
    parser.add_argument("--dual-only", action="store_true", help="Include motorways and directed A-road ways")
    parser.add_argument("--provenance", type=Path, help="Original public extract for a filtered input")
    parser.add_argument("extracts", nargs="+", type=Path)
    args = parser.parse_args()

    handler = Corridors(args.dual_only)
    sources = []
    for extract in args.extracts:
        handler.apply_file(str(extract), locations=True)
        origin = args.provenance or extract
        with origin.open("rb") as source:
            sources.append({"name": origin.name, "sha256": hashlib.file_digest(source, "sha256").hexdigest()})

    roads = {}
    for way_id, (ref, oneway, grade, nodes) in sorted(handler.ways.items()):
        roads.setdefault(f"{args.region}:{ref}", []).append([way_id, oneway, grade, nodes])
    tiles = {}
    for qualified, ways in roads.items():
        ref = qualified.split(":")[1]
        number = int(re.search(r"\d+", ref).group())
        bucket = (number + (32 if ref.startswith("M") else 0)) % 64
        tiles.setdefault(bucket, {})[qualified] = ways
    args.output.mkdir(parents=True, exist_ok=True)
    for bucket, roads in tiles.items():
        data = {"version": 1, "source": "OpenStreetMap contributors", "extracts": sources, "roads": roads}
        (args.output / f"{args.region}-{bucket}.json.gz").write_bytes(
            gzip.compress(json.dumps(data, separators=(",", ":")).encode(), mtime=0))


if __name__ == "__main__":
    main()
