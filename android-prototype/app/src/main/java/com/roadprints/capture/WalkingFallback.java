package com.roadprints.capture;

import org.json.JSONArray;
import org.json.JSONObject;

/** Keep corrected recorded walking evidence distinct from matched coverage. */
final class WalkingFallback {
    private WalkingFallback() {}
    static boolean exhausted(MatchFailure failure) {
        return failure.status==503 && failure.retryAfterSeconds==0 &&
                String.valueOf(failure.getMessage()).toLowerCase(java.util.Locale.ROOT)
                        .contains("walking search work limit reached");
    }

    static void retain(JSONObject stored, WalkingJourneyPreparation.Prepared walk) throws Exception {
        if(walk==null || !walk.validated || walk.details.optInt("vehicle_tail_points")<=0
                || walk.points.length()<2 || !Double.isFinite(walk.distance) || walk.distance<=0
                || stored.has("journey_corrections") || stored.has("processing_result")
                || !"walking".equals(stored.optString("mode"))) return;
        JSONArray coordinates=new JSONArray();
        for(int i=0;i<walk.points.length();i++){
            JSONObject p=walk.points.getJSONObject(i);
            coordinates.put(new JSONArray().put(p.getDouble("lng")).put(p.getDouble("lat")));
        }
        if(!stored.has("pre_trim_walk")) {
            stored.put("pre_trim_walk",new JSONObject().put("distance",stored.optDouble("distance_meters",0))
                    .put("source",stored.optString("distance_source","validated_gps")));
        }
        stored.put("recorded_walk_coordinates",coordinates)
                .put("distance_meters",walk.distance).put("distance_source","validated_walk_before_vehicle");
    }
    static void clear(JSONObject journey) throws org.json.JSONException {
        JSONObject prior=journey.optJSONObject("pre_trim_walk");
        if(prior!=null && "validated_walk_before_vehicle".equals(journey.optString("distance_source")))
            journey.put("distance_meters",prior.getDouble("distance")).put("distance_source",prior.getString("source"));
        journey.remove("pre_trim_walk");
        journey.remove("recorded_walk_coordinates");
    }
}
