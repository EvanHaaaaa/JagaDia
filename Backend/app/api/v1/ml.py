
from pathlib import Path
import json
import math
from pydantic import BaseModel, Field

from fastapi import APIRouter, HTTPException
from fastapi.responses import JSONResponse

router = APIRouter(
    prefix="/api/v1/ml",
    tags=["Machine Learning"],
)

# Lokasi root project JagaDia
PROJECT_ROOT = Path(__file__).resolve().parents[4]

# File hasil inference dari ML
RISK_ZONES_FILE = (
        PROJECT_ROOT
        / "ML"
        / "data"
        / "processed"
        / "risk_zones.geojson"
)


@router.get("/risk-zones")
def get_risk_zones():
    """
    Mengambil hasil clustering DBSCAN berupa GeoJSON
    untuk ditampilkan pada peta aplikasi JagaDia.
    """

    if not RISK_ZONES_FILE.exists():
        raise HTTPException(
            status_code=404,
            detail="File risk_zones.geojson belum tersedia.",
        )

    try:
        with open(RISK_ZONES_FILE, "r", encoding="utf-8") as file:
            geojson = json.load(file)

        if geojson.get("type") != "FeatureCollection":
            raise HTTPException(
                status_code=500,
                detail="Format GeoJSON tidak valid.",
            )

        return JSONResponse(content=geojson)

    except json.JSONDecodeError:
        raise HTTPException(
            status_code=500,
            detail="File GeoJSON gagal dibaca karena format JSON tidak valid.",
        )

# ============================================================
# ROUTE RISK ASSESSMENT
# ============================================================

class RouteCandidate(BaseModel):
    route_id: str
    coordinates: list[list[float]] = Field(min_length=2)


class RouteRiskRequest(BaseModel):
    risk_key: str = "risk_night"
    routes: list[RouteCandidate] = Field(min_length=1)


def haversine_meters(lon1, lat1, lon2, lat2):
    earth_radius = 6371000

    lat1 = math.radians(lat1)
    lat2 = math.radians(lat2)
    delta_lat = math.radians(lat2 - lat1)
    delta_lon = math.radians(lon2 - lon1)

    a = (
            math.sin(delta_lat / 2) ** 2
            + math.cos(lat1)
            * math.cos(lat2)
            * math.sin(delta_lon / 2) ** 2
    )

    return 2 * earth_radius * math.asin(math.sqrt(a))


def interpolate_coordinate(start, end, fraction):
    return [
        start[0] + (end[0] - start[0]) * fraction,
        start[1] + (end[1] - start[1]) * fraction,
        ]


def calculate_point_risk(lon, lat, zones, risk_key):
    maximum_risk = 0.0

    for zone in zones:
        geometry = zone.get("geometry", {})
        properties = zone.get("properties", {})

        if geometry.get("type") != "Point":
            continue

        center = geometry.get("coordinates", [])
        if len(center) < 2:
            continue

        radius = float(properties.get("radius", 0))
        risk = float(properties.get(risk_key, 0))

        if radius <= 0:
            continue

        distance = haversine_meters(
            lon, lat,
            float(center[0]), float(center[1])
        )

        if distance <= radius:
            exposure = risk * max(0.0, 1.0 - distance / radius)
            maximum_risk = max(maximum_risk, exposure)

    return maximum_risk


def analyze_route(route, zones, risk_key):
    coordinates = route.coordinates

    total_distance = 0.0
    weighted_risk = 0.0

    safe_distance = 0.0
    caution_distance = 0.0
    risky_distance = 0.0

    features = []

    for index in range(len(coordinates) - 1):
        start = coordinates[index]
        end = coordinates[index + 1]

        if len(start) < 2 or len(end) < 2:
            raise ValueError("Koordinat rute harus berformat [longitude, latitude]")

        lon1, lat1 = float(start[0]), float(start[1])
        lon2, lat2 = float(end[0]), float(end[1])

        distance = haversine_meters(lon1, lat1, lon2, lat2)

        if distance <= 0:
            continue

        # Sampling setiap maksimal 20 meter.
        steps = max(1, math.ceil(distance / 20.0))
        segment_length = distance / steps

        for step in range(steps):
            fraction_start = step / steps
            fraction_end = (step + 1) / steps
            fraction_mid = (fraction_start + fraction_end) / 2

            point_start = interpolate_coordinate(
                start, end, fraction_start
            )
            point_end = interpolate_coordinate(
                start, end, fraction_end
            )
            point_mid = interpolate_coordinate(
                start, end, fraction_mid
            )

            exposure = calculate_point_risk(
                point_mid[0],
                point_mid[1],
                zones,
                risk_key
            )

            if exposure >= 0.7:
                level = "risky"
                risky_distance += segment_length
                color = "#E04B4B"
            elif exposure >= 0.4:
                level = "caution"
                caution_distance += segment_length
                color = "#F5A623"
            else:
                level = "safe"
                safe_distance += segment_length
                color = "#2E9E6B"

            total_distance += segment_length
            weighted_risk += exposure * segment_length

            features.append({
                "type": "Feature",
                "properties": {
                    "risk": round(exposure, 4),
                    "level": level,
                    "color": color,
                    "distance_meters": round(segment_length, 2)
                },
                "geometry": {
                    "type": "LineString",
                    "coordinates": [point_start, point_end]
                }
            })

    if total_distance <= 0:
        raise ValueError("Panjang rute tidak valid.")

    average_risk = weighted_risk / total_distance
    safety_score = round((1.0 - average_risk) * 100)

    if average_risk >= 0.7:
        route_level = "risky"
    elif average_risk >= 0.4:
        route_level = "caution"
    else:
        route_level = "safe"

    return {
        "route_id": route.route_id,
        "distance_meters": round(total_distance, 2),
        "safety_score": safety_score,
        "risk_level": route_level,
        "average_risk": round(average_risk, 4),
        "risk_distribution": {
            "safe_percent": round(safe_distance / total_distance * 100, 2),
            "caution_percent": round(caution_distance / total_distance * 100, 2),
            "risky_percent": round(risky_distance / total_distance * 100, 2)
        },
        "segments": {
            "type": "FeatureCollection",
            "features": features
        }
    }


@router.post("/route-risk")
def analyze_route_risk(request: RouteRiskRequest):
    allowed_risk_keys = {
        "risk_now",
        "risk_1h",
        "risk_night"
    }

    if request.risk_key not in allowed_risk_keys:
        raise HTTPException(
            status_code=400,
            detail="risk_key tidak valid."
        )

    if not RISK_ZONES_FILE.exists():
        raise HTTPException(
            status_code=404,
            detail="File risk_zones.geojson belum tersedia."
        )

    try:
        with open(RISK_ZONES_FILE, "r", encoding="utf-8") as file:
            geojson = json.load(file)

        if geojson.get("type") != "FeatureCollection":
            raise HTTPException(
                status_code=500,
                detail="Format GeoJSON tidak valid."
            )

        zones = geojson.get("features", [])

        results = [
            analyze_route(route, zones, request.risk_key)
            for route in request.routes
        ]

        return {
            "success": True,
            "risk_key": request.risk_key,
            "routes": results
        }

    except ValueError as error:
        raise HTTPException(
            status_code=400,
            detail=str(error)
        )
    except json.JSONDecodeError:
        raise HTTPException(
            status_code=500,
            detail="File GeoJSON tidak valid."
        )

