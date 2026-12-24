package com.roadprints.capture;

import java.util.Locale;

/** Source labels describe the import, never a verified route or station event. */
final class TimelineTransport {
    private TimelineTransport() {}

    enum Rail {
        RAIL("rail", "Rail"), HEAVY("heavy_rail", "Heavy rail"),
        METRO("metro", "Metro / underground"), TRAM("tram", "Tram"),
        LIGHT("light_rail", "Light rail"), HERITAGE("heritage", "Heritage rail");

        final String key, label;
        Rail(String key, String label) { this.key = key; this.label = label; }
    }

    static Rail rail(String value) {
        if (value == null || value.length() > 256) return null;
        String key = value.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        if ("in_train".equals(key)) return Rail.HEAVY;
        if (key.startsWith("in_")) key = key.substring(3);
        return switch (key) {
            case "train", "rail", "railway" -> Rail.RAIL;
            case "heavy_rail", "national_rail" -> Rail.HEAVY;
            case "metro", "subway", "underground" -> Rail.METRO;
            case "tram", "streetcar" -> Rail.TRAM;
            case "light_rail" -> Rail.LIGHT;
            case "heritage_rail", "heritage_tram", "heritage_railway" -> Rail.HERITAGE;
            default -> null;
        };
    }

    record Import(String mode, String idMode) {}

    static Import classify(String value) {
        String legacy = legacyMode(value);
        // Even newly recognised labels must reproduce the old Timeline fingerprint.
        String idMode = ("unknown".equals(legacy) || "plane".equals(legacy)) ? "driving" : legacy;
        String mode = "unknown".equals(legacy) && rail(value) != null ? "train" : legacy;
        return new Import(mode, idMode);
    }

    private static String legacyMode(String value) {
        String mode = value.toUpperCase(Locale.UK);
        if (mode.contains("WALK") || mode.contains("RUN") || mode.contains("PEDESTRIAN")) return "walking";
        if (mode.contains("IN_PASSENGER_VEHICLE") || mode.contains("IN_VEHICLE") || mode.equals("DRIVING")) return "driving";
        if (mode.contains("CYCL") || mode.contains("BICYCLE") || mode.equals("BIKING")) return "cycling";
        if (mode.contains("BUS")) return "bus";
        if (mode.contains("RAIL") || mode.contains("TRAIN")
                || mode.contains("SUBWAY") || mode.contains("TRAM")) return "train";
        if (mode.contains("FERRY")) return "ferry";
        if (mode.contains("FLY") || mode.contains("AIRPLANE")
                || mode.contains("FLIGHT") || mode.contains("PLANE")) return "plane";
        return "unknown";
    }
}
