#!/usr/bin/env python3
"""Compile pinned OSM public transport extracts into bounded Lab railway tiles."""

import argparse
import collections
import gzip
import hashlib
import json
import math
from pathlib import Path

from build_lab_rail_reference import canonical_alias, CELL

REVISION = "osm-urban-rail-20261129-r1"
TYPES = {"rail": "heavy_rail", "train": "heavy_rail", "tram": "tram",
         "subway": "metro", "light_rail": "light_rail", "monorail": "light_rail",
         "funicular": "light_rail", "tourism": "heritage"}


def write_tile(path, tile):
    with path.open("wb") as file:
        with gzip.GzipFile(filename="", mode="wb", fileobj=file, mtime=0) as compressed:
            compressed.write(json.dumps(tile, separators=(",", ":")).encode())


def network_names(tags):
    labels = set(tags.get("network", "").split(";")) - {""}
    page = tags.get("network:wikipedia", "")
    if page and ":" in page:
        labels.add(page.split(":", 1)[1])
    # A named track with a Wikipedia network reference can supply a label
    # where public transport relations omit the network tag entirely.
    if tags.get("railway") in ("tram", "light_rail", "subway") and tags.get("wikipedia"):
        labels.add(tags["wikipedia"].split(":", 1)[-1])
    return labels


def build(inputs, destination):
    ways, relations, stops, sources = {}, {}, {}, []
    for source in sorted(inputs):
        payload = source.read_bytes()
        document = json.loads(payload)
        if document.get("remark") or not document.get("elements"):
            raise ValueError(f"Incomplete reference extract {source.name}")
        timestamp = document["osm3s"]["timestamp_osm_base"]
        sources.append({"area": source.stem.removesuffix("-local"),
                        "osmBase": timestamp, "sha256": hashlib.sha256(payload).hexdigest()})
        for item in document["elements"]:
            target = {"way": ways, "relation": relations, "node": stops}.get(item["type"])
            if target is not None:
                target.setdefault(item["id"], item)

    services_by_way = collections.defaultdict(list)
    for route_id, relation in sorted(relations.items()):
        tags = relation["tags"]
        subtype = TYPES.get(tags.get("route"))
        if not subtype:
            continue
        service = {"id": f"osm:relation:{route_id}", "subtype": subtype,
                   "name": tags.get("name"), "ref": tags.get("ref"),
                   "networks": sorted(network_names(tags)), "operator": tags.get("operator")}
        for member in relation.get("members", ()):
            if member["type"] == "way" and member.get("role", "") in ("", "forward", "backward"):
                services_by_way[member["ref"]].append(service)

    tiles = collections.defaultdict(list)
    track_ways, projection, groups = {}, {}, collections.defaultdict(list)
    node_locations = {}
    for way_id, way in sorted(ways.items()):
        tags = way["tags"]
        services = services_by_way[way_id]
        if tags.get("service") in ("siding", "yard", "spur") and not services:
            continue
        if tags.get("access") in ("no", "private") and not services:
            continue
        rail_kind = tags.get("railway")
        infrastructure = TYPES.get(rail_kind)
        if tags.get("usage") == "tourism" or tags.get("tourism") == "attraction":
            infrastructure = "heritage"
        profiles = sorted({service["subtype"] for service in services} |
                          ({infrastructure} if infrastructure else set()))
        if not any(profile != "heavy_rail" for profile in profiles):
            continue
        networks = sorted(network_names(tags) | {name for s in services for name in s["networks"]})
        track_ways[way_id] = [tags.get("name"), tags.get("ref"), rail_kind,
                              [s["id"] for s in services], tags.get("service") == "crossover",
                              {"profiles": profiles, "networks": networks, "services": services}]
        vertices = list(zip(way["nodes"], way["geometry"], strict=True))
        tunnel = tags.get("tunnel", "no") != "no" or tags.get("location") == "underground"
        grade = (tags.get("layer", "0"), tags.get("bridge", "no"), tunnel, tags.get("gauge", ""))
        route_refs = tuple(sorted({s["ref"] for s in services if s["ref"]}))
        group = (tuple(networks), tuple(profiles), route_refs, grade)
        for (u, a), (v, b) in zip(vertices, vertices[1:]):
            if u == v or not a or not b:
                continue
            for node, loc in ((u, a), (v, b)):
                node_locations.setdefault(node, (loc["lon"], loc["lat"]))
            x, y = node_locations[u]
            q, r = node_locations[v]
            if (x, y) == (q, r):
                continue
            identifier = -1000000000000 - len(projection)
            entry = [identifier, way_id, u, v, tunnel, None]
            projection[identifier] = (entry, (x*69000, y*111320), (q*69000, r*111320))
            if networks and route_refs and tags.get("service") != "crossover":
                groups[group].append(identifier)
            for lon in range(math.floor(min(x, q)), math.floor(max(x, q))+1):
                for lat in range(math.floor(min(y, r)), math.floor(max(y, r))+1):
                    tiles[f"{lon}_{lat}"].append(entry)

    # Use the existing strict parallel-axis rule. Nearby conflicting tracks,
    # different service corridors and grade-separated crossings stay distinct.
    for identifiers in groups.values():
        grid = collections.defaultdict(list)
        identifiers.sort(key=lambda i: (-math.dist(*projection[i][1:]), i))
        for identifier in identifiers:
            entry, a, b = projection[identifier]
            alias = canonical_alias(a, b, "", (), grid)
            if alias:
                entry[5] = alias
                continue
            for x in range(math.floor(min(a[0], b[0])/CELL), math.floor(max(a[0], b[0])/CELL)+1):
                for y in range(math.floor(min(a[1], b[1])/CELL), math.floor(max(a[1], b[1])/CELL)+1):
                    grid["", (), x, y].append((identifier, a, b))

    destination.mkdir(parents=True, exist_ok=True)
    manifest = {}
    for key, edges in sorted(tiles.items()):
        ids = sorted({node for _, _, a, b, _, _ in edges for node in (a, b)})
        indices = {node: i for i, node in enumerate(ids)}
        metadata = {entry[1]: track_ways[entry[1]] for entry in edges}
        present = {entry[0] for entry in edges}
        payload = {"revision": REVISION, "nodes": [node_locations[node] for node in ids],
                   "nodeIds": ids, "ways": metadata, "axes": {},
                   "edges": [[eid, wid, indices[u], indices[v], tunnel,
                              alias if alias and alias[0] in present else None]
                             for eid, wid, u, v, tunnel, alias in edges],
                   "stations": [[f"osm:node:{node}", node, indices[node], stops[node]["tags"].get("name")]
                                for node in ids if node in stops]}
        target = destination / f"{key}.json.gz"
        write_tile(target, payload)
        manifest[key] = {"profiles": sorted({profile for w in metadata.values() for profile in w[5]["profiles"]}),
                         "sha256": hashlib.sha256(target.read_bytes()).hexdigest()}

    (destination / "index.json").write_text(json.dumps(
        {"revision": REVISION, "attribution": "© OpenStreetMap contributors, ODbL 1.0",
         "sources": sources, "tiles": manifest}, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("sources", type=Path, nargs="+")
    args = parser.parse_args()
    build(args.sources, args.output)
