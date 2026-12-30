"""Build draft Rail Explorer v1 routes from the existing OSM-derived GB network.
Run with national.sqlite and the destination file as arguments. No archive input.
"""
import hashlib
import heapq
import sqlite3
import sys
from collections import defaultdict
from pathlib import Path

source, destination = map(Path, sys.argv[1:])
digest = hashlib.sha256(source.read_bytes()).hexdigest()
if digest != "cea7233a920bdc90130da19a4c2d5ac82e7e7001d4213c996d171c95abd4f48f":
    raise ValueError("Review structure ways and route attachments for this network")
db = sqlite3.connect(source.resolve().as_uri() + "?mode=ro", uri=True)
graph = defaultdict(list)
for edge, a, b, distance in db.execute("SELECT id,a,b,metres FROM edge ORDER BY id"):
    graph[a].append((b, edge, distance))
    graph[b].append((a, edge, distance))


def attachments(name):
    return {n for n, in db.execute(
        "SELECT node FROM station s JOIN attachment t ON s.id=t.station WHERE name=?", (name,))}


def route(start, end):
    queue = [(0, n, None, 0) for n in attachments(start)]
    heapq.heapify(queue)
    goals = attachments(end)
    seen = {}
    while queue:
        cost, n, prev, edge = heapq.heappop(queue)
        if n in seen:
            continue
        seen[n] = (prev, edge)
        if n in goals:
            path = []
            while seen[n][0] is not None:
                n, edge = seen[n]
                path.append(edge)
            return path[::-1]
        for m, i, length in graph[n]:
            if m not in seen:
                heapq.heappush(queue, (cost + length, m, n, i))
    raise ValueError((start, end))


def span(*ways):
    rows = [row for way in ways for row in db.execute(
        "SELECT id,a,b FROM edge WHERE way=? ORDER BY id", (way,))]
    if not rows or any(a[2] != b[1] for a, b in zip(rows, rows[1:])):
        raise ValueError(ways)
    return [r[0] for r in rows]


# One continuous crossing on either Forth track. All three MLN2 ways
# including both approaches are required at the Royal Albert Bridge.
routes = [
    span(4074164), span(312411250), span(3999706), span(23587235),
    span(259080038, 259080039, 181477791),
    route("St Erth", "St Ives"), route("Settle", "Carlisle"),
    route("Inverness", "Kyle of Lochalsh"),
    route("Glasgow Queen Street (High Level)", "Fort William") + route("Fort William", "Mallaig"),
]
with destination.open("w", encoding="ascii") as out:
    print(digest, file=out)
    for route_edges in routes:
        print(" ".join(map(str, route_edges)), file=out)
