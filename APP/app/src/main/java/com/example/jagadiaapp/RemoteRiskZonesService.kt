package com.example.jagadiaapp

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class RemoteRiskZonesService {

    private val baseUrl: String =
        BuildConfig.LOCATION_API_BASE_URL

    suspend fun fetchRiskZones(): String =
        withContext(Dispatchers.IO) {

            val fullUrl = baseUrl.trimEnd('/') +
                    "/api/v1/ml/risk-zones"

            // Lanjutkan kode fetchRiskZones() yang sudah ada...

            val conn = URL(fullUrl).openConnection() as HttpURLConnection

            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                conn.setRequestProperty("Accept", "application/json")

                Log.d("JAGADIA_ML", "Request URL: $fullUrl")

                val code = conn.responseCode

                val stream = if (code in 200..299) {
                    conn.inputStream
                } else {
                    conn.errorStream
                }

                val body = stream?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: ""

                Log.d("JAGADIA_ML", "HTTP Response Code: $code")

                if (code !in 200..299) {
                    throw IOException("ML API gagal dengan HTTP $code: $body")
                }

                val json = JSONObject(body)

                if (json.optString("type") != "FeatureCollection") {
                    throw IOException("Format GeoJSON bukan FeatureCollection")
                }

                val features = json.optJSONArray("features")
                    ?: throw IOException("GeoJSON tidak memiliki features")

                Log.d(
                    "JAGADIA_ML",
                    "Risk zones berhasil diterima: ${features.length()} features"
                )

                body

            } finally {
                conn.disconnect()
            }
        }
}
