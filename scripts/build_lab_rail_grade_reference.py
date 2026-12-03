#!/usr/bin/env python3
"""Retain public way identity and grade for the pinned railway graph."""

import argparse
import gzip
import hashlib
import json
from pathlib import Path

import osmium


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--provenance", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("rail_ways", type=Path)
    args = parser.parse_args()

    ways = []
    for way in osmium.FileProcessor(args.rail_ways, osmium.osm.WAY):
        tags = way.tags
        if tags.get("railway") != "rail":
            continue
        grade = [tags.get("layer", "0"), bool(tags.get("bridge") not in (None, "no")),
                 bool(tags.get("tunnel") not in (None, "no"))]
        ways.append([way.id, ":".join(map(str, [grade[0], int(grade[1]), int(grade[2])])),
                     tags.get("ref", ""), tags.get("name", "")])
    with args.provenance.open("rb") as data:
        digest = hashlib.file_digest(data, "sha256").hexdigest()
    payload = {"version": 1, "source": "OpenStreetMap contributors", "extractSha256": digest, "ways": ways}
    args.output.write_bytes(gzip.compress(json.dumps(payload, separators=(",", ":")).encode(), mtime=0))


if __name__ == "__main__":
    main()
