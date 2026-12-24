import json
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from fastapi import APIRouter
from pydantic import BaseModel, Field

from auth import connect

router = APIRouter(prefix="/api/v1/history", tags=["history"])


class HistoryRequest(BaseModel):
    origin_lat: float = Field(ge=-90, le=90)
    origin_lon: float = Field(ge=-180, le=180)
    destination: str = Field(min_length=1, max_length=800)


def reverse_geocode(lat: float, lon: float) -> str:
    """Ubah koordinat jadi alamat (OpenStreetMap). Kalau gagal, simpan koordinatnya."""
    query = urlencode({"format": "jsonv2", "lat": lat, "lon": lon, "accept-language": "id"})
    request = Request(
        "https://nominatim.openstreetmap.org/reverse?" + query,
        headers={"User-Agent": "JagaDiaApp/1.0 (tugas kuliah)"},
        )
    try:
        with urlopen(request, timeout=5) as response:
            address = json.load(response).get("display_name")
    except (OSError, ValueError):
        address = None
    return address or f"{lat:.5f}, {lon:.5f}"


@router.post("", status_code=201)
def save_history(data: HistoryRequest):
    origin = reverse_geocode(data.origin_lat, data.origin_lon)

    with connect() as conn:  # commit otomatis; waktu disimpan sebagai WIB
        conn.execute(
            "INSERT INTO riwayat_pencarian_pengguna "
            "(waktu_pencarian, titik_awal, titik_tujuan) "
            "VALUES (now() AT TIME ZONE 'Asia/Jakarta', %s, %s)",
            (origin, data.destination),
        )

    return {"success": True}