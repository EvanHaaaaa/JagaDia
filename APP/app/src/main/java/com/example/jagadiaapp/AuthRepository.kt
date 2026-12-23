package com.example.jagadiaapp

import android.content.Context
import android.util.Patterns

data class AuthResult(val success: Boolean, val message: String = "")

/**
 * Sesi login + aksi masuk/daftar.
 *
 * TODO(backend): login() dan register() di bawah masih STUB. Keduanya belum memeriksa
 * kredensial ke server dan tidak menyimpan password; hanya menandai pengguna sudah masuk
 * di SharedPreferences "jagadia". Ganti isinya dengan panggilan API saat endpoint auth siap
 * (kembalikan AuthResult(false, "pesan error") kalau gagal, nanti pesannya tampil di form).
 */
object AuthRepository {
    private const val PREFS = "jagadia"
    private const val KEY_LOGGED_IN = "logged_in"
    private const val KEY_NAME = "user_name"
    private const val KEY_IDENTIFIER = "user_identifier"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isLoggedIn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LOGGED_IN, false)

    fun userName(ctx: Context): String? = prefs(ctx).getString(KEY_NAME, null)

    /** @param identifier email atau nomor telepon */
    fun login(ctx: Context, identifier: String, password: String): AuthResult {
        // TODO(backend): POST /auth/login
        prefs(ctx).edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_IDENTIFIER, identifier)
            .apply()
        return AuthResult(true)
    }

    fun register(ctx: Context, name: String, email: String, phone: String, password: String): AuthResult {
        // TODO(backend): POST /auth/register
        prefs(ctx).edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_NAME, name)
            .putString(KEY_IDENTIFIER, email)
            .apply()
        return AuthResult(true)
    }

    fun logout(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_LOGGED_IN)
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
