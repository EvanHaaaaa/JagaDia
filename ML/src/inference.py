
from pathlib import Path
import json

import pandas as pd

from clustering import (
    fit_spatial_dbscan,
    summarize_clusters,
    export_risk_zones_geojson,
)


# Lokasi berdasarkan struktur project JagaDia
BASE_DIR = Path(__file__).resolve().parents[1]

INPUT_FILE = BASE_DIR / "data" / "processed" / "coordinate_audit.csv"
OUTPUT_FILE = BASE_DIR / "data" / "processed" / "risk_zones.geojson"


def generate_risk_zones():
    print("=== JAGADIA ML INFERENCE ===")

    # 1. Baca dataset hasil preprocessing
    df = pd.read_csv(INPUT_FILE)

    print(f"Total data awal: {len(df)}")

    # 2. Gunakan koordinat yang sudah dinormalisasi
    df = df.dropna(
        subset=["latitude_normalized", "longitude_normalized"]
    ).copy()

    print(f"Data dengan koordinat lengkap: {len(df)}")

    # 3. Sesuaikan nama kolom dengan clustering.py
    df = df.rename(
        columns={
            "latitude_normalized": "lat",
            "longitude_normalized": "lon",
            "jenis_rawan": "jenis_gabung",
        }
    )

    # 4. Jalankan DBSCAN
    clustered_df, db_model = fit_spatial_dbscan(
        df,
        lat_col="lat",
        lon_col="lon",
        eps_meters=350,
        min_samples=4,
    )

    print("\nDistribusi hasil clustering:")
    print(clustered_df["cluster_id"].value_counts().to_string())

    # 5. Ringkas hasil cluster
    summary_df = summarize_clusters(
        clustered_df,
        lat_col="lat",
        lon_col="lon",
        crime_col="jenis_gabung",
    )

    print(f"\nJumlah cluster yang diringkas: {len(summary_df)}")

    # 6. Ekspor menjadi GeoJSON
    export_risk_zones_geojson(
        summary_df,
        OUTPUT_FILE,
        format_type="point",
    )

    # 7. Hapus informasi insiden sintetis dari output
    # karena timestamp pada clustering.py dibuat secara acak.
    with open(OUTPUT_FILE, "r", encoding="utf-8") as file:
        geojson = json.load(file)

    for feature in geojson.get("features", []):
        properties = feature.get("properties", {})
        properties.pop("incidents", None)

    with open(OUTPUT_FILE, "w", encoding="utf-8") as file:
        json.dump(geojson, file, ensure_ascii=False, indent=2)

    print("\n=== INFERENCE SELESAI ===")
    print(f"Output: {OUTPUT_FILE}")


if __name__ == "__main__":
    generate_risk_zones()