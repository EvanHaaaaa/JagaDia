# JagaDia Backend

Dokumentasi instalasi, konfigurasi database PostgreSQL, aktivasi Python virtual environment, dan menjalankan API backend JagaDia.

> **Catatan integrasi data:** Folder Google Drive [Database_JagaDia](https://drive.google.com/drive/folders/1AB_LiWD4t4Uoj4AYSYi-LQUArnYOr51f) menjadi sumber file database/dataset proyek. Isi folder tersebut belum dapat diverifikasi dari sesi ini. Karena itu, panduan di bawah menjelaskan cara menempatkan dan mengimpor file berdasarkan formatnya. Nama file, struktur kolom, dan format aktual perlu dicocokkan setelah file Drive tersedia.

---

## Daftar Isi

- [1. Ringkasan Backend](#1-ringkasan-backend)
- [2. Struktur Folder](#2-struktur-folder)
- [3. Fungsi File Backend](#3-fungsi-file-backend)
- [4. Persyaratan Sistem](#4-persyaratan-sistem)
- [5. Download dan Instal PostgreSQL serta pgAdmin](#5-download-dan-instal-postgresql-serta-pgadmin)
- [6. Menyiapkan Database JagaDia](#6-menyiapkan-database-jagadia)
- [7. Mengunduh dan Menempatkan File dari Google Drive](#7-mengunduh-dan-menempatkan-file-dari-google-drive)
- [8. Membuat dan Mengaktifkan Virtual Environment](#8-membuat-dan-mengaktifkan-virtual-environment)
- [9. Instalasi Dependency Python](#9-instalasi-dependency-python)
- [10. Konfigurasi Environment Variable](#10-konfigurasi-environment-variable)
- [11. Menjalankan Backend](#11-menjalankan-backend)
- [12. Endpoint API](#12-endpoint-api)
- [13. Menguji Koneksi Database dan API](#13-menguji-koneksi-database-dan-api)
- [14. Troubleshooting](#14-troubleshooting)
- [15. Keamanan dan Git](#15-keamanan-dan-git)

---

## 1. Ringkasan Backend

Backend JagaDia menyediakan REST API untuk pencarian lokasi. API menerima kata kunci lokasi, mencari kandidat dari tabel PostgreSQL `places`, mengurutkan hasil berdasarkan kemiripan nama/kata kunci, dan mengembalikan nama tempat, alamat, serta koordinat.

**Teknologi yang digunakan:**

| Teknologi | Fungsi |
|---|---|
| Python | Bahasa pemrograman backend |
| FastAPI | Framework REST API |
| Uvicorn | ASGI server untuk menjalankan FastAPI |
| PostgreSQL | Database relasional |
| pgAdmin 4 | GUI untuk mengelola PostgreSQL |
| Psycopg 3 | Driver Python untuk PostgreSQL |
| python-dotenv | Membaca konfigurasi dari file `.env` |
| pg_trgm | Ekstensi PostgreSQL untuk pencarian kemiripan teks |

## 2. Struktur Folder

Struktur backend yang relevan:

```text
JagaDia/
└── Backend/
    ├── main.py
    ├── build_places_csv.py
    ├── requirement.txt
    ├── .env                 # lokal saja, jangan di-commit
    ├── .env.example         # template konfigurasi yang aman dibagikan
    ├── data/
    │   ├── jakarta_place.json
    │   └── places.csv
    └── .venv/               # virtual environment lokal, jangan di-commit
```

Folder `data/` adalah lokasi yang disarankan untuk file dataset. Buat folder ini jika belum ada. Nama file di atas merupakan nama contoh yang sesuai dengan input/output default script; sesuaikan jika nama file dari Google Drive berbeda.

## 3. Fungsi File Backend

### `main.py`

File utama aplikasi FastAPI.

Tanggung jawab utamanya:

- Membaca konfigurasi database dari `.env` melalui `python-dotenv`.
- Membuat asynchronous connection pool PostgreSQL menggunakan `psycopg_pool.AsyncConnectionPool`.
- Menyediakan endpoint `GET /api/v1/locations/search`.
- Menormalisasi kata kunci agar pencarian lebih konsisten.
- Menggunakan pencarian `LIKE` dan operator kemiripan `pg_trgm`.
- Memberi skor tambahan pada kecocokan nama, awalan kata, kategori tempat, dan kedekatan koordinat jika parameter `lat` dan `lon` diberikan.
- Menghapus hasil duplikat dengan nama sama yang berjarak kurang dari 150 meter.
- Menyediakan endpoint `GET /health` untuk mengecek koneksi database dan jumlah data di tabel `places`.

### `build_places_csv.py`

Script untuk mengubah hasil ekspor Overpass berbentuk JSON menjadi CSV yang lebih siap diimpor ke PostgreSQL.

Tanggung jawab utamanya:

- Membaca elemen dari JSON dengan struktur `elements`.
- Mengambil nama, koordinat, kategori, alamat, dan variasi nama tempat.
- Menormalisasi nama kota administrasi Jakarta.
- Membentuk kolom `search_text` untuk kebutuhan pencarian.
- Menghapus duplikat berdasarkan nama dan koordinat yang dibulatkan.
- Menulis hasilnya ke `places.csv`.

Contoh pemakaian dari folder `Backend`:

```powershell
python build_places_csv.py data/jakarta_place.json data/places.csv
```

Input script harus berupa JSON hasil Overpass yang memiliki properti `elements`. Jika file dari Drive bukan JSON dengan struktur tersebut, jangan jalankan script ini sebelum format datanya disesuaikan.

### `requirement.txt`

Daftar package Python yang diperlukan:

- `fastapi`
- `uvicorn[standard]`
- `psycopg[binary,pool]`
- `python-dotenv`

Instal semua dependency dengan:

```powershell
pip install -r requirement.txt
```

## 4. Persyaratan Sistem

Panduan perintah di bawah menggunakan **Windows PowerShell**.

Siapkan:

1. Git (jika mengambil proyek melalui Git).
2. Python 3.12 atau versi kompatibel yang dapat memasang dependency pada `requirement.txt`.
3. PostgreSQL Server.
4. pgAdmin 4.
5. Terminal PowerShell atau terminal bawaan VS Code/PyCharm.

Periksa Python dan pip:

```powershell
py --version
py -m pip --version
```

## 5. Download dan Instal PostgreSQL serta pgAdmin

### 5.1 Download PostgreSQL

Buka halaman resmi PostgreSQL untuk Windows:

https://www.postgresql.org/download/windows/

Pilih installer Windows. Installer interaktif yang disediakan EDB dapat memasang PostgreSQL Server dan pgAdmin 4 sekaligus.

Saat instalasi:

1. Ikuti wizard installer.
2. Pastikan komponen **PostgreSQL Server** dan **pgAdmin 4** dipilih.
3. Gunakan port default `5432`, kecuali port tersebut sudah digunakan.
4. Buat password untuk user database `postgres`.
5. Simpan password tersebut dengan aman. Password ini akan dipakai pada konfigurasi backend.
6. Selesaikan instalasi.

Referensi: [PostgreSQL Windows installers](https://www.postgresql.org/download/windows/).

### 5.2 Jika pgAdmin belum terpasang

Unduh installer resmi pgAdmin 4 untuk Windows:

https://www.pgadmin.org/download/pgadmin-4-windows/

Pilih installer 64-bit terbaru yang sesuai dengan Windows, unduh, lalu jalankan installer dan ikuti instruksi.

**Penting:** pgAdmin adalah aplikasi administrasi/GUI. Backend tetap membutuhkan PostgreSQL Server yang aktif. Memasang pgAdmin saja tidak otomatis menyediakan server database.

Referensi: [pgAdmin 4 Windows download](https://www.pgadmin.org/download/pgadmin-4-windows/).

### 5.3 Membuka pgAdmin dan menghubungkan server

1. Buka **pgAdmin 4** dari Start Menu.
2. Jika diminta, buat master password pgAdmin. Ini berbeda dari password user PostgreSQL.
3. Pada panel Browser, buka **Servers**.
4. Jika server belum terdaftar, klik kanan **Servers → Register → Server**.
5. Tab **General**: isi nama, misalnya `JagaDia Local`.
6. Tab **Connection**:
   - Host name/address: `localhost`
   - Port: `5432`
   - Maintenance database: `postgres`
   - Username: `postgres`
   - Password: password PostgreSQL yang dibuat saat instalasi.
7. Klik **Save**.

Jika koneksi berhasil, server akan tampil di panel Browser.

## 6. Menyiapkan Database JagaDia

### 6.1 Membuat database

Di pgAdmin:

1. Buka server yang sudah terhubung.
2. Klik kanan **Databases → Create → Database**.
3. Isi nama database: `jagadia`.
4. Owner: `postgres`.
5. Klik **Save**.

### 6.2 Membuat ekstensi dan tabel `places`

Pilih database `jagadia`, buka **Tools → Query Tool**, lalu jalankan SQL berikut:

```sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE IF NOT EXISTS public.places (
    osm_type   TEXT,
    osm_id     BIGINT,
    name       TEXT NOT NULL,
    alt_names  TEXT,
    category   TEXT,
    address    TEXT,
    kota_adm   TEXT,
    postcode   TEXT,
    lat        DOUBLE PRECISION NOT NULL,
    lon        DOUBLE PRECISION NOT NULL,
    search_text TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_places_search_text_trgm
ON public.places
USING GIN (search_text gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_places_name
ON public.places (name);
```

Tabel dan kolom tersebut mengikuti query yang dipakai `main.py` dan kolom yang dihasilkan `build_places_csv.py`.

`pg_trgm` wajib diaktifkan karena query pencarian menggunakan operator `%` dan fungsi `similarity()`.

## 7. Mengunduh dan Menempatkan File dari Google Drive

Sumber file data proyek:

**[Buka folder Database_JagaDia di Google Drive](https://drive.google.com/drive/folders/1AB_LiWD4t4Uoj4AYSYi-LQUArnYOr51f)**

### 7.1 Mengunduh file

1. Buka link Google Drive di atas menggunakan akun yang memiliki akses.
2. Jika folder dapat diakses, pilih file yang diperlukan.
3. Untuk mengunduh satu file, klik kanan file → **Download**.
4. Untuk mengunduh seluruh folder, klik kanan folder/area folder lalu pilih **Download** jika opsi tersedia. Google Drive akan mengemas folder menjadi ZIP.
5. Ekstrak file ZIP jika hasil unduhan berbentuk ZIP.
6. Simpan file dataset di `Backend/data/`.

Jika akses ditolak, minta pemilik folder memberikan akses Viewer/Editor atau mengaktifkan akses link sesuai kebijakan tim.

### 7.2 Menentukan cara implementasi berdasarkan format file

Karena format dan nama file aktual di folder Drive perlu diperiksa terlebih dahulu, gunakan panduan yang sesuai:

| Format file dari Drive | Cara penggunaan |
|---|---|
| `.json` hasil Overpass dengan properti `elements` | Jalankan `build_places_csv.py` untuk membuat CSV |
| `.csv` dengan kolom yang sesuai | Impor langsung ke tabel `places` melalui pgAdmin |
| `.sql` | Pilih database `jagadia` di Query Tool, buka file SQL, lalu jalankan |
| `.zip` | Ekstrak dahulu, lalu identifikasi format file di dalamnya |
| `.xlsx` | Ekspor/simpan sebagai CSV, lalu cocokkan nama dan urutan kolom sebelum import |
| `.pkl`, `.joblib`, atau file model | Jangan impor ke tabel PostgreSQL; file tersebut kemungkinan aset Python/ML dan perlu ditangani oleh modul yang menggunakannya |

### 7.3 Jika file Drive berupa `jakarta_place.json`

Dari terminal, masuk ke folder backend:

```powershell
cd path\ke\JagaDia\Backend
```

Buat folder data jika belum ada:

```powershell
New-Item -ItemType Directory -Force data
```

Letakkan file JSON di `Backend/data/`, lalu aktifkan virtual environment dan jalankan:

```powershell
python build_places_csv.py data/jakarta_place.json data/places.csv
```

Jika berhasil, script akan menampilkan jumlah baris yang ditulis, jumlah duplikat yang dibuang, jumlah baris yang memiliki kota administrasi, dan kategori teratas.

### 7.4 Mengimpor `places.csv` melalui pgAdmin

Pastikan tabel `places` sudah dibuat menggunakan SQL pada bagian 6.2.

1. Di pgAdmin, buka `Databases → jagadia → Schemas → public → Tables`.
2. Klik kanan tabel `places` → **Import/Export Data**.
3. Pilih tab **Import/Export**.
4. Atur:
   - Import/Export: `Import`
   - Filename: pilih `Backend/data/places.csv`
   - Format: `csv`
   - Header: `Yes`
   - Delimiter: `,`
   - Quote: `"`
   - Encoding: `UTF8`
5. Pastikan urutan kolom CSV sama dengan urutan kolom tabel.
6. Klik **OK** untuk menjalankan import.
7. Setelah selesai, buka Query Tool dan cek:

```sql
SELECT COUNT(*) AS total_places FROM public.places;

SELECT name, address, lat, lon
FROM public.places
LIMIT 10;
```

Jika CSV dari Drive memiliki kolom tambahan, nama kolom berbeda, atau urutan berbeda, sesuaikan tabel/import mapping terlebih dahulu. Jangan mengasumsikan semua CSV mempunyai struktur yang sama.

## 8. Membuat dan Mengaktifkan Virtual Environment

Virtual environment memisahkan dependency backend dari instalasi Python global.

Buka PowerShell dan pindah ke folder `Backend`:

```powershell
cd path\ke\JagaDia\Backend
```

### 8.1 Membuat virtual environment

Jalankan satu kali:

```powershell
py -m venv .venv
```

### 8.2 Mengaktifkan virtual environment

Untuk **PowerShell**:

```powershell
.\.venv\Scripts\Activate.ps1
```

Untuk **Command Prompt (CMD)**:

```bat
.venv\Scripts\activate.bat
```

Jika PowerShell menolak menjalankan script karena Execution Policy, jalankan perintah berikut hanya untuk sesi terminal saat ini:

```powershell
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass
.\.venv\Scripts\Activate.ps1
```

Jika berhasil, nama environment akan muncul di awal prompt, misalnya:

```text
(.venv) PS C:\...\JagaDia\Backend>
```

### 8.3 Menonaktifkan virtual environment

Jika sudah selesai:

```powershell
deactivate
```

Aktivasi virtual environment perlu dilakukan kembali setiap membuka terminal baru sebelum menjalankan backend.

## 9. Instalasi Dependency Python

Pastikan prompt terminal menunjukkan `(.venv)`, lalu jalankan:

```powershell
python -m pip install --upgrade pip
pip install -r requirement.txt
```

Verifikasi package:

```powershell
pip list
```

Jika instalasi selesai tanpa error, dependency backend sudah tersedia di virtual environment.

## 10. Konfigurasi Environment Variable

Backend membaca konfigurasi database dari file `.env` di folder `Backend`.

Buat file bernama `.env` di folder yang sama dengan `main.py`:

```env
DB_HOST=localhost
DB_PORT=5432
DB_NAME=jagadia
DB_USER=postgres
DB_PASSWORD=GANTI_DENGAN_PASSWORD_POSTGRES
```

Ganti nilai `DB_PASSWORD` dengan password PostgreSQL lokal milikmu.

Jika `.env` sudah tersedia di komputer, periksa dan sesuaikan nilainya. Jangan menyalin password milik anggota tim atau mengunggah file `.env` ke repository.

Contoh template yang aman dibagikan adalah `.env.example`:

```env
DB_HOST=localhost
DB_PORT=5432
DB_NAME=jagadia
DB_USER=postgres
DB_PASSWORD=your_local_password
```

## 11. Menjalankan Backend

Pastikan:

- PostgreSQL Server sedang berjalan.
- Database `jagadia` sudah dibuat.
- Ekstensi `pg_trgm` sudah aktif.
- Tabel `places` sudah dibuat dan berisi data.
- File `.env` sudah dikonfigurasi.
- Virtual environment sudah aktif.
- Dependency sudah terpasang.

Dari folder `Backend`, jalankan:

```powershell
uvicorn main:app --reload --host 127.0.0.1 --port 8000
```

Jika berhasil, terminal akan menampilkan bahwa Uvicorn berjalan di alamat:

```text
http://127.0.0.1:8000
```

Dokumentasi interaktif FastAPI tersedia di:

- Swagger UI: http://127.0.0.1:8000/docs
- OpenAPI JSON: http://127.0.0.1:8000/openapi.json

Untuk menghentikan server, tekan `CTRL + C`.

## 12. Endpoint API

### 12.1 Health check

```http
GET /health
```

Endpoint ini memeriksa koneksi ke database dan menghitung jumlah baris pada tabel `places`.

Contoh:

```http
http://127.0.0.1:8000/health
```

Contoh response jika database terhubung:

```json
{
  "status": "ok",
  "places": 1000
}
```

Nilai `places` di atas hanya contoh; hasil aktual mengikuti jumlah data dalam database.

### 12.2 Pencarian lokasi

```http
GET /api/v1/locations/search
```

Query parameter:

| Parameter | Wajib | Keterangan |
|---|---|---|
| `q` | Ya | Kata kunci pencarian, 1–100 karakter |
| `limit` | Tidak | Jumlah maksimum hasil, default 10, maksimum 20 |
| `lat` | Tidak | Latitude pengguna, rentang -90 sampai 90 |
| `lon` | Tidak | Longitude pengguna, rentang -180 sampai 180 |

Contoh request:

```http
http://127.0.0.1:8000/api/v1/locations/search?q=Monas
```

Contoh dengan batas hasil dan koordinat pengguna:

```http
http://127.0.0.1:8000/api/v1/locations/search?q=Monas&limit=5&lat=-6.1754&lon=106.8272
```

Contoh response:

```json
{
  "query": "Monas",
  "message": "Ditemukan 1 lokasi",
  "results": [
    {
      "name": "Monumen Nasional",
      "address": "Jakarta Pusat, DKI Jakarta",
      "coordinate": {
        "latitude": -6.1754,
        "longitude": 106.8272
      }
    }
  ]
}
```

Response di atas hanya ilustrasi format. Data yang dikembalikan API berasal dari tabel `places`.

## 13. Menguji Koneksi Database dan API

Jalankan backend, lalu buka URL berikut di browser:

1. `http://127.0.0.1:8000/health`
2. `http://127.0.0.1:8000/docs`
3. Coba endpoint pencarian dengan kata kunci yang memang ada di dataset.

Atau gunakan PowerShell:

```powershell
Invoke-RestMethod "http://127.0.0.1:8000/health"
Invoke-RestMethod "http://127.0.0.1:8000/api/v1/locations/search?q=Monas"
```

Jika health check mengembalikan status `ok`, koneksi database dan query jumlah data berhasil.

## 14. Troubleshooting

| Masalah | Kemungkinan penyebab | Solusi |
|---|---|---|
| `Activate.ps1 cannot be loaded` | Execution Policy PowerShell | Jalankan `Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass`, lalu aktivasi ulang |
| `ModuleNotFoundError` | Dependency belum dipasang atau venv belum aktif | Aktifkan `.venv`, lalu `pip install -r requirement.txt` |
| `connection refused` | PostgreSQL Server belum berjalan atau port salah | Jalankan service PostgreSQL dan cek `DB_HOST`/`DB_PORT` |
| `password authentication failed` | Password `.env` salah | Periksa `DB_USER` dan `DB_PASSWORD` |
| `database "jagadia" does not exist` | Database belum dibuat | Buat database `jagadia` di pgAdmin |
| `relation "places" does not exist` | Tabel belum dibuat atau database yang dipilih salah | Jalankan SQL pembuatan tabel pada bagian 6.2 |
| `operator does not exist: text % text` | Ekstensi `pg_trgm` belum aktif pada database | Jalankan `CREATE EXTENSION IF NOT EXISTS pg_trgm;` di database `jagadia` |
| `column ... does not exist` | Struktur tabel tidak sesuai dengan query backend | Cocokkan tabel dengan skema pada bagian 6.2 |
| API berjalan tetapi hasil kosong | Tabel belum berisi data atau kata kunci tidak cocok | Cek `SELECT COUNT(*) FROM places;` dan uji kata kunci lain |
| Port `8000` sudah digunakan | Ada proses lain yang memakai port tersebut | Jalankan dengan port lain, misalnya `--port 8001` |

## 15. Keamanan dan Git

Jangan commit atau push file/folder berikut:

- `.env` karena berisi password dan konfigurasi lokal.
- `.venv/` atau `venv/` karena berisi virtual environment.
- `__pycache__/` dan file `.pyc`.
- Dataset besar jika kebijakan tim menyimpannya di Google Drive.
- Credential, token, atau password database.

Tambahkan aturan berikut ke `.gitignore` di root repository atau folder backend:

```gitignore
# Python virtual environment
.venv/
venv/

# Python cache
__pycache__/
*.py[cod]

# Environment variables / secrets
.env
.env.*

# Keep the example template
!.env.example

# Local generated data (review before committing)
Backend/data/
```

Jika dataset memang harus disimpan di Git, hapus aturan `Backend/data/` dan pastikan ukuran serta lisensinya sesuai kebijakan repository.

**Peringatan:** arsip proyek yang dibagikan untuk pemeriksaan dapat berisi file `.env` dan folder virtual environment. Pastikan file rahasia tidak ikut terunggah ke GitHub. Jika password asli pernah terunggah ke repository atau dibagikan tanpa sengaja, ganti password tersebut.

---

## Referensi Resmi

- [PostgreSQL for Windows](https://www.postgresql.org/download/windows/)
- [pgAdmin 4 for Windows](https://www.pgadmin.org/download/pgadmin-4-windows/)
- [Python `venv` documentation](https://docs.python.org/3/library/venv.html)
- [FastAPI documentation](https://fastapi.tiangolo.com/)
- [Psycopg 3 documentation](https://www.psycopg.org/psycopg3/docs/)
- [Google Drive Database_JagaDia](https://drive.google.com/drive/folders/1AB_LiWD4t4Uoj4AYSYi-LQUArnYOr51f)
