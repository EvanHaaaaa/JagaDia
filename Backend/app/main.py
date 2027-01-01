import math
import os
import re
from contextlib import asynccontextmanager

from dotenv import load_dotenv
from fastapi import FastAPI, Query
from fastapi.middleware.cors import CORSMiddleware
from psycopg.rows import dict_row
from psycopg_pool import AsyncConnectionPool
from app.api.v1.auth import router as auth_router
from app.api.v1.ml import router as ml_router

load_dotenv()

CONNINFO = (
    f"host={os.getenv('DB_HOST', 'localhost')} port={os.getenv('DB_PORT', '5432')} "
    f"dbname={os.getenv('DB_NAME', 'jagadia')} user={os.getenv('DB_USER', 'postgres')} "
    f"password={os.getenv('DB_PASSWORD', '')}"
)

# Tempat yang lebih "layak dicari" diberi bonus; tempat remeh sedikit dikurangi.
CATEGORY_BONUS = {
    "railway=station": 0.30, "public_transport=station": 0.30,
    "shop=mall": 0.25, "tourism=attraction": 0.60, "tourism=yes": 0.90, "tourism=museum": 0.20,
    "tourism=theme_park": 0.20, "tourism=hotel": 0.10,
    "amenity=hospital": 0.20, "amenity=university": 0.20,
    "amenity=marketplace": 0.15, "amenity=police": 0.10,
    "leisure=park": 0.10, "leisure=stadium": 0.15,
}

SQL = """
WITH q AS (SELECT %(q)s::text AS t, %(pat)s::text AS pat)
SELECT p.name, p.address, p.lat, p.lon, p.category,
       similarity(p.search_text, q.t) AS sim,
       (p.search_text = q.t) AS exact,
       (p.search_text LIKE q.t || '%%') AS prefix,
       (p.search_text LIKE '%% ' || q.t || '%%') AS word_start
FROM places p, q
WHERE p.search_text LIKE q.pat OR p.search_text %% q.t
ORDER BY (p.search_text = q.t) DESC,
         (p.search_text LIKE q.t || '%%') DESC,
         similarity(p.search_text, q.t) DESC
LIMIT %(cand)s
"""


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.pool = AsyncConnectionPool(
        CONNINFO, min_size=1, max_size=5, open=False,
        kwargs={"row_factory": dict_row, "options": "-c client_encoding=UTF8"},
    )
    await app.state.pool.open()
    yield
    await app.state.pool.close()


app = FastAPI(title="JagaDia Location Search", version="1.0.0", lifespan=lifespan)
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["GET"], allow_headers=["*"])
app.include_router(auth_router)
app.include_router(ml_router)

def normalize(text: str) -> str:
    text = re.sub(r"[^\w ]+|_", " ", text.lower())
    return re.sub(r"\s+", " ", text).strip()


def like_escape(s: str) -> str:
    return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")


def meters(lat1, lon1, lat2, lon2) -> float:
    dy = (lat2 - lat1) * 111_320
    dx = (lon2 - lon1) * 111_320 * math.cos(math.radians((lat1 + lat2) / 2))
    return math.hypot(dx, dy)


def score(row, lat, lon) -> float:
    s = row["sim"]
    if row["exact"]:
        s += 1.0
    elif row["prefix"]:
        s += 0.6
    elif row["word_start"]:
        s += 0.3
    s += CATEGORY_BONUS.get(row["category"], 0.0)
    if lat is not None and lon is not None:  # prioritaskan yang dekat pengguna
        s += max(0.0, 0.25 - meters(lat, lon, row["lat"], row["lon"]) / 40_000)
    return s


def dedupe(rows, limit):
    """Buang titik ganda: nama sama dan jaraknya kurang dari 150 m."""
    kept = []
    for r in rows:
        key = normalize(r["name"])
        if any(key == normalize(k["name"]) and
               meters(r["lat"], r["lon"], k["lat"], k["lon"]) < 150 for k in kept):
            continue
        kept.append(r)
        if len(kept) == limit:
            break
    return kept


@app.get("/api/v1/locations/search")
async def search_locations(
        q: str = Query(..., min_length=1, max_length=100),
        limit: int = Query(10, ge=1, le=20),
        lat: float | None = Query(None, ge=-90, le=90),
        lon: float | None = Query(None, ge=-180, le=180),
):
    term = normalize(q)
    if len(term) < 2:
        return {"query": q, "results": [], "message": "Ketik minimal 2 karakter"}

    params = {"q": term, "pat": f"%{like_escape(term)}%", "cand": 200}
    async with app.state.pool.connection() as conn:
        rows = await (await conn.execute(SQL, params)).fetchall()

    rows.sort(key=lambda r: score(r, lat, lon), reverse=True)
    rows = dedupe(rows, limit)

    if not rows:
        return {"query": q, "results": [], "message": "Lokasi tidak ditemukan"}
    return {
        "query": q,
        "message": f"Ditemukan {len(rows)} lokasi",
        "results": [
            {"name": r["name"], "address": r["address"],
             "coordinate": {"latitude": r["lat"], "longitude": r["lon"]}}
            for r in rows
        ],
    }


@app.get("/health")
async def health():
    async with app.state.pool.connection() as conn:
        n = (await (await conn.execute("SELECT count(*) AS n FROM places")).fetchone())["n"]
    return {"status": "ok", "places": n}