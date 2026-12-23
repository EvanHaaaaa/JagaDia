package com.example.jagadiaapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var root: View
    private lateinit var fieldId: View
    private lateinit var fieldPw: View
    private lateinit var etId: EditText
    private lateinit var etPw: EditText
    private lateinit var tvIdError: TextView
    private lateinit var tvPwError: TextView

    // Android 17 (API 37) butuh izin ini untuk mengakses server di jaringan lokal
    private val localNetworkPermission = "android.permission.ACCESS_LOCAL_NETWORK"
    private val localNetworkLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            submit()
        } else {
            Toast.makeText(this, "Izin jaringan lokal diperlukan", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        root = findViewById(R.id.root)
        fieldId = findViewById(R.id.fieldId)
        fieldPw = findViewById(R.id.fieldPw)
        etId = findViewById(R.id.etId)
        etPw = findViewById(R.id.etPw)
        tvIdError = findViewById(R.id.tvIdError)
        tvPwError = findViewById(R.id.tvPwError)

        setupEdgeToEdge()

        // Garis teal saat kolom sedang diisi; error hilang begitu pengguna mengetik lagi
        etId.setOnFocusChangeListener { _, focused -> fieldId.isSelected = focused }
        etPw.setOnFocusChangeListener { _, focused -> fieldPw.isSelected = focused }
        etId.doAfterTextChanged { showError(fieldId, tvIdError, null) }
        etPw.doAfterTextChanged { showError(fieldPw, tvPwError, null) }

        etPw.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }

        findViewById<View>(R.id.btnLogin).setOnClickListener { submit() }

        findViewById<View>(R.id.tvForgot).setOnClickListener {
            // TODO: halaman / alur reset password
            Toast.makeText(this, "Fitur lupa password belum tersedia", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnGoogle).setOnClickListener {
            // TODO: Masuk dengan Google (Credential Manager + OAuth client ID)
            Toast.makeText(this, "Masuk dengan Google belum tersedia", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.tvGoRegister).setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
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
        val id = etId.text.toString().trim()
        val pw = etPw.text.toString()

        var ok = true
        when {
            id.isEmpty() -> {
                showError(fieldId, tvIdError, "Email atau nomor telepon wajib diisi")
                ok = false
            }
            !AuthValidator.isEmailOrPhone(id) -> {
                showError(fieldId, tvIdError, "Masukkan email atau nomor telepon yang valid")
                ok = false
            }
        }
        if (pw.isEmpty()) {
            showError(fieldPw, tvPwError, "Password wajib diisi")
            ok = false
        }
        if (!ok) return

        WindowCompat.getInsetsController(window, root).hide(WindowInsetsCompat.Type.ime())

        if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(this, localNetworkPermission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            localNetworkLauncher.launch(localNetworkPermission)
            return
        }

        val button = findViewById<View>(R.id.btnLogin)
        if (!button.isEnabled) return   // cegah kirim dua kali
        button.isEnabled = false

        lifecycleScope.launch {
            val result = AuthRepository.login(this@LoginActivity, id, pw)
            button.isEnabled = true

            if (result.success) {
                goToMap()
            } else {
                showError(fieldPw, tvPwError, result.message.ifEmpty { "Email/nomor telepon atau password salah" })
            }
        }
    }

    private fun goToMap() {
        // Hapus tumpukan layar supaya tombol Back dari peta tidak kembali ke login
        startActivity(
            Intent(this, MapActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
