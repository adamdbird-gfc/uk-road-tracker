package com.roadprints.capture;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class MapScanDeadlineTest {
    @Test public void lateProgressAtOwnerCutoffEarnsAnotherWindow() {
        MapScanDeadline d = new MapScanDeadline();
        d.record(1450, 119000, false);
        assertEquals(60000, d.nextDelay(0, 120000));
        d.record(1599, 142495, false);
        d.record(1699, 174888, false);
        d.record(1715, 178811, false);
        assertEquals(60000, d.nextDelay(0, 180001));
        d.record(1802, 219000, true);
        assertEquals(39000, d.nextDelay(0, 240000));
        assertEquals(0, d.nextDelay(0, 279000));
    }

    @Test public void repeatedNotificationsCannotHideAStall() {
        MapScanDeadline d = new MapScanDeadline();
        assertEquals(0, d.nextDelay(0, 120000));
        d.record(50, 119000, false);
        assertEquals(60000, d.nextDelay(0, 120000));
        d.record(50, 179999, false);
        d.record(49, 179999, false);
        assertEquals(0, d.nextDelay(0, 180000));
        d.record(51, 181000, false);
        assertEquals(0, d.nextDelay(0, 240000));
    }

    @Test public void finishingJustBeforeTimerGetsOnlyRemainingAssemblyTime() {
        MapScanDeadline d = new MapScanDeadline();
        d.record(1800, 119999, true);
        assertEquals(59999, d.nextDelay(0, 120000));
        d.record(1801, 179000, true);
        assertEquals(0, d.nextDelay(0, 179999));
        assertEquals(1800, d.completed());
    }

    @Test public void advancingWorkHasAbsoluteCeilingAndNoCrossRequestGrace() {
        MapScanDeadline d = new MapScanDeadline();
        d.record(30, 599000, false);
        assertEquals(1000, d.nextDelay(0, 599000));
        d.record(31, 600000, false);
        assertEquals(0, d.nextDelay(0, 600000));
        assertEquals(0, new MapScanDeadline().nextDelay(480000, 600000));
    }

    @Test public void preserveFootSpansLocalIntervalsAndSource() throws Exception {
        JSONArray local = new JSONArray().put(17);
        JSONArray major = new JSONArray().put(99);
        JSONObject original = new JSONObject().put("majorSpans", major).put("majorIntervals", 1)
                .put("spans", local).put("majorOrOtherMm", 1234).put("unresolvedMm", 222);
        JSONObject driving = CompactJourneyCache.storageRow(original, true);
        assertFalse(driving.has("majorSpans"));
        assertFalse(driving.has("majorIntervals"));
        assertSame(local, driving.getJSONArray("spans"));
        assertEquals(1234, driving.getLong("majorOrOtherMm"));
        assertEquals(222, driving.getLong("unresolvedMm"));
        assertSame(original, CompactJourneyCache.storageRow(original, false));
        assertSame(major, original.getJSONArray("majorSpans"));
        JSONObject hold = new JSONObject().put("heldReason", "interval_limit");
        assertSame(hold, CompactJourneyCache.storageRow(hold, true));
    }
}
