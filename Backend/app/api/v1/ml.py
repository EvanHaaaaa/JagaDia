
from pathlib import Path
import json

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
