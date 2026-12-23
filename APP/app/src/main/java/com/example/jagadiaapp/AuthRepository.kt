package com.example.jagadiaapp

import android.content.Context
import android.util.Patterns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class AuthResult(val success: Boolean, val message: String = "", val name: String = "")

/**
 * Sesi login + aksi masuk/daftar.
 *
 * login() dan register() memeriksa dan menyimpan data lewat backend FastAPI.
 */
object AuthRepository {
    private const val PREFS = "jagadia"
    private const val KEY_LOGGED_IN = "logged_in"
    private const val KEY_NAME = "user_name"
    private const val KEY_IDENTIFIER = "user_identifier"
    private const val KEY_LOGIN_TIME = "login_time"
    private const val SESSION_MS = 24 * 60 * 60 * 1000L   // 1 hari

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** true hanya kalau sudah login dan sesinya belum lewat 1 hari. */
    fun isLoggedIn(ctx: Context): Boolean {
        val p = prefs(ctx)
        if (!p.getBoolean(KEY_LOGGED_IN, false)) return false

        val age = System.currentTimeMillis() - p.getLong(KEY_LOGIN_TIME, 0L)
        // age negatif berarti jam perangkat dimundurkan: anggap kedaluwarsa
        if (age in 0 until SESSION_MS) return true

        logout(ctx)
        return false
    }

    fun userName(ctx: Context): String? =
        prefs(ctx).getString(KEY_NAME, null)

    /** @param identifier email atau nomor telepon */
    suspend fun login(ctx: Context, identifier: String, password: String): AuthResult {
        val body = JSONObject()
            .put("identifier", identifier)
            .put("password", password)

        val result = post("/api/v1/auth/login", body)

        // Tandai sudah masuk hanya kalau server menyatakan password cocok
        if (result.success) {
            prefs(ctx).edit()
                .putBoolean(KEY_LOGGED_IN, true)
                .putLong(KEY_LOGIN_TIME, System.currentTimeMillis())
                .putString(KEY_NAME, result.name)
                .putString(KEY_IDENTIFIER, identifier)
                .apply()
        }
        return result
    }

    suspend fun register(
        ctx: Context, name: String, email: String, phone: String, password: String
    ): AuthResult {
        val body = JSONObject()
            .put("name", name)
            .put("email", email)
            .put("phone", phone)
            .put("password", password)

        val result = post("/api/v1/auth/register", body)

        // Tandai sudah masuk hanya kalau server berhasil menyimpan data
        if (result.success) {
            prefs(ctx).edit()
                .putBoolean(KEY_LOGGED_IN, true)
                .putLong(KEY_LOGIN_TIME, System.currentTimeMillis())
                .putString(KEY_NAME, name)
                .putString(KEY_IDENTIFIER, email)
                .apply()
        }
        return result
    }

    private suspend fun post(path: String, body: JSONObject): AuthResult =
        withContext(Dispatchers.IO) {
            try {
                val url = URL(BuildConfig.LOCATION_API_BASE_URL.trimEnd('/') + path)
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.setRequestProperty("Accept", "application/json")
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                    val code = conn.responseCode
                    if (code in 200..299) {
                        val text = conn.inputStream.bufferedReader().use { it.readText() }
                        val name = try {
                            JSONObject(text).optString("name")
                        } catch (e: JSONException) {
                            ""
                        }
                        AuthResult(true, name = name)
                    } else {
                        val text = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                        // FastAPI menaruh pesan error di "detail"
                        val detail = try {
                            JSONObject(text).opt("detail") as? String
                        } catch (e: JSONException) {
                            null
                        }
                        AuthResult(false, detail ?: "Server bermasalah (kode $code)")
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                AuthResult(false, "Tidak dapat terhubung ke server")
            }
        }

    fun logout(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_LOGGED_IN)
            .remove(KEY_LOGIN_TIME)
            .remove(KEY_NAME)
            .remove(KEY_IDENTIFIER)
            .apply()
    }
}

/** Validasi input di sisi aplikasi (server tetap harus memeriksa ulang). */
object AuthValidator {
    fun isEmail(s: String) = Patterns.EMAIL_ADDRESS.matcher(s).matches()

    /** Nomor telepon: boleh diawali +, spasi/tanda hubung diabaikan, 9-15 digit. */
    fun isPhone(s: String): Boolean {
        val cleaned = s.replace(Regex("[\\s\\-()]"), "")
        return Regex("^\\+?\\d{9,15}$").matches(cleaned)
    }

    fun isEmailOrPhone(s: String) = isEmail(s) || isPhone(s)

    /** Minimal 8 karakter, mengandung huruf dan angka. */
    fun isStrongPassword(s: String) =
        s.length >= 8 && s.any { it.isLetter() } && s.any { it.isDigit() }
}