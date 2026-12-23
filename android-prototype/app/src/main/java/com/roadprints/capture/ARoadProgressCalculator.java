package com.roadprints.capture;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Canonical coverage for the discovered A roads, using the POC v5 references. */
final class ARoadProgressCalculator {
    private static long spatialKey(long x,long y){return (x<<32)^(y&0xffffffffL);}
    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double MATCH_RADIUS_M = 100.0;
    private static final double GRID_M = 250.0;
    private static final double SAMPLE_M = 100.0;
    // The source geometry for A2 includes overlapping/connector ways. Use the
    // published London–Dover route length instead of the raw way-length sum.
    private static final Map<String, Double> VERIFIED_LENGTH_KM = new HashMap<>();
    static { VERIFIED_LENGTH_KM.put("A2", 115.79); }

    /** Covered canonical reference anchors are non-negative integer IDs.
     * A bit set retains one bit per anchor instead of a boxed Integer and a
     * HashMap entry per hit. Keep Set<Integer> semantics for attribution,
     * serialization and all existing callers; road geometry is unchanged. */
    static final class CompactAnchorSet extends java.util.AbstractSet<Integer> {
        private final java.util.BitSet bits = new java.util.BitSet();

        @Override public boolean add(Integer value) {
            if (value == null) throw new NullPointerException("canonical anchor");
            if (value < 0) throw new IllegalArgumentException("Negative canonical anchor");
            boolean present = bits.get(value);
            bits.set(value);
            return !present;
        }

        @Override public boolean contains(Object value) {
            return value instanceof Integer index && index >= 0 && bits.get(index);
        }

        @Override public boolean remove(Object value) {
            if (!(value instanceof Integer index) || index < 0 || !bits.get(index)) return false;
            bits.clear(index);
            return true;
        }

        @Override public int size() { return bits.cardinality(); }
        @Override public boolean isEmpty() { return bits.isEmpty(); }
        @Override public void clear() { bits.clear(); }

        @Override public java.util.Iterator<Integer> iterator() {
            return new java.util.Iterator<>() {
                private int next = bits.nextSetBit(0);
                private int previous = -1;

                @Override public boolean hasNext() { return next >= 0; }

                @Override public Integer next() {
                    if (next < 0) throw new java.util.NoSuchElementException();
                    previous = next;
                    next = bits.nextSetBit(previous + 1);
                    return previous;
                }

                @Override public void remove() {
                    if (previous < 0) throw new IllegalStateException();
                    bits.clear(previous);
                    previous = -1;
                }
            };
        }
    }

    static final class Road {
        final String id, ref, region;
        final Map<Integer,Map<Integer,List<double[]>>> classified = new HashMap<>();
        final Set<String> journeyIds = new HashSet<>();
        // Lower endpoint ID of witnessed two-anchor spans, separate until union.
        final Set<Integer> traversed = new java.util.TreeSet<>();
        double excessKm;
        Set<Integer> previousCoverage;
        final Set<Integer> covered = new CompactAnchorSet();
        final List<JSONArray> coveredMapSections = new ArrayList<>();
        final List<JSONArray> incompleteMapSections = new ArrayList<>();
        final List<Anchor> anchors = Collections.emptyList();
        int referenceSections;
        final android.util.LongSparseArray<List<Anchor>> grid = new android.util.LongSparseArray<>();
        double matchedMetres, totalKm;
        boolean referenceAvailable;
        Road(String id, String ref, String region) { this.id=id; this.ref=ref; this.region=region; }
        double percent() { return referenceAvailable && referenceSections>0 ? Math.max(0,covered.size()*100.0/referenceSections-(totalKm>0?excessKm*100.0/totalKm:0)) : Double.NaN; }
        double uniqueKm() { return referenceAvailable ? totalKm * percent()/100.0 : 0; }
    }
    static final class Summary {
        final List<Road> roads;
        final List<String> missing;
        double matchedMetres;
        Summary(List<Road> roads,List<String> missing) { this.roads=roads;this.missing=missing; }
        double totalKm() { double total=0; for(Road r:roads) total+=r.uniqueKm(); return total; }
        double referenceKm() { double total=0; for(Road r:roads) if(r.referenceAvailable) total+=r.totalKm; return total; }
        double percent() { return referenceKm()>0?Math.min(100,totalKm()*100/referenceKm()):0; }
    }
    static final class Anchor {
        Anchor sharedSpan;
        List<Traversal> continuations;
        final int id; final double lng,lat,x,y; final int component;
        Anchor(int id,double lng,double lat,int component) { this.id=id;this.lng=lng;this.lat=lat;this.component=component;double[] xy=mercator(lng,lat);x=xy[0];y=xy[1]; }
    }
    // Both ends of a short component can lose the nearest-anchor tie to
    // earlier components. At forks the winning anchors alone say nothing
    // about the intervening arc. Keep its actual vertices for verification.
    private record Traversal(int start, List<double[]> shape, int direction) {}
    private final AssetManager assets;
    private final boolean includeMapSections;
    private Summary completedSummary;
    private Map<String,Road> roads=new TreeMap<>();
    private final Map<String,JSONObject> index=new HashMap<>();
    // Aggregates and cache validation retain only metadata. Spatial indexes are
    // needed for fresh matching, and are loaded one road at a time for map geometry.
    private static final int MAX_CACHED_ANCHORS = 16_384;
    private static final class Reference {
        PhysicalPaths physical;
        final Map<Integer,List<double[]>> vertices=new HashMap<>();
        final List<Anchor> anchors = new ArrayList<>();
        android.util.LongSparseArray<List<Anchor>> grid;
        double totalKm;
    }
    private static final class ReferenceInfo {
        final String signature;
        // Compact pre-329 rows without a possible endpoint transition stay valid.
        java.util.BitSet boundaries;
        final Map<Integer,Double> spanKm=new HashMap<>();
        boolean needsTraversal(JSONArray indices)throws Exception{
            if(boundaries==null)return false;
            for(int i=0;i<indices.length();i++)if(boundaries.get(indices.getInt(i)))return true;
            return false;
        }
        final int sections;
        final double totalKm;
        ReferenceInfo(String signature, int sections, double totalKm) {
            this.signature = signature;
            this.sections = sections;
            this.totalKm = totalKm;
        }
    }
    // These references are bundled assets. Share signatures and counts across scans
    // of the same assets without keeping any geometry or spatial indexes alive.
    private static final int MAX_SHARED_REFERENCES = 512;
    private record ReferenceKey(String id, String ref) {}
    private static final Map<ReferenceKey, ReferenceInfo> SHARED_INFO = new LinkedHashMap<>(16, .75f, true);
    private static WeakReference<AssetManager> sharedAssets = new WeakReference<>(null);

    private static synchronized ReferenceInfo sharedInfo(AssetManager assets, ReferenceKey key) {
        return sharedAssets.get() == assets ? SHARED_INFO.get(key) : null;
    }

    private static synchronized void rememberInfo(AssetManager assets, ReferenceKey key, ReferenceInfo info) {
        if (sharedAssets.get() != assets) {
            SHARED_INFO.clear();
            sharedAssets = new WeakReference<>(assets);
        }
        SHARED_INFO.put(key, info);
        if (SHARED_INFO.size() > MAX_SHARED_REFERENCES) {
            var oldest = SHARED_INFO.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }

    private static final ReferenceInfo MISSING = new ReferenceInfo("missing", 0, 0);
    private final LinkedHashMap<String, Reference> references = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, ReferenceInfo> referenceInfo = new HashMap<>();
    private int retainedAnchors;
    private int peakRetainedAnchors;
    private int referenceReads;
    // Identical matched geometry can recur on daily journeys. Retain only small
    // index arrays, keyed by geometry and canonical road, for this scan.
    private final LinkedHashMap<String, int[]> projectedFeatures = new LinkedHashMap<>(64, .75f, true);

    int peakRetainedAnchors() { return peakRetainedAnchors; }

    int referenceReads() { return referenceReads; }

    private ReferenceInfo info(Road road) {
        return info(road.id, road.ref);
    }

    private ReferenceInfo info(String id, String ref) {
        ReferenceInfo info = referenceInfo.get(id);
        if (info != null) return info;
        info = sharedInfo(assets, new ReferenceKey(id, ref));
        if (info == null) {
            Reference reference = readReference(id, ref);
            info = reference == null ? MISSING : describeReference(id, ref, reference);
        }
        referenceInfo.put(id, info);
        return info;
    }

    private void applyInfo(Road road) {
        ReferenceInfo info = info(road);
        road.referenceSections = info.sections;
        road.totalKm = info.totalKm;
        road.referenceAvailable = info != MISSING;
    }
    ARoadProgressCalculator(Context context) { this(context,true); }
    ARoadProgressCalculator(Context context, boolean includeMapSections) {
        this.assets=context.getApplicationContext().getAssets(); this.includeMapSections=includeMapSections; loadIndex();
    }

    void addJourney(JSONObject journey) { addJourney(journey, null); }

    void addJourney(JSONObject journey, Set<String> onlyRefs) {
        if(completedSummary!=null) throw new IllegalStateException("Coverage calculation is already finished");
        if (journey==null || !"complete".equals(journey.optString("processing_status",""))) return;
        String mode=journey.optString("mode","").toLowerCase(Locale.ROOT);
        if (!AcceptedRoadRoute.eligibleMode(mode)) return;
        JSONObject result=journey.optJSONObject("processing_result");
        JSONObject collection=result==null?null:result.optJSONObject("a_road_geojson");
        JSONArray features=collection==null?null:collection.optJSONArray("features");
        if (features==null) return;
        String jid=journey.optString("journey_id","");
        for(int i=0;i<features.length();i++) {
            JSONObject feature = JourneyCorrectionUtils.retainedRoadFeature(journey, features.optJSONObject(i));
            if(feature==null || !UkRoadScope.candidateFeature(feature)) continue;
            JSONObject props=feature.optJSONObject("properties"); if(props==null) continue;
            String ref=normalize(props.optString("road_ref",""));
            if(!ref.matches("A[0-9]+[A-Z]?")) continue;
            String region=props.optString("road_region","").toUpperCase(Locale.ROOT);
            if(!"NI".equals(region)) region=isNi(feature)?"NI":"GB";
            if (onlyRefs != null && !onlyRefs.contains(ref)) continue;
            String id=region+":"+ref;
            Road road=roads.get(id);
            if(road==null){road=new Road(id,ref,region);roads.put(id,road);}
            road.matchedMetres+=Math.max(0,props.optDouble("distance_m",0));
            if(!jid.isEmpty()) road.journeyIds.add(jid);
            JSONObject geometry=feature.optJSONObject("geometry");
            // Matched ways are often separate features. Only a shared vertex
            // in consecutive ways of this exact source chunk proves continuity.
            int chunk=props.optInt("chunk_index",-1);
            if(chunk>=0 && !journey.has("journey_corrections") && geometry!=null
                    && "LineString".equals(geometry.optString("type"))){
                JSONArray line=geometry.optJSONArray("coordinates");
                JSONArray joined=null;
                while(line!=null && line.length()>=2 && line.length()<=256 && i+1<features.length()){
                    JSONObject next=features.optJSONObject(i+1);
                    if(next==null || !UkRoadScope.candidateFeature(next))break;
                    JSONObject attrs=next.optJSONObject("properties"),shape=next.optJSONObject("geometry");
                    if(attrs==null || attrs.optInt("chunk_index",-1)!=chunk || shape==null
                            || !ref.equals(normalize(attrs.optString("road_ref")))
                            || !region.equalsIgnoreCase(attrs.optString("road_region"))
                            || !"LineString".equals(shape.optString("type")))break;
                    JSONArray part=shape.optJSONArray("coordinates");
                    if(part==null || part.length()<2 || line.length()+part.length()>257)break;
                    JSONArray end=line.optJSONArray(line.length()-1),start=part.optJSONArray(0);
                    if(end==null || start==null || end.optDouble(0)!=start.optDouble(0)
                            || end.optDouble(1)!=start.optDouble(1))break;
                    if(joined==null){
                        joined=new JSONArray();
                        for(int p=0;p<line.length();p++)joined.put(line.opt(p));
                    }
                    for(int p=1;p<part.length();p++)joined.put(part.opt(p));
                    line=joined;
                    road.matchedMetres+=Math.max(0,attrs.optDouble("distance_m",0));
                    i++;
                }
                if(joined!=null){
                    Reference source=reference(road);
                    if(source!=null){
                        prepareGrid(source);
                        matchLine(source,road,joined);
                    }
                    continue;
                }
            }
            addFeatureCoverage(road,geometry);
        }
    }

    private void addFeatureCoverage(Road road, JSONObject geometry) {
        if (geometry == null) return;
        // Cache only compact features. Large features still use the canonical matcher.
        JSONArray coordinates = geometry.optJSONArray("coordinates");
        String key = null;
        if ("LineString".equals(geometry.optString("type"))
                && coordinates != null && coordinates.length() <= 256) {
            key = road.id + ":" + NcnJson.hash(geometry.toString().getBytes(StandardCharsets.UTF_8));
            int[] cached = projectedFeatures.get(key);
            if (cached != null) {
                for (int index : cached) road.covered.add(index);
                return;
            }
        }
        Reference reference = reference(road);
        if (reference == null) return;
        if (key == null) {
            matchFeature(reference, road, geometry);
            return;
        }
        Road contribution = new Road(road.id, road.ref, road.region);
        matchFeature(reference, contribution, geometry);
        road.covered.addAll(contribution.covered);
        road.traversed.addAll(contribution.traversed);
        if (contribution.traversed.isEmpty() && contribution.covered.size() <= 256) {
            int[] indices = new int[contribution.covered.size()];
            int offset = 0;
            for (int index : contribution.covered) indices[offset++] = index;
            if (projectedFeatures.size() == 512) {
                java.util.Iterator<String> oldest = projectedFeatures.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
            projectedFeatures.put(key, indices);
        }
    }

    /** Compact, per-journey contribution; reference grids are shared within this worker. */
    JSONArray contribution(JSONObject journey) throws Exception {
        Map<String,Road> previous=roads;roads=new TreeMap<>();
        try {
            addJourney(journey);
            return encodeContributions();
        } finally {roads=previous;}
    }

    /** Same physical-evidence rules, but persist compact reference anchors per source. */
    JSONObject acceptedFootContribution(
            Map<LocalRoadNetwork.Edge, List<LocalRoadNetwork.Interval>> sections) throws Exception {
        Map<String, Road> previous = roads;
        roads = new TreeMap<>();
        try {
            int credited = addAcceptedFootSections("", sections);
            return new JSONObject().put("rows", encodeContributions()).put("sections", credited);
        } finally { roads = previous; }
    }

    private JSONArray encodeContributions() throws Exception {
            JSONArray rows=new JSONArray();
            for(Road road:roads.values()) {
                ReferenceInfo meta=info(road);
                String signature=meta.signature;
                JSONArray indices=new JSONArray();for(int index:road.covered)indices.put(index);
                if(meta.needsTraversal(indices))signature+="/spans2/shape2";
                JSONArray spans=new JSONArray();
                for(int start:road.traversed)spans.put(start);
                rows.put(new JSONObject().put("spans",spans).put("id",road.id).put("ref",road.ref).put("region",road.region)
                        .put("metres",road.matchedMetres).put("indices",indices).put("reference",signature));
            }
            return rows;
    }

    /** Validate every reference before merging anything, so a failed cache hit is atomic. */
    boolean accepts(JSONArray rows) throws Exception {
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.getJSONObject(i);
            String id = row.getString("id");
            String ref = row.getString("ref");
            row.getString("region"); // Required by the contribution merge.
            ReferenceInfo info = info(id, ref);
            int count = info.sections;
            JSONArray indices=row.getJSONArray("indices");
            for(int j=0;j<indices.length();j++)if(indices.getInt(j)<0||indices.getInt(j)>=count)return false;
            JSONArray spans=row.optJSONArray("spans");
            if(spans!=null)for(int j=0;j<spans.length();j++)if(!info.spanKm.containsKey(spans.getInt(j)))return false;
            String expected=info.signature+(info.needsTraversal(indices)?"/spans2/shape2":"");
            if (!expected.equals(row.getString("reference"))) return false;
        }
        return true;
    }

    // Accepted on-foot sections are attributed to a particular OSM physical
    // road before entering this calculator. Do not run their coordinates through
    // the ordinary 100m proximity matcher: a parallel carriageway could qualify.
    private static final double ACCEPTED_FOOT_RADIUS_M = 2.5;
    private static final double ACCEPTED_FOOT_HEADING_COS = .9;
    private static final int MAX_ACCEPTED_FOOT_REFERENCE_CELLS = 160;

    int compactFootBatches;
    boolean compactFoot;
    void releaseWorkingSet(){
        references.clear();
        retainedAnchors=0;
        projectedFeatures.clear();
    }
    int addAcceptedFootSections(String journeyId,
            Map<LocalRoadNetwork.Edge, List<LocalRoadNetwork.Interval>> sections) {
        if (completedSummary != null) throw new IllegalStateException("Coverage is finished");
        int credited = 0;
        for (var entry : sections.entrySet()) {
            checkInterrupted();
            LocalRoadNetwork.Edge edge = entry.getKey();
            if (edge.eligible || edge.mm <= 0 || edge.length <= 0) continue;
            // A street name or an unknown class cannot be converted to A-road
            // completion. The reference must explicitly identify the A road.
            String ref = normalize(edge.roadRef.isEmpty() ? edge.label : edge.roadRef);
            if (!ref.matches("A[0-9]+[A-Z]?")) continue;
            double lon = LocalRoadNetwork.ukLongitude(edge.a);
            double lat = LocalRoadNetwork.ukLatitude(edge.a);
            String region = lon < -5.3 && lat > 53.9 && lat < 55.6 ? "NI" : "GB";
            String id = region + ":" + ref;
            Road road = roads.get(id);
            if (road == null) road = new Road(id, ref, region);
            if(compactFoot && !references.containsKey(id))releaseWorkingSet();
            Reference reference = reference(road);
            if (reference == null) continue;
            if(!compactFoot)prepareGrid(reference);
            double matched = 0;
            for (LocalRoadNetwork.Interval span : entry.getValue()) {
                checkInterrupted();
                if (span.start() < 0 || span.end() > edge.mm || span.start() >= span.end())
                    continue;
                LocalRoadNetwork.Point a = edge.at(span.start() / (double) edge.mm);
                LocalRoadNetwork.Point b = edge.at(span.end() / (double) edge.mm);
                double[] start = mercator(LocalRoadNetwork.ukLongitude(a), LocalRoadNetwork.ukLatitude(a));
                double[] end = mercator(LocalRoadNetwork.ukLongitude(b), LocalRoadNetwork.ukLatitude(b));
                if (matchAcceptedFootReference(reference, road, start, end))
                    matched += (span.end() - span.start()) / 1000.0;
            }
            if (matched > 0) {
                roads.putIfAbsent(id, road);
                road.matchedMetres += matched;
                if (journeyId != null && !journeyId.isEmpty()) road.journeyIds.add(journeyId);
                credited++;
            }
        }
        return credited;
    }

    /** Reference-anchor sampling is a subset of exact OSM-identified intervals. */
    private static boolean matchAcceptedFootReference(Reference reference, Road road,
                                                      double[] start, double[] end) {
        double dx = end[0] - start[0], dy = end[1] - start[1], length2 = dx * dx + dy * dy;
        if (!Double.isFinite(length2) || length2 < 1 || length2 > 4_000_000) return false;
        long left = (long) Math.floor((Math.min(start[0], end[0]) - ACCEPTED_FOOT_RADIUS_M) / GRID_M);
        long right = (long) Math.floor((Math.max(start[0], end[0]) + ACCEPTED_FOOT_RADIUS_M) / GRID_M);
        long bottom = (long) Math.floor((Math.min(start[1], end[1]) - ACCEPTED_FOOT_RADIUS_M) / GRID_M);
        long top = (long) Math.floor((Math.max(start[1], end[1]) + ACCEPTED_FOOT_RADIUS_M) / GRID_M);
        if ((right - left + 1) * (top - bottom + 1) > MAX_ACCEPTED_FOOT_REFERENCE_CELLS)
            return false;
        int accepted = 0;
        boolean scan = reference.grid==null;
        if(scan){right=left;top=bottom;}
        for (long x = left; x <= right; x++) for (long y = bottom; y <= top; y++) {
            List<Anchor> anchors = scan ? reference.anchors : reference.grid.get(spatialKey(x, y));
            if (anchors == null) continue;
            for (Anchor anchor : anchors) {
                double projection = ((anchor.x - start[0]) * dx + (anchor.y - start[1]) * dy) / length2;
                if (projection < 0 || projection > 1) continue;
                double perpendicular = Math.abs(dx * (anchor.y - start[1]) -
                        dy * (anchor.x - start[0])) / Math.sqrt(length2);
                if (perpendicular > ACCEPTED_FOOT_RADIUS_M
                        || !alignedWithReference(reference, anchor, dx, dy, length2))
                    continue;
                road.covered.add(anchor.id);
                accepted++;
            }
        }
        return accepted > 0;
    }

    private static boolean alignedWithReference(Reference reference, Anchor anchor,
                                                double dx, double dy, double length2) {
        int id = anchor.id;
        for (int neighborId : new int[]{id - 1, id + 1}) {
            if (neighborId < 0 || neighborId >= reference.anchors.size()) continue;
            Anchor neighbor = reference.anchors.get(neighborId);
            if (neighbor.component != anchor.component) continue;
            double rx = neighbor.x - anchor.x, ry = neighbor.y - anchor.y;
            double referenceLength2 = rx * rx + ry * ry;
            if (referenceLength2 < 1 || referenceLength2 > 250 * 250) continue;
            if (Math.abs((dx * rx + dy * ry) /
                    Math.sqrt(length2 * referenceLength2)) >= ACCEPTED_FOOT_HEADING_COS)
                return true;
        }
        return false;
    }

    void addContribution(String journeyId,JSONArray rows) throws Exception {
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.getJSONObject(i);String id=row.getString("id");
            Road road=roads.get(id);
            if(road==null){road=new Road(id,row.getString("ref"),row.getString("region"));roads.put(id,road);}
            applyInfo(road);
            JSONArray spans=row.optJSONArray("spans");
            if(spans!=null)for(int j=0;j<spans.length();j++)road.traversed.add(spans.getInt(j));
            road.matchedMetres+=row.getDouble("metres");
            if(!journeyId.isEmpty())road.journeyIds.add(journeyId);
            JSONArray indices=row.getJSONArray("indices");for(int j=0;j<indices.length();j++)road.covered.add(indices.getInt(j));
        }
    }
    /** Uses the same canonical edge coverage rule as the Progress map. */
    Map<String, List<JSONArray>> newlyCoveredSections(Map<String, Set<Integer>> previous) {
        Map<String, List<JSONArray>> result = new TreeMap<>();
        for (Road road : roads.values()) {
            Set<Integer> before = previous.getOrDefault(road.id, java.util.Collections.emptySet());
            List<JSONArray> lines = new ArrayList<>();
            Road detail=new Road(road.id,road.ref,road.region);
            detail.covered.addAll(road.covered);
            detail.traversed.addAll(road.traversed);
            detail.previousCoverage=before;
            if (populateMapSections(detail)) lines.addAll(detail.coveredMapSections);
            if (!lines.isEmpty()) result.put(road.id, lines);
        }
        return result;
    }

    boolean hasClassified(int number){return index.containsKey("GB:A"+number);}

    // Display union only. Physical accounting remains with the source ledger.
    void addClassified(int number,int path,int edge,double lo,double hi,Set<String> journeys){
        String ref="A"+number,id="GB:"+ref;
        Road road=roads.computeIfAbsent(id,key->new Road(key,ref,"GB"));
        road.journeyIds.addAll(journeys);
        road.classified.computeIfAbsent(path,key->new HashMap<>())
            .computeIfAbsent(edge,key->new ArrayList<>()).add(new double[]{lo,hi});
    }

    boolean populateMapSections(Road road) {
        road.coveredMapSections.clear();
        road.incompleteMapSections.clear();
        if(readReference(road.id,road.ref,road)!=null)return true;
        road.coveredMapSections.clear();
        road.incompleteMapSections.clear();
        return false;
    }

    Summary finish() {
        if(completedSummary!=null) return completedSummary;
        List<String> missing=new ArrayList<>();
        for(Road road:roads.values()) {
            checkInterrupted();
            applyInfo(road);
            // Keep 327 anchor estimates for old coverage. An already green edge
            // gains nothing. Bound each newly green edge by its supported chord.
            if(road.referenceAvailable && !road.traversed.isEmpty()){
                ReferenceInfo meta=info(road);
                for(int i:road.traversed){
                    Double length=meta.spanKm.get(i);
                    if(length==null || road.covered.contains(i)||road.covered.contains(i+1))continue;
                    road.covered.add(i);
                    road.covered.add(i+1);
                    road.excessKm+=Math.max(0,2*road.totalKm/road.referenceSections-length);
                }
            }
            if (!road.referenceAvailable) missing.add(road.id);
            else if(includeMapSections) populateMapSections(road);
        }
        List<Road> sorted=new ArrayList<>(roads.values());
        sorted.sort((a,b)->Double.compare(b.matchedMetres,a.matchedMetres));
        Summary result=new Summary(sorted,missing);
        for(Road road:sorted) result.matchedMetres+=road.matchedMetres;
        projectedFeatures.clear();
        references.clear();
        referenceInfo.clear();
        retainedAnchors = 0;
        if (includeMapSections) index.clear();
        completedSummary=result;
        return result;
    }
    private void loadIndex() {
        try(InputStream in=assets.open("index.json");
            BufferedReader reader=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8))) {
            StringBuilder s=new StringBuilder();String line;while((line=reader.readLine())!=null)s.append(line);
            JSONObject root=new JSONObject(s.toString()).optJSONObject("roads"); if(root==null)return;
            java.util.Iterator<String> it=root.keys();while(it.hasNext()){String key=it.next();index.put(key,root.optJSONObject(key));}
        } catch(Exception ignored) { }
    }
    private Reference reference(Road road) {
        if (referenceInfo.get(road.id) == MISSING) return null;
        Reference reference = references.get(road.id);
        if (reference != null) return reference;
        reference = readReference(road);
        if (reference == null) {
            referenceInfo.putIfAbsent(road.id, MISSING);
            return null;
        }
        if (!referenceInfo.containsKey(road.id)) {
            referenceInfo.put(road.id, describeReference(road.id, road.ref, reference));
        }
        int count = reference.anchors.size();
        if (count <= MAX_CACHED_ANCHORS) {
            while (retainedAnchors + count > MAX_CACHED_ANCHORS) {
                java.util.Iterator<Reference> oldest = references.values().iterator();
                retainedAnchors -= oldest.next().anchors.size();
                oldest.remove();
            }
            references.put(road.id, reference);
            retainedAnchors += count;
            peakRetainedAnchors = Math.max(peakRetainedAnchors, retainedAnchors);
        }
        return reference;
    }

    private ReferenceInfo describeReference(String id, String ref, Reference reference) {
        // Keep the signature format used by existing compact rows.
        StringBuilder text = new StringBuilder().append(reference.totalKm).append('|');
        for (Anchor point : reference.anchors) {
            text.append(point.lng).append(',').append(point.lat).append(',')
                    .append(point.component).append(';');
        }
        ReferenceInfo info = new ReferenceInfo(
                NcnJson.hash(text.toString().getBytes(StandardCharsets.UTF_8)),
                reference.anchors.size(), reference.totalKm);
        for(Anchor point:reference.anchors)if(point.continuations!=null){
            if(info.boundaries==null)info.boundaries=new java.util.BitSet();
            info.boundaries.set(point.id);
            for(Traversal t:point.continuations){
                Anchor a=reference.anchors.get(t.start),b=reference.anchors.get(t.start+1);
                info.spanKm.put(t.start,distance(a.lng,a.lat,b.lng,b.lat)/1000);
            }
        }
        for(Anchor point:reference.anchors)if(point.sharedSpan!=null){
            if(info.boundaries==null)info.boundaries=new java.util.BitSet();
            info.boundaries.set(point.id);
            Anchor start=point.sharedSpan;
            if(start.id+1<reference.anchors.size()){
                Anchor end=reference.anchors.get(start.id+1);
                if(start.component==end.component)
                    info.spanKm.put(start.id,distance(start.lng,start.lat,end.lng,end.lat)/1000);
            }
        }
        rememberInfo(assets, new ReferenceKey(id, ref), info);
        return info;
    }

    private Reference readReference(Road road) {
        return readReference(road.id, road.ref);
    }

    private Reference readReference(String id, String ref) {
        return readReference(id,ref,null);
    }
    private Reference readReference(String id,String ref,Road display){
        JSONObject entry = index.get(id);
        String file = entry == null ? null : entry.optString("file", null);
        if (file == null) return null;
        referenceReads++;
        Reference reference = new Reference();
        double totalKm = entry.optDouble("total_km", 0);
        try (InputStream in = assets.open(file);
             JsonReader reader = new JsonReader(new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8)))) {
            reader.beginObject();
            while (reader.hasNext()) {
                checkInterrupted();
                String field = reader.nextName();
                if ("paths".equals(field) && reader.peek() == JsonToken.BEGIN_ARRAY) {
                    if(display!=null)reference.physical=new PhysicalPaths(assets,display);
                    reader.beginArray();
                    int component = 0;
                    Map<Long,Anchor> endpoints=new HashMap<>();
                    while (reader.hasNext()) {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            // Accounting anchors are 100 m apart. Keep one original component
                            // at a time so both colours follow its bends without indexing it.
                            int start=reference.anchors.size();
                            reference.vertices.put(component,new ArrayList<>());
                            boolean valid=sampleReferencePath(reference,reader,component);
                            if(display!=null){
                                if(valid) classifiedPath(display,reference,reference.anchors.get(start));
                            }else if(valid){
                                indexTraversal(reference,start,component,endpoints);
                            }
                            reference.vertices.remove(component);
                            if(valid)component++;
                        } else reader.skipValue();
                    }
                    reader.endArray();
                } else if ("total_km".equals(field) && reader.peek() == JsonToken.NUMBER) {
                    totalKm = reader.nextDouble();
                } else reader.skipValue();
            }
            reader.endObject();
        } catch (java.util.concurrent.CancellationException stopped) {
            throw stopped;
        } catch (Exception invalid) {
            return null;
        }
        if(display==null)indexSharedSpans(reference.anchors);
        reference.totalKm = VERIFIED_LENGTH_KM.getOrDefault(ref, totalKm);
        return reference.anchors.isEmpty() || reference.totalKm <= 0 ? null : reference;
    }

    private boolean sampleReferencePath(Reference reference, JsonReader reader, int component)
            throws java.io.IOException {
        reader.beginArray();
        int points = 0;
        double previousLon = 0, previousLat = 0, carry = 0;
        while (reader.hasNext()) {
            checkInterrupted();
            if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                reader.skipValue();
                continue;
            }
            reader.beginArray();
            double lon = readCoordinate(reader), lat = readCoordinate(reader);
            while (reader.hasNext()) reader.skipValue();
            reader.endArray();
            if (!Double.isFinite(lon) || !Double.isFinite(lat)) continue;
            List<double[]> raw=reference.vertices.get(component);
            if(raw!=null && (reference.physical!=null || points<=128))raw.add(new double[]{lon,lat});
            if (++points == 2) addAnchor(reference, previousLon, previousLat, component);
            if (points >= 2) {
                double metres = distance(previousLon, previousLat, lon, lat);
                if (Double.isFinite(metres) && metres > 0) {
                    for (double along = SAMPLE_M - carry; along <= metres + .000001; along += SAMPLE_M) {
                        checkInterrupted();
                        double fraction = along / metres;
                        addAnchor(reference, previousLon + (lon - previousLon) * fraction,
                                previousLat + (lat - previousLat) * fraction, component);
                    }
                    carry = (carry + metres) % SAMPLE_M;
                }
            }
            previousLon = lon;
            previousLat = lat;
        }
        reader.endArray();
        if (points < 2) return false;
        Anchor tail = reference.anchors.get(reference.anchors.size() - 1);
        if (distance(tail.lng, tail.lat, previousLon, previousLat) > 2) {
            addAnchor(reference, previousLon, previousLat, component);
        }
        return true;
    }

    private static double readCoordinate(JsonReader reader) throws java.io.IOException {
        if (!reader.hasNext()) return Double.NaN;
        if (reader.peek() == JsonToken.NUMBER || reader.peek() == JsonToken.STRING) {
            try { return Double.parseDouble(reader.nextString()); }
            catch (NumberFormatException invalid) { return Double.NaN; }
        }
        reader.skipValue();
        return Double.NaN;
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
    }

    private void addAnchor(Reference reference, double lon, double lat, int component) {
        reference.anchors.add(new Anchor(reference.anchors.size(), lon, lat, component));
    }

    private void prepareGrid(Reference reference) {
        if (reference.grid != null) return;
        android.util.LongSparseArray<List<Anchor>> grid = new android.util.LongSparseArray<>();
        for (Anchor anchor : reference.anchors) {
            checkInterrupted();
            long key = spatialKey((long)Math.floor(anchor.x / GRID_M), (long)Math.floor(anchor.y / GRID_M));
            List<Anchor> bucket = grid.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                grid.put(key, bucket);
            }
            bucket.add(anchor);
        }
        reference.grid = grid;
    }
    private void matchFeature(Reference reference, Road road,JSONObject geometry){
        if(geometry==null)return;JSONArray coords=geometry.optJSONArray("coordinates");if(coords==null)return;
        prepareGrid(reference);
        String type=geometry.optString("type","");
        if("LineString".equals(type))matchLine(reference, road,coords);
        else if("MultiLineString".equals(type))for(int i=0;i<coords.length();i++){JSONArray line=coords.optJSONArray(i);if(line!=null)matchLine(reference, road,line);}
    }
    // Separate path IDs can share a boundary. Nearest wins ties in asset order,
    // so a whole two-anchor path may be invisible from either direction.
    static void indexSharedSpans(List<Anchor> points) {
        Map<Long,Anchor> first = new HashMap<>();
        for (int i=0;i<points.size();i++) {
            Anchor p=points.get(i);
            if(i>0 && i+1<points.size() && points.get(i-1).component==p.component
                    && points.get(i+1).component==p.component)continue;
            long key=spatialKey(Math.round(p.lng*1e7), Math.round(p.lat*1e7));
            Anchor old=first.putIfAbsent(key,p);
            if(old!=null) {
                if(old.sharedSpan==null) old.sharedSpan=p;
                else old.sharedSpan=old; // fork, never a unique continuation
            }
        }
        for(Anchor p:first.values()){
            Anchor t=p.sharedSpan;
            if(t==null)continue;
            int start=t.id;
            if(start>0 && points.get(start-1).component==t.component)start--;
            boolean pair=start+1<points.size() && points.get(start+1).component==t.component
                    && (start==0 || points.get(start-1).component!=t.component)
                    && (start+2==points.size() || points.get(start+2).component!=t.component);
            if(t==p || !pair || p.component==t.component || p.lng!=t.lng || p.lat!=t.lat){
                p.sharedSpan=null;
                continue;
            }
            Anchor end=points.get(start+(start==t.id?1:0));
            Anchor other=first.get(spatialKey(Math.round(end.lng*1e7),Math.round(end.lat*1e7)));
            if(other==null || other==end || other.sharedSpan!=end || other.component==p.component
                    || end.lng!=other.lng || end.lat!=other.lat)p.sharedSpan=null;
        }
    }

    // Require one continuous, aligned traversal of the complete reference span.
    // Walk outwards from the actual nearest-ID transition, never across features.
    static boolean crosses(JSONArray line,int pivot,Anchor a,Anchor b){
        double dx=b.x-a.x,dy=b.y-a.y,len=Math.hypot(dx,dy);
        if(!(len>0))return false;
        dx/=len;dy/=len;
        boolean entered=false,exited=false;
        for(int dir:new int[]{-1,1}){
            for(int i=dir<0?pivot:pivot+1;i>=1 && i<line.length();i+=dir){
                JSONArray p=line.optJSONArray(i-1),q=line.optJSONArray(i);
                if(p==null||q==null)return false;
                double[] x=mercator(p.optDouble(0,Double.NaN),p.optDouble(1,Double.NaN));
                double[] y=mercator(q.optDouble(0,Double.NaN),q.optDouble(1,Double.NaN));
                double u=(x[0]-a.x)*dx+(x[1]-a.y)*dy,v=(y[0]-a.x)*dx+(y[1]-a.y)*dy;
                double step=Math.hypot(y[0]-x[0],y[1]-x[1]);
                if(step==0)continue;
                if(!(v>u && v-u>=0.9*step) || v<0 || u>len)return false;
                double h=(x[1]-a.y)*dx-(x[0]-a.x)*dy;
                double slope=((y[1]-x[1])*dx-(y[0]-x[0])*dy)/(v-u);
                if(Math.max(Math.abs(h+slope*Math.max(0,-u)),Math.abs(h+slope*Math.min(0,len-v)))>ACCEPTED_FOOT_RADIUS_M)return false;
                entered|=u<=1e-7;
                exited|=v>=len-1e-7;
                if(dir<0?entered:exited)break;
            }
            if(exited&&entered)return true;
        }
        return false;
    }

    private static long endpointKey(Anchor p){
        return spatialKey(Math.round(p.lng*1e7),Math.round(p.lat*1e7));
    }

    private static void indexTraversal(Reference ref,int start,int component,Map<Long,Anchor> ends){
        Anchor a=ref.anchors.get(start),b=ref.anchors.get(ref.anchors.size()-1);
        Anchor left=ends.putIfAbsent(endpointKey(a),a),right=ends.putIfAbsent(endpointKey(b),b);
        List<double[]> shape=ref.vertices.get(component);
        if(b.id!=start+1 || left==null || right==null || left==right || shape.size()>128
                || a.lng!=left.lng || a.lat!=left.lat || b.lng!=right.lng || b.lat!=right.lat
                || Math.hypot(a.x-b.x,a.y-b.y)<6)return;
        double[] tail=shape.get(shape.size()-1);
        if(tail[0]!=b.lng || tail[1]!=b.lat)return;
        for(int i=0;i<shape.size();i++){
            double[] p=shape.get(i);
            shape.set(i,mercator(p[0],p[1]));
        }
        if(left.continuations==null)left.continuations=new ArrayList<>();
        if(right.continuations==null)right.continuations=new ArrayList<>();
        left.continuations.add(new Traversal(start,shape,1));
        right.continuations.add(new Traversal(start,shape,-1));
    }

    // Walk the two polylines at equal distance from the entry projection.
    // Check every vertex of BOTH lines. Between vertices the separation is
    // bounded by the larger endpoint error. Never infer a missing connector.
    static boolean follows(JSONArray line,int pivot,List<double[]> shape,int dir){
        int k=dir>0?0:shape.size()-1;
        double x=shape.get(k)[0],y=shape.get(k)[1],u=0,v=0;
        for(int i=pivot;i<line.length() && i-pivot<256;i++){
            JSONArray p=line.optJSONArray(i-1),q=line.optJSONArray(i);
            if(p==null || q==null)return false;
            double[] a=mercator(p.optDouble(0,Double.NaN),p.optDouble(1,Double.NaN));
            double[] b=mercator(q.optDouble(0,Double.NaN),q.optDouble(1,Double.NaN));
            double dx=b[0]-a[0],dy=b[1]-a[1],len=Math.hypot(dx,dy);
            if(!Double.isFinite(len))return false;
            if(len==0){if(i==pivot)return false;continue;}
            if(i==pivot){
                double f=((x-a[0])*dx+(y-a[1])*dy)/(len*len);
                // Six-decimal route coordinates can fall just inside the
                // seven-decimal catalogue endpoint (Mercator metres).
                if(f<0 && Math.hypot(x-a[0],y-a[1])<=0.16)f=0;
                if(f<0 || f>=1)return false;
                u=a[0]+f*dx;v=a[1]+f*dy;
                if(Math.hypot(x-u,y-v)>ACCEPTED_FOOT_RADIUS_M)return false;
            }
            while(true){
                double[] target=shape.get(k+dir);
                double ref=Math.hypot(target[0]-x,target[1]-y),src=Math.hypot(b[0]-u,b[1]-v);
                if(ref<=src){
                    u+=ref*dx/len;v+=ref*dy/len;x=target[0];y=target[1];k+=dir;
                }else{
                    x+=(target[0]-x)*src/ref;y+=(target[1]-y)*src/ref;u=b[0];v=b[1];
                }
                if(!(Math.hypot(x-u,y-v)<=ACCEPTED_FOOT_RADIUS_M))return false;
                if(k+dir<0 || k+dir>=shape.size())return true;
                if(src<=ref){
                    if(k+2*dir<0 || k+2*dir>=shape.size()){
                        double[] end=shape.get(k+dir);
                        if(Math.hypot(x-end[0],y-end[1])<=0.35
                                && Math.hypot(u-end[0],v-end[1])<=0.16)return true;
                    }
                    break;
                }
            }
        }
        return false;
    }

    private static boolean hasShape(Anchor point,int span){
        if(point.continuations!=null)for(Traversal t:point.continuations)if(t.start==span)return true;
        return false;
    }

    private void matchLine(Reference reference, Road road,JSONArray line){
        Anchor last=null;
        for(int i=1;i<line.length();i++){JSONArray a=line.optJSONArray(i-1),b=line.optJSONArray(i);if(a==null||b==null||a.length()<2||b.length()<2)continue;
            double lng1=a.optDouble(0,Double.NaN),lat1=a.optDouble(1,Double.NaN),lng2=b.optDouble(0,Double.NaN),lat2=b.optDouble(1,Double.NaN);
            double d=distance(lng1,lat1,lng2,lat2);if(!Double.isFinite(d)||d<=0)continue;int n=Math.max(1,(int)Math.ceil(d/25));
            for(int j=0;j<=n;j++){double f=j/(double)n;Anchor near=nearest(reference,lng1+(lng2-lng1)*f,lat1+(lat2-lat1)*f);if(near!=null){
                    road.covered.add(near.id);
                    if(near.continuations!=null && (j==0 || near!=last)){
                        for(Traversal t:near.continuations)
                            if(!road.traversed.contains(t.start) && follows(line,i,t.shape,t.direction))
                                road.traversed.add(t.start);
                    }
                    if(last!=null && last.component!=near.component && last.sharedSpan!=null
                            && near.sharedSpan!=null && last.sharedSpan.component==near.sharedSpan.component
                            && !hasShape(last,Math.min(last.sharedSpan.id,near.sharedSpan.id))
                            && crosses(line,i,last,near)){
                        road.traversed.add(Math.min(last.sharedSpan.id,near.sharedSpan.id));
                    }
                }
                last=near;
            }
        }
    }
    private Anchor nearest(Reference reference,double lng,double lat){double[] xy=mercator(lng,lat);Anchor best=null;double bd=MATCH_RADIUS_M;long gx=(long)Math.floor(xy[0]/GRID_M),gy=(long)Math.floor(xy[1]/GRID_M);
        for(long x=gx-1;x<=gx+1;x++)for(long y=gy-1;y<=gy+1;y++){List<Anchor> bucket=reference.grid.get(spatialKey(x,y));if(bucket==null)continue;for(Anchor a:bucket){double d=Math.hypot(xy[0]-a.x,xy[1]-a.y);if(d<bd){best=a;bd=d;}}}return best;}
    // Read-only per-road data. Catalogue distances still define all anchors,
    // cache keys and mileage. Both colours use the same piecewise transform.
    private static final class PhysicalPaths {
        private java.nio.ByteBuffer data;
        private static final int SIZE=56;
        int begin,end;
        PhysicalPaths(AssetManager assets,Road road) throws java.io.IOException {
            if(!"GB".equals(road.region))return;
            try(android.content.res.AssetFileDescriptor fd=assets.openFd("lab511/physical/"+road.ref+".bin");
                java.io.FileInputStream in=fd.createInputStream()){
                data=in.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_ONLY,fd.getStartOffset(),fd.getLength());
                if(4L+SIZE*(long)data.getInt(0)!=data.limit())throw new java.io.IOException("Physical index length");
            } catch(java.io.FileNotFoundException absent){data=null;}
        }
        int find(int path,int edge){
            if(data==null)return 0;
            int lo=0,hi=data.getInt(0);
            while(lo<hi){
                int m=(lo+hi)>>>1,at=4+SIZE*m;
                int p=data.getInt(at);
                if(p<path || p==path && data.getInt(at+4)<edge)lo=m+1;
                else hi=m;
            }
            return 4+SIZE*lo;
        }
        boolean has(int path){
            int at=find(path,1);
            return data!=null && at<data.limit() && data.getInt(at)==path;
        }
        void boundaries(int path,int edge,java.util.Set<Double> cuts){
            begin=find(path,edge);
            end=find(path,edge+1);
            for(int i=begin;i<end;i+=SIZE)cuts.add(data.getDouble(i+48));
        }
        JSONArray point(ARoadProgressCalculator owner,double[] a,double[] b,double t){
            for(int i=begin;i<end;i+=SIZE){
                double lo=data.getDouble(i+8),hi=data.getDouble(i+48);
                if(t>hi)continue;
                double f=Math.max(0,(t-lo)/(hi-lo));
                double x=data.getDouble(i+16),y=data.getDouble(i+24);
                try{return new JSONArray().put(x+f*(data.getDouble(i+32)-x)).put(y+f*(data.getDouble(i+40)-y));}
                catch(org.json.JSONException bad){throw new IllegalArgumentException(bad);}
            }
            return owner.interpolate(a,b,t);
        }
    }

    private JSONArray interpolate(double[] a,double[] b,double t){
        try{return new JSONArray().put(a[0]+t*(b[0]-a[0])).put(a[1]+t*(b[1]-a[1]));}
        catch(org.json.JSONException bad){throw new IllegalArgumentException(bad);}
    }

    // Split at accepted endpoints and anchor boundaries on the original
    // reference, including bends that are lost in a sampled chord.
    private void classifiedPath(Road road,Reference reference,Anchor first){
        List<double[]> points=reference.vertices.get(first.component);
        Map<Integer,List<double[]>> spans=road.classified.getOrDefault(first.component,Collections.emptyMap());
        double offset=0;
        JSONArray line=null;
        Boolean colour=null;
        for(int edge=1;edge<points.size();edge++){
            checkInterrupted();
            double[] a=points.get(edge-1),b=points.get(edge);
            double length=distance(a[0],a[1],b[0],b[1]);
            if(!(length>0))continue;
            List<double[]> ranges=spans.getOrDefault(edge,Collections.emptyList());
            java.util.TreeSet<Double> cuts=new java.util.TreeSet<>();
            cuts.add(1d);
            PhysicalPaths shape=reference.physical;
            shape.boundaries(first.component,edge,cuts);
            for(double[] r:ranges){cuts.add(r[0]);cuts.add(r[1]);}
            for(double pos=(Math.floor(offset/SAMPLE_M)+1)*SAMPLE_M;pos<offset+length;pos+=SAMPLE_M)
                cuts.add(Math.min(1,(pos-offset)/length));
            double lo=0;
            for(double hi:cuts){
                if(hi<=lo)continue;
                double mid=(lo+hi)/2;
                int j=first.id+(int)Math.floor((offset+mid*length)/SAMPLE_M);
                boolean green=j+1<reference.anchors.size()
                    && reference.anchors.get(j+1).component==first.component
                    && (road.covered.contains(j)||road.covered.contains(j+1));
                if(road.previousCoverage!=null){
                    green=j+1<reference.anchors.size() && (green || road.traversed.contains(j))
                            && !road.previousCoverage.contains(j) && !road.previousCoverage.contains(j+1);
                }
                for(double[] r:ranges)if(r[0]<=mid && mid<r[1]){green=true;break;}
                if(line==null || colour!=green){
                    addSection(road,line,colour);
                    line=new JSONArray().put(shape.point(this,a,b,lo));
                    colour=green;
                }
                line.put(shape.point(this,a,b,hi));
                lo=hi;
            }
            offset+=length;
        }
        addSection(road,line,colour);
    }

    private void addSection(Road road,JSONArray points,Boolean covered){
        if(points==null || points.length()<2 || (!covered && road.previousCoverage!=null))return;
        (covered?road.coveredMapSections:road.incompleteMapSections).add(RoadShape.detailed(points));
    }
    private static boolean isNi(JSONObject feature){JSONObject g=feature.optJSONObject("geometry");JSONArray c=g==null?null:g.optJSONArray("coordinates");if(c==null||c.length()==0)return false;JSONArray p=c.optJSONArray(0);if("MultiLineString".equals(g.optString("type"))){JSONArray line=c.optJSONArray(0);p=line==null?null:line.optJSONArray(0);}return p!=null&&p.length()>1&&p.optDouble(0)<-5.3&&p.optDouble(1)>53.9&&p.optDouble(1)<55.6;}
    private static String normalize(String s){return s==null?"":s.toUpperCase(Locale.ROOT).replaceAll("\\s+","");}
    private static String gridKey(double x,double y){return (long)Math.floor(x/GRID_M)+","+(long)Math.floor(y/GRID_M);}
    private static double[] mercator(double lng,double lat){double x=6378137*Math.toRadians(lng),y=6378137*Math.log(Math.tan(Math.PI/4+Math.toRadians(Math.max(-85,Math.min(85,lat)))/2));return new double[]{x,y};}
    private static double distance(double lng1,double lat1,double lng2,double lat2){double a=Math.toRadians(lat1),b=Math.toRadians(lat2),dl=Math.toRadians(lng2-lng1),dp=b-a;double h=Math.sin(dp/2)*Math.sin(dp/2)+Math.cos(a)*Math.cos(b)*Math.sin(dl/2)*Math.sin(dl/2);return 2*EARTH_RADIUS_M*Math.atan2(Math.sqrt(h),Math.sqrt(1-h));}
}



