import asyncio
import json
import logging
import math
import os
import re
import time
from collections import defaultdict, deque
from typing import Any, List

import httpx
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import JSONResponse

from cycling_path_evidence import cycling_feature_evidence, cycling_evidence
from map_context import shared_area, ContextUnavailable
from walking_work import WalkingWorkBudget, WalkingWorkLimit, walking_work
from walking_timing import WalkingTimingMiddleware, WalkingJSONResponse
from road_distance_evidence import supported_road_sections
from database import (
    database_state,
    find_settlements_for_geometry,
    initialise_database,
    match_pedestrian_reference,
    reference_catalogue_status,
    request_settlement_inventory,
    settlement_boundary_geojson,
    settlement_inventory_status,
    settlement_metadata,
)
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

OSRM_BASE_URL = os.getenv("OSRM_BASE_URL", "https://router.project-osrm.org")
CYCLE_OSRM_BASE_URL = os.getenv("CYCLE_OSRM_BASE_URL", "https://routing.openstreetmap.de/routed-bike")
CYCLE_REQUEST_LOCK = asyncio.Lock()
cycle_next_request_at = 0.0
cycle_cooldown_until = 0.0

FOOT_OSRM_BASE_URL = os.getenv("FOOT_OSRM_BASE_URL", "https://routing.openstreetmap.de/routed-foot")
# Timeline traces can be sparse.  Eight points is deliberately conservative:
# it keeps each public-OSRM Match request geographically coherent and avoids a
# single large jump invalidating an otherwise useful journey.  The two-point
# overlap preserves continuity at each boundary; it does not alter the local
# source route or saved geometry.
OSRM_CHUNK_SIZE = int(os.getenv("OSRM_CHUNK_SIZE", "8"))
OSRM_CHUNK_OVERLAP = int(os.getenv("OSRM_CHUNK_OVERLAP", "2"))
RADIUS_ATTEMPTS = [20, 10, 5]
FOOT_RADIUS_ATTEMPTS = [20, 10, 5]
OVERPASS_INTERPRETER_URLS = [
    "https://overpass.kumi.systems/api/interpreter",
    "https://overpass-api.de/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
    "https://overpass.nchc.org.tw/api/interpreter",
]
CANONICAL_A_ROAD_CACHE = {}
logger = logging.getLogger("roadprints.api")
logging.basicConfig(level=os.getenv("LOG_LEVEL", "INFO"))
MAX_MATCH_POINTS = int(os.getenv("MAX_MATCH_POINTS", "500"))
RATE_LIMIT_REQUESTS = int(os.getenv("RATE_LIMIT_REQUESTS", "60"))
RATE_LIMIT_WINDOW_SECONDS = int(os.getenv("RATE_LIMIT_WINDOW_SECONDS", "60"))
RATE_LIMITED_PATHS = {"/match", "/match-walking", "/match-cycling", "/settlements-for-geometry", "/import-coordinator"}
request_windows = defaultdict(deque)
FOOT_REQUEST_LOCK = asyncio.Lock()
REFERENCE_MATCH_LOCK = asyncio.Lock()
foot_next_request_at = 0.0
foot_cooldown_until = 0.0

app = FastAPI(title="UK Road Tracker API", version="0.11.0")
app.add_middleware(WalkingTimingMiddleware)
PLACE_NAME_CACHE = {}
ALLOWED_ORIGINS = [origin.strip() for origin in os.getenv("ALLOWED_ORIGINS", "https://adamdbird-gfc.github.io,http://localhost:8000,http://127.0.0.1:8000").split(",") if origin.strip()]

app.add_middleware(
    CORSMiddleware,
    allow_origins=ALLOWED_ORIGINS,
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["*"],
)

class Point(BaseModel):
    accuracy_m: float | None = Field(default=None, ge=0, le=1000)
    lat: float = Field(ge=-90, le=90)
    lng: float = Field(ge=-180, le=180)

class MatchRequest(BaseModel):
    points: List[Point] = Field(min_length=2, max_length=MAX_MATCH_POINTS)
    # Opt-in for Android; legacy browser requests retain their existing policy.
    road_recovery: bool = False
    walking_recovery: bool = False

class SettlementGeometryRequest(BaseModel):
    geometry: dict[str, Any]

class ImportCoordinatorHandshake(BaseModel):
    """Compatibility handshake deliberately limited to non-personal data."""
    contract_version: int = Field(ge=1, le=1)
    contains_personal_data: bool = False

class SettlementInventoryRequest(BaseModel):
    settlement_code: str = Field(pattern=r"^[A-Z]\d{8}$")

class SettlementMetadataRequest(BaseModel):
    names: List[str] = Field(min_length=1, max_length=500)

def chunk_points(points, chunk_size=OSRM_CHUNK_SIZE, overlap=OSRM_CHUNK_OVERLAP):
    if len(points) <= chunk_size:
        return [points]
    chunks = []
    step = max(1, chunk_size - overlap)
    start = 0
    while start < len(points):
        end = min(len(points), start + chunk_size)
        chunk = points[start:end]
        if len(chunk) >= 2:
            chunks.append(chunk)
        if end >= len(points):
            break
        start += step
    return chunks

def motorway_refs(ref):
    if not ref:
        return []
    refs = []
    for part in re.split(r"[;,/]", ref.upper()):
        cleaned = re.sub(r"\s+", "", part.strip())
        # Include both conventional M-roads and A-road motorways such as A1(M).
        if cleaned in {"M6T", "M6TOLL"}:
            refs.append("M6 Toll")
        elif re.fullmatch(r"M\d+[A-Z]?", cleaned) or re.fullmatch(r"A\d+\(M\)", cleaned):
            refs.append(cleaned)
    return refs

def a_road_refs(ref):
    """Return ordinary numbered A-road refs, leaving A(M) with motorways."""
    if not ref:
        return []
    refs = []
    for part in re.split(r"[;,/]", ref.upper()):
        cleaned = re.sub(r"\s+", "", part.strip())
        if re.fullmatch(r"A\d+[A-Z]?", cleaned):
            refs.append(cleaned)
    return refs

def a_road_region(geometry):
    """Classify an A-road step for canonical reference matching.

    The separate island networks reuse A-road numbers, so the region is part
    of the identity. A matched step is wholly within one network.
    """
    coordinates = (geometry or {}).get("coordinates") or []
    while coordinates and isinstance(coordinates[0], list):
        coordinates = coordinates[0]
    if not isinstance(coordinates, list) or len(coordinates) < 2:
        return "GB"
    try:
        lng, lat = float(coordinates[0]), float(coordinates[1])
    except (TypeError, ValueError):
        return "GB"
    return "NI" if -8.5 <= lng <= -5.0 and 53.8 <= lat <= 55.5 else "GB"

async def router_get(client, url, params, base_url):
    """Pace the shared foot router across all journeys and respect a 429."""
    global foot_next_request_at, foot_cooldown_until
    global cycle_next_request_at, cycle_cooldown_until
    if base_url == CYCLE_OSRM_BASE_URL:
        async with CYCLE_REQUEST_LOCK:
            now = time.monotonic()
            if now < cycle_cooldown_until:
                raise HTTPException(status_code=503, detail="The cycling router is rate-limiting requests. Retry this journey later.",
                                    headers={"Retry-After": str(max(1, int(cycle_cooldown_until - now + 1)))})
            await asyncio.sleep(max(0.0, cycle_next_request_at - now))
            try:
                response = await client.get(url, params=params)
            finally:
                cycle_next_request_at = time.monotonic() + 1.05
            if response.status_code == 429:
                try:
                    cooldown = max(1, min(3600, int(response.headers.get("Retry-After", "120"))))
                except (ValueError, TypeError):
                    cooldown = 120
                cycle_cooldown_until = time.monotonic() + cooldown
            return response
    if base_url != FOOT_OSRM_BASE_URL:
        return await client.get(url, params=params)
    async with FOOT_REQUEST_LOCK:
        now = time.monotonic()
        if now < foot_cooldown_until:
            remaining = max(1, int(foot_cooldown_until - now + 1))
            raise HTTPException(
                status_code=503,
                detail="The pedestrian router is rate-limiting requests. Retry this journey later.",
                headers={"Retry-After": str(remaining)},
            )
        await asyncio.sleep(max(0.0, foot_next_request_at - now))
        try:
            response = await client.get(url, params=params)
        finally:
            foot_next_request_at = time.monotonic() + 1.05
        if response.status_code == 429:
            try:
                cooldown = max(1, min(3600, int(response.headers.get("Retry-After", "120"))))
            except (ValueError, TypeError):
                cooldown = 120
            foot_cooldown_until = time.monotonic() + cooldown
        return response


async def request_match(client, points, radius, base_url):
    coordinates = ";".join(f"{p.lng:.7f},{p.lat:.7f}" for p in points)
    radiuses = ";".join(str(radius) for _ in points)
    # OSRM profile names in the URL are aliases chosen by the server. The
    # routed-foot instance is built from a pedestrian graph even though its
    # public API path, like the car instance, uses the conventional `driving`
    # alias.
    url = f"{base_url.rstrip('/')}/match/v1/driving/{coordinates}"
    params = {
        "overview": "full",
        "geometries": "geojson",
        "steps": "true",
        "annotations": "nodes" if base_url == CYCLE_OSRM_BASE_URL else "false",
        "tidy": "true",
        "gaps": "split",
        "radiuses": radiuses,
    }
    last_error = None
    for attempt in range(3):
        try:
            budget = walking_work.get() if base_url == FOOT_OSRM_BASE_URL else None
            response = await budget.call(lambda: router_get(client, url, params, base_url)) if budget else await router_get(client, url, params, base_url)
            try:
                data = response.json()
            except ValueError:
                data = {}
            return response, data
        except httpx.TransportError as exc:
            last_error = exc
            if attempt == 2:
                raise
            await asyncio.sleep(1.5 * (attempt + 1))
    raise last_error

async def osrm_match_chunk(client, points, chunk_index, base_url, polite_delay_seconds=0.0, radius_attempts=RADIUS_ATTEMPTS, retry_no_match=False):
    last_error = None
    for attempt_index, radius in enumerate(radius_attempts):
        if attempt_index and polite_delay_seconds:
            await asyncio.sleep(polite_delay_seconds)
        response, data = await request_match(client, points, radius, base_url)
        if response.status_code == 429:
            # This is a service-wide limit, not a bad GPS section. Splitting the
            # section would amplify the limit and make the next retry less likely.
            raise HTTPException(
                status_code=503,
                detail=("The cycling router" if base_url == CYCLE_OSRM_BASE_URL else "The pedestrian router") + " is rate-limiting requests. Retry this journey later.",
                headers={"Retry-After": response.headers.get("Retry-After", "120")},
            )
        if response.status_code >= 500:
            raise HTTPException(status_code=502, detail="The router is temporarily unavailable. Retry later.")
        if data.get("code") not in {"Ok", "NoMatch", "NoSegment", "TooBig"}:
            raise HTTPException(status_code=502, detail="The router returned an invalid response. Retry later.")
        if response.status_code == 200 and data.get("code") == "Ok":
            return data, radius
        code = data.get("code", f"HTTP {response.status_code}")
        message = data.get("message", response.text[:300] or "No details returned.")
        last_error = f"{code}: {message}"
        if code == "TooBig" and "Radius search size" in message:
            continue
        if retry_no_match and code == "NoMatch":
            continue
        break
    raise HTTPException(
        status_code=422,
        detail=f"Chunk {chunk_index + 1}: {last_error or 'No usable road match was found.'}",
    )

def matched_road_legs(data, point_offset):
    """Identify observed legs so overlapping match chunks cannot inflate miles."""
    legs = []
    complete = True
    for matching_index, matching in enumerate(data.get("matchings") or []):
        route_legs = matching.get("legs") or []
        waypoints = sorted(
            (point["waypoint_index"], index)
            for index, point in enumerate(data.get("tracepoints") or [])
            if point and point.get("matchings_index") == matching_index
            and isinstance(point.get("waypoint_index"), int)
        )
        if not route_legs or [w for w, _ in waypoints] != list(range(len(route_legs) + 1)):
            complete = False
            continue
        for index, leg in enumerate(route_legs):
            distance = leg.get("distance")
            if not isinstance(distance, (int, float)) or not math.isfinite(distance) or distance < 0:
                complete = False
                continue
            legs.append({"start_point_index": point_offset + waypoints[index][1],
                         "end_point_index": point_offset + waypoints[index + 1][1],
                         "distance_m": distance})
    return legs, complete


def supported_road_recovery_snap(points, tracepoints, maximum_metres=60):
    if len(tracepoints) != len(points):
        return False
    for point, snapped in zip(points, tracepoints):
        if not snapped or not snapped.get("location") or len(snapped["location"]) != 2:
            return False
        lng, lat = snapped["location"]
        if not all(math.isfinite(value) for value in (lng, lat)):
            return False
        lat1, lat2 = math.radians(point.lat), math.radians(lat)
        dlat, dlng = lat2 - lat1, math.radians(lng - point.lng)
        h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlng / 2) ** 2
        distance = 6371008.8 * 2 * math.asin(min(1, math.sqrt(h)))
        if distance > maximum_metres:
            return False
    return True


async def match_chunk_resiliently(
    client,
    points,
    chunk_index,
    base_url,
    polite_delay_seconds=0.0,
    radius_attempts=RADIUS_ATTEMPTS,
    retry_no_match=False,
    road_recovery=False,
    point_offset=0,
    subdivision_budget=None,
    subdivision_depth=0,
):
    """Match a chunk without allowing one sparse portion to discard a journey.

    OSRM rejects some sparse Timeline sections outright.  Retry those sections
    as two smaller traces; successful siblings still contribute their road
    evidence.  A two-point failure is irreducibly sparse, so it is reported as
    an omitted portion rather than turning the whole request into a 422.
    """
    if subdivision_budget is not None and subdivision_depth > 0:
        if subdivision_budget[0] <= 0:
            return {"matchings": [], "tracepoints": []}, None, [{
                "points": len(points), "detail": "pedestrian_work_limit",
                "start_point_index": point_offset,
                "end_point_index": point_offset + len(points) - 1,
            }]
        subdivision_budget[0] -= 1
    try:
        data, radius = await osrm_match_chunk(
            client, points, chunk_index, base_url, polite_delay_seconds,
            radius_attempts, retry_no_match,
        )
        distance_failures = []
        if road_recovery:
            data, distance_failures = supported_road_sections(data, points, point_offset)
        data["matched_point_indices"] = [
            index for index, point in enumerate(data.get("tracepoints") or [])
            if point is not None and index < len(points)
        ]
        if road_recovery:
            data["road_distance_legs"], data["road_distance_complete"] = matched_road_legs(data, point_offset)
        return data, radius, distance_failures
    except WalkingWorkLimit as exc:
        return {"matchings": [], "tracepoints": []}, None, [{
            "points": len(points), "detail": exc.reason,
            "start_point_index": point_offset,
            "end_point_index": point_offset + len(points) - 1,
        }]
    except HTTPException as exc:
        if exc.status_code != 422:
            raise
        if len(points) <= 2:
            if road_recovery and "NoMatch" in str(exc.detail):
                try:
                    # Retry only the irreducible failed portion, through Match.
                    # Walking tolerance and browser requests remain unchanged.
                    recovered, radius = await osrm_match_chunk(
                        client, points, chunk_index, base_url, polite_delay_seconds,
                        [40, 60], True,
                    )
                    tracepoints = recovered.get("tracepoints") or []
                    if supported_road_recovery_snap(points, tracepoints):
                        recovered, distance_failures = supported_road_sections(recovered, points, point_offset)
                        recovered["matched_point_indices"] = [i for i, point in enumerate(recovered.get("tracepoints") or []) if point is not None]
                        recovered["road_distance_legs"], recovered["road_distance_complete"] = matched_road_legs(recovered, point_offset)
                        recovered["road_recovery"] = [{
                            "start_point_index": point_offset,
                            "end_point_index": point_offset + len(points) - 1,
                            "radius_m": radius,
                        }]
                        return recovered, radius, distance_failures
                except HTTPException as recovery_error:
                    if recovery_error.status_code != 422:
                        raise
            return {"matchings": [], "tracepoints": []}, None, [{
                "points": len(points), "detail": str(exc.detail),
                "start_point_index": point_offset,
                "end_point_index": point_offset + len(points) - 1,
            }]

        # Use a one-point overlap so splitting a trace never leaves a lone
        # coordinate.  The overlap is harmless because downstream coverage is
        # geometry based and already tolerates normal chunk overlap.
        midpoint = len(points) // 2
        left = points[: midpoint + 1]
        right = points[midpoint:]
        left_data, left_radius, left_failures = await match_chunk_resiliently(
            client, left, chunk_index, base_url, polite_delay_seconds,
            radius_attempts, retry_no_match, road_recovery, point_offset, subdivision_budget, subdivision_depth + 1,
        )
        right_data, right_radius, right_failures = await match_chunk_resiliently(
            client, right, chunk_index, base_url, polite_delay_seconds,
            radius_attempts, retry_no_match, road_recovery, point_offset + midpoint, subdivision_budget, subdivision_depth + 1,
        )
        return {
            "matchings": (left_data.get("matchings") or []) + (right_data.get("matchings") or []),
            "tracepoints": (left_data.get("tracepoints") or []) + (right_data.get("tracepoints") or []),
            "matched_point_indices": sorted(set(left_data.get("matched_point_indices") or [])
                | {midpoint + index for index in right_data.get("matched_point_indices") or []}),
            "road_recovery": (left_data.get("road_recovery") or []) + (right_data.get("road_recovery") or []),
            "road_distance_legs": (left_data.get("road_distance_legs") or []) + (right_data.get("road_distance_legs") or []),
            "road_distance_complete": left_data.get("road_distance_complete", True) and right_data.get("road_distance_complete", True),
        }, left_radius or right_radius, left_failures + right_failures

@app.middleware("http")
async def request_guard(request: Request, call_next):
    if request.url.path in RATE_LIMITED_PATHS or request.url.path.startswith("/map-context/v1/"):
        client = request.client.host if request.client else "unknown"
        now = time.monotonic()
        window = request_windows[client]
        while window and now - window[0] >= RATE_LIMIT_WINDOW_SECONDS:
            window.popleft()
        if len(window) >= RATE_LIMIT_REQUESTS:
            return JSONResponse(status_code=429, content={"detail": "Too many requests. Please retry shortly."})
        window.append(now)
    started = time.monotonic()
    response = await call_next(request)
    logger.info("request method=%s path=%s status=%s duration_ms=%d", request.method, request.url.path, response.status_code, (time.monotonic() - started) * 1000)
    return response

@app.on_event("startup")
async def startup_database() -> None:
    initialise_database()

@app.get("/")
async def root():
    return {
        "service": "UK Road Tracker API",
        "status": "ok",
        "matcher": "OSRM public demo",
        "version": "0.9.0",
        "feature": "UK motorway and A-road matching plus isolated pedestrian matching",
        "chunk_size": OSRM_CHUNK_SIZE,
    }

@app.get("/health")
async def health():
    return {"status": "ok", "version": "0.11.0", "road_recovery_version": 1, "road_distance_version": 3, "cycling_match_version": 1, "map_context_version": 1, "walking_outcome_version": 1, "walking_work_version": 2, "database": database_state}

@app.get("/reference-catalogue/status")
async def reference_catalogue():
    """Expose readiness of shared public UK references only."""
    return {
        "catalogue": reference_catalogue_status(),
        "contains_personal_data": False,
    }

@app.get("/import-coordinator/capabilities")
async def import_coordinator_capabilities():
    """Describe the privacy-safe first import slice without receiving travel data."""
    return {
        "contract_version": 1,
        "mode": "client_persisted",
        "accepted_source": "google_timeline",
        "accepts_personal_data": False,
        "remote_retention": "none",
        "message": "Timeline files, journeys and import progress remain on this device.",
    }

@app.post("/import-coordinator")
async def import_coordinator_handshake(payload: ImportCoordinatorHandshake):
    """Reject any attempt to introduce hidden journey uploads in this prototype."""
    if payload.contains_personal_data:
        raise HTTPException(
            status_code=400,
            detail="This coordinator does not accept Timeline files, journeys, routes or personal data.",
        )
    return {
        "compatible": True,
        "contract_version": payload.contract_version,
        "storage": "on_device",
        "remote_retention": "none",
    }

@app.get("/canonical-a-road/{road_ref}")
async def canonical_a_road(road_ref: str):
    """Return compact, exact-reference A-road geometry for the browser cache."""
    ref = re.sub(r"\s+", "", road_ref.upper())
    if not re.fullmatch(r"A\d+[A-Z]?", ref):
        raise HTTPException(status_code=400, detail="A numbered A-road reference is required.")
    if ref in CANONICAL_A_ROAD_CACHE:
        return CANONICAL_A_ROAD_CACHE[ref]

    # The boundary-aware regex also catches ways carrying multiple route refs.
    ref_pattern = rf"(^|[;,/]){re.escape(ref)}($|[;,/])"
    query = (
        "[out:json][timeout:60];"
        'way["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential)$"]'
        f'["ref"~"{ref_pattern}"](49.8,-8.7,60.9,2.1);out geom;'
    )
    elements = None
    last_error = None
    for endpoint in OVERPASS_INTERPRETER_URLS:
        try:
            async with httpx.AsyncClient(timeout=75.0, headers={"User-Agent": "Roadprints/0.9 (+https://adamdbird-gfc.github.io/uk-road-tracker/)"}) as client:
                response = await client.post(endpoint, data={"data": query})
            if response.status_code != 200:
                last_error = f"HTTP {response.status_code}"
                continue
            elements = response.json().get("elements") or []
            break
        except (httpx.HTTPError, ValueError) as exc:
            last_error = str(exc)
    if elements is None:
        raise HTTPException(status_code=502, detail="A-road reference service could not be reached. Please retry shortly.")

    ways = []
    for element in elements:
        coords = [
            [float(point["lon"]), float(point["lat"])]
            for point in element.get("geometry") or []
            if "lon" in point and "lat" in point
        ]
        if len(coords) >= 2:
            ways.append({"id": element.get("id"), "coords": coords})
    if not ways:
        raise HTTPException(status_code=404, detail=f"No OpenStreetMap reference geometry found for {ref}.")
    result = {"ref": ref, "ways": ways}
    CANONICAL_A_ROAD_CACHE[ref] = result
    return result

@app.get("/place-name")
async def place_name(lat: float, lng: float):
    key = f"{lat:.3f},{lng:.3f}"
    if key in PLACE_NAME_CACHE:
        return {"name": PLACE_NAME_CACHE[key]}
    try:
        async with httpx.AsyncClient(timeout=15.0, headers={"User-Agent": "Roadprints/0.7 (+https://adamdbird-gfc.github.io/uk-road-tracker/)"}) as client:
            response = await client.get(
                "https://nominatim.openstreetmap.org/reverse",
                params={"format": "jsonv2", "lat": lat, "lon": lng, "zoom": 14, "addressdetails": 1},
            )
        data = response.json() if response.status_code == 200 else {}
        address = data.get("address") or {}
        name = next((address.get(field) for field in ("town", "village", "suburb", "city_district", "city", "county", "state") if address.get(field)), None)
    except (httpx.HTTPError, ValueError):
        name = None
    result = name or "Local area"
    PLACE_NAME_CACHE[key] = result
    return {"name": result}

@app.get("/settlement-inventories/{settlement_code}")
async def get_settlement_inventory(settlement_code: str):
    code = settlement_code.upper()
    if not re.fullmatch(r"[A-Z]\d{8}", code):
        raise HTTPException(status_code=400, detail="A valid settlement code is required.")
    inventory = settlement_inventory_status(code)
    if inventory is None:
        raise HTTPException(status_code=404, detail="Settlement inventory status is unavailable.")
    return {"inventory": inventory, "contains_personal_data": False}


@app.get("/settlement-boundaries/{settlement_code}")
async def get_settlement_boundary(settlement_code: str):
    code = settlement_code.upper()
    if not re.fullmatch(r"[A-Z]\d{8}", code):
        raise HTTPException(status_code=400, detail="A valid settlement code is required.")
    boundary = settlement_boundary_geojson(code)
    if boundary is None:
        raise HTTPException(status_code=404, detail="Settlement boundary is unavailable.")
    return {"boundary": boundary, "contains_personal_data": False}


@app.post("/settlement-inventories/request")
async def request_inventory(payload: SettlementInventoryRequest):
    inventory = request_settlement_inventory(payload.settlement_code.upper())
    if inventory is None:
        raise HTTPException(status_code=404, detail="Settlement inventory request could not be registered.")
    return {"inventory": inventory, "contains_personal_data": False}


@app.post("/settlement-metadata")
async def get_settlement_metadata(payload: SettlementMetadataRequest):
    metadata = settlement_metadata(payload.names)
    if metadata is None:
        raise HTTPException(status_code=503, detail="Settlement metadata is unavailable.")
    return {"settlements": metadata, "contains_personal_data": False}


@app.post("/settlements-for-geometry")
async def settlements_for_geometry(payload: SettlementGeometryRequest):
    geometry=payload.geometry or {}
    geometry_type=geometry.get("type")
    coordinates=geometry.get("coordinates")
    if geometry_type not in {"LineString","MultiLineString"} or not coordinates:
        raise HTTPException(status_code=400,detail="A matched line geometry is required.")
    # The shared PostGIS catalogue is preferred whenever it has the relevant
    # public boundary. It reads the transient geometry and returns facts only;
    # no Journey or route record is stored remotely.
    catalogue_matches=find_settlements_for_geometry(geometry)
    if catalogue_matches:
        return {"settlements":catalogue_matches}

    arc_type="esriGeometryPolyline"
    paths=[coordinates] if geometry_type=="LineString" else coordinates
    url="https://services1.arcgis.com/ESMARspQHYMw9BZ9/arcgis/rest/services/BUA_2022_GB/FeatureServer/0/query"
    params={"geometry":json.dumps({"paths":paths}),"geometryType":arc_type,"inSR":"4326","spatialRel":"esriSpatialRelIntersects","outFields":"BUA22CD,BUA22NM","returnGeometry":"false","f":"json"}
    try:
        # A named road may have many matched step geometries.  Sending the
        # polyline in a GET query can exceed an intermediary URL limit and be
        # reported as a misleading 404. ArcGIS accepts the same parameters as
        # a form POST, keeping the geometry in the request body.
        async with httpx.AsyncClient(timeout=20.0) as client: response=await client.post(url,data=params)
        if response.status_code!=200: raise HTTPException(status_code=502,detail=f"ONS boundary query returned HTTP {response.status_code}.")
        return {"settlements":[{"code":f["attributes"].get("BUA22CD"),"name":f["attributes"].get("BUA22NM")} for f in response.json().get("features",[])]}
    except httpx.TimeoutException:
        raise HTTPException(status_code=504,detail="ONS boundary query timed out.")
    except httpx.HTTPError:
        raise HTTPException(status_code=502,detail="ONS boundary query failed.")

@app.post("/match")
async def match_journey(payload: MatchRequest):
    # The public driving router accepts ten trace coordinates; larger windows
    # trigger TooBig and recursive retries before any useful match.
    return await match_payload(payload, OSRM_BASE_URL, include_motorways=True,
                               road_recovery=payload.road_recovery,
                               chunk_size=10 if payload.road_recovery else OSRM_CHUNK_SIZE)

@app.get("/map-context/v1/{lat_cell}/{lon_cell}")
def map_context_area(lat_cell: int, lon_cell: int):
    try:
        document = shared_area(os.getenv("DATABASE_URL"), lat_cell, lon_cell)
        return JSONResponse(document, headers={"Cache-Control": "public, max-age=3600"})
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except ContextUnavailable as exc:
        raise HTTPException(status_code=503, detail="Map context temporarily unavailable; recording can continue.",
                            headers={"Retry-After": str(exc.retry_after)}) from exc


def recorded_walking_result(point_count):
    return {"status": "recorded", "walking_outcome": "insufficient_detail" if point_count <= 3 else "no_route_found",
            "input_points": point_count, "matched_tracepoints": 0,
            "matched_point_indices": [], "unmatched_point_indices": list(range(point_count)),
            "geojson": {"type": "FeatureCollection", "features": []},
            "road_geojson": {"type": "FeatureCollection", "features": []}}


@app.post("/match-walking", response_class=WalkingJSONResponse)
async def match_walking_activity(payload: MatchRequest):
    budget = WalkingWorkBudget() if payload.walking_recovery else None
    token = walking_work.set(budget)
    status = 'failed'
    try:
        result = await _match_walking_activity(payload)
        status = result.get('walking_outcome', result.get('status', 'ok'))
        if budget: result['matcher_work'] = budget.summary()
        return result
    finally:
        if budget:
            summary = budget.summary()
            logger.info("walking_work points=%s calls=%s limited=%s elapsed_ms=%s outcome=%s timeouts=%s call_limit=%s time_limit=%s",
                        len(payload.points), summary['router_calls'], summary['limited_calls'], summary['elapsed_ms'], status,
                        summary['upstream_timeouts'], summary['call_limit'], summary['time_limit'])
        walking_work.reset(token)


async def _match_walking_activity(payload: MatchRequest):
    if payload.walking_recovery and len(payload.points) <= 2:
        return recorded_walking_result(len(payload.points))
    # The preloaded shared public reference is used first. The request is
    # read-only and transient: no Timeline route data is retained by Postgres.
    lock_started = time.perf_counter()
    try:
        await asyncio.wait_for(REFERENCE_MATCH_LOCK.acquire(), timeout=5.0)
    except asyncio.TimeoutError as exc:
        raise HTTPException(
            status_code=503, detail="Walking matcher is busy. Retry this journey shortly.",
            headers={"Retry-After": "30"},
        ) from exc
    lock_ms = (time.perf_counter()-lock_started)*1000
    reference_started = time.perf_counter()
    try:
        reference_match = await asyncio.to_thread(
            match_pedestrian_reference,
            [{"lat": point.lat, "lng": point.lng, "accuracy_m": point.accuracy_m} for point in payload.points],
        )
    finally:
        REFERENCE_MATCH_LOCK.release()
    if reference_match:
        reference_match["request_profile"] = {"lock_wait_ms": round(lock_ms,2),
            "reference_ms": round((time.perf_counter()-reference_started)*1000,2)}
        return reference_match
    # Other areas retain the established pedestrian-router path until their
    # equivalent public reference catalogue is loaded and verified.
    try:
        return await asyncio.wait_for(match_payload(
            payload,
            FOOT_OSRM_BASE_URL,
            include_motorways=False,
            polite_delay_seconds=1.05,
            radius_attempts=FOOT_RADIUS_ATTEMPTS,
            retry_no_match=True,
            deduplicate_distance=payload.walking_recovery,
            disjoint_chunks=payload.walking_recovery,
        ), timeout=55.0)
    except HTTPException as exc:
        if payload.walking_recovery and exc.status_code == 422 and (
                "NoMatch" in str(exc.detail) or str(exc.detail) == "The matcher returned no route geometry."):
            return recorded_walking_result(len(payload.points))
        raise
    except asyncio.TimeoutError as exc:
        raise HTTPException(
            status_code=504,
            detail="Walking matching exceeded its time limit. Your saved GPS route can be retried later.",
        ) from exc

@app.post("/match-cycling")
async def match_cycling_activity(payload: MatchRequest):
    # A separate graph is essential: a profile name in the URL cannot turn
    # the car or pedestrian graph into a bicycle network.
    try:
        result = await asyncio.wait_for(match_payload(
            payload, CYCLE_OSRM_BASE_URL, include_motorways=False,
            radius_attempts=[20, 10, 5], retry_no_match=True,
            chunk_size=8, deduplicate_distance=True,
        ), timeout=55.0)
    except asyncio.TimeoutError as exc:
        raise HTTPException(status_code=504, detail="Cycling matching exceeded its time limit. Your saved GPS route can be retried later.") from exc
    except HTTPException as exc:
        if exc.status_code == 502:
            raise HTTPException(status_code=502, detail="The cycling matcher could not be reached. Your saved GPS route can be retried later.") from exc
        raise
    # OSRM steps omit access/highway tags. Preserve their geometry for future
    # cycle exploration, without treating a path's name/ref as road completion.
    result["cycling_geojson"] = result["road_geojson"]
    result["road_geojson"] = {"type": "FeatureCollection", "features": []}
    result["matching_mode"] = "cycling"
    result["matcher"] = "osrm_bicycle_v1"
    result["coverage_attribution"] = "cycle_geometry_only"
    return result

async def match_payload(
    payload: MatchRequest,
    base_url: str,
    include_motorways: bool,
    polite_delay_seconds: float = 0.0,
    radius_attempts=RADIUS_ATTEMPTS,
    retry_no_match: bool = False,
    road_recovery: bool = False,
    chunk_size: int = OSRM_CHUNK_SIZE,
    deduplicate_distance: bool = False,
    disjoint_chunks: bool = False,
):
    if len(payload.points) < 2:
        raise HTTPException(status_code=400, detail="At least two coordinates are required.")

    # Share a waypoint, never a travelled interval, for captured-road recovery.
    # Dropped waypoints otherwise give overlapping chunks differently bounded
    # legs whose distances cannot safely be deduplicated.
    overlap = 1 if road_recovery or disjoint_chunks else OSRM_CHUNK_OVERLAP
    chunks = chunk_points(payload.points, chunk_size, overlap)
    features = []
    cycling_source_features = []
    motorway_features = []
    a_road_features = []
    road_features = []
    other_road_distance_m = 0.0
    matched_distance_m = 0.0
    matched_input_indices = set()
    tracepoints_seen = 0
    failed_sections = []
    recovered_sections = []
    subdivision_budget = [16] if disjoint_chunks and base_url == FOOT_OSRM_BASE_URL else None
    road_distance_legs = {}
    road_distance_complete = True

    try:
        async with httpx.AsyncClient(
            timeout=45.0,
            headers={"User-Agent": "Roadprints-POC/0.7 (+https://adamdbird-gfc.github.io/uk-road-tracker/)"},
        ) as client:
            for chunk_index, chunk in enumerate(chunks):
                work = walking_work.get() if base_url == FOOT_OSRM_BASE_URL else None
                if work and work.exhausted():
                    for omitted in range(chunk_index, len(chunks)):
                        start = omitted * max(1, chunk_size-overlap)
                        failed_sections.append({'points': len(chunks[omitted]), 'detail': 'pedestrian_work_limit',
                                                'start_point_index': start, 'end_point_index': start+len(chunks[omitted])-1})
                    break
                if chunk_index and polite_delay_seconds:
                    await asyncio.sleep(polite_delay_seconds)
                chunk_start = chunk_index * max(1, chunk_size - overlap)
                data, radius_used, chunk_failures = await match_chunk_resiliently(
                    client,
                    chunk,
                    chunk_index,
                    base_url,
                    polite_delay_seconds,
                    radius_attempts,
                    retry_no_match,
                    road_recovery,
                    chunk_start,
                    subdivision_budget,
                )
                failed_sections.extend(chunk_failures)
                recovered_sections.extend(data.get("road_recovery") or [])
                if deduplicate_distance:
                    data["road_distance_legs"], data["road_distance_complete"] = matched_road_legs(data, chunk_start)
                if road_recovery or deduplicate_distance:
                    road_distance_complete = road_distance_complete and data.get("road_distance_complete", True)
                    for leg in data.get("road_distance_legs") or []:
                        key = (leg["start_point_index"], leg["end_point_index"])
                        road_distance_legs.setdefault(key, leg["distance_m"])

                for matching_index, matching in enumerate(data.get("matchings") or []):
                    geometry = matching.get("geometry")
                    if geometry:
                        distance = float(matching.get("distance") or 0.0)
                        matched_distance_m += distance
                        if base_url == CYCLE_OSRM_BASE_URL:
                            cycling_source_features.append(cycling_feature_evidence(
                                matching, len(features), data.get("data_version")))
                        features.append({
                            "type": "Feature",
                            "properties": {
                                "chunk_index": chunk_index,
                                "matching_index": matching_index,
                                "confidence": matching.get("confidence"),
                                "distance_m": distance,
                                "radius_m": radius_used,
                            },
                            "geometry": geometry,
                        })

                    for leg in matching.get("legs") or []:
                        for step in leg.get("steps") or []:
                            motorway_road_refs = motorway_refs(step.get("ref"))
                            a_road_refs_for_step = a_road_refs(step.get("ref"))
                            step_geometry = step.get("geometry")
                            if not step_geometry:
                                continue
                            # Retain the OSRM step attribution for Road discovery.
                            # Unlike the route overview, this identifies the actual
                            # named or numbered road beneath each part of the trip.
                            road_features.append({
                                "type": "Feature",
                                "properties": {
                                    "road_ref": step.get("ref") or "",
                                    "name": step.get("name") or "",
                                    "distance_m": float(step.get("distance") or 0.0),
                                    "chunk_index": chunk_index,
                                },
                                "geometry": step_geometry,
                            })
                            if not include_motorways:
                                continue
                            for road_ref in motorway_road_refs:
                                motorway_features.append({
                                    "type": "Feature",
                                    "properties": {
                                        "road_ref": road_ref,
                                        "name": step.get("name") or "",
                                        "distance_m": float(step.get("distance") or 0.0),
                                        "chunk_index": chunk_index,
                                    },
                                    "geometry": step_geometry,
                                })
                            for road_ref in a_road_refs_for_step:
                                a_road_features.append({
                                    "type": "Feature",
                                    "properties": {
                                        "road_ref": road_ref,
                                        "name": step.get("name") or "",
                                        "distance_m": float(step.get("distance") or 0.0),
                                        "chunk_index": chunk_index,
                                        "road_region": a_road_region(step_geometry),
                                    },
                                    "geometry": step_geometry,
                                })
                            if not motorway_road_refs and not a_road_refs_for_step:
                                # Other roads only feed the aggregate. Returning
                                # their step geometry duplicates almost every
                                # ordinary journey, which is prohibitively heavy
                                # on a phone during a large import.
                                other_road_distance_m += float(step.get("distance") or 0.0)

                tracepoints = data.get("tracepoints") or []
                chunk_start = chunk_index * max(1, chunk_size - overlap)
                matched_input_indices.update(
                    chunk_start + index for index in data.get("matched_point_indices") or []
                    if chunk_start + index < len(payload.points)
                )
                tracepoints_seen += len(tracepoints) + sum(failure["points"] for failure in chunk_failures if not failure.get("response_received"))

    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail=f"Road matcher could not be reached: {exc}") from exc

    if not features and any(failure.get("detail") in {"pedestrian_work_limit", "pedestrian_upstream_timeout"} for failure in failed_sections):
        raise HTTPException(status_code=503, detail="Walking search work limit reached. The GPS evidence can be retried later.", headers={"Retry-After": "60"})
    if not features:
        raise HTTPException(status_code=422, detail="The matcher returned no route geometry.")

    if road_recovery or deduplicate_distance:
        previous_end = -1
        for start, end in sorted(road_distance_legs):
            # A dropped waypoint can produce differently bounded overlapping
            # legs. Do not claim a verified distance unless overlap is exact.
            if start < previous_end:
                road_distance_complete = False
            previous_end = max(previous_end, end)

    result = {
        "status": "ok",
        "input_points": len(payload.points),
        "chunks_used": len(chunks),
        "points_sent_to_matcher": tracepoints_seen,
        "matched_tracepoints": len(matched_input_indices),
        "matched_point_indices": sorted(matched_input_indices),
        "unmatched_point_indices": sorted(set(range(len(payload.points))) - matched_input_indices),
        "road_recovery": recovered_sections,
        "failed_sections": failed_sections,
        "matched_distance_m": round(sum(road_distance_legs.values()) if (road_recovery or deduplicate_distance) and road_distance_complete else matched_distance_m, 1),
        "matched_distance_is_deduplicated": bool((road_recovery or deduplicate_distance) and road_distance_complete and road_distance_legs),
        "geojson": {"type": "FeatureCollection", "features": features},
        "motorway_geojson": {"type": "FeatureCollection", "features": motorway_features},
        "a_road_geojson": {"type": "FeatureCollection", "features": a_road_features},
        "road_geojson": {"type": "FeatureCollection", "features": road_features},
        "other_road_distance_m": round(other_road_distance_m, 1),
    }
    if road_recovery:
        result["road_distance_evidence_version"] = 1
    if base_url == CYCLE_OSRM_BASE_URL:
        result["cycling_path_evidence"] = cycling_evidence(cycling_source_features)
    return result
