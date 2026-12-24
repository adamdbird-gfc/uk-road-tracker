import importlib.util
import json
import sys
import time
import unittest
from contextlib import nullcontext
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from pedestrian_matching import PedestrianEdgeCandidates, PedestrianGraphPaths, compress_pedestrian_graph
from pedestrian_topology import add_way, directions, passable_node

P = ([0.,51.],[.00045,51.],[.0009,51.])

def structured(nodes, passable=None, **tags):
    return {**tags,"_roadprints_topology_v2":{"nodes":nodes,"passable":passable or [True]*len(nodes)}}

def distance(a,b):
    return 70000*abs(a[0]-b[0])+111000*abs(a[1]-b[1])

class WalkTopologyRegression(unittest.TestCase):
    def test_access_hierarchy_shared_use_and_direction(self):
        examples=[
            ("cycleway",{"foot":"designated","access":"private"},(1,-1)),
            ("cycleway",{"bicycle":"designated"},()),
            ("footway",{"foot":"no","access":"yes"},()),
            ("footway",{"access":"private"},()),
            ("path",{"access":"customers"},()),
            ("path",{"foot":"permissive","access":"no"},(1,-1)),
            ("path",{"foot:forward":"yes","access":"private"},(1,)),
            ("footway",{"oneway":"yes"},(1,-1)),
            ("footway",{"oneway:foot":"-1"},(-1,)),
            ("footway",{"foot:conditional":"no @ (22:00-06:00)"},()),
        ]
        for kind,tags,wanted in examples:
            with self.subTest(kind=kind,tags=tags):
                self.assertEqual(directions(kind,tags),wanted)

    def test_no_join_for_equal_coordinate_and_different_source_nodes(self):
        v,g,ids={},{},{}
        self.assertTrue(add_way(v,g,ids,"bridge","footway",structured([1,2],bridge="yes",layer="1"),P[:2],distance))
        self.assertTrue(add_way(v,g,ids,"lower","footway",structured([3,4]),P[1:],distance))
        self.assertEqual(v["osm",2],v["osm",3])
        paths=PedestrianGraphPaths(g,time.monotonic()+5)
        self.assertEqual(paths(("osm",1),{("osm",4)},150),{})
        self.assertTrue(add_way(v,g,ids,"same-node-ramp","footway",structured([2,4]),P[1:],distance))
        paths=PedestrianGraphPaths(g,time.monotonic()+5)
        self.assertIn(("osm",4),paths(("osm",1),{("osm",4)},150))

    def test_oneway_remains_directed_after_projection_and_contraction(self):
        v,g,ids={},{},{}
        add_way(v,g,ids,"directed","footway",structured([1,2,3],**{"oneway:foot":"yes"}),P,distance)
        points=[(.0001,51.),(.0008,51.)]
        deadline=time.monotonic()+5
        index=PedestrianEdgeCandidates(points,v,g,distance,deadline)
        a=index.nearest(points[0],distance,count=1)[0][0]
        b=index.nearest(points[1],distance,count=1)[0][0]
        directed=compress_pedestrian_graph(g,{a,b},deadline)
        paths=PedestrianGraphPaths(directed,deadline)
        self.assertIn(b,paths(a,{b},150))
        self.assertEqual(paths(b,{a},150),{})

    def test_blocked_gate_and_explicit_override(self):
        self.assertFalse(passable_node({"barrier":"gate","access":"private"}))
        self.assertTrue(passable_node({"barrier":"gate","access":"private","foot":"yes"}))
        v,g,ids={},{},{}
        add_way(v,g,ids,"gate","footway",structured([1,2,3],[True,False,True]),P,distance)
        self.assertEqual(PedestrianGraphPaths(g,time.monotonic()+5)(("osm",1),{("osm",3)},150),{})
        self.assertFalse(add_way(v,g,ids,"v1","path",{},P,distance))
        self.assertFalse(add_way(v,g,ids,"conflict","path",structured([1,4]),P[1:],distance))

    def test_actual_backend_matcher_uses_permission_and_missing_topology_falls_back(self):
        with patch.dict(sys.modules,{"psycopg":SimpleNamespace(),
                                     "pedestrian_reference":SimpleNamespace(load_configured_pedestrian_references=None)}):
            spec=importlib.util.spec_from_file_location("test_backend_topology",Path(__file__).resolve().parents[1]/"database.py")
            backend=importlib.util.module_from_spec(spec)
            spec.loader.exec_module(backend)
        backend.DATABASE_URL="synthetic"
        backend.database_state["status"]="ready"
        points=[{"lng":x,"lat":y,"accuracy_m":1.} for x,y in P]

        def match(tags):
            class Cursor:
                def execute(self,sql,*_):
                    if "FROM pedestrian_reference_segments" in sql:
                        self.reviewed="right(" in sql
                def fetchall(self):
                    assert self.reviewed
                    return [("test","frozen","1","cycleway",tags,json.dumps({"type":"LineString","coordinates":P}))]
            backend.psycopg.connect=lambda *a,**kw:nullcontext(SimpleNamespace(cursor=lambda:nullcontext(Cursor())))
            return backend.match_pedestrian_reference(points)
        selected=match(structured([1,2,3],foot="designated"))
        self.assertGreater(selected["matched_distance_m"],0)
        self.assertEqual(selected["pedestrian_topology_version"],2)
        ref=selected["matched_path_evidence"]["references"][0]
        self.assertEqual(ref["tags"],{"foot":"designated"})
        self.assertIsNone(match(structured([1,2,3],foot="no")))
        self.assertIsNone(match(structured([1,2,3],access="private")))
        self.assertIsNone(match({"foot":"designated"}))
