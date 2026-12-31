import os
import re
import secrets

import bcrypt
import psycopg
from dotenv import load_dotenv
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel

load_dotenv()


def connect():
    # Memakai variabel .env yang sama dengan main.py
    return psycopg.connect(
        host=os.getenv("DB_HOST", "localhost"),
        port=os.getenv("DB_PORT", "5432"),
        dbname=os.getenv("DB_NAME", "jagadia"),
        user=os.getenv("DB_USER", "postgres"),
        password=os.getenv("DB_PASSWORD", ""),
    )


router = APIRouter(prefix="/api/v1/auth", tags=["auth"])


class RegisterRequest(BaseModel):
    name: str
    email: str
    phone: str
    password: str


@router.post("/register", status_code=201)
def register(data: RegisterRequest):
    name = data.name.strip()
    email = data.email.strip().lower()
    phone = re.sub(r"[\s\-()]", "", data.phone)

    # Server tetap memeriksa ulang, jangan hanya percaya validasi aplikasi
    if not 2 <= len(name) <= 100:
        raise HTTPException(400, "Nama harus 2-100 karakter")
    if len(email) > 254 or not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", email):
        raise HTTPException(400, "Format email tidak valid")
    if not re.fullmatch(r"\+?\d{9,15}", phone):
        raise HTTPException(400, "Nomor telepon tidak valid")
    pw = data.password
    if (len(pw) < 8 or not any(c.isalpha() for c in pw)
            or not any(c.isdigit() for c in pw)):
        raise HTTPException(400, "Password minimal 8 karakter, huruf dan angka")
    if len(pw.encode()) > 72:  # batas bcrypt
        raise HTTPException(400, "Password terlalu panjang")

    password_hash = bcrypt.hashpw(pw.encode(), bcrypt.gensalt()).decode()

    try:
        with connect() as conn:  # commit otomatis
            conn.execute(
                "INSERT INTO data_pengguna (id_pengguna, nama_pengguna, "
                "email_pengguna, nomor_telepon_pengguna, password_hash) "
                "VALUES (%s, %s, %s, %s, %s)",
                (secrets.token_hex(4).upper(), name, email, phone, password_hash),
            )
    except psycopg.errors.UniqueViolation:
        raise HTTPException(409, "Email atau nomor telepon sudah terdaftar")

    return {"success": True, "message": "Pendaftaran berhasil"}


class LoginRequest(BaseModel):
    identifier: str  # email atau nomor telepon
    password: str


# Dipakai saat akun tidak ada, supaya lama respons tidak membocorkan email terdaftar
DUMMY_HASH = bcrypt.hashpw(b"dummy", bcrypt.gensalt())


@router.post("/login")
def login(data: LoginRequest):
    identifier = data.identifier.strip()
    if "@" in identifier:
        column, value = "email_pengguna", identifier.lower()
    else:
        column, value = "nomor_telepon_pengguna", re.sub(r"[\s\-()]", "", identifier)

    with connect() as conn:
        # column hanya berasal dari dua pilihan di atas, nilainya tetap lewat parameter
        row = conn.execute(
            f"SELECT nama_pengguna, password_hash FROM data_pengguna WHERE {column} = %s",
            (value,),
        ).fetchone()

    pw = data.password.encode()
    stored = row[1].encode() if row else DUMMY_HASH
    valid = len(pw) <= 72 and bcrypt.checkpw(pw, stored)

    if not row or not valid:
        raise HTTPException(401, "Email/nomor telepon atau password salah")

    return {"success": True, "name": row[0]}