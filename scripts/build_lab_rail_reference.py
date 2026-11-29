#!/usr/bin/env python3
"""Build the public Lab graph from the pinned Android regional railway asset."""

import argparse
import collections
import gzip
import hashlib
import json
import math
import sqlite3
import subprocess
from pathlib import Path


SOURCE_SHA256 = "5409cf795b0ab58e4ef9911531b463c538c0a5e8c8555e3183ecb7d23c3dad5a"
NATIONAL_SHA256 = "cea7233a920bdc90130da19a4c2d5ac82e7e7001d4213c996d171c95abd4f48f"
CELL = 50


def located(points):
    """Use GDAL to convert the pinned UTM 30N coordinates to WGS84."""
    result = subprocess.run(
        ["gdaltransform", "-s_srs", "EPSG:32630", "-t_srs", "EPSG:4326"],
        input="".join(f"{x} {y}\n" for x, y in points),
        check=True, text=True, capture_output=True,
    )
    return [[round(float(v), 7) for v in row.split()[:2]]
            for row in result.stdout.splitlines()]


def fraction(point, start, end):
    dx, dy = end[0] - start[0], end[1] - start[1]
    return ((point[0] - start[0]) * dx + (point[1] - start[1]) * dy) / (dx * dx + dy * dy)


def canonical_alias(a, b, ref, grade, grid):
    """Accept only an unambiguous, full correspondence with a pinned axis edge."""
    candidates = []
    for x in range(math.floor((a[0] - 18) / CELL), math.floor((a[0] + 18) / CELL) + 1):
        for y in range(math.floor((a[1] - 18) / CELL), math.floor((a[1] + 18) / CELL) + 1):
            candidates.extend(grid.get((ref, grade, x, y), ()))
    scores = {}
    for edge, p, q in candidates:
        start, end = fraction(a, p, q), fraction(b, p, q)
        if min(start, end) < -0.0001 or max(start, end) > 1.0001:
            continue
        advance = abs(end - start) * math.dist(p, q)
        if advance < math.dist(a, b) * .95:
            continue
        offsets = [math.dist(v, (p[0] + t*(q[0]-p[0]), p[1] + t*(q[1]-p[1])))
                   for v, t in [(a, start), (b, end)]]
        if max(offsets) <= 16:
            scores[edge] = (sum(offsets), round(max(0, min(1, start)), 7),
                            round(max(0, min(1, end)), 7))
    ranked = sorted((value, edge) for edge, value in scores.items())
    if ranked and (len(ranked) == 1 or ranked[1][0][0] - ranked[0][0][0] >= 4):
        (_, start, end), edge = ranked[0]
        return [edge, start, end]
    return None


def build(source):
    data = gzip.decompress(source.read_bytes())
    if hashlib.sha256(data).hexdigest() != SOURCE_SHA256:
        raise ValueError("Regional railway asset checksum differs from pinned source")
    db = sqlite3.connect(":memory:")
    db.deserialize(data)
    points, node_ids, edges, ways = [], [], [], {}
    node_index = {}
    grid = collections.defaultdict(list)
    axis_ids = {}
    rows = list(db.execute("""
        SELECT rail.id,way,a,b,ax,ay,bx,by,rail.ref,rail.tunnel,tags,relations
        FROM rail JOIN way ON way.id = rail.way ORDER BY rail.id
    """))
    by_id = {row[0]: row for row in rows}

    for ref, physical, stable in db.execute("""
        SELECT ref,source_edge,stable_id FROM axis WHERE assessable=1 ORDER BY ref,start
    """):
        row = by_id[physical]
        _, _, _, _, ax, ay, bx, by, _, tunnel, raw_tags, _ = row
        tags = json.loads(raw_tags)
        grade = (tags.get("railway"), tags.get("layer", "0"), tunnel, bool(tags.get("bridge")))
        a, b = (ax, ay), (bx, by)
        if a == b:
            continue
        axis_ids[physical] = stable
        for x in range(math.floor(min(ax, bx) / CELL), math.floor(max(ax, bx) / CELL) + 1):
            for y in range(math.floor(min(ay, by) / CELL), math.floor(max(ay, by) / CELL) + 1):
                grid[ref, grade, x, y].append((physical, a, b))

    for physical, way, a, b, ax, ay, bx, by, ref, tunnel, raw_tags, relations in rows:
        tags = json.loads(raw_tags)
        if (ax, ay) == (bx, by) or tags.get("service") not in (None, "crossover"):
            continue
        if tags.get("access") == "private" and not json.loads(relations):
            continue
        if tags.get("usage") in ("industrial", "military", "test") and not json.loads(relations):
            continue
        grade = (tags.get("railway"), tags.get("layer", "0"), tunnel, bool(tags.get("bridge")))
        ways.setdefault(way, [tags.get("name", ""), tags.get("ref", ""), grade[0],
                              json.loads(relations), tags.get("service") == "crossover"])
        for node, xy in [(a, (ax, ay)), (b, (bx, by))]:
            if node not in node_index:
                node_index[node] = len(points)
                node_ids.append(node)
                points.append(xy)
        alias = None
        if physical not in axis_ids and not ways[way][4]:
            alias = canonical_alias((ax, ay), (bx, by), ref, grade, grid)
        edges.append([physical, way, node_index[a], node_index[b], tunnel, alias])
    stations = [[code, stop, node_index[stop]] for code, stop in db.execute("""
        SELECT DISTINCT code,stop_id FROM station_attachment ORDER BY code,stop_id
    """) if stop in node_index]
    return {"revision": "stage1-osm-20261112-r1-lab1", "sourceSha256": SOURCE_SHA256,
            "attribution": "© OpenStreetMap contributors, ODbL 1.0",
            "nodes": located(points), "nodeIds": node_ids, "edges": edges,
            "ways": ways, "axes": axis_ids, "stations": stations}


def write_graph(path, graph):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("wb") as output:
        with gzip.GzipFile(filename="", mode="wb", fileobj=output, mtime=0) as compressed:
            compressed.write(json.dumps(graph, separators=(",", ":")).encode())


def build_national(source, directory):
    """Tile the validated UK passenger graph for bounded, local browser lookup."""
    with source.open("rb") as file:
        if hashlib.file_digest(file, "sha256").hexdigest() != NATIONAL_SHA256:
            raise ValueError("National railway asset checksum differs from pinned source")
    with sqlite3.connect(source.resolve().as_uri() + "?mode=ro", uri=True) as db:
        edges = list(db.execute("SELECT id,way,a,b,ax,ay,bx,by,tunnel,ref FROM edge ORDER BY id"))
        anchors = collections.defaultdict(list)
        for station, node in db.execute("SELECT station,node FROM attachment ORDER BY station,node"):
            anchors[node].append(station)
    projected = {}
    for _, _, a, b, ax, ay, bx, by, _, _ in edges:
        projected.setdefault(a, (ax, ay))
        projected.setdefault(b, (bx, by))
    positions = dict(zip(projected, located(projected.values()), strict=True))
    tiles = collections.defaultdict(list)
    for identifier, way, a, b, _, _, _, _, tunnel, ref in edges:
        x, y = positions[a]
        u, v = positions[b]
        for lon in range(math.floor(min(x, u)), math.floor(max(x, u)) + 1):
            for lat in range(math.floor(min(y, v)), math.floor(max(y, v)) + 1):
                tiles[f"{lon}_{lat}"].append((identifier, way, a, b, tunnel, ref))
    revision = "uk-osm-20261112-r2-lab1"
    for tile, track in sorted(tiles.items()):
        node_ids = sorted({node for _, _, a, b, _, _ in track for node in (a, b)})
        node_index = {node: index for index, node in enumerate(node_ids)}
        refs = {way: [None, ref, None, [], False] for _, way, _, _, _, ref in track}
        write_graph(directory / f"{tile}.json.gz", {
            "revision": revision, "nodes": [positions[node] for node in node_ids],
            "nodeIds": node_ids, "ways": refs, "axes": {},
            "edges": [[-identifier, way, node_index[a], node_index[b], tunnel, None]
                      for identifier, way, a, b, tunnel, _ in track],
            "stations": [[f"osm:{station}", station, node_index[node]]
                         for node in node_ids for station in anchors[node]],
        })
    (directory / "index.json").write_text(json.dumps({
        "revision": revision, "sourceSha256": NATIONAL_SHA256,
        "attribution": "© OpenStreetMap contributors, ODbL 1.0",
        "tiles": sorted(tiles),
    }, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--national", action="store_true", help="Use the pinned national SQLite file")
    args = parser.parse_args()
    if args.national:
        build_national(args.source, args.output)
    else:
        write_graph(args.output, build(args.source))
