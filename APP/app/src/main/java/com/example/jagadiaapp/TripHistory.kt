package com.example.jagadiaapp

import android.location.Location
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Menyimpan riwayat perjalanan ke backend: POST /api/v1/history */
object TripHistory {

    suspend fun save(origin: Location, destination: LocationResult): Boolean {
        val body = JSONObject()
            .put("origin_lat", origin.latitude)
            .put("origin_lon", origin.longitude)
            .put("destination", listOf(destination.name, destination.address)
                .filter { it.isNotBlank() }
                .joinToString(", "))

        return withContext(Dispatchers.IO) {
            try {
                val url = URL(BuildConfig.LOCATION_API_BASE_URL.trimEnd('/') + "/api/v1/history")
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 15_000
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                    val code = conn.responseCode
                    Log.d("JAGADIA_HISTORY", "HTTP $code")
                    code in 200..299
                } finally {
                    conn.disconnect()
                }
            } catch (e: IOException) {
                Log.e("JAGADIA_HISTORY", "Gagal menyimpan riwayat", e)
                false
            }
        }
    }
}