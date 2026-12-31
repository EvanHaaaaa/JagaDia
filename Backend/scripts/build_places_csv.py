"""Ubah hasil Overpass (jakarta_place.json) menjadi places.csv yang bersih.

Pakai:  python build_places_csv.py jakarta_place.json places.csv
"""
import csv, json, re, sys, collections

SRC = sys.argv[1] if len(sys.argv) > 1 else "jakarta_place.json"
DST = sys.argv[2] if len(sys.argv) > 2 else "places.csv"

CAT_KEYS = ["amenity", "shop", "tourism", "railway", "public_transport", "leisure", "office"]
CITY_MAP = {  # normalisasi penulisan kota administrasi
    "jakarta barat": "Jakarta Barat", "west jakarta": "Jakarta Barat",
    "jakarta selatan": "Jakarta Selatan", "south jakarta": "Jakarta Selatan",
    "jakarta timur": "Jakarta Timur", "east jakarta": "Jakarta Timur",
    "jakarta pusat": "Jakarta Pusat", "central jakarta": "Jakarta Pusat",
    "jakarta utara": "Jakarta Utara", "north jakarta": "Jakarta Utara",
    "kepulauan seribu": "Kepulauan Seribu",
}


def coord(e):
    if "lat" in e:
        return e["lat"], e["lon"]
    c = e.get("center")
    return (c["lat"], c["lon"]) if c else (None, None)


def norm_city(raw):
    if not raw:
        return None
    low = raw.lower()
    for k, v in CITY_MAP.items():  # cocok juga untuk "Cengkareng Timur, West Jakarta"
        if k in low:
            return v
    return None


def category(t):
    for k in CAT_KEYS:
        if k in t:
            return f"{k}={t[k]}"
    return "other"


def search_text(t):
    parts = [t.get("name", ""), t.get("alt_name", ""), t.get("name:id", ""),
             t.get("name:en", ""), t.get("short_name", "")]
    s = " ".join(p for p in parts if p).lower()
    s = re.sub(r"[^\w ]+|_", " ", s)  # \w = huruf/angka semua bahasa (Unicode)
    return re.sub(r"\s+", " ", s).strip()


def build_address(t, city):
    street = t.get("addr:street") or t.get("addr:full") or ""
    no = t.get("addr:housenumber", "")
    kel = t.get("addr:subdistrict", "")
    kec = t.get("addr:district", "")
    bits = [f"{street} {no}".strip() if street else "",
            f"Kel. {kel}" if kel else "", f"Kec. {kec}" if kec else "",
            city or "", "DKI Jakarta"]
    return ", ".join(b for b in bits if b)


rows, seen = [], set()
dup = 0
for e in json.load(open(SRC, encoding="utf-8"))["elements"]:
    t = e.get("tags", {})
    name = (t.get("name") or "").strip()
    lat, lon = coord(e)
    if not name or lat is None:
        continue
    # buang duplikat: nama sama + titik sangat berdekatan (~11 m)
    key = (name.lower(), round(lat, 4), round(lon, 4))
    if key in seen:
        dup += 1
        continue
    seen.add(key)
    city = norm_city(t.get("addr:city")) or norm_city(t.get("addr:province"))
    rows.append({
        "osm_type": e["type"], "osm_id": e["id"], "name": name,
        "alt_names": "; ".join(x for x in [t.get("alt_name"), t.get("name:id"), t.get("name:en")] if x),
        "category": category(t), "address": build_address(t, city),
        "kota_adm": city or "", "postcode": t.get("addr:postcode", ""),
        "lat": round(lat, 7), "lon": round(lon, 7), "search_text": search_text(t),
    })

with open(DST, "w", newline="", encoding="utf-8") as f:
    w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
    w.writeheader()
    w.writerows(rows)

print(f"Tertulis {len(rows)} baris ke {DST} (duplikat dibuang: {dup})")
print("Punya kota_adm:", sum(1 for r in rows if r["kota_adm"]))
print("Kategori teratas:", collections.Counter(r["category"] for r in rows).most_common(5))