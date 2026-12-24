package com.roadprints.capture;

import org.junit.Test;
import static org.junit.Assert.*;

public class TimelineTransportTest {
    @Test public void subtypeAndFingerprintStayIndependent() {
        String[][] examples = {
            {"IN_TRAIN", "heavy_rail", "train"}, {"IN_RAIL", "rail", "train"},
            {"IN_LIGHT_RAIL", "light_rail", "train"}, {"IN_TRAM", "tram", "train"},
            {"IN_SUBWAY", "metro", "train"}, {"IN_METRO", "metro", "driving"},
            {"underground", "metro", "driving"}, {"IN_STREETCAR", "tram", "driving"},
            {"IN_HERITAGE_TRAM", "heritage", "train"}, {"light-rail", "light_rail", "train"}
        };
        for (String[] row : examples) {
            TimelineTransport.Import result = TimelineTransport.classify(row[0]);
            assertEquals("train", result.mode());
            assertEquals(row[2], result.idMode());
            assertEquals(row[1], TimelineTransport.rail(row[0]).key);
        }
    }

    @Test public void otherModesAndUnknownLabelsStaySeparate() {
        String[][] examples = {
            {"IN_PASSENGER_VEHICLE", "driving", "driving"}, {"FLYING", "plane", "driving"},
            {"WALKING", "walking", "walking"}, {"RUNNING", "walking", "walking"},
            {"CYCLING", "cycling", "cycling"}, {"IN_BUS", "bus", "bus"},
            {"IN_FERRY", "ferry", "ferry"}, {"HERITAGE", "unknown", "driving"},
            {"METRO_BUS", "bus", "bus"}, {"", "unknown", "driving"}
        };
        for (String[] row : examples) {
            TimelineTransport.Import result = TimelineTransport.classify(row[0]);
            assertEquals(row[1], result.mode());
            assertEquals(row[2], result.idMode());
            assertNull(TimelineTransport.rail(row[0]));
        }
    }
}
