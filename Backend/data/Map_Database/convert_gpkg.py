import re
import sqlite3
import geopandas as gpd
import pandas as pd

INPUT = r"C:\PPTI_2025-2027\Cawu_4\Software Engineer\Database_project\planet_106.606,-6.371_107.002,-6.071-geopackage\planet_106.606,-6.371_107.002,-6.071.gpkg"
OUTPUT = "jakarta.db"
CATS = ["amenity", "shop", "tourism", "leisure", "office", "healthcare", "historic"]
TAG_RE = re.compile(r'"([^"]+)"=>"((?:[^"\\]|\\.)*)"')


def parse_tags(s):
    """Ubah teks other_tags menjadi dictionary."""
    if not isinstance(s, str):
        return {}
    return dict(TAG_RE.findall(s))


def as_text(v):
    """Kembalikan teks jika valid, selain itu None (menangani NaN/kosong)."""
    return v if isinstance(v, str) and v else None


def load(layer):
    gdf = gpd.read_file(INPUT, layer=layer)
    gdf = gdf[gdf["name"].notna()].copy()
    print(layer, "bernama:", len(gdf))

    # titik tengah untuk gedung/area
    pts = gdf.geometry.representative_point()
    lats = pts.y.values
    lons = pts.x.values

    rows = gdf.drop(columns="geometry").to_dict("records")

    names, cats, addrs = [], [], []
    for row in rows:
        tags = parse_tags(row.get("other_tags"))

        # cari kategori: kolom dulu, lalu other_tags
        cat = None
        for k in CATS:
            v = as_text(row.get(k)) or tags.get(k)
            if v:
                cat = f"{k}:{v}"
                break

        # alamat: addr:street + nomor, cadangan kolom address
        street = tags.get("addr:street")
        num = tags.get("addr:housenumber")
        addr = " ".join(x for x in [street, num] if x) or as_text(row.get("address"))

        names.append(row["name"])
        cats.append(cat)
        addrs.append(addr)

    out = pd.DataFrame({
        "name": names,
        "category": cats,
        "lat": lats,
        "lon": lons,
        "address": addrs,
    })
    return out[out["category"].notna()]


frames = [load("points"), load("multipolygons")]
df = pd.concat(frames, ignore_index=True)
df.insert(0, "id", range(1, len(df) + 1))

con = sqlite3.connect(OUTPUT)
con.executescript("""
DROP TABLE IF EXISTS place;
CREATE TABLE place (
  id INTEGER PRIMARY KEY NOT NULL,
  name TEXT,
  category TEXT,
  lat REAL NOT NULL,
  lon REAL NOT NULL,
  address TEXT
);
""")
con.executemany("INSERT INTO place VALUES (?,?,?,?,?,?)",
                df.itertuples(index=False, name=None))
con.execute("CREATE INDEX index_place_lat_lon ON place(lat, lon)")
con.execute("CREATE INDEX index_place_name ON place(name)")
con.commit()
con.close()
print("Selesai:", len(df), "tempat")