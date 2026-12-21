package com.example.jagadiaapp

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged

class RegisterActivity : AppCompatActivity() {

    private lateinit var root: View
    private lateinit var fieldName: View
    private lateinit var fieldEmail: View
    private lateinit var fieldPhone: View
    private lateinit var fieldPw: View
    private lateinit var etName: EditText
    private lateinit var etEmail: EditText
    private lateinit var etPhone: EditText
    private lateinit var etPw: EditText
    private lateinit var tvNameError: TextView
    private lateinit var tvEmailError: TextView
    private lateinit var tvPhoneError: TextView
    private lateinit var tvPwError: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        root = findViewById(R.id.root)
        fieldName = findViewById(R.id.fieldName)
        fieldEmail = findViewById(R.id.fieldEmail)
        fieldPhone = findViewById(R.id.fieldPhone)
        fieldPw = findViewById(R.id.fieldPw)
        etName = findViewById(R.id.etName)
        etEmail = findViewById(R.id.etEmail)
        etPhone = findViewById(R.id.etPhone)
        etPw = findViewById(R.id.etPw)
        tvNameError = findViewById(R.id.tvNameError)
        tvEmailError = findViewById(R.id.tvEmailError)
        tvPhoneError = findViewById(R.id.tvPhoneError)
        tvPwError = findViewById(R.id.tvPwError)

        setupEdgeToEdge()

        // Tiap kolom: garis teal saat diisi, error hilang saat pengguna mengetik lagi
        bindField(etName, fieldName, tvNameError)
        bindField(etEmail, fieldEmail, tvEmailError)
        bindField(etPhone, fieldPhone, tvPhoneError)
        bindField(etPw, fieldPw, tvPwError)

        etPw.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        findViewById<View>(R.id.btnRegister).setOnClickListener { submit() }
        // Halaman ini selalu dibuka dari Login, jadi "Masuk" cukup menutupnya
        findViewById<View>(R.id.tvGoLogin).setOnClickListener { finish() }
    }

    private fun bindField(et: EditText, field: View, error: TextView) {
        et.setOnFocusChangeListener { _, focused -> field.isSelected = focused }
        et.doAfterTextChanged { showError(field, error, null) }
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = true
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(top = bars.top, bottom = maxOf(bars.bottom, ime.bottom))
            insets
        }
    }

    private fun showError(field: View, tv: TextView, message: String?) {
        field.isActivated = message != null
        tv.text = message
        tv.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private fun submit() {
        val name = etName.text.toString().trim()
        val email = etEmail.text.toString().trim()
        val phone = etPhone.text.toString().trim()
        val pw = etPw.text.toString()

        var ok = true
        if (name.length < 2) {
            showError(fieldName, tvNameError, "Nama lengkap wajib diisi")
            ok = false
        }
        when {
            email.isEmpty() -> {
                showError(fieldEmail, tvEmailError, "Email wajib diisi")
                ok = false
            }
            !AuthValidator.isEmail(email) -> {
                showError(fieldEmail, tvEmailError, "Format email tidak valid")
                ok = false
            }
        }
        when {
            phone.isEmpty() -> {
                showError(fieldPhone, tvPhoneError, "Nomor telepon wajib diisi")
                ok = false
            }
            !AuthValidator.isPhone(phone) -> {
                showError(fieldPhone, tvPhoneError, "Nomor telepon tidak valid (9-15 digit)")
                ok = false
            }
        }
        if (!AuthValidator.isStrongPassword(pw)) {
            showError(fieldPw, tvPwError, "Password minimal 8 karakter, kombinasi huruf dan angka")
            ok = false
        }
        if (!ok) return

        WindowCompat.getInsetsController(window, root).hide(WindowInsetsCompat.Type.ime())

        val result = AuthRepository.register(this, name, email, phone, pw)
        if (result.success) {
            // Daftar sukses = langsung masuk. Hapus tumpukan layar (login + daftar) lalu buka peta.
            startActivity(
                Intent(this, MapActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
        } else {
            showError(fieldEmail, tvEmailError, result.message.ifEmpty { "Pendaftaran gagal, coba lagi" })
        }
    }
}
