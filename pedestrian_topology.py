"""Public walking graph policy for identity-bearing OSM references."""
ALLOW = {"yes", "designated", "permissive", "official"}
DENY = {"no", "private", "customers", "destination", "permit", "delivery", "use_sidepath",
        "agricultural", "forestry", "military", "members", "emergency"}
WALKABLE_HIGHWAYS = {
    "bridleway", "corridor", "cycleway", "footway", "living_street", "path",
    "pedestrian", "primary", "primary_link", "residential", "road", "secondary", "secondary_link",
    "service", "steps", "tertiary", "tertiary_link", "track", "trunk", "trunk_link", "unclassified",
}


def access(tags, suffix=""):
    for key in ("foot", "access"):
        for field in dict.fromkeys((key + suffix, key)):
            if field + ":conditional" in tags:
                return False
            value = tags.get(field)
            if value in ALLOW:
                return True
            if value in DENY or value and value != "unknown":
                return False
    return None


def directions(kind, tags):
    if kind not in WALKABLE_HIGHWAYS or tags.get("area") == "yes" or "oneway:foot:conditional" in tags:
        return ()
    oneway = tags.get("oneway:foot")
    if oneway in ("reversible", "alternating"):
        return ()
    signs = (1,) if oneway in ("yes", "1", "true") else (-1,) if oneway == "-1" else (1, -1)
    return tuple(sign for sign in signs
                 if (permission := access(tags, ":forward" if sign == 1 else ":backward")) is True
                 or permission is None and kind not in {"cycleway", "bridleway"})


def passable_node(tags):
    if any(key in tags for key in ("foot:forward", "foot:backward", "access:forward", "access:backward",
                                   "foot:forward:conditional", "foot:backward:conditional",
                                   "access:forward:conditional", "access:backward:conditional")):
        return False
    permission = access(tags)
    if permission is not None:
        return permission
    return tags.get("barrier") in {None, "no", "entrance", "bollard", "stile", "cycle_barrier", "kissing_gate", "kerb", "cattle_grid"}


def add_way(vertices, adjacency, identities, feature, kind, tags, coordinates, distance):
    """Preserve source IDs, prevent blocked seam traversal, and add directed arcs.

    Return False for a legacy/malformed row or a conflicting source identity.
    The caller must decline the preloaded candidate on a conflict. Earlier
    intact rows cannot give a fallback coordinate-only topology.
    """
    topology = tags.get("_roadprints_topology_v2")
    if not isinstance(topology, dict):
        return False
    nodes, transit = topology.get("nodes"), topology.get("passable")
    if (not isinstance(nodes, list) or not isinstance(transit, list)
            or len(nodes) != len(coordinates) or len(transit) != len(coordinates)
            or any(type(node) is not int or node <= 0 for node in nodes)
            or any(type(value) is not bool for value in transit)):
        return False
    for node, point, passable in zip(nodes, coordinates, transit):
        specification = (tuple(point), passable)
        if identities.setdefault(node, specification) != specification:
            return False
    permitted = directions(kind, tags)
    for i, (start, end) in enumerate(zip(coordinates, coordinates[1:])):
        if start == end:
            continue
        a = ("osm", nodes[i]) if transit[i] else ("blocked", feature, i, 0)
        b = ("osm", nodes[i+1]) if transit[i+1] else ("blocked", feature, i, 1)
        if not permitted:
            continue
        vertices.setdefault(a, start)
        vertices.setdefault(b, end)
        adjacency.setdefault(a, [])
        adjacency.setdefault(b, [])
        cost = distance(start, end)
        if 1 in permitted:
            adjacency[a].append((b, cost, feature))
        if -1 in permitted:
            adjacency[b].append((a, cost, feature))
    return True
