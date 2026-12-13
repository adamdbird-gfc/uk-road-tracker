package com.roadprints.capture;

import org.json.JSONArray;
import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

/** International presentation must not reintroduce UK parallel matched lines. */
public final class OverseasMatchedGeometryTest {
    private static JSONArray point(double lon, double lat) {
        JSONArray point = new JSONArray();
        try {
            point.put(lon);
            point.put(lat);
        } catch (org.json.JSONException impossibleForFiniteTestCoordinates) {
            throw new AssertionError(impossibleForFiniteTestCoordinates);
        }
        return point;
    }
    private static JSONArray line(double... coords) {
        JSONArray a = new JSONArray();
        for (int i = 0; i < coords.length; i += 2) a.put(point(coords[i], coords[i + 1]));
        return a;
    }
    @Test public void franceAndIbizaAreEligibleButUkJourneysAreNot() {
        assertEquals(1, OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.45, 48.1, 2.5, 48.12)), 10, 50).size());
        assertEquals(1, OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(1.42, 38.9, 1.45, 38.91)), 10, 50).size());
        assertTrue(OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(0.37, 51.44, 0.38, 51.45)), 10, 50).isEmpty());
    }
    @Test public void noSpeculativeBorderConnectorOrFootpathDuplicate() {
        List<JSONArray> fragments = OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.3, 48.2, 2.4, 48.4, 2.5, 49.5, 2.6, 48.3, 2.7, 48.1)), 10, 50);
        assertEquals(2, fragments.size());
        assertEquals(2, fragments.get(0).length());
        assertEquals(2, fragments.get(1).length());
    }
    @Test public void boundedAndInvalidPointsNeverDrawFalseConnections() throws org.json.JSONException {
        assertTrue(OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.1, 48.2, 2.2, 48.3)), 0, 10).isEmpty());
        assertTrue(OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.1, 48.2, 2.2, 48.3)), 10, 1).isEmpty());
        assertTrue(OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.1, 48.2, 200, 48.3)), 10, 10).isEmpty());
        List<JSONArray> bounded = OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.1, 48.2, 2.2, 48.3, 2.3, 48.4)), 10, 2);
        assertEquals("Keep the supported prefix within the two-point budget", 1, bounded.size());
        assertEquals(2, bounded.get(0).length());
        assertEquals(2.1, bounded.get(0).getJSONArray(0).optDouble(0), 0.000001);
        assertEquals(48.2, bounded.get(0).getJSONArray(0).optDouble(1), 0.000001);
        assertEquals(2.2, bounded.get(0).getJSONArray(1).optDouble(0), 0.000001);
        assertEquals(48.3, bounded.get(0).getJSONArray(1).optDouble(1), 0.000001);
    }
    @Test public void preservePreCorrectedSegmentsWithoutRehydratingRemovedParts() throws Exception {
        // Inputs are post-removal fragments, not the original journey line.
        List<JSONArray> fragments = OverseasMatchedGeometry.outsideReferenceFragments(
                Arrays.asList(line(2.1, 48.2, 2.2, 48.3),
                              line(2.4, 48.4, 2.5, 48.5)), 10, 12);
        assertEquals(2, fragments.size());
        assertEquals(2.4, fragments.get(1).getJSONArray(0).getDouble(0), 0.0001);
    }

    @Test public void calaisInsideIndexBoundsStillCountsWithoutUkRoadReference() throws Exception {
        // Calais sits within the UK reference rectangle, but is not in the UK.
        List<JSONArray> result = OverseasMatchedGeometry.unsupportedFragments(
                Arrays.asList(line(1.83, 50.95, 1.85, 50.96)), 10, 50,
                (longitude, latitude) -> false);
        assertEquals(1, result.size());
        assertEquals(2, result.get(0).length());
    }

    @Test public void londonRoadReferenceSuppressesUnwantedParallelTrace() throws Exception {
        List<JSONArray> result = OverseasMatchedGeometry.unsupportedFragments(
                Arrays.asList(line(-0.12, 51.51, -0.115, 51.512)), 10, 50,
                (longitude, latitude) -> true);
        assertTrue(result.isEmpty());
    }

    @Test public void referenceFailureMustBeHeldNotDrawnAsForeign() {
        try {
            OverseasMatchedGeometry.unsupportedFragments(
                    Arrays.asList(line(1.83, 50.95, 1.85, 50.96)), 10, 50,
                    (longitude, latitude) -> { throw new java.io.IOException("reference unavailable"); });
            fail("Reference failures must propagate to the caller for held diagnostics");
        } catch (java.io.IOException expected) {
            // This is a hold, not verified international geometry.
        } catch (Exception other) {
            fail("Unexpected failure: " + other);
        }
    }

    @Test public void longSeaConnectorCannotBeRestoredAsRoad() throws Exception {
        assertTrue(OverseasMatchedGeometry.unsupportedFragments(
                Arrays.asList(line(1.3, 51.12, 1.84, 50.95)), 10, 50,
                (longitude, latitude) -> false).isEmpty());
    }

    @Test public void repeatedInternationalRouteHasSameIdentityInEitherDirection() {
        JSONArray forward = line(2.31, 48.81, 2.32, 48.82, 2.33, 48.83);
        JSONArray reverse = line(2.33, 48.83, 2.32, 48.82, 2.31, 48.81);
        JSONArray otherStreet = line(2.31, 48.81, 2.322, 48.821, 2.33, 48.83);
        assertEquals(OverseasMatchedGeometry.displayIdentity(forward),
                OverseasMatchedGeometry.displayIdentity(reverse));
        assertNotEquals(OverseasMatchedGeometry.displayIdentity(forward),
                OverseasMatchedGeometry.displayIdentity(otherStreet));
    }

    @Test public void geometryBudgetClippingIsExplicit() throws Exception {
        boolean[] truncated = {false};
        OverseasMatchedGeometry.unsupportedFragments(
                Arrays.asList(line(2.1, 48.1, 2.11, 48.11, 2.12, 48.12)), 10, 2,
                (longitude, latitude) -> false, truncated);
        assertTrue(truncated[0]);
    }

    private static OverseasContinuation pack(List<JSONArray> lines, int fragments, int points,
            OverseasMatchedGeometry.ReferenceProximity reference) throws Exception {
        List<JSONArray> prefix = OverseasMatchedGeometry.unsupportedFragments(lines, fragments, points, reference);
        org.json.JSONObject row = new org.json.JSONObject();
        OverseasContinuation.encode(row, lines, prefix, reference);
        return OverseasContinuation.decode("source", row.optString("continuation", null), OverseasContinuation.TOTAL);
    }

    @Test public void pointBudgetRetainsExactEndpointAndDoesNotDuplicatePrefix() throws Exception {
        JSONArray route = new JSONArray();
        for (int i = 0; i < 5248; i++) route.put(point(2 + i * .0001, 48));
        OverseasContinuation tail = pack(Arrays.asList(route), 48, 350, (x,y) -> false);
        assertEquals(5248 - 350, tail.size());
        double y = .5 - MapRenderGeometry.y(48) / (2 * Math.PI * 6378137);
        assertNotNull(tail.nearest((182 + .5247) / 360, y, 1e-9));
        assertNotNull(tail.nearest((182 + .0349) / 360, y, 1e-9));
        assertNull(tail.nearest(182.01 / 360, y, 1e-9));
    }

    @Test public void fragmentLimitNeverBridgesGapsOrTakesUkOrSeaLegs() throws Exception {
        List<JSONArray> lines = Arrays.asList(line(2,50,2.01,50), line(2.02,50,2.03,50),
                line(2.05,50,2.06,50,2.07,50,2.08,50), line(1,51,2,51));
        OverseasContinuation tail = pack(lines, 1, 350, (x,y) -> x > 2.06 && x < 2.07);
        assertEquals(3, tail.size());
        double y = .5 - MapRenderGeometry.y(50) / (2 * Math.PI * 6378137);
        for (double x : new double[]{2.015,2.04,2.065})
            assertNull(tail.nearest((x+180)/360, y, 1e-9));
    }

    @Test public void overflowIsHeldAndNeverExceedsMapBudget() throws Exception {
        JSONArray route = new JSONArray();
        for (int i = 0; i < OverseasContinuation.PER_SOURCE + 3; i++)
            route.put(point(2 + i * .00001, 48));
        assertNull(pack(Arrays.asList(route), 48, 2, (x,y) -> false));
        assertNull(OverseasContinuation.decode("source",
                java.util.Base64.getEncoder().encodeToString(new byte[32]), 0));
        assertNull(OverseasContinuation.decode("source", "invalid!", 12));
    }
}
