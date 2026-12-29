package com.example.jagadiaapp

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import com.example.jagadiaapp.BuildConfig

/**
 * Implementasi LocationSearchEndpoint yang memanggil backend JagaDia (FastAPI + PostgreSQL).
 * GET {baseUrl}/api/v1/locations/search?q={keyword}&limit={limit}
 *
 * Memakai HttpURLConnection + org.json bawaan Android, jadi tidak perlu library tambahan
 * dan aman dari masalah R8/minify di build release.
 */
class RemoteJakartaLocationSearchService(
    private val baseUrl: String = BuildConfig.LOCATION_API_BASE_URL,
    private val limit: Int = 10
) : LocationSearchEndpoint {

    override suspend fun searchJakartaLocations(keyword: String): LocationSearchResponse =
        withContext(Dispatchers.IO) {
            val cleaned = keyword.trim()
            if (cleaned.length < 2) {
                empty(cleaned, "Ketik minimal 2 karakter")
            } else {
                try {
                    fetch(cleaned)
                } catch (e: IOException) {
                    Log.e(
                        "JAGADIA_SEARCH",
                        "Connection failed",
                        e
                    )

                    Log.e(
                        "JAGADIA_SEARCH",
                        "Base URL: $baseUrl"
                    )

                    Log.e(
                        "JAGADIA_SEARCH",
                        "Keyword: $cleaned"
                    )

                    empty(cleaned, "Tidak dapat terhubung ke server")
                } catch (e: JSONException) {
                    Log.e("JAGADIA_SEARCH", "JSONException: ${e.message}", e)
                    empty(cleaned, "Respons server tidak valid")
                }
            }
        }


    private fun fetch(keyword: String): LocationSearchResponse {
        Log.d("JAGADIA_SEARCH", "BuildConfig URL: ${BuildConfig.LOCATION_API_BASE_URL}")
        Log.d("JAGADIA_SEARCH", "Actual baseUrl: $baseUrl")

        val fullUrl = baseUrl.trimEnd('/') +
                "/api/v1/locations/search?q=" +
                Uri.encode(keyword) +
                "&limit=" + limit

        Log.d("JAGADIA_SEARCH", "Request URL: $fullUrl")

        val url = URL(fullUrl)
        val conn = url.openConnection() as HttpURLConnection

        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")

            Log.d("JAGADIA_SEARCH", "Connecting to server...")

            val code = conn.responseCode

            Log.d("JAGADIA_SEARCH", "HTTP Response Code: $code")

            val stream = if (code in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }

            val body = stream?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: ""

            Log.d("JAGADIA_SEARCH", "Response body: $body")

            if (code !in 200..299) {
                return empty(keyword, "Server bermasalah (kode $code)")
            }

            return parse(body, keyword)

        } catch (e: Exception) {
            Log.e(
                "JAGADIA_SEARCH",
                "Fetch failed: ${e.javaClass.simpleName}: ${e.message}",
                e
            )
            throw e
        } finally {
            conn.disconnect()
        }
    }


    private fun parse(body: String, keyword: String): LocationSearchResponse {
        val json = JSONObject(body)
        val arr = json.optJSONArray("results")
        val results = ArrayList<LocationResult>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val c = o.getJSONObject("coordinate")
                results.add(
                    LocationResult(
                        name = o.getString("name"),
                        address = o.optString("address", ""),
                        coordinate = LocationCoordinate(
                            latitude = c.getDouble("latitude"),
                            longitude = c.getDouble("longitude")
                        )
                    )
                )
            }
        }
        return LocationSearchResponse(
            query = json.optString("query", keyword),
            results = results,
            message = json.optString("message", if (results.isEmpty()) "Lokasi tidak ditemukan" else "OK")
        )
    }

    private fun empty(keyword: String, message: String) =
        LocationSearchResponse(query = keyword, results = emptyList(), message = message)
}