package com.example.jagadiaapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Halaman "Detail Rute" / navigasi: dibuka dari tombol "Lihat Detail Rute" di RouteSelectActivity.
 * Menampilkan rute yang dipilih, instruksi belokan berikutnya, ETA, skor aman, peringatan
 * area rawan di depan, serta tombol SOS / Bagikan Trip / Laporkan.
 *
 * Posisi pengguna berasal dari GPS. Kalau rute yang dipakai adalah rute CONTOH (RouteRepository.USE_SAMPLE_ROUTES),
 * gerak pengguna DISIMULASIKAN di sepanjang garis rute supaya tampilan navigasinya bisa dicoba.
 */
class NavigationActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LATS = "lats"
        const val EXTRA_LNGS = "lngs"
        const val EXTRA_STEP_IDX = "step_idx"
        const val EXTRA_STEP_TYPE = "step_type"
        const val EXTRA_STEP_NAME = "step_name"
        const val EXTRA_DISTANCE = "distance"
        const val EXTRA_DURATION = "duration"
        const val EXTRA_SCORE = "score"
        const val EXTRA_DEST_NAME = "dest_name"
        const val EXTRA_RISK_KEY = "risk_key"
        const val EXTRA_SIMULATE = "simulate"
        const val RESULT_END_TRIP = "end_trip"

        private const val MAP_STYLE = "https://tiles.openfreemap.org/styles/bright"
        private const val SIM_TOTAL_SECONDS = 90.0    // lama simulasi dari awal sampai tujuan
        private const val WARN_AHEAD_METERS = 300.0   // kartu peringatan muncul saat tepi zona <= 300 m
        private const val EMERGENCY_NUMBER = "112"    // nomor darurat nasional Indonesia
    }

    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var styleReady = false

    private lateinit var root: View
    private lateinit var topRow: View
    private lateinit var bottomPanel: View
    private lateinit var tvTurnDistance: TextView
    private lateinit var tvTurnText: TextView
    private lateinit var ivTurnIcon: ImageView
    private lateinit var tvEta: TextView
    private lateinit var tvArrive: TextView
    private lateinit var warnCard: View
    private lateinit var tvWarnTitle: TextView
    private lateinit var tvWarnSub: TextView

    // Data rute
    private lateinit var points: List<LatLng>
    private lateinit var cum: DoubleArray           // jarak kumulatif (m) di tiap titik
    private var steps: List<RouteStep> = emptyList()
    private var totalMeters = 0.0
    private var totalSeconds = 0.0
    private var score = 0
    private var destName = ""
    private lateinit var riskKey: String
    private var simulate = false

    private val tracker = RouteTracker()
    private var remainingPts: List<LatLng> = emptyList()
    private var remainingMeters = 0.0
    private var lastPos: LatLng? = null
    private var lastBearing = 0.0
    private var arrived = false
    private var offRouteShown = false

    private lateinit var zones: List<RiskZone>
    private val dismissedZones = mutableSetOf<Int>()
    private var warnZone = -1

    private var topInset = 0
    private val handler = Handler(Looper.getMainLooper())
    private var updatesRunning = false
    private var simDist = 0.0
    private var gpsListener: LocationListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        setContentView(R.layout.activity_navigation)

        val lats = intent.getDoubleArrayExtra(EXTRA_LATS)
        val lngs = intent.getDoubleArrayExtra(EXTRA_LNGS)
        if (lats == null || lngs == null || lats.size < 2 || lats.size != lngs.size) {
            Toast.makeText(this, "Data rute tidak lengkap", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        points = lats.indices.map { LatLng(lats[it], lngs[it]) }
        cum = DoubleArray(points.size)
        for (i in 1 until points.size) cum[i] = cum[i - 1] + points[i - 1].distanceTo(points[i])
        totalMeters = cum.last()

        val idx = intent.getIntArrayExtra(EXTRA_STEP_IDX) ?: IntArray(0)
        val types = intent.getIntArrayExtra(EXTRA_STEP_TYPE) ?: IntArray(0)
        val names = intent.getStringArrayExtra(EXTRA_STEP_NAME) ?: emptyArray()
        steps = idx.indices.map { RouteStep(idx[it], types.getOrElse(it) { 6 }, names.getOrElse(it) { "" }) }

        totalSeconds = intent.getDoubleExtra(EXTRA_DURATION, totalMeters / 8.0)
        score = intent.getIntExtra(EXTRA_SCORE, 0)
        destName = intent.getStringExtra(EXTRA_DEST_NAME).orEmpty()
        riskKey = intent.getStringExtra(EXTRA_RISK_KEY) ?: "risk_night"
        simulate = intent.getBooleanExtra(EXTRA_SIMULATE, false)
        zones = RouteRepository.loadZones(this)

        root = findViewById(R.id.root)
        topRow = findViewById(R.id.topRow)
        bottomPanel = findViewById(R.id.bottomPanel)
        tvTurnDistance = findViewById(R.id.tvTurnDistance)
        tvTurnText = findViewById(R.id.tvTurnText)
        ivTurnIcon = findViewById(R.id.ivTurnIcon)
        tvEta = findViewById(R.id.tvEta)
        tvArrive = findViewById(R.id.tvArrive)
        warnCard = findViewById(R.id.warnCard)
        tvWarnTitle = findViewById(R.id.tvWarnTitle)
        tvWarnSub = findViewById(R.id.tvWarnSub)

        tvTurnText.text = "Ikuti rute menuju $destName"
        tvScoreSet()
        setupEdgeToEdge()
        setupButtons()

        tracker.setRoute(points)
        remainingPts = points
        remainingMeters = totalMeters

        mapView = findViewById(R.id.mapView)
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.setAllGesturesEnabled(false)   // mode navigasi: kamera mengikuti pengguna
            m.uiSettings.isCompassEnabled = false
            m.setStyle(MAP_STYLE) { style ->
                addLayers(style)
                // Pengguna tampil di bagian bawah layar (bukan di tengah), seperti desain
                m.setPadding(0, (resources.displayMetrics.heightPixels * 0.30f).toInt(), 0, 0)
                styleReady = true

                val start = points.first()
                val bearing = headingAt(0.0)
                updateMarker(start, bearing)
                followCamera(start, bearing, animate = false)
                updateInstruction()
                updateEta()
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) startUpdates()
            }
        }
    }

    // ---------- UI ----------
    private fun tvScoreSet() {
        val s = score.toString()
        findViewById<TextView>(R.id.tvScore).text = SpannableString("$s/100").apply {
            setSpan(RelativeSizeSpan(0.6f), s.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.NORMAL), s.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = true
        val topBase = topRow.paddingTop
        val panelBase = bottomPanel.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topInset = bars.top
            topRow.updatePadding(top = topBase + bars.top)
            bottomPanel.updatePadding(bottom = panelBase + bars.bottom)
            insets
        }
    }

    private fun setupButtons() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<View>(R.id.btnMenu).setOnClickListener { v ->
            PopupMenu(this, v).apply {
                menu.add(0, 1, 0, "Ganti rute")
                menu.add(0, 2, 1, "Akhiri perjalanan")
                setOnMenuItemClickListener { item ->
                    if (item.itemId == 2) endTrip() else finish()
                    true
                }
            }.show()
        }

        findViewById<View>(R.id.btnIgnore).setOnClickListener {
            if (warnZone >= 0) dismissedZones += warnZone
            warnZone = -1
            warnCard.visibility = View.GONE
        }
        findViewById<View>(R.id.btnChangeRoute).setOnClickListener { finish() }   // kembali ke pilihan rute

        // SOS: membuka aplikasi telepon dengan nomor darurat terisi; pengguna menekan panggil sendiri
        findViewById<View>(R.id.btnSos).setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$EMERGENCY_NUMBER")))
            } catch (e: Exception) {
                Toast.makeText(this, "Tidak ada aplikasi telepon. Hubungi $EMERGENCY_NUMBER.", Toast.LENGTH_LONG).show()
            }
        }

        findViewById<View>(R.id.btnShare).setOnClickListener { shareTrip() }

        findViewById<View>(R.id.btnReport).setOnClickListener {
            val p = lastPos ?: points.first()
            startActivity(
                Intent(this, ReportActivity::class.java)
                    .putExtra(ReportActivity.EXTRA_LAT, p.latitude)
                    .putExtra(ReportActivity.EXTRA_LNG, p.longitude)
            )
        }
    }

    private fun shareTrip() {
        val p = lastPos ?: points.first()
        val text = "Saya sedang dalam perjalanan ke $destName lewat JagaDia. " +
                "Perkiraan tiba pukul ${tvEta.text}. " +
                "Posisi terakhir saya: https://maps.google.com/?q=${p.latitude},${p.longitude}"
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                "Bagikan Trip"
            )
        )
    }

    private fun endTrip() {
        setResult(RESULT_OK, Intent().putExtra(RESULT_END_TRIP, true))
        finish()
    }

    // ---------- Peta ----------
    private fun addLayers(style: Style) {
        style.addImage("nav-arrow", createArrowBitmap())
        style.addImage("dest-pin", createPinBitmap())
        style.addSource(GeoJsonSource("route-src"))
        style.addSource(GeoJsonSource("dest-src"))
        style.addSource(GeoJsonSource("me-src"))

        style.addLayer(
            LineLayer("route-casing", "route-src").withProperties(
                PropertyFactory.lineColor("#FFFFFF"),
                PropertyFactory.lineWidth(18f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer("route-line", "route-src").withProperties(
                PropertyFactory.lineColor("#1E90FF"),
                PropertyFactory.lineWidth(13f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            SymbolLayer("dest-layer", "dest-src").withProperties(
                PropertyFactory.iconImage("dest-pin"),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
        style.addLayer(
            SymbolLayer("me-layer", "me-src").withProperties(
                PropertyFactory.iconImage("nav-arrow"),
                PropertyFactory.iconRotate(Expression.get("bearing")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )

        val last = points.last()
        style.getSourceAs<GeoJsonSource>("dest-src")
            ?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(last.longitude, last.latitude)))
        drawRemaining(points)
    }

    private fun drawRemaining(pts: List<LatLng>) {
        if (!styleReady && map?.style == null) return
        val line = LineString.fromLngLats(pts.map { Point.fromLngLat(it.longitude, it.latitude) })
        map?.style?.getSourceAs<GeoJsonSource>("route-src")?.setGeoJson(Feature.fromGeometry(line))
    }

    private fun updateMarker(pos: LatLng, bearing: Double) {
        val f = Feature.fromGeometry(Point.fromLngLat(pos.longitude, pos.latitude))
        f.addNumberProperty("bearing", bearing)
        map?.style?.getSourceAs<GeoJsonSource>("me-src")?.setGeoJson(f)
    }

    private fun followCamera(pos: LatLng, bearing: Double, animate: Boolean) {
        val cam = CameraPosition.Builder().target(pos).zoom(17.3).tilt(50.0).bearing(bearing).build()
        val update = CameraUpdateFactory.newCameraPosition(cam)
        if (animate) map?.easeCamera(update, if (simulate) 480 else 900) else map?.moveCamera(update)
    }

    /** Ikon panah merah posisi pengguna (digambar lewat kode). */
    private fun createArrowBitmap(): Bitmap {
        val s = resources.displayMetrics.density
        val bmp = Bitmap.createBitmap((44 * s).toInt(), (48 * s).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val path = Path().apply {
            moveTo(22f * s, 2f * s)
            lineTo(41f * s, 44f * s)
            lineTo(22f * s, 35f * s)
            lineTo(3f * s, 44f * s)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E53935") })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3f * s
            strokeJoin = Paint.Join.ROUND
        })
        return bmp
    }

    /** Pin merah titik tujuan (digambar lewat kode). */
    private fun createPinBitmap(): Bitmap {
        val s = resources.displayMetrics.density * 0.85f
        val bmp = Bitmap.createBitmap((36 * s).toInt(), (44 * s).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val body = Path().apply {
            moveTo(18f * s, 0f)
            cubicTo(8.06f * s, 0f, 0f, 8.06f * s, 0f, 18f * s)
            cubicTo(0f, 31.5f * s, 18f * s, 44f * s, 18f * s, 44f * s)
            cubicTo(18f * s, 44f * s, 36f * s, 31.5f * s, 36f * s, 18f * s)
            cubicTo(36f * s, 8.06f * s, 27.94f * s, 0f, 18f * s, 0f)
            close()
        }
        c.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E53935") })
        c.drawCircle(18f * s, 18f * s, 7f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        return bmp
    }

    // ---------- Posisi: GPS atau simulasi ----------
    private fun startUpdates() {
        if (updatesRunning || arrived || !styleReady) return
        updatesRunning = true
        if (simulate) handler.post(simStep) else startGps()
    }

    private fun stopUpdates() {
        updatesRunning = false
        handler.removeCallbacks(simStep)
        gpsListener?.let { getSystemService(LocationManager::class.java)?.removeUpdates(it) }
        gpsListener = null
    }

    private val simStep = object : Runnable {
        override fun run() {
            if (!updatesRunning || arrived) return
            simDist = min(totalMeters, simDist + totalMeters / SIM_TOTAL_SECONDS * 0.5)
            onPosition(pointAt(simDist), headingAt(simDist))
            if (!arrived && simDist < totalMeters) handler.postDelayed(this, 500)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        val lm = getSystemService(LocationManager::class.java)
        if (!granted || lm == null || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Toast.makeText(this, "Nyalakan GPS dan izin lokasi untuk navigasi", Toast.LENGTH_LONG).show()
            return
        }
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val b = if (location.hasBearing()) location.bearing.toDouble() else lastBearing
                onPosition(LatLng(location.latitude, location.longitude), b)
            }
            // Wajib ada untuk Android lama (di bawah API 30)
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        gpsListener = l
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l)
    }

    /** Titik di sepanjang rute pada jarak d meter dari awal. */
    private fun pointAt(d: Double): LatLng {
        var i = 1
        while (i < cum.size - 1 && cum[i] < d) i++
        val a = points[i - 1]
        val b = points[i]
        val seg = cum[i] - cum[i - 1]
        val t = if (seg > 0) ((d - cum[i - 1]) / seg).coerceIn(0.0, 1.0) else 0.0
        return LatLng(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t)
    }

    /** Arah hadap (derajat) pada jarak d: menuju titik ~30 m di depannya. */
    private fun headingAt(d: Double): Double {
        val from = pointAt(d)
        val to = pointAt(min(totalMeters, d + 30.0))
        return if (from.distanceTo(to) < 1.0) lastBearing else bearing(from, to)
    }

    private fun bearing(a: LatLng, b: LatLng): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun onPosition(pos: LatLng, bearing: Double) {
        if (arrived) return
        val r = tracker.update(pos)
        when (r.status) {
            RouteTracker.Status.ON_ROUTE -> {
                offRouteShown = false
                remainingPts = r.remaining
                remainingMeters = r.remainingMeters
                drawRemaining(remainingPts)
            }
            RouteTracker.Status.ARRIVED -> {
                remainingMeters = 0.0
                onArrived()
                return
            }
            RouteTracker.Status.OFF_ROUTE -> {
                if (!offRouteShown) {
                    offRouteShown = true
                    // TODO: hitung ulang rute dari posisi sekarang
                    Toast.makeText(this, "Kamu keluar dari jalur rute", Toast.LENGTH_SHORT).show()
                }
            }
            RouteTracker.Status.NO_ROUTE -> return
        }
        lastPos = pos
        lastBearing = bearing
        updateMarker(pos, bearing)
        followCamera(pos, bearing, animate = true)
        updateInstruction()
        updateEta()
        checkRiskAhead(pos)
    }

    // ---------- Instruksi, ETA, peringatan ----------
    private fun updateInstruction() {
        val progress = totalMeters - remainingMeters
        val next = steps.firstOrNull {
            it.type != 10 && it.type != 11 &&
                    cum[it.pointIndex.coerceIn(0, cum.size - 1)] > progress + 5.0
        }
        if (next != null) {
            val d = cum[next.pointIndex.coerceIn(0, cum.size - 1)] - progress
            ivTurnIcon.setImageResource(turnIcon(next.type))
            tvTurnDistance.text = formatDistance(d)
            tvTurnText.text = instructionText(next)
        } else {
            ivTurnIcon.setImageResource(R.drawable.ic_turn_arrive)
            tvTurnDistance.text = formatDistance(remainingMeters)
            tvTurnText.text = if (destName.isBlank()) "Menuju tujuan" else "Menuju $destName"
        }
    }

    private fun turnIcon(type: Int) = when (type) {
        0, 2, 4, 12 -> R.drawable.ic_turn_left
        1, 3, 5, 13 -> R.drawable.ic_turn_right
        9 -> R.drawable.ic_turn_uturn
        else -> R.drawable.ic_turn_straight
    }

    private fun instructionText(s: RouteStep): String {
        val street = s.name.trim().takeIf { it.isNotEmpty() && it != "-" }
        val base = when (s.type) {
            0 -> "Belok kiri"
            1 -> "Belok kanan"
            2 -> "Belok kiri tajam"
            3 -> "Belok kanan tajam"
            4 -> "Serong ke kiri"
            5 -> "Serong ke kanan"
            7 -> "Masuk bundaran"
            8 -> "Keluar bundaran"
            9 -> "Putar balik"
            12 -> "Tetap di kiri"
            13 -> "Tetap di kanan"
            else -> "Lurus"
        }
        return when {
            street == null -> base
            s.type == 6 -> "$base di $street"
            else -> "$base ke $street"
        }
    }

    private fun formatDistance(m: Double): String =
        if (m < 1000) "${max(10, (m / 10.0).roundToInt() * 10)}m"
        else String.format(Locale("id", "ID"), "%.1f km", m / 1000.0)

    private fun updateEta() {
        val frac = if (totalMeters > 0) remainingMeters / totalMeters else 0.0
        val remSec = totalSeconds * frac
        val eta = Date(System.currentTimeMillis() + (remSec * 1000).toLong())
        tvEta.text = SimpleDateFormat("HH.mm", Locale("id", "ID")).format(eta)
        val minutes = max(1, ceil(remSec / 60.0).toInt())
        tvArrive.text = "Tiba $minutes menit • " +
                String.format(Locale("id", "ID"), "%.1f", remainingMeters / 1000.0) + " km"
    }

    /** Peringatan jika rute di depan melewati zona risiko tinggi (data risk_zones.json). */
    private fun checkRiskAhead(pos: LatLng) {
        var bestIdx = -1
        var bestEdge = Double.MAX_VALUE
        for ((idx, z) in zones.withIndex()) {
            if (idx in dismissedZones) continue
            if ((z.risks[riskKey] ?: 0.0) < 0.7) continue
            val center = LatLng(z.lat, z.lng)
            val edge = pos.distanceTo(center) - z.radiusMeters
            if (edge > WARN_AHEAD_METERS) continue
            if (remainingPts.none { it.distanceTo(center) <= z.radiusMeters * 1.2 }) continue
            if (edge < bestEdge) {
                bestEdge = edge
                bestIdx = idx
            }
        }
        if (bestIdx < 0) {
            warnZone = -1
            warnCard.visibility = View.GONE
            return
        }
        warnZone = bestIdx
        val incident = zones[bestIdx].incident ?: "tinggi"
        if (bestEdge <= 0) {
            tvWarnTitle.text = "Kamu berada di area rawan"
            tvWarnSub.text = "Tetap waspada • Risiko $incident"
        } else {
            tvWarnTitle.text = "Area rawan di depan"
            tvWarnSub.text = "${max(10, (bestEdge / 10.0).roundToInt() * 10)}m Risiko $incident"
        }
        warnCard.visibility = View.VISIBLE
    }

    private fun onArrived() {
        arrived = true
        stopUpdates()
        remainingMeters = 0.0
        updateEta()
        ivTurnIcon.setImageResource(R.drawable.ic_turn_arrive)
        tvTurnDistance.text = ""
        tvTurnText.text = "Kamu sudah sampai"
        warnCard.visibility = View.GONE
        AlertDialog.Builder(this)
            .setTitle("Sampai di tujuan")
            .setMessage(if (destName.isBlank()) "Perjalananmu selesai." else "Kamu sudah sampai di $destName.")
            .setCancelable(false)
            .setPositiveButton("Selesai") { _, _ -> endTrip() }
            .show()
    }

    // ---------- Lifecycle ----------
    // (mapView belum ada kalau data rute tidak lengkap dan layar langsung ditutup)
    override fun onStart() {
        super.onStart()
        if (!::mapView.isInitialized) return
        mapView.onStart()
        startUpdates()
    }
    override fun onResume() { super.onResume(); if (::mapView.isInitialized) mapView.onResume() }
    override fun onPause() { super.onPause(); if (::mapView.isInitialized) mapView.onPause() }
    override fun onStop() {
        super.onStop()
        if (!::mapView.isInitialized) return
        mapView.onStop()
        stopUpdates()
    }
    override fun onLowMemory() { super.onLowMemory(); if (::mapView.isInitialized) mapView.onLowMemory() }
    override fun onDestroy() { super.onDestroy(); if (::mapView.isInitialized) mapView.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::mapView.isInitialized) mapView.onSaveInstanceState(outState)
    }
}
