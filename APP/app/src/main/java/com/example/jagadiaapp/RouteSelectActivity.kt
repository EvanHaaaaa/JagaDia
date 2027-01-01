package com.example.jagadiaapp

import android.content.Intent
import android.graphics.Color
import org.maplibre.android.style.layers.SymbolLayer
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale

/**
 * Halaman "Pilih Rute": dibuka dari hasil pencarian di MapActivity.
 * Menampilkan beberapa pilihan rute (Teraman / Waspada / Rawan) di peta + kartu pilihan.
 * Hasil: rute terpilih dikirim balik ke MapActivity sebagai GeoJSON (RESULT_ROUTE_GEOJSON).
 */
class RouteSelectActivity : AppCompatActivity() {
    private val riskZonesService = RemoteRiskZonesService()
    private fun riskSegmentFeatures(r: RouteOption): List<Feature> {
        if (r.riskSegments.isEmpty()) {
            return listOf(lineFeature(r))
        }

        return r.riskSegments.map { segment ->
            Feature.fromGeometry(
                LineString.fromLngLats(
                    segment.points.map {
                        Point.fromLngLat(it.longitude, it.latitude)
                    }
                )
            ).also {
                it.addStringProperty("color", segment.level.color)
            }
        }
    }
    companion object {
        const val EXTRA_DEST_NAME = "dest_name"
        const val EXTRA_DEST_LAT = "dest_lat"
        const val EXTRA_DEST_LNG = "dest_lng"
        const val EXTRA_ORIGIN_LAT = "origin_lat"
        const val EXTRA_ORIGIN_LNG = "origin_lng"
        const val EXTRA_RISK_KEY = "risk_key"
        const val RESULT_ROUTE_GEOJSON = "route_geojson"

        private const val MAP_STYLE = "https://tiles.openfreemap.org/styles/positron"
        private val DEFAULT_ORIGIN = LatLng(-6.219990, 106.903173)   // sama dengan MapActivity
    }

    private enum class TransportMode(val label: String, val iconRes: Int) {
        BEST("Terbaik", R.drawable.ic_mode_best),
        MOTOR("Motor", R.drawable.ic_mode_motor),
        CAR("Mobil", R.drawable.ic_mode_car),
        WALK("Jalan Kaki", R.drawable.ic_mode_walk)
    }

    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var styleReady = false

    private lateinit var btnBack: View
    private lateinit var routeSheet: View
    private lateinit var tvStatus: TextView
    private lateinit var routeList: LinearLayout
    private val modeChips = linkedMapOf<TransportMode, TextView>()

    // "Akhiri perjalanan" dari halaman navigasi: tutup juga halaman pilih rute ini
    private val navLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK &&
            res.data?.getBooleanExtra(NavigationActivity.RESULT_END_TRIP, false) == true
        ) finish()
    }
    private var loadJob: Job? = null
    private lateinit var riskKey: String
    private lateinit var btnDetail: View

    private lateinit var origin: LatLng
    private lateinit var dest: LatLng
    private var destName = ""

    private var routes: List<RouteOption> = emptyList()
    private var selected = 0
    private var selectedTransport = TransportMode.BEST
    private val cardViews = mutableListOf<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)

        setContentView(R.layout.activity_route_select)

        btnBack = findViewById(R.id.btnBack)
        routeSheet = findViewById(R.id.routeSheet)
        tvStatus = findViewById(R.id.tvStatus)
        routeList = findViewById(R.id.routeList)
        modeChips[TransportMode.BEST] = findViewById(R.id.btnBest)
        modeChips[TransportMode.MOTOR] = findViewById(R.id.btnMotor)
        modeChips[TransportMode.CAR] = findViewById(R.id.btnCar)
        modeChips[TransportMode.WALK] = findViewById(R.id.btnWalking)
        btnDetail = findViewById(R.id.btnDetail)

        mapView = findViewById(R.id.mapView)

        destName = intent.getStringExtra(EXTRA_DEST_NAME).orEmpty()
        dest = LatLng(intent.getDoubleExtra(EXTRA_DEST_LAT, 0.0), intent.getDoubleExtra(EXTRA_DEST_LNG, 0.0))
        val hasOrigin = intent.hasExtra(EXTRA_ORIGIN_LAT) && intent.hasExtra(EXTRA_ORIGIN_LNG)
        origin = if (hasOrigin) {
            LatLng(intent.getDoubleExtra(EXTRA_ORIGIN_LAT, 0.0), intent.getDoubleExtra(EXTRA_ORIGIN_LNG, 0.0))
        } else DEFAULT_ORIGIN
        riskKey = intent.getStringExtra(EXTRA_RISK_KEY) ?: "risk_night"

        findViewById<TextView>(R.id.tvToName).text = destName
        if (!hasOrigin) findViewById<TextView>(R.id.tvFromName).text = "Titik awal (lokasi belum terdeteksi)"

        setupEdgeToEdge()
        setupTransportModes()
        btnBack.setOnClickListener { finish() }
        btnDetail.setOnClickListener { confirmRoute() }

        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { m ->
            map = m
            m.uiSettings.isCompassEnabled = false
            m.setStyle(MAP_STYLE) { style ->
                addMapLayers(style)
                styleReady = true
                renderMap()

                loadRiskZones(style)
            }
        }

        loadRoutes()
    }

    // ---------- UI ----------
    private fun setupEdgeToEdge() {
        val root = findViewById<View>(R.id.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = true

        val backLp = btnBack.layoutParams as FrameLayout.LayoutParams
        val topBase = backLp.topMargin
        val sheetBase = routeSheet.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            backLp.topMargin = topBase + bars.top
            btnBack.layoutParams = backLp
            routeSheet.updatePadding(bottom = sheetBase + bars.bottom)
            insets
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /**
     * Profil ORS per moda. ORS tidak punya profil motor, jadi MOTOR dan MOBIL sama-sama driving-car.
     * "Terbaik": tujuan dekat (<= 1,5 km garis lurus) jalan kaki, selebihnya kendaraan.
     */
    private fun profileFor(mode: TransportMode): String = when (mode) {
        TransportMode.WALK -> "foot-walking"
        TransportMode.MOTOR, TransportMode.CAR -> "driving-car"
        TransportMode.BEST -> if (origin.distanceTo(dest) <= 1500.0) "foot-walking" else "driving-car"
    }

    /** Kunci moda untuk rute contoh: bentuk jalur & skor dibedakan per moda. */
    private fun modeKeyFor(mode: TransportMode): String = when (mode) {
        TransportMode.WALK -> "walk"
        TransportMode.MOTOR -> "motor"
        TransportMode.CAR -> "car"
        TransportMode.BEST -> if (profileFor(TransportMode.BEST) == "foot-walking") "walk" else "motor"
    }

    private fun setupTransportModes() {
        modeChips.forEach { (mode, chip) ->
            TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(chip, mode.iconRes, 0, 0, 0)
            chip.setOnClickListener {
                if (selectedTransport == mode) return@setOnClickListener
                selectedTransport = mode
                renderTransportModes()
                if (mode == TransportMode.MOTOR) {
                    Toast.makeText(this, "Rute motor memakai jaringan jalan mobil", Toast.LENGTH_SHORT).show()
                }
                loadRoutes()
            }
        }
        renderTransportModes()
    }

    private fun renderTransportModes() {
        val teal = Color.parseColor("#0F4C5C")
        modeChips.forEach { (mode, chip) ->
            val active = selectedTransport == mode
            val fg = if (active) Color.WHITE else Color.parseColor("#6B7C85")
            chip.setTextColor(fg)
            TextViewCompat.setCompoundDrawableTintList(chip, ColorStateList.valueOf(fg))
            chip.background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(if (active) teal else Color.parseColor("#F6F9FA"))
                setStroke(dp(1), if (active) teal else Color.parseColor("#AAB7BC"))
            }
        }
    }

    /** (Re)muat rute untuk moda yang dipilih. Permintaan lama dibatalkan supaya hasilnya tidak saling menimpa. */
    private fun loadRoutes() {
        loadJob?.cancel()
        routes = emptyList()
        cardViews.clear()
        routeList.removeAllViews()
        routeList.visibility = View.GONE
        tvStatus.visibility = View.VISIBLE
        tvStatus.text = "Mencari rute ${selectedTransport.label.lowercase(Locale("id", "ID"))}…"
        btnDetail.alpha = 0.4f
        renderMap()   // hapus garis rute lama dari peta

        loadJob = lifecycleScope.launch {
            val result = RouteRepository.findRoutes(
                this@RouteSelectActivity, origin, dest, riskKey,
                profileFor(selectedTransport), modeKeyFor(selectedTransport)
            )
            routes = result.routes
            if (result.usedFallback) {
                Toast.makeText(
                    this@RouteSelectActivity,
                    "Memakai rute CONTOH (${result.note ?: "ORS tidak tersedia"})",
                    Toast.LENGTH_LONG
                ).show()
            }
            populateCards()
            select(0)
            btnDetail.alpha = if (routes.isEmpty()) 0.4f else 1f
            routeSheet.post { fitCamera() }
        }
    }

    private fun populateCards() {
        tvStatus.visibility = View.GONE
        routeList.visibility = View.VISIBLE
        routeList.removeAllViews()
        cardViews.clear()

        val inflater = LayoutInflater.from(this)
        routes.forEachIndexed { i, r ->
            val v = inflater.inflate(R.layout.item_route_option, routeList, false)
            (v.layoutParams as LinearLayout.LayoutParams).topMargin = if (i == 0) 0 else dp(10)

            val levelColor = Color.parseColor(r.level.color)

            v.findViewById<TextView>(R.id.tvBadge).apply {
                text = r.level.label
                setTextColor(levelColor)
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor(r.level.tint))
                }
            }
            v.findViewById<TextView>(R.id.tvDuration).text = formatDuration(r.minutes)
            v.findViewById<TextView>(R.id.tvDelta).text = when {
                r.isFastest -> "Tercepat"
                r.deltaMinutes == 0 -> "Setara"
                else -> "+${r.deltaMinutes} menit"
            }
            v.findViewById<TextView>(R.id.tvScore).apply {
                val s = r.safetyScore.toString()
                text = SpannableString("$s/100").apply {
                    setSpan(RelativeSizeSpan(0.6f), s.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(StyleSpan(Typeface.NORMAL), s.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                (background.mutate() as? GradientDrawable)?.setStroke(dp(2), levelColor)
            }
            v.findViewById<TextView>(R.id.tvDesc).text = r.level.description
            v.findViewById<TextView>(R.id.tvDistance).text =
                String.format(Locale("id", "ID"), "%.1f km", r.distanceMeters / 1000.0)

            v.setOnClickListener { select(i) }
            routeList.addView(v)
            cardViews += v
        }
    }

    private fun formatDuration(min: Int): String =
        if (min < 60) "$min menit" else "${min / 60} jam ${min % 60} menit"

    private fun select(index: Int) {
        if (routes.isEmpty()) return
        selected = index
        cardViews.forEachIndexed { i, v -> styleCard(v, routes[i], i == index) }
        renderMap()
    }

    private fun styleCard(v: View, r: RouteOption, isSelected: Boolean) {
        val levelColor = Color.parseColor(r.level.color)
        v.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(Color.parseColor("#FBFCFC"))
            if (isSelected) setStroke(dp(2), levelColor) else setStroke(dp(1), Color.parseColor("#D3DCDF"))
        }
        val radio = v.findViewById<ImageView>(R.id.ivRadio)
        radio.setImageResource(if (isSelected) R.drawable.ic_radio_on else R.drawable.ic_radio_off)
        ImageViewCompat.setImageTintList(
            radio,
            if (isSelected) android.content.res.ColorStateList.valueOf(levelColor) else null
        )
    }

    // ---------- Peta ----------
    private fun addMapLayers(style: Style) {
        style.addSource(GeoJsonSource("routes-other-src"))
        style.addSource(GeoJsonSource("route-selected-src"))
        style.addSource(GeoJsonSource("origin-src"))
        style.addSource(GeoJsonSource("dest-src"))
        addRiskLayer(style)

        // Rute yang tidak dipilih: tipis & agak pudar. Rute terpilih: tebal, digambar paling atas.
        style.addLayer(
            LineLayer("routes-other", "routes-other-src").withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineOpacity(0.55f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer("route-selected", "route-selected-src").withProperties(
                PropertyFactory.lineColor(Expression.get("color")),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            CircleLayer("origin-dot", "origin-src").withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f),
                PropertyFactory.circleStrokeColor("#0F4C5C")
            )
        )
        style.addLayer(
            CircleLayer("dest-dot", "dest-src").withProperties(
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleColor("#0F4C5C"),
                PropertyFactory.circleStrokeWidth(3f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    }

    private fun addRiskLayer(style: Style) {
        // Source khusus untuk data zona risiko
        style.addSource(GeoJsonSource("risk-src"))

        val radiusMeters = Expression.toNumber(
            Expression.coalesce(
                Expression.get("radius"),
                Expression.literal(100)
            )
        )

        val radiusPx = Expression.interpolate(
            Expression.exponential(2),
            Expression.zoom(),
            Expression.stop(
                10,
                Expression.product(
                    radiusMeters,
                    Expression.literal(1.0 / 76.0)
                )
            ),
            Expression.stop(
                20,
                Expression.product(
                    radiusMeters,
                    Expression.literal(13.48)
                )
            )
        )

        val riskLayer = CircleLayer("risk-zone", "risk-src")
            .withProperties(
                PropertyFactory.circleColor(
                    riskColorExpression(riskKey)
                ),
                PropertyFactory.circleRadius(radiusPx),
                PropertyFactory.circleBlur(1.0f),
                PropertyFactory.circleOpacity(0.55f)
            )

        // Letakkan heatmap di bawah label jalan
        val firstSymbol = style.layers
            .firstOrNull { it is SymbolLayer }
            ?.id

        if (firstSymbol != null) {
            style.addLayerBelow(riskLayer, firstSymbol)
        } else {
            style.addLayer(riskLayer)
        }
    }

    private fun riskColorExpression(key: String): Expression =
        Expression.step(
            Expression.toNumber(Expression.get(key)),
            Expression.color(Color.parseColor("#2E9E6B")), // Aman: < 0.4
            Expression.stop(
                0.4,
                Expression.color(Color.parseColor("#F5A623")) // Waspada: >= 0.4
            ),
            Expression.stop(
                0.7,
                Expression.color(Color.parseColor("#E04B4B")) // Rawan: >= 0.7
            )
        )

    private fun loadRiskZones(style: Style) {
        lifecycleScope.launch {
            try {
                val geoJson = riskZonesService.fetchRiskZones()

                style.getSourceAs<GeoJsonSource>("risk-src")
                    ?.setGeoJson(geoJson)

                android.util.Log.d(
                    "JAGADIA_ML",
                    "Heatmap berhasil dimuat dari backend"
                )

            } catch (e: Exception) {
                android.util.Log.e(
                    "JAGADIA_ML",
                    "Gagal mengambil heatmap dari backend",
                    e
                )

                try {
                    val geoJson = assets
                        .open("risk_zones.json")
                        .bufferedReader()
                        .use { it.readText() }

                    style.getSourceAs<GeoJsonSource>("risk-src")
                        ?.setGeoJson(geoJson)

                    android.util.Log.d(
                        "JAGADIA_ML",
                        "Heatmap berhasil dimuat dari assets"
                    )

                } catch (fallbackError: Exception) {
                    android.util.Log.e(
                        "JAGADIA_ML",
                        "Gagal memuat heatmap lokal",
                        fallbackError
                    )
                }
            }
        }
    }

    private fun lineFeature(r: RouteOption): Feature =
        Feature.fromGeometry(
            LineString.fromLngLats(r.points.map { Point.fromLngLat(it.longitude, it.latitude) })
        ).also { it.addStringProperty("color", r.level.color) }

    private fun renderMap() {
        val style = map?.style ?: return
        if (!styleReady) return

        if (routes.isEmpty()) {   // sedang memuat / ganti moda: bersihkan garis lama
            val empty = FeatureCollection.fromFeatures(emptyList<Feature>())
            style.getSourceAs<GeoJsonSource>("route-selected-src")?.setGeoJson(empty)
            style.getSourceAs<GeoJsonSource>("routes-other-src")?.setGeoJson(empty)
            return
        }

        style.getSourceAs<GeoJsonSource>("route-selected-src")
            ?.setGeoJson(lineFeature(routes[selected]))
        style.getSourceAs<GeoJsonSource>("routes-other-src")
            ?.setGeoJson(
                FeatureCollection.fromFeatures(
                    routes.filterIndexed { i, _ -> i != selected }.map { lineFeature(it) }
                )
            )
        style.getSourceAs<GeoJsonSource>("origin-src")
            ?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(origin.longitude, origin.latitude)))
        style.getSourceAs<GeoJsonSource>("dest-src")
            ?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(dest.longitude, dest.latitude)))
    }

    /** Pas-kan kamera ke semua rute, dengan ruang kosong di bawah untuk kartu pilihan. */
    private fun fitCamera() {
        val m = map ?: return
        if (routes.isEmpty()) return
        val all = routes.flatMap { it.points } + origin + dest
        val bounds = LatLngBounds.Builder().includes(all).build()
        m.easeCamera(
            CameraUpdateFactory.newLatLngBounds(bounds, dp(40), dp(90), dp(40), routeSheet.height + dp(24)),
            600
        )
    }

    // ---------- Hasil ----------
    /**
     * TODO: halaman "Detail Rute" belum ada. Untuk sementara tombol ini mengirim rute terpilih
     * kembali ke peta, yang lalu menampilkannya dan mulai memotong garis saat pengguna bergerak.
     */
    private fun confirmRoute() {
        if (routes.isEmpty()) return
        val r = routes[selected]
        val i = Intent(this, NavigationActivity::class.java)
            .putExtra(NavigationActivity.EXTRA_LATS, r.points.map { it.latitude }.toDoubleArray())
            .putExtra(NavigationActivity.EXTRA_LNGS, r.points.map { it.longitude }.toDoubleArray())
            .putExtra(NavigationActivity.EXTRA_STEP_IDX, r.steps.map { it.pointIndex }.toIntArray())
            .putExtra(NavigationActivity.EXTRA_STEP_TYPE, r.steps.map { it.type }.toIntArray())
            .putExtra(NavigationActivity.EXTRA_STEP_NAME, r.steps.map { it.name }.toTypedArray())
            .putExtra(NavigationActivity.EXTRA_DISTANCE, r.distanceMeters)
            .putExtra(NavigationActivity.EXTRA_DURATION, r.durationSeconds)
            .putExtra(NavigationActivity.EXTRA_SCORE, r.safetyScore)
            .putExtra(NavigationActivity.EXTRA_DEST_NAME, destName)
            .putExtra(NavigationActivity.EXTRA_RISK_KEY, riskKey)
            // Rute CONTOH tidak mengikuti jalan sebenarnya, jadi gerak pengguna disimulasikan
            .putExtra(NavigationActivity.EXTRA_SIMULATE, RouteRepository.USE_SAMPLE_ROUTES)
        navLauncher.launch(i)
    }

    // ---------- Lifecycle ----------
    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { super.onPause(); mapView.onPause() }
    override fun onStop() { super.onStop(); mapView.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { super.onDestroy(); mapView.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }
}
