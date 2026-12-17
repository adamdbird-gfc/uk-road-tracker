import unittest
from physical import conflicting_paths, Graph, blend, metric

class PhysicalTests(unittest.TestCase):
    def setUp(self):
        self.p=[(0.,51.),(.00025,51.00003),(.0005,51.),(.00075,51.),(.001,51.)]
        self.g=Graph()
        for i,(a,b) in enumerate(zip(self.p,self.p[1:])):
            self.g.add(i,i+1,a,b)
        self.line=[(0.,51.),(.0005,51.),(.001,51.)]

    def test_bend_and_partial(self):
        path=self.g.route(self.line)
        self.assertTrue(path)
        self.assertIn(self.p[1],[r[4][1] for r in path])
        for left,right in zip(path,path[1:]):
            self.assertLess(abs(metric(left[4][1],right[3][1])),1e-6)
        for j in (1,2):
            rows=[r for r in path if r[0]==j]
            self.assertEqual(rows[0][3][0],0)
            self.assertEqual(rows[-1][4][0],1)
            self.assertAlmostEqual(sum(r[4][0]-r[3][0] for r in rows),1.)

    def test_conflict_is_interval_scoped(self):
        rows={(1,2):[(0.,.5,1,1),(.4,.8,1,2),(.8,1.,1,3)]}
        self.assertEqual(conflicting_paths(rows),{(1,1),(1,2)})

    def test_shared_knot_exact(self):
        path=self.g.route(self.line)
        for j in (1,2):
            rows=[r for r in path if r[0]==j]
            self.assertEqual(rows[-1][4][0],1.)
        for i in range(4):
            rows=[r for r in path if r[1]==i]
            self.assertEqual(rows[-1][4][2],1.)

    def test_reverse(self):
        rows=self.g.route(self.line[::-1])
        self.assertTrue(rows)
        self.assertTrue(all(r[3][2]>r[4][2] for r in rows))

    def test_disconnected(self):
        self.g.links[2].remove(3)
        self.g.links[3].remove(2)
        self.assertIsNone(self.g.route(self.line))

    def test_same_ref_ambiguous(self):
        self.g.add(10,11,(0.,51.00002),(.001,51.00002))
        self.assertIsNone(self.g.route(self.line))

    def test_branch(self):
        self.g.add(2,8,self.p[2],(.0005,51.0002))
        self.assertIsNone(self.g.route(self.line))

    def test_short_supported_interval(self):
        a=blend(self.p[2],self.p[3],.2)
        b=blend(self.p[2],self.p[3],.8)
        rows=self.g.route([a,b])
        self.assertEqual(len(rows),1)
        self.assertAlmostEqual(rows[0][3][2],.2)
        self.assertAlmostEqual(rows[0][4][2],.8)

if __name__=='__main__':unittest.main()
