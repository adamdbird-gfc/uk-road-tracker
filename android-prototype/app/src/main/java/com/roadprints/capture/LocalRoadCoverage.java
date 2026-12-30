package com.roadprints.capture;

import static com.roadprints.capture.LocalRoadNetwork.*;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Read-only journey attribution and disposable projection for the overview Map. */
final class LocalRoadCoverage implements AutoCloseable {
    private static final int MAX_INTERVALS_PER_JOURNEY = 4096;
    private static final int MAX_CONTRIBUTION_INTERVALS = 600_000;

    private final RoadReference reference;
    // Android's asset stream can delegate getChannel() to a different stream.
    // Retain the outer owner so its finalizer cannot close an active reference.
    private final java.io.FileInputStream referenceStream;
    private final CompactJourneyCache cache;
    private final Map<Edge, Map<String, int[]>> contributors = new LinkedHashMap<>();
    // Network-identified change journal: one pending entry per physical edge,
    // never one retained polyline per historical journey.
    private final java.util.LinkedHashSet<Edge> changedEdges = new java.util.LinkedHashSet<>();
    private static final int MAX_CHANGED_EDGES = 4_096;
    private boolean incrementalTracking;
    private boolean deltaOverflow;
    private long changeRevision;

    /** Opt-in only: ordinary map loads must not retain another edge index. */
    void enableIncrementalTracking() {
        incrementalTracking = true;
        deltaOverflow = false;
        changedEdges.clear();
    }

    boolean deltaOverflowed() { return deltaOverflow; }
    private int intervalCount;
    int reused, calculated, held;
    String cacheDiagnostics() {
        return " local_cache_writes=" + cache.writes + " local_cache_committed=" + cache.committedRows
                + " local_cache_oversize=" + cache.oversizedRows + " local_cache_failed=" + cache.writeFailures
                + " local_source_changed=" + cache.changedSources;
    }
    private final Map<String, Integer> failureCounts = new LinkedHashMap<>();

    private LocalRoadCoverage(RoadReference reference, CompactJourneyCache cache,
                              java.io.FileInputStream referenceStream) {
        this.reference = reference;
        this.referenceStream = referenceStream;
        this.cache = cache;
    }

    static LocalRoadCoverage open(Context context) {
        try {
            android.content.res.AssetFileDescriptor asset = context.getAssets().openFd(RoadReference.ASSET);
            java.io.FileInputStream stream = asset.createInputStream();
            try {
                RoadReference reference = new RoadReference(stream.getChannel(), asset.getStartOffset(),
                        asset.getDeclaredLength());
                return new LocalRoadCoverage(reference,
                        new CompactJourneyCache(context, RoadReference.ALGORITHM + "-" + reference.version), stream);
            } catch (Exception unavailable) {
                stream.close();
                throw unavailable;
            }
        } catch (Exception unavailable) {
            PerformanceDiagnostics.timing("map_local_road_reference_unavailable", 0,
                    "reason=" + failureSignature(unavailable));
            return null;
        }
    }

    record Prepared(Map<Edge, List<Interval>> spans, Map<Edge, List<Interval>> majorSpans,
                    JSONArray residual) {}
    int overBudget;
    long unresolvedMm, excludedMm, majorOrOtherMm;
    final Map<String, Integer> unresolvedLegReasons = new LinkedHashMap<>();
    final Map<String, Integer> footUnresolvedLegReasons = new LinkedHashMap<>();
    long footUnresolvedMm, footMajorOrOtherMm;
    int footMajorIntervals;
    int footResidualLines, footResidualHeldNear, footResidualHeldLong, footResidualTruncated;

    /** Reuse the already-open UK index; never decode a tile to classify a journey. */
    boolean hasUkReferenceTile(double longitude, double latitude) {
        return reference.hasIndexedTileAt(longitude, latitude);
    }

    String referenceVersion() { return reference.version; }

    RoadReference.Statistics referenceStatistics() {
        return reference.statistics();
    }

    static boolean needsAlignmentReview(JSONObject row) {
        if (row == null || !row.has("spans") || row.optInt("alignmentRevision") >= 2) return false;
        JSONObject reasons = row.optJSONObject("unresolvedLegs");
        return reasons == null ? row.optLong("unresolvedMm", 1) > 0 : reasons.optInt("competing_alignment") > 0;
    }

    // A deferred read must never reinstate a superseded projection.
    Prepared cachedFoot(File source,String token) throws Exception {
        if(!token.equals(JourneyStore.fileToken(source))) return null;
        JSONObject manifest=cache.page(source,token,"index");
        if(manifest!=null)return paged(source,token,true,manifest,new JSONObject[1]).coverage;
        JSONObject row=cache.getRoad(source, ignored -> null, true);
        return row==null || needsAlignmentReview(row) || !row.has("spans") ? null : decodePrepared(row,true);
    }

    private static Prepared decodePrepared(JSONObject row,boolean onFoot) throws Exception {
        JSONArray residual = row.getJSONArray("residual");
        Map<Edge, List<Interval>> result = new LinkedHashMap<>();
        JSONArray spans = row.getJSONArray("spans");
        int count = row.getInt("intervals");
        if (count < 0 || count > MAX_INTERVALS_PER_JOURNEY)
            throw new IllegalArgumentException("Invalid local-road interval count");
        int decodedCount = 0;
        for (int i = 0; i < spans.length(); i++) {
            JSONArray span = spans.getJSONArray(i);
            long way = span.getLong(0), from = span.getLong(1), to = span.getLong(2);
            Point a = RoadReference.point(span.getDouble(4), span.getDouble(5));
            Point b = RoadReference.point(span.getDouble(6), span.getDouble(7));
            Edge edge = new Edge(way, from, to, span.getString(3), a, b, 0, true,
                    span.getInt(8), -1, cachedRoadRef(span), cachedFootOnly(span));
            List<Interval> intervals = decodeCachedIntervals(span, edge.mm);
            if (result.put(edge, intervals) != null)
                throw new IllegalArgumentException("Duplicate cached local-road section");
            decodedCount += intervals.size();
        }
        if (decodedCount != count)
            throw new IllegalArgumentException("Invalid cached local-road interval total");
        JSONArray retainedMajor = onFoot ? row.optJSONArray("majorSpans") : null;
        int majorCount = onFoot ? row.optInt("majorIntervals", 0) : 0;
        if (majorCount < 0 || majorCount > MAX_INTERVALS_PER_JOURNEY
                || (retainedMajor == null && majorCount != 0))
            throw new IllegalArgumentException("Invalid major-road attribution count");
        Map<Edge, List<Interval>> majorResult = new LinkedHashMap<>();
        if (retainedMajor != null) {
            int validated = 0;
            for (int i = 0; i < retainedMajor.length(); i++) {
                JSONArray span = retainedMajor.getJSONArray(i);
                int sectionMm = span.getInt(8);
                long way = span.getLong(0), from = span.getLong(1), to = span.getLong(2);
                Edge edge = new Edge(way, from, to, span.getString(3),
                        RoadReference.point(span.getDouble(4), span.getDouble(5)),
                        RoadReference.point(span.getDouble(6), span.getDouble(7)),
                        0, false, sectionMm, -1, cachedRoadRef(span), cachedFootOnly(span));
                List<Interval> intervals = decodeCachedIntervals(span, sectionMm);
                if (majorResult.put(edge, intervals) != null)
                    throw new IllegalArgumentException("Duplicate accepted major-road section");
                validated += intervals.size();
            }
            if (validated != majorCount)
                throw new IllegalArgumentException("Invalid major-road interval total");
        }
        return new Prepared(result,majorResult,residual);
    }

    Prepared contribution(MapJourneyStore.Record record) {
        return contribution(record,null,"");
    }

    Prepared contribution(MapJourneyStore.Record record,FootReferenceResidual foot,String id) {
        if (!AcceptedRoadRoute.eligibleMode(record.header.optString("mode"))) return null;
        String phase = "read_or_compute";
        try {
            int hits = cache.hits;
            boolean onFoot = JourneyFilters.isFootMode(record.header.optString("mode"));
            JSONObject[] evidence={null};
            CompactJourneyCache.Reader read=file->readAcceptedContribution(reference,file,cache,evidence);
            JSONObject row = cache.getRoad(record.source,read,onFoot);
            if (row == null || !record.token.equals(JourneyStore.fileToken(record.source))) return null;
            boolean refreshedLegacyRow = false;
            // Rebuild ambiguous contributions once. Keep already resolved archive rows warm.
            if (needsAlignmentReview(row) || (onFoot && row.has("spans")
                    && (!row.has("unresolvedLegs") || !row.has("majorSpans")
                    || row.optInt("footResidualVersion", 0) < FootpathResidualGeometry.VERSION))) {
                cache.invalidate(record.source);
                refreshedLegacyRow = true;
                row = cache.getRoad(record.source, read, onFoot);
                if (row == null || !record.token.equals(JourneyStore.fileToken(record.source))) return null;
            }
            // Earlier builds incorrectly stored {} for a non-projectable route.
            // Reassess that legacy row once, then persist a typed hold marker.
            if (row.length() == 0) {
                cache.invalidate(record.source);
                refreshedLegacyRow = true;
                row = cache.getRoad(record.source, read, onFoot);
                if (row == null || !record.token.equals(JourneyStore.fileToken(record.source))) return null;
            }
            boolean reusedRow = cache.hits != hits && !refreshedLegacyRow;
            // A known, deterministic projection hold is itself a valid derived
            // result. Reuse it instead of repeatedly decoding thousands of
            // matched legs, but never grant road coverage for this source.
            String holdReason = row.optString("heldReason", "");
            Paged pages=null;
            if("interval_limit".equals(holdReason) || row.has("pageCount")){
                phase="resume_pages";
                JSONObject manifest=cache.page(record.source,record.token,"index");
                boolean resumed=manifest!=null;
                if(manifest==null)manifest=row.has("pageCount")?row:pageIndex(record.source,record.token,evidence);
                pages=paged(record.source,record.token,onFoot,manifest,evidence);
                evidence[0]=null;
                if(!record.token.equals(JourneyStore.fileToken(record.source)))return null;
                boolean indexed=resumed || cache.checkpoint(record.source,record.token,"index",manifest);
                if(indexed && "interval_limit".equals(holdReason))cache.invalidate(record.source);
                row=pages;
                reusedRow=resumed;
                holdReason="";
                if(!id.isEmpty() && manifest.optBoolean("legacyHold")){
                    recovered.put(id,new Recovery(pages.rawCount,pages.coverage.spans().size(),pages.majorCount,manifest.optBoolean("legacyHold")));
                    if(audit!=null){
                        String kind="cached_limit";
                        audit.row(id,kind,null,0,0);
                        for(var part:pages.local.entrySet())for(var span:part.getValue())
                            audit.row(id,"supported_local",part.getKey().id(),span.start(),span.end());
                        for(var part:pages.major.entrySet())for(var span:part.getValue())
                            audit.row(id,"pedestrian_major",part.getKey().id(),span.start(),span.end());
                    }
                }
            }
            if (!holdReason.isEmpty()) {
                if (!"no_accepted_projection".equals(holdReason)
                        && !"interval_limit".equals(holdReason))
                    throw new IllegalArgumentException("Unsupported derived hold reason");
                held++;
                failureCounts.merge("cached:" + holdReason, 1, Integer::sum);
                if (reusedRow) reused++; else calculated++;
                return null;
            }
            phase = "decode_contribution";
            if ((long)intervalCount + row.getInt("intervals") > MAX_CONTRIBUTION_INTERVALS) {
                overBudget++;
                return null;
            }
            Prepared prepared=pages==null?decodePrepared(row,onFoot):pages.coverage;
            JSONArray residual=prepared.residual();
            int majorCount=onFoot ? row.optInt("majorIntervals",0) : 0;
            long unresolved = row.getLong("unresolvedMm"), excluded = row.getLong("excludedMm");
            if (unresolved < 0 || excluded < 0)
                throw new IllegalArgumentException("Invalid cached local-road distance");
            unresolvedMm += unresolved;
            excludedMm += excluded;
            long major = row.optLong("majorOrOtherMm", 0);
            majorOrOtherMm += major;
            if (onFoot) {
                footUnresolvedMm += unresolved;
                footMajorOrOtherMm += major;
                footMajorIntervals += majorCount;
                footResidualLines += residual.length();
                footResidualHeldNear += row.optInt("footResidualHeldNear", 0);
                footResidualHeldLong += row.optInt("footResidualHeldLong", 0);
                if (row.optBoolean("footResidualTruncated", false)) footResidualTruncated++;
            }
            JSONObject reasons = row.optJSONObject("unresolvedLegs");
            if (reasons != null) {
                java.util.Iterator<String> keys = reasons.keys();
                while (keys.hasNext()) {
                    String reason = keys.next();
                    int occurrences = reasons.optInt(reason, 0);
                    if (occurrences < 0) throw new IllegalArgumentException("Negative unresolved reason count");
                    unresolvedLegReasons.merge(reason, occurrences, Integer::sum);
                    if (onFoot) footUnresolvedLegReasons.merge(reason, occurrences, Integer::sum);
                }
            }
            if (reusedRow) reused++;
            else calculated++;
            if(onFoot && foot!=null && !id.isEmpty() && !prepared.majorSpans().isEmpty())
                foot.prepare(record.source,record.token,id,prepared,true);
            return prepared;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (Exception unavailable) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            // A malformed derived row should never poison the next Map refresh.
            // The original journey remains authoritative and is never modified.
            if ("decode_contribution".equals(phase)) {
                try { cache.invalidate(record.source); }
                catch (android.database.sqlite.SQLiteException ignored) {
                    // Continue reporting the original failure, not a cache-cleanup failure.
                }
            }
            held++;
            String signature = phase + ":" + failureSignature(unavailable);
            if (!failureCounts.containsKey(signature) && failureCounts.size() >= 8) signature = "other";
            failureCounts.merge(signature, 1, Integer::sum);
            return null;
        }
    }

    /** Validates disposable cache rows before they may suppress legacy route geometry. */
    static List<Interval> decodeCachedIntervals(JSONArray span, int sectionMm)
            throws org.json.JSONException {
        int first = span != null && span.opt(9) instanceof String ? 11 : 9;
        if (sectionMm <= 0 || span == null || span.length() < first + 2
                || (span.length() - first) % 2 != 0)
            throw new IllegalArgumentException("Invalid cached local-road interval format");
        List<Interval> intervals = new ArrayList<>((span.length()-first)/2);
        for (int offset = first; offset < span.length(); offset += 2) {
            int start = span.getInt(offset), end = span.getInt(offset + 1);
            if (start < 0 || end <= start || end > sectionMm)
                throw new IllegalArgumentException("Invalid cached local-road interval bounds");
            intervals.add(new Interval(start, end));
        }
        return intervals;
    }

    private static String cachedRoadRef(JSONArray row) {
        return row.opt(9) instanceof String ? row.optString(9, "") : "";
    }

    private static boolean cachedFootOnly(JSONArray row) {
        return row.opt(9) instanceof String && row.optBoolean(10, false);
    }

    String failureBreakdown() {
        return failureCounts.toString();
    }

    private static String failureSignature(Exception failure) {
        String origin = "unknown";
        for (StackTraceElement frame : failure.getStackTrace()) {
            String owner = frame.getClassName();
            if (!owner.startsWith("com.roadprints.capture.")) continue;
            origin = owner.substring(owner.lastIndexOf('.') + 1) + "." + frame.getMethodName();
            if(origin.equals("LocalRoadCoverage.readEvidence"))origin="LocalRoadCoverage.readAcceptedContribution";
            break;
        }
        // Exception messages can contain journey paths or coordinate data.
        return failure.getClass().getSimpleName() + "@" + origin;
    }

    static JSONObject readAcceptedContribution(RoadReference reference, File source) throws Exception {
        return readAcceptedContribution(reference,source,null,new JSONObject[1]);
    }

    private static JSONObject readAcceptedContribution(RoadReference reference,File source,CompactJourneyCache paging,JSONObject[] evidence)throws Exception {
        String token=JourneyStore.fileToken(source);
        if(paging!=null){
            JSONObject index=paging.page(source,token,"index");
            if(index!=null)return index;
        }
        JSONObject journey=evidence[0]=readEvidence(source);
        if(paging!=null && legs(journey)>WINDOW && eligible(journey))return indexFor(journey,false);
        AcceptedRoadRoute.Projection projection=AcceptedRoadRoute.project(reference,journey,
                JourneyFilters.isFootMode(journey.optString("mode")));
        if(projection==null)return heldContribution("no_accepted_projection");
        if(paging!=null && size(projection)>MAX_INTERVALS_PER_JOURNEY)return indexFor(journey,false);
        return encodeProjection(reference,journey,projection);
    }

    private static JSONObject readEvidence(File source)throws Exception {
        JSONObject journey = new JSONObject();
        try (JsonReader reader = journeyReader(source)) {
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if ("processing_result".equals(field) && reader.peek() == JsonToken.BEGIN_OBJECT) {
                    JSONObject result = new JSONObject();
                    reader.beginObject();
                    while (reader.hasNext()) {
                        String key = reader.nextName();
                        if ("geojson".equals(key) || "status".equals(key))
                            result.put(key, JourneyStore.readEvidenceValue(reader));
                        else reader.skipValue();
                    }
                    reader.endObject();
                    journey.put(field, result);
                } else if ("mode".equals(field) || "processing_status".equals(field)
                        || "journey_corrections".equals(field)) {
                    journey.put(field, JourneyStore.readEvidenceValue(reader));
                } else reader.skipValue();
            }
            reader.endObject();
        }
        return journey;
    }

    private static JSONObject encodeProjection(RoadReference reference,JSONObject journey,
                                               AcceptedRoadRoute.Projection projection)throws Exception {
        int count = 0;
        JSONArray spans = new JSONArray();
        for (Map.Entry<Edge, List<Interval>> section : projection.sections().entrySet()) {
            Edge edge = section.getKey();
            count += section.getValue().size();
            if (count > MAX_INTERVALS_PER_JOURNEY)
                throw new IllegalArgumentException("Matched route exceeds per-journey interval limit");
            JSONArray row = new JSONArray().put(edge.way).put(edge.from).put(edge.to).put(edge.label)
                    .put(ukLongitude(edge.a)).put(ukLatitude(edge.a)).put(ukLongitude(edge.b))
                    .put(ukLatitude(edge.b)).put(edge.mm)
                    .put(edge.roadRef).put(edge.footOnly);
            for (Interval interval : section.getValue()) row.put(interval.start()).put(interval.end());
            spans.put(row);
        }
        // Non-local canonical sections retain their physical OSM identity and
        // clipped intervals for reconciliation. They are NOT drawn as local roads.
        JSONArray majorSpans = new JSONArray();
        int majorCount = 0;
        for (Map.Entry<Edge, List<Interval>> section : projection.majorSections().entrySet()) {
            Edge edge = section.getKey();
            majorCount += section.getValue().size();
            if (count + majorCount > MAX_INTERVALS_PER_JOURNEY)
                throw new IllegalArgumentException("Accepted route exceeds interval limit");
            JSONArray row = new JSONArray().put(edge.way).put(edge.from).put(edge.to).put(edge.label)
                    .put(ukLongitude(edge.a)).put(ukLatitude(edge.a)).put(ukLongitude(edge.b))
                    .put(ukLatitude(edge.b)).put(edge.mm)
                    .put(edge.roadRef).put(edge.footOnly);
            for (Interval interval : section.getValue()) row.put(interval.start()).put(interval.end());
            majorSpans.put(row);
        }
        // Walking/running unresolved fragments are display-only evidence. The
        // canonical road/NCN ledgers receive ONLY the proven spans above.
        // Hold ambiguous and adjoining road fragments instead of drawing a
        // second physical road or claiming unverified completion.
        boolean onFoot = JourneyFilters.isFootMode(journey.optString("mode", ""));
        FootpathResidualGeometry.Projection footResidual = null;
        if (onFoot && !projection.residual().isEmpty()) {
            Set<Edge> nearby = new java.util.HashSet<>();
            footResidual = FootpathResidualGeometry.extract(projection.residual(),
                    (ax, ay, bx, by) -> {
                        double longitude = (ax + bx) / 2, latitude = (ay + by) / 2;
                        // No UK tile: this belongs to the existing international
                        // fallback instead. Do not double-render it as a UK path.
                        if (!reference.hasIndexedTileAt(longitude, latitude)) return true;
                        reference.collectNearby(ax, ay, bx, by, nearby);
                        return !nearby.isEmpty();
                    });
        }
        JSONObject cached = new JSONObject().put("alignmentRevision", 2).put("spans", spans).put("intervals", count)
                .put("majorSpans", majorSpans).put("majorIntervals", majorCount)
                .put("residual", footResidual == null ? new JSONArray() : footResidual.lines())
                .put("unresolvedMm", projection.unresolvedMm()).put("excludedMm", projection.excludedMm())
                .put("majorOrOtherMm", projection.majorOrOtherMm())
                .put("unresolvedLegs", new JSONObject(projection.unresolvedLegs()));
        if (onFoot) {
            cached.put("footResidualVersion", FootpathResidualGeometry.VERSION);
            cached.put("footResidualTruncated", footResidual != null && footResidual.truncated());
            cached.put("footResidualHeldNear", footResidual == null ? 0 : footResidual.heldNearby());
            cached.put("footResidualHeldLong", footResidual == null ? 0 : footResidual.heldLong());
        }
        return cached;
    }

    // The unit of cache recovery is a source-token + global leg range.
    // Only fully validated ranges are folded into one journey membership.
    static final int WINDOW=512;
    private static int legs(JSONObject j){
        int total=0;
        for(JSONArray line:AcceptedRoadRoute.matchedLines(j.optJSONObject("processing_result")))
            total=Math.addExact(total,line.length()-1);
        return total;
    }
    private static boolean eligible(JSONObject j){
        JSONObject result=j.optJSONObject("processing_result");
        return result!=null && "ok".equals(result.optString("status","ok"))
                && "complete".equals(j.optString("processing_status"))
                && AcceptedRoadRoute.eligibleMode(j.optString("mode"));
    }
    private static int size(AcceptedRoadRoute.Projection p){
        int n=0;
        for(var v:p.sections().values())n+=v.size();
        for(var v:p.majorSections().values())n+=v.size();
        return n;
    }
    private static JSONObject indexFor(JSONObject journey,boolean legacy)throws Exception {
        int n=legs(journey);
        return new JSONObject().put("pageCount",(n+WINDOW-1)/WINDOW).put("legs",n).put("legacyHold",legacy);
    }
    private static JSONObject pageIndex(File source,String token,JSONObject[] evidence)throws Exception{
        JSONObject j=evidence[0]=readEvidence(source);
        if(!eligible(j)||legs(j)==0||!token.equals(JourneyStore.fileToken(source)))
            throw new java.io.IOException("Invalid held source");
        return indexFor(j,true);
    }

    private static final class Paged extends JSONObject {
        final Map<Edge,List<Interval>> local=new LinkedHashMap<>(),major=new LinkedHashMap<>();
        final JSONArray fragments=new JSONArray();
        final Map<String,Integer> reasons=new LinkedHashMap<>();
        Prepared coverage;
        int rawCount,majorCount;
        long unresolved,excluded,other;
        int near,far;
        boolean truncated;
        static void fold(Map<Edge,List<Interval>> all,Map<Edge,List<Interval>> part){
            for(var e:part.entrySet()){
                var prior=all.putIfAbsent(e.getKey(),e.getValue());
                if(prior!=null){
                    var combined=new ArrayList<>(prior);
                    combined.addAll(e.getValue());
                    all.put(e.getKey(),union(combined));
                }
            }
        }
        void append(JSONObject row,boolean foot)throws Exception{
            Prepared p=decodePrepared(row,foot);
            fold(local,p.spans());
            fold(major,p.majorSpans());
            if(foot)for(int i=0;i<p.residual().length();i++)fragments.put(p.residual().get(i));
            majorCount+=row.optInt("majorIntervals");
            rawCount+=row.getInt("intervals")+row.optInt("majorIntervals");
            unresolved+=row.getLong("unresolvedMm");
            excluded+=row.getLong("excludedMm");
            other+=row.getLong("majorOrOtherMm");
            near+=row.optInt("footResidualHeldNear");
            far+=row.optInt("footResidualHeldLong");
            truncated|=row.optBoolean("footResidualTruncated");
            JSONObject counts=row.getJSONObject("unresolvedLegs");
            var it=counts.keys();
            while(it.hasNext()){String k=it.next();reasons.merge(k,counts.getInt(k),Integer::sum);}
        }
        void finish()throws Exception{
            coverage=new Prepared(local,major,fragments);
            int n=0,m=0;
            for(var v:local.values())n+=v.size();
            for(var v:major.values())m+=v.size();
            put("intervals",n).put("majorIntervals",m).put("unresolvedMm",unresolved)
                .put("excludedMm",excluded).put("majorOrOtherMm",other)
                .put("unresolvedLegs",new JSONObject(reasons)).put("footResidualHeldNear",near)
                .put("footResidualHeldLong",far).put("footResidualTruncated",truncated);
        }
    }
    private void range(File source,String token,boolean foot,int first,int end,JSONObject[] input,Paged out)throws Exception {
        if(Thread.currentThread().isInterrupted())throw new CancellationException();
        String key=first+"-"+end;
        JSONObject row=cache.page(source,token,key);
        if(row==null || needsAlignmentReview(row)){
            if(input[0]==null)input[0]=readEvidence(source);
            var p=AcceptedRoadRoute.projectWindow(reference,input[0],foot,first,end);
            if(p==null)throw new java.io.IOException("Unprojectable interval page");
            if(size(p)>MAX_INTERVALS_PER_JOURNEY){
                if(end-first==1)throw new java.io.IOException("Invalid leg fanout");
                row=new JSONObject().put("split",true);
            }else{
                row=encodeProjection(reference,input[0],p);
                if(!foot)row.remove("majorSpans");
                if(size(p)>1024 && row.toString().length()>190000 && end-first>1)row=new JSONObject().put("split",true);
            }
            cache.checkpoint(source,token,key,row);
        }
        if(row.optBoolean("split")){
            if(end-first<2)throw new java.io.IOException("Corrupt page");
            int mid=first+(end-first)/2;
            range(source,token,foot,first,mid,input,out);
            range(source,token,foot,mid,end,input,out);
        }else out.append(row,foot);
    }
    private Paged paged(File source,String token,boolean foot,JSONObject manifest,JSONObject[] input)throws Exception {
        Paged out=new Paged();
        int n=manifest.getInt("legs");
        if(n<=0 || manifest.getInt("pageCount")!=(n+WINDOW-1)/WINDOW)throw new java.io.IOException("Invalid page index");
        for(int i=0;i<n;i+=WINDOW)range(source,token,foot,i,Math.min(n,i+WINDOW),input,out);
        if(!token.equals(JourneyStore.fileToken(source)))throw new java.io.IOException("Evidence changed");
        out.finish();
        return out;
    }

    private static final class Recovery {
        final int count,edges,major;
        long gain;

        final boolean legacy;
        Recovery(int n,int e,int m,boolean legacy){count=n;edges=e;major=m;this.legacy=legacy;}
    }
    RecoveryAudit audit;
    private final Map<String,Recovery> recovered=new LinkedHashMap<>();
    private void accountRecovery(Map<String,int[]> history,Edge edge){
        if(recovered.isEmpty())return;
        boolean hit=false;
        for(String id:history.keySet())if(recovered.containsKey(id)){hit=true;break;}
        if(!hit)return;
        List<CumulativeRoadUnion.Interval> known=new ArrayList<>();
        for(var e:history.entrySet())if(!recovered.containsKey(e.getKey())){
            int[] x=e.getValue();
            for(int i=0;i<x.length;i+=2)known.add(new CumulativeRoadUnion.Interval(x[i],x[i+1]));
        }
        for(var e:recovered.entrySet()){
            int[] x=history.get(e.getKey());
            if(x==null)continue;
            for(int i=0;i<x.length;i+=2){
                var span=new CumulativeRoadUnion.Interval(x[i],x[i+1]);
                var fresh=List.of(span);
                for(var prior:known)fresh=CumulativeRoadUnion.subtract(fresh,prior);
                for(var r:fresh){
                    Recovery item=e.getValue();
                    item.gain+=r.endMm()-r.startMm();
                    if(audit!=null)audit.row(e.getKey(),"marginal_local",edge.id(),r.startMm(),r.endMm());
                }
                known.add(span);
            }
        }
    }
    private void reportRecovery(){
        if(recovered.isEmpty())return;
        long sum=0;
        StringBuilder details=new StringBuilder();
        int index=0;
        for(var e:recovered.entrySet()){
            Recovery r=e.getValue();
            sum+=r.gain;
            if(details.length()<2000)details.append(" source_").append(++index)
                .append(" legacy=").append(r.legacy).append(" intervals=").append(r.count).append(" major=").append(r.major)
                .append(" local_edges=").append(r.edges).append(" added_mm=").append(r.gain);
        }
        PerformanceDiagnostics.timing("map_interval_recovery",0,"sources="+recovered.size()+" marginal_local_mm="+sum+details);
    }

    /** Cached negative assessment is not successful road coverage. */
    private static JSONObject heldContribution(String reason) throws org.json.JSONException {
        return new JSONObject().put("heldReason", reason);
    }

    static JSONObject readContribution(LocalRoadNetwork network, File source, String started, String ended)
            throws Exception {
        long start = Instant.parse(started).toEpochMilli(), end = Instant.parse(ended).toEpochMilli();
        Map<Edge, List<Interval>> spans = new LinkedHashMap<>();
        JSONObject corrections = null;
        JSONArray output = new JSONArray();
        int stored = 0;
        try (JsonReader reader = journeyReader(source)) {
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if ("journey_corrections".equals(field) && reader.peek() == JsonToken.BEGIN_OBJECT) {
                    corrections = (JSONObject) JourneyStore.readEvidenceValue(reader);
                } else if ("raw_capture_samples".equals(field) && reader.peek() == JsonToken.BEGIN_ARRAY) {
                    reader.beginArray();
                    Fix previous = null;
                    while (reader.hasNext()) {
                        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                        Fix fix = readFix(reader, network, start, end);
                        for (Span span : network.observe(previous, fix)) {
                            spans.computeIfAbsent(span.edge(), ignored -> new ArrayList<>()).add(span.interval());
                            if (++stored > MAX_INTERVALS_PER_JOURNEY * 8)
                                return new JSONObject().put("spans", output);
                        }
                        previous = fix;
                    }
                    reader.endArray();
                } else reader.skipValue();
            }
            reader.endObject();
        }

        // Original observations keep their own evidence gates. The matched route
        // supplies the location of explicit exclusions only.
        if (!spans.isEmpty() && corrections != null) applyRemovals(network, source, corrections, spans);
        for (Map.Entry<Edge, List<Interval>> section : spans.entrySet()) {
            for (Interval range : union(section.getValue())) {
                if (output.length() == MAX_INTERVALS_PER_JOURNEY)
                    return new JSONObject().put("spans", new JSONArray());
                output.put(new JSONArray().put(section.getKey().id()).put(range.start()).put(range.end()));
            }
        }
        return new JSONObject().put("spans", output);
    }

    private static JsonReader journeyReader(File source) throws Exception {
        return new JsonReader(new InputStreamReader(new java.io.FileInputStream(source), StandardCharsets.UTF_8));
    }

    private static void applyRemovals(LocalRoadNetwork network, File source, JSONObject corrections,
                                      Map<Edge, List<Interval>> spans) throws Exception {
        Set<Integer> indices = JourneyCorrectionUtils.removedEdgeIndices(corrections);
        Set<String> legacyIds = JourneyCorrectionUtils.savedRoadIds(corrections);
        JSONArray savedIndices = corrections.optJSONArray("removed_matched_segments");
        boolean hasIndices = savedIndices != null && savedIndices.length() > 0;
        if (!hasIndices && legacyIds.isEmpty()) return;
        List<RouteRemoval.Segment> selected = hasIndices ? RouteRemoval.selected(
                JourneyMapEditorActivity.matchedRouteSegments(JourneyStore.matchedResult(source)), indices) : Collections.emptyList();
        if (!hasIndices || selected.size() != indices.size() || indices.isEmpty()) {
            // ID-only legacy records and corrupt indices have no physical scope.
            // Keep other named roads when legacy identifiers can bound the uncertainty.
            spans.keySet().removeIf(edge -> legacyIds.isEmpty() || edge.label.isBlank()
                    || legacyIds.contains("name:" + edge.label.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " "))
                    || legacyIds.contains("ref:" + edge.label.replaceAll("\\s+", "").toUpperCase(java.util.Locale.ROOT)));
        }
        for (RouteRemoval.Segment geometry : selected) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            network.applyRemoval(new RouteRemoval.Segment(network.point(geometry.a().x(), geometry.a().y()),
                    network.point(geometry.b().x(), geometry.b().y())), spans);
        }
    }

    private static Fix readFix(JsonReader reader, LocalRoadNetwork network, long start, long end) throws Exception {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue();
            return null;
        }
        reader.beginArray();
        double lon = Double.NaN, lat = Double.NaN, accuracy = Double.NaN;
        long time = 0;
        boolean provider = false;
        int column = 0;
        while (reader.hasNext()) {
            JsonToken token = reader.peek();
            if (column == 0 && token == JsonToken.NUMBER) lon = reader.nextDouble();
            else if (column == 1 && token == JsonToken.NUMBER) lat = reader.nextDouble();
            else if (column == 2 && token == JsonToken.NUMBER) accuracy = reader.nextDouble();
            else if (column == 3 && token == JsonToken.NUMBER) {
                try { time = Long.parseLong(reader.nextString()); }
                catch (NumberFormatException invalid) { time = 0; }
            } else if (column == 5 && token == JsonToken.STRING) {
                String value = reader.nextString();
                provider = value.equals("gps") || value.equals("fused");
            } else reader.skipValue();
            column++;
        }
        reader.endArray();
        if (!(lon >= -180 && lon <= 180 && lat >= -90 && lat <= 90 && provider
                && time > 0 && time >= start && time <= end)) return null;
        return new Fix(network.point(lon, lat), time, accuracy);
    }

    void add(String journeyId, Map<Edge, List<Interval>> contribution) {
        for (Map.Entry<Edge, List<Interval>> section : contribution.entrySet()) {
            Map<String, int[]> history = contributors.computeIfAbsent(section.getKey(),
                    ignored -> new LinkedHashMap<>(2));
            int[] next = endpoints(section.getValue());
            int[] previous = history.put(journeyId, next);
            intervalCount += section.getValue().size() - (previous == null ? 0 : previous.length / 2);
            if (!java.util.Arrays.equals(previous, next)) {
                changeRevision++;
                if (incrementalTracking && !deltaOverflow) {
                    changedEdges.add(section.getKey());
                    if (changedEdges.size() > MAX_CHANGED_EDGES) {
                        // Safety fallback: never let preview bookkeeping compete
                        // with authoritative journey/road accumulation.
                        deltaOverflow = true;
                        changedEdges.clear();
                    }
                }
            }
        }
    }

    /** Monotonic revision of accepted canonical-edge contribution changes. */
    long changeRevision() { return changeRevision; }

    int pendingChangedEdges() { return changedEdges.size(); }

    /**
     * Read at most max distinct changed canonical edges. Each immutable
     * section is reconstructed from the CURRENT accumulated contribution
     * history, never from raw GPS/individual journey polylines. Revisiting a
     * physical edge coalesces its pending change instead of appending a
     * duplicate. The caller must replace an earlier preview for the same
     * section id; these deltas are not append-only.
     *
     * Only call from the serial archive worker; this journal is not thread-safe.
     */
    List<Section> drainChangedSections(int max) throws Exception {
        if (!incrementalTracking || deltaOverflow || max <= 0 || changedEdges.isEmpty())
            return java.util.Collections.emptyList();
        List<Section> result = new ArrayList<>(Math.min(max, changedEdges.size()));
        java.util.Iterator<Edge> cursor = changedEdges.iterator();
        while (cursor.hasNext() && result.size() < max) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            Edge edge = cursor.next();
            Map<String, int[]> current = contributors.get(edge);
            if (current == null) { cursor.remove(); continue; }
            // Copy mutable ledger arrays so the published Section cannot acquire
            // later contributions via a reference to the working accumulator.
            Map<String, int[]> snapshot = new LinkedHashMap<>();
            for (Map.Entry<String, int[]> row : current.entrySet())
                snapshot.put(row.getKey(), row.getValue().clone());
            Section section = new Section(edge.id(), edge.label, edge.mm,
                    new JSONArray().put(ukLongitude(edge.a)).put(ukLatitude(edge.a)),
                    new JSONArray().put(ukLongitude(edge.b)).put(ukLatitude(edge.b)), snapshot);
            result.add(section);
            cursor.remove();
        }
        return result;
    }

    /**
     * Drain compact, immutable draw-only canonical coverage updates.
     * Unlike drainChangedSections(), this does NOT copy journey IDs, JSON,
     * Section instances or per-journey interval arrays into the UI pipeline.
     * Serial archive worker only; no concurrent contributor mutations.
     */
    List<CanonicalPreviewGeometry> drainChangedPreview(int max) {
        if (!incrementalTracking || deltaOverflow || max <= 0 || changedEdges.isEmpty())
            return java.util.Collections.emptyList();
        List<CanonicalPreviewGeometry> result =
                new ArrayList<>(Math.min(max, changedEdges.size()));
        java.util.Iterator<Edge> cursor = changedEdges.iterator();
        while (cursor.hasNext() && result.size() < max) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            Edge edge = cursor.next();
            Map<String, int[]> current = contributors.get(edge);
            if (current != null)
                result.add(CanonicalPreviewGeometry.from(edge, current));
            cursor.remove();
        }
        return result;
    }

    static int[] endpoints(List<Interval> intervals) {
        int[] result = new int[intervals.size() * 2];
        int i = 0;
        for (Interval interval : intervals) {
            result[i++] = interval.start();
            result[i++] = interval.end();
        }
        return result;
    }

    /** Emits sections directly into the cumulative Map. Avoid a second 44k-item
     * temporary list of already retained Section objects during peak heap use. */
    void forEachSection(java.util.function.Consumer<Section> accept) throws Exception {
        for (Map.Entry<Edge, Map<String, int[]>> entry : contributors.entrySet()) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            Edge edge = entry.getKey();
            accept.accept(new Section(edge.id(), edge.label, edge.mm,
                    new JSONArray().put(ukLongitude(edge.a)).put(ukLatitude(edge.a)),
                    new JSONArray().put(ukLongitude(edge.b)).put(ukLatitude(edge.b)),
                    entry.getValue()));
        }
    }

    /** End-of-scan ownership transfer: retain history once, release working edges and tiles. */
    void drainSections(java.util.function.Consumer<Section> accept) throws Exception {
        incrementalTracking = false;
        changedEdges.clear();
        reference.releaseDecodedTiles();
        var entries = contributors.entrySet().iterator();
        while (entries.hasNext()) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            var entry = entries.next();
            Edge edge = entry.getKey();
            accountRecovery(entry.getValue(),edge);
            accept.accept(new Section(edge.id(), edge.label, edge.mm,
                    new JSONArray().put(ukLongitude(edge.a)).put(ukLatitude(edge.a)),
                    new JSONArray().put(ukLongitude(edge.b)).put(ukLatitude(edge.b)),
                    entry.getValue()));
            entries.remove();
        }
        reportRecovery();
        if(audit!=null && held==0 && overBudget==0)audit.finish();
    }

    /** Retained for callers that explicitly need a standalone list. */
    List<Section> sections() throws Exception {
        List<Section> sections = new ArrayList<>();
        forEachSection(sections::add);
        return sections;
    }

    /** Compact physical-road interval. Geometry is materialised as JSON only for
     * the rare compatibility caller (e.g. replay), never for normal Map display.
     * The Section endpoints remain authoritative and are not rounded to floats. */
    static final class Line {
        private final Section section;
        private final Interval interval;

        Line(Section section, Interval interval) {
            this.section = section;
            this.interval = interval;
        }

        Section section() { return section; }
        Interval interval() { return interval; }

        /** Exact historical double-precision interpolation; no retained JSON. */
        JSONArray points() {
            double fractionStart = interval.start() / (double) section.length;
            double fractionEnd = interval.end() / (double) section.length;
            double lon = section.first.optDouble(0), lat = section.first.optDouble(1);
            double dx = section.last.optDouble(0) - lon;
            double dy = section.last.optDouble(1) - lat;
            try {
                return new JSONArray()
                        .put(new JSONArray().put(lon + dx * fractionStart).put(lat + dy * fractionStart))
                        .put(new JSONArray().put(lon + dx * fractionEnd).put(lat + dy * fractionEnd));
            } catch (org.json.JSONException invalid) {
                throw new IllegalStateException("Invalid derived road coordinate", invalid);
            }
        }

        double longitude(boolean last) {
            double fraction = (last ? interval.end() : interval.start()) / (double) section.length;
            double first = section.first.optDouble(0);
            return first + (section.last.optDouble(0) - first) * fraction;
        }

        double latitude(boolean last) {
            double fraction = (last ? interval.end() : interval.start()) / (double) section.length;
            double first = section.first.optDouble(1);
            return first + (section.last.optDouble(1) - first) * fraction;
        }

        /**
         * Total accepted traversal distance across the displayed physical
         * interval for journeys contributing at this precise tap location.
         * Repeated walks count towards travel distance, never extra unique
         * physical coverage. No original journey geometry is consulted.
         */
        long contributorMillimetresAt(double fraction) {
            int offset = interval.start() + (int) Math.round(fraction * (interval.end() - interval.start()));
            long total = 0;
            for (int[] endpoints : section.history.values()) {
                boolean contributesHere = false;
                for (int i = 0; i < endpoints.length; i += 2)
                    if (endpoints[i] <= offset && offset <= endpoints[i + 1]) {
                        contributesHere = true;
                        break;
                    }
                if (!contributesHere) continue;
                for (int i = 0; i < endpoints.length; i += 2)
                    total += Math.max(0, Math.min(interval.end(), endpoints[i + 1])
                            - Math.max(interval.start(), endpoints[i]));
            }
            return total;
        }

        List<String> contributors(double fraction) {
            int offset = interval.start() + (int) Math.round(fraction * (interval.end() - interval.start()));
            List<String> ids = new ArrayList<>();
            for (Map.Entry<String, int[]> journey : section.history.entrySet()) {
                int[] endpoints = journey.getValue();
                for (int i = 0; i < endpoints.length; i += 2) {
                    if (endpoints[i] <= offset && offset <= endpoints[i + 1]) {
                        ids.add(journey.getKey());
                        break;
                    }
                }
            }
            return ids;
        }
    }

    static final class Section {
        final String id, label;
        final int length;
        final JSONArray first, last;
        final Map<String, int[]> history;
        final List<Line> lines;
        final long uniqueMillimetres;

        Section(String id, String label, int length, JSONArray first, JSONArray last,
                Map<String, int[]> history) throws Exception {
            this.id = id;
            this.label = label;
            this.length = length;
            this.first = first;
            this.last = last;
            this.history = history;
            // The old union allocated one Interval object for every recorded
            // contributor span plus another list of merged Intervals. This runs
            // tens of thousands of times on the overview Map. Encode each
            // validated pair in one primitive long; signed sort orders start,
            // then end, exactly as LocalRoadNetwork.union() does.
            if(history.size()==1){
                int[] v=history.values().iterator().next();
                if(v.length==2){
                    lines=Collections.singletonList(coveredLine(v[0],v[1]));
                    uniqueMillimetres=(long)v[1]-v[0];
                    return;
                }
            }
            int count = 0;
            for (int[] values : history.values()) count += values.length / 2;
            long[] endpoints = new long[count];
            int cursor = 0;
            for (int[] values : history.values())
                for (int i = 0; i < values.length; i += 2)
                    endpoints[cursor++] = ((long) values[i] << 32) | (values[i + 1] & 0xffffffffL);
            java.util.Arrays.sort(endpoints);
            lines = new ArrayList<>();
            long unique = 0;
            int start = -1, end = -1;
            for (long encoded : endpoints) {
                int nextStart = (int) (encoded >>> 32), nextEnd = (int) encoded;
                if (start >= 0 && nextStart > end) {
                    lines.add(coveredLine(start, end));
                    unique += end - start;
                    start = -1;
                }
                if (start < 0) { start = nextStart; end = nextEnd; }
                else end = Math.max(end, nextEnd);
            }
            if (start >= 0) {
                lines.add(coveredLine(start, end));
                unique += end - start;
            }
            uniqueMillimetres = unique;
        }

        private Line coveredLine(int start, int end) {
            return new Line(this, new Interval(start, end));
        }

        JSONObject encode() throws Exception {
            JSONArray journeys = new JSONArray();
            for (Map.Entry<String, int[]> journey : history.entrySet()) {
                JSONArray row = new JSONArray().put(journey.getKey());
                for (int endpoint : journey.getValue()) row.put(endpoint);
                journeys.put(row);
            }
            return new JSONObject().put("id", id).put("label", label).put("length", length)
                    .put("first", first).put("last", last).put("journeys", journeys);
        }

        static Section decode(JSONObject data) throws Exception {
            Map<String, int[]> history = new LinkedHashMap<>();
            int length = data.getInt("length");
            JSONArray journeys = data.getJSONArray("journeys");
            for (int i = 0; i < journeys.length(); i++) {
                JSONArray row = journeys.getJSONArray(i);
                if (row.length() < 3 || row.length() % 2 != 1)
                    throw new IllegalArgumentException("Invalid contributor intervals");
                int[] intervals = new int[row.length() - 1];
                for (int j = 1; j < row.length(); j += 2) {
                    int start = row.getInt(j), end = row.getInt(j + 1);
                    if (start < 0 || start >= end || end > length) throw new IllegalArgumentException("Invalid coverage");
                    intervals[j - 1] = start;
                    intervals[j] = end;
                }
                history.put(row.getString(0), intervals);
            }
            return new Section(data.getString("id"), data.getString("label"), length,
                    data.getJSONArray("first"), data.getJSONArray("last"), history);
        }
    }

    static List<JSONArray> remainingFragments(LocalRoadNetwork network, JSONArray points,
                                               Map<Edge, List<Interval>> accepted) throws Exception {
        List<JSONArray> fragments = new ArrayList<>();
        JSONArray path = new JSONArray().put(points.getJSONArray(0));
        boolean changed = false;
        for (int i = 1; i < points.length(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            JSONArray a = points.getJSONArray(i - 1), b = points.getJSONArray(i);
            List<double[]> clips = network.displayClips(network.point(a.getDouble(0), a.getDouble(1)),
                    network.point(b.getDouble(0), b.getDouble(1)), accepted);
            double cursor = 0;
            for (double[] clip : clips) {
                if (clip[1] <= cursor) continue;
                if (clip[0] > cursor + 1e-8) {
                    if (path == null) path = new JSONArray().put(interpolate(a, b, cursor));
                    path.put(interpolate(a, b, clip[0]));
                }
                if (path != null && path.length() >= 2) fragments.add(path);
                path = null;
                cursor = clip[1];
                changed = true;
            }
            if (cursor < 1 - 1e-8) {
                if (path == null) path = new JSONArray().put(interpolate(a, b, cursor));
                path.put(b);
            }
        }
        if (!changed) return Collections.singletonList(points);
        if (path != null && path.length() >= 2) fragments.add(path);
        return fragments;
    }

    private static JSONArray interpolate(JSONArray a, JSONArray b, double fraction) throws Exception {
        double x = a.getDouble(0), y = a.getDouble(1);
        return new JSONArray().put(x + (b.getDouble(0) - x) * fraction)
                .put(y + (b.getDouble(1) - y) * fraction);
    }

    @Override public void close() {
        if(audit!=null)audit.close();
        try {
            reference.close();
        } catch (java.io.IOException optional) {
            android.util.Log.w("RoadprintsTiming", "local_road_reference_close=failed");
        }
        try { referenceStream.close(); }
        catch (java.io.IOException optional) {
            android.util.Log.w("RoadprintsTiming", "local_road_stream_close=failed");
        }
        try { cache.close(); }
        catch (android.database.sqlite.SQLiteException optional) {
            android.util.Log.w("RoadprintsTiming", "local_road_cache_close=failed");
        }
    }
}

