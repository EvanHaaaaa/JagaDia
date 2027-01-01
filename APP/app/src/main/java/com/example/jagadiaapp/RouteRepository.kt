package com.example.jagadiaapp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import com.example.jagadiaapp.BuildConfig

enum class RouteLevel(val label: String, val color: String, val tint: String, val description: String) {
    SAFE("Teraman", "#2E9E6B", "#D7F0E3", "Menghindari area rawan"),
    CAUTION("Waspada", "#F5A623", "#FDEFD3", "Melewati area waspada"),
    RISKY("Rawan", "#E04B4B", "#FBE0E0", "Melewati area rawan");

    companion object {
        /** Skor 0-100 (makin tinggi makin aman). Samakan batasnya dengan desain: 92 Teraman, 78 Waspada, 45 Rawan. */
        fun fromScore(score: Int) = when {
            score >= 80 -> SAFE
            score >= 55 -> CAUTION
            else -> RISKY
        }
        fun fromBackend(value: String): RouteLevel =
            when (value.lowercase()) {
                "caution" -> CAUTION
                "risky" -> RISKY
                else -> SAFE
            }
    }
}

/** Satu langkah/belokan pada rute. type = kode ORS (0 kiri, 1 kanan, 2/3 tajam, 4/5 serong, 6 lurus, 7/8 bundaran, 9 putar balik, 10 tiba, 11 mulai, 12/13 tetap kiri/kanan). */
data class RouteStep(val pointIndex: Int, val type: Int, val name: String)

data class RouteRiskSegment(
    val points: List<LatLng>,
    val risk: Double,
    val level: RouteLevel
)

data class RouteOption(
    val level: RouteLevel,
    val points: List<LatLng>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val safetyScore: Int,
    val deltaMinutes: Int,
    val isFastest: Boolean,
    val steps: List<RouteStep> = emptyList(),
    val riskSegments: List<RouteRiskSegment> = emptyList()
){
    val minutes: Int
        get() = max(1, (durationSeconds / 60.0).roundToInt())
}

data class RouteSearchResult(
    val routes: List<RouteOption>,
    val usedFallback: Boolean,   // true = ORS tidak bisa dipakai, yang tampil adalah rute CONTOH
    val note: String?
)

data class RiskZone(
    val lat: Double,
    val lng: Double,
    val radiusMeters: Double,
    val risks: Map<String, Double>,
    val incident: String? = null     // jenis insiden utama di zona (untuk teks peringatan)
)

private class RawRoute(
    val points: List<LatLng>,
    val distance: Double,
    val duration: Double,
    val steps: List<RouteStep> = emptyList()
)

private data class BackendRouteAssessment(
    val safetyScore: Int,
    val level: RouteLevel,
    val segments: List<RouteRiskSegment>
)

/**
 * Mencari beberapa rute dari titik A ke B lalu menilai tiap rute dengan data zona rawan
 * (assets/risk_zones.json, masih dummy).
 *
 * Cara kerjanya, 3 permintaan ke OpenRouteService (ORS):
 *   1. rute biasa (tercepat),
 *   2. rute yang menghindari zona dengan risiko >= 0.7,
 *   3. rute yang menghindari zona dengan risiko >= 0.4.
 * Rute yang hampir sama digabung, jadi bisa muncul kurang dari 3 pilihan.
 *
 * TODO(backend): API key ORS sebaiknya tidak ada di aplikasi. Pindahkan pemanggilan ORS dan
 * penilaian risiko ke backend FastAPI (mis. GET /api/v1/routes), lalu aplikasi hanya membaca hasilnya.
 */
object RouteRepository {
    private const val ORS_BASE_URL =
        "https://api.heigit.org/openrouteservice"
    private const val PROFILE = "foot-walking"   // coba "cycling-regular" kalau foot-walking lambat
    private const val SENSITIVITY = 3.0          // dummy: seberapa kuat paparan zona menurunkan skor

    /**
     * true  = selalu tampilkan 3 rute CONTOH bergaya desain (Teraman / Waspada / Rawan), jalurnya
     *         berbeda untuk tiap moda. Cocok untuk demo tampilan.
     * false = pakai rute asli dari ORS (butuh ORS_API_KEY). Kalau ORS gagal, tetap jatuh ke rute contoh.
     */
    const val USE_SAMPLE_ROUTES = false

    suspend fun findRoutes(
        ctx: Context, origin: LatLng, dest: LatLng, riskKey: String,
        profile: String = PROFILE,
        modeKey: String = "motor"      // "walk" | "motor" | "car": menentukan bentuk rute contoh
    ): RouteSearchResult {
        if (USE_SAMPLE_ROUTES) {
            return RouteSearchResult(sampleOptions(origin, dest, modeKey), usedFallback = false, note = "contoh")
        }
        val zones = loadZones(ctx)
        val raws = mutableListOf<RawRoute>()
        var note: String? = null

        if (BuildConfig.ORS_API_KEY.isBlank()) {
            note = "ORS_API_KEY kosong"
        } else {
            val high = zones.filter { (it.risks[riskKey] ?: 0.0) >= 0.7 }
            val mid = zones.filter { (it.risks[riskKey] ?: 0.0) >= 0.4 }

            val (base, safest, safer) = coroutineScope {
                val a = async(Dispatchers.IO) { runCatching { requestOrs(origin, dest, null, profile) } }
                val b = async(Dispatchers.IO) {
                    if (high.isEmpty()) null else runCatching { requestOrs(origin, dest, high, profile) }
                }
                val c = async(Dispatchers.IO) {
                    if (mid.isEmpty() || mid.size == high.size) null
                    else runCatching { requestOrs(origin, dest, mid, profile) }
                }
                Triple(a.await(), b.await(), c.await())
            }
            base.getOrNull()?.let { raws += it }
            safest?.getOrNull()?.let { raws += it }
            safer?.getOrNull()?.let { raws += it }
            if (raws.isEmpty()) note = base.exceptionOrNull()?.message ?: "ORS tidak merespons"
        }

        if (raws.isEmpty()) {
            // ORS tidak bisa dipakai: tampilkan rute contoh supaya halaman tetap terisi
            return RouteSearchResult(
                routes = emptyList(),
                usedFallback = true,
                note = note ?: "Rute tidak ditemukan"
            )
        }

        // Gabungkan rute yang praktis sama
        val unique = mutableListOf<RawRoute>()
        for (r in raws) {
            if (unique.none { abs(it.distance - r.distance) < 15 && abs(it.duration - r.duration) < 3 }) unique += r
        }

        val fastest = unique.minByOrNull { it.duration }!!
        val options = unique.map { r ->
            val score = safetyScore(r.points, zones, riskKey)
            RouteOption(
                level = RouteLevel.fromScore(score),
                points = r.points,
                distanceMeters = r.distance,
                durationSeconds = r.duration,
                safetyScore = score,
                deltaMinutes = max(0, ((r.duration - fastest.duration) / 60.0).roundToInt()),
                isFastest = r === fastest,
                steps = r.steps
            )
        }.sortedWith(compareByDescending<RouteOption> { it.safetyScore }.thenBy { it.durationSeconds })

        return RouteSearchResult(options, false, note)
    }
    // ---------- Penilaian risiko melalui Backend ----------
    private suspend fun requestBackendRouteRisk(
        routes: List<RawRoute>,
        riskKey: String
    ): Map<String, BackendRouteAssessment> = withContext(Dispatchers.IO) {

        val requestRoutes = JSONArray()

        routes.forEachIndexed { index, route ->
            val coordinates = JSONArray()

            route.points.forEach { point ->
                coordinates.put(
                    JSONArray().put(point.longitude).put(point.latitude)
                )
            }

            requestRoutes.put(
                JSONObject()
                    .put("route_id", "route_${index + 1}")
                    .put("coordinates", coordinates)
            )
        }

        val body = JSONObject()
            .put("risk_key", riskKey)
            .put("routes", requestRoutes)

        val url = URL(
            "${BuildConfig.LOCATION_API_BASE_URL}/api/v1/ml/route-risk"
        )

        val connection = url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.doOutput = true

            connection.outputStream.use { output ->
                output.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            if (connection.responseCode !in 200..299) {
                throw IOException(
                    "Backend route-risk error: HTTP ${connection.responseCode}"
                )
            }

            val response = JSONObject(
                connection.inputStream.bufferedReader().use { it.readText() }
            )

            if (!response.optBoolean("success", false)) {
                throw IOException("Backend gagal menghitung risiko rute")
            }

            val result = mutableMapOf<String, BackendRouteAssessment>()
            val responseRoutes = response.getJSONArray("routes")

            for (i in 0 until responseRoutes.length()) {
                val routeJson = responseRoutes.getJSONObject(i)
                val routeId = routeJson.getString("route_id")

                val safetyScore = routeJson
                    .optDouble("safety_score", 0.0)
                    .roundToInt()
                    .coerceIn(0, 100)

                val level = RouteLevel.fromBackend(
                    routeJson.optString("risk_level", "safe")
                )

                val segments = mutableListOf<RouteRiskSegment>()
                val segmentCollection = routeJson.optJSONObject("segments")
                val features = segmentCollection?.optJSONArray("features")

                if (features != null) {
                    for (j in 0 until features.length()) {
                        val feature = features.getJSONObject(j)
                        val properties = feature.optJSONObject("properties")
                            ?: continue
                        val geometry = feature.optJSONObject("geometry")
                            ?: continue

                        if (geometry.optString("type") != "LineString") continue

                        val coordinates = geometry.optJSONArray("coordinates")
                            ?: continue

                        val points = (0 until coordinates.length()).mapNotNull { k ->
                            val coordinate = coordinates.optJSONArray(k)
                                ?: return@mapNotNull null

                            if (coordinate.length() < 2) {
                                return@mapNotNull null
                            }

                            LatLng(
                                coordinate.getDouble(1),
                                coordinate.getDouble(0)
                            )
                        }

                        if (points.size < 2) continue

                        segments += RouteRiskSegment(
                            points = points,
                            risk = properties.optDouble("risk", 0.0),
                            level = RouteLevel.fromBackend(
                                properties.optString("level", "safe")
                            )
                        )
                    }
                }

                result[routeId] = BackendRouteAssessment(
                    safetyScore = safetyScore,
                    level = level,
                    segments = segments
                )
            }

            result
        } finally {
            connection.disconnect()
        }
    }

    // ---------- Skor keamanan ----------
    /** 100 = tidak menyentuh zona rawan; makin lama rute berada di dalam zona berisiko, makin rendah. */
    fun safetyScore(points: List<LatLng>, zones: List<RiskZone>, riskKey: String): Int {
        if (zones.isEmpty() || points.size < 2) return 100
        var sum = 0.0
        var n = 0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val steps = max(1, ceil(a.distanceTo(b) / 20.0).toInt())   // contoh titik tiap ~20 m
            for (s in 0 until steps) {
                val t = s.toDouble() / steps
                val p = LatLng(
                    a.latitude + (b.latitude - a.latitude) * t,
                    a.longitude + (b.longitude - a.longitude) * t
                )
                var exposure = 0.0
                for (z in zones) {
                    val d = p.distanceTo(LatLng(z.lat, z.lng))
                    val c = (z.risks[riskKey] ?: 0.0) * (1.0 - d / z.radiusMeters)
                    if (c > exposure) exposure = c
                }
                sum += exposure
                n++
            }
        }
        val mean = if (n == 0) 0.0 else sum / n
        return (100.0 * (1.0 - (mean * SENSITIVITY).coerceAtMost(1.0))).roundToInt().coerceIn(0, 100)
    }

    fun loadZones(ctx: Context): List<RiskZone> = runCatching {
        val json = ctx.assets.open("risk_zones.json").bufferedReader().use { it.readText() }
        val arr = JSONObject(json).getJSONArray("features")
        (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            val p = f.getJSONObject("properties")
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            RiskZone(
                lat = c.getDouble(1),
                lng = c.getDouble(0),
                radiusMeters = p.optDouble("radius", 100.0),
                risks = listOf("risk_now", "risk_1h", "risk_night").associateWith { p.optDouble(it, 0.0) },
                incident = p.optJSONArray("incidents")?.optJSONObject(0)?.optString("type")?.takeIf { it.isNotBlank() }
            )
        }
    }.getOrDefault(emptyList())

    // ---------- OpenRouteService ----------
    private fun requestOrs(origin: LatLng,
                           dest: LatLng,
                           avoid: List<RiskZone>?,
                           profile: String
    ): RawRoute {
        val orsApiKey = BuildConfig.ORS_API_KEY.trim()

        if (orsApiKey.isBlank()) {
            throw IOException("ORS_API_KEY belum dikonfigurasi")
        }
        val body = JSONObject().put(
            "coordinates",
            JSONArray()
                .put(JSONArray(listOf(origin.longitude, origin.latitude)))
                .put(JSONArray(listOf(dest.longitude, dest.latitude)))
        )
        if (!avoid.isNullOrEmpty()) {
            body.put("options", JSONObject().put("avoid_polygons", avoidPolygons(avoid)))
        }

        val url = URL("$ORS_BASE_URL/v2/directions/$profile/geojson")

        val c = url.openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.setRequestProperty("Authorization", orsApiKey)
            c.setRequestProperty("Content-Type", "application/json")
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }

            if (c.responseCode != 200) throw IOException("ORS kode ${c.responseCode}")
            val root = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val f = root.getJSONArray("features").getJSONObject(0)
            val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = (0 until coords.length()).map {
                val p = coords.getJSONArray(it)
                LatLng(p.getDouble(1), p.getDouble(0))
            }
            val props = f.getJSONObject("properties")
            val sum = props.getJSONObject("summary")
            val steps = mutableListOf<RouteStep>()
            val segs = props.optJSONArray("segments")
            if (segs != null) {
                for (si in 0 until segs.length()) {
                    val st = segs.getJSONObject(si).optJSONArray("steps") ?: continue
                    for (k in 0 until st.length()) {
                        val step = st.getJSONObject(k)
                        val wp = step.optJSONArray("way_points") ?: continue
                        steps += RouteStep(wp.getInt(0), step.optInt("type", 6), step.optString("name", ""))
                    }
                }
            }
            return RawRoute(pts, sum.getDouble("distance"), sum.getDouble("duration"), steps)
        } finally {
            c.disconnect()
        }
    }

    /** Lingkaran tiap zona didekati dengan segi-12 (MultiPolygon, urutan [lon, lat]). */
    private fun avoidPolygons(zones: List<RiskZone>): JSONObject {
        val polys = JSONArray()
        for (z in zones) {
            val dLat = z.radiusMeters / 111_320.0
            val dLon = z.radiusMeters / (111_320.0 * cos(Math.toRadians(z.lat)))
            val ring = JSONArray()
            for (k in 0..12) {   // k = 12 menutup cincin
                val ang = 2 * PI * (k % 12) / 12
                ring.put(JSONArray(listOf(z.lng + dLon * cos(ang), z.lat + dLat * sin(ang))))
            }
            polys.put(JSONArray().put(ring))
        }
        return JSONObject().put("type", "MultiPolygon").put("coordinates", polys)
    }

    // ---------- Rute CONTOH bergaya desain: 3 rute / 3 warna, berbeda tiap moda ----------
    /** Langkah belokan CONTOH (tanpa nama jalan): kiri / kanan bergantian di ~22%, 48%, 74% rute. */
    private fun sampleSteps(pointCount: Int, variant: Int): List<RouteStep> {
        val types = if (variant % 2 == 0) listOf(0, 1, 0) else listOf(1, 0, 1)
        return listOf(0.22, 0.48, 0.74).mapIndexed { i, f ->
            RouteStep((f * (pointCount - 1)).toInt(), types[i], "")
        }
    }

    private class SampleSpec(
        val level: RouteLevel,
        val a1: Double, val a2: Double, val a3: Double,   // simpangan jalur (pecahan dari jarak lurus)
        val speedFactor: Double,                           // rute lebih aman = lebih lambat
        val score: Int
    )

    /**
     * Selalu 3 rute: Teraman (hijau, paling lambat), Waspada (oranye), Rawan (merah, tercepat).
     * Bentuk jalur, kecepatan, dan skor dibedakan per moda. Ini DATA CONTOH, bukan rute jalan sebenarnya.
     */
    private fun sampleOptions(origin: LatLng, dest: LatLng, modeKey: String): List<RouteOption> {
        val (baseSpeed, specs) = when (modeKey) {
            "walk" -> 1.4 to listOf(
                SampleSpec(RouteLevel.SAFE, 0.16, 0.05, -0.02, 0.88, 88),
                SampleSpec(RouteLevel.CAUTION, -0.09, 0.04, 0.03, 0.93, 70),
                SampleSpec(RouteLevel.RISKY, 0.02, -0.03, 0.01, 1.00, 38)
            )
            "car" -> 8.0 to listOf(
                SampleSpec(RouteLevel.SAFE, 0.24, -0.06, 0.03, 0.68, 94),
                SampleSpec(RouteLevel.CAUTION, -0.13, 0.05, -0.02, 0.76, 81),
                SampleSpec(RouteLevel.RISKY, -0.03, 0.02, 0.00, 1.00, 52)
            )
            else -> 10.0 to listOf(   // motor
                SampleSpec(RouteLevel.SAFE, 0.20, -0.04, 0.04, 0.68, 92),
                SampleSpec(RouteLevel.CAUTION, -0.12, 0.06, 0.02, 0.76, 78),
                SampleSpec(RouteLevel.RISKY, 0.00, 0.025, -0.02, 1.00, 45)
            )
        }

        val mPerDegLat = 111_320.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(origin.latitude))
        val dx = (dest.longitude - origin.longitude) * mPerDegLon   // timur (m)
        val dy = (dest.latitude - origin.latitude) * mPerDegLat     // utara (m)
        val len = max(1.0, hypot(dx, dy))
        val px = -dy / len   // vektor tegak lurus arah jalan
        val py = dx / len
        val scale = minOf(1.0, 700.0 / (len * 0.3))   // jaga simpangan tidak ekstrem di rute jauh

        val shapes = specs.map { sp ->
            val n = 48
            val pts = (0..n).map { i ->
                val t = i.toDouble() / n
                val f = sp.a1 * sin(PI * t) + sp.a2 * sin(2 * PI * t) + sp.a3 * sin(3 * PI * t)
                val off = len * scale * f
                LatLng(
                    origin.latitude + (dest.latitude - origin.latitude) * t + off * py / mPerDegLat,
                    origin.longitude + (dest.longitude - origin.longitude) * t + off * px / mPerDegLon
                )
            }
            Pair(pts, pts.zipWithNext().sumOf { (a, b) -> a.distanceTo(b) })
        }
        val durations = specs.mapIndexed { i, sp -> shapes[i].second / (baseSpeed * sp.speedFactor) }
        val fastest = durations.minOrNull() ?: 0.0

        return specs.mapIndexed { i, sp ->
            RouteOption(
                level = sp.level,
                points = shapes[i].first,
                distanceMeters = shapes[i].second,
                durationSeconds = durations[i],
                safetyScore = sp.score,
                deltaMinutes = max(0, ((durations[i] - fastest) / 60.0).roundToInt()),
                isFastest = durations[i] == fastest,
                steps = sampleSteps(shapes[i].first.size, i)
            )
        }
    }
}
