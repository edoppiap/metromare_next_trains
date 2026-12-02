package io.github.edoppiap.orarilido.ui

import android.content.Context
import android.graphics.RectF
import android.view.Gravity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.edoppiap.orarilido.logStartup
import io.github.edoppiap.orarilido.map.MapTiles
import io.github.edoppiap.orarilido.schedule.Station
import io.github.edoppiap.orarilido.ui.theme.BackgroundDark
import io.github.edoppiap.orarilido.ui.theme.Blue
import io.github.edoppiap.orarilido.ui.theme.BlueDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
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
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * La mappa NUOVA: disegnata da noi con MapLibre sui dati OpenStreetMap
 * (piastrelle scaricate una volta e tenute in cache, vedi [MapTiles]; stile in
 * assets/map/style_*.json generato da tools/map/style.py). Prenderà il posto di [LineMap] (Google) un pezzo alla
 * volta; per ora: piastrelle, linea, stazioni coi nomi, tocco sulla stazione.
 *
 * NB sugli zoom: MapLibre usa piastrelle da 512 px, quindi il suo zoom è
 * UNO IN MENO di quello di Google a parità di scala (zoom Google 16 = 15 qui).
 */
@Composable
fun OsmLineMap(
    stations: List<Station>,
    highlightedIds: Set<String>,
    /** true = stile scuro (ciclo giorno/notte, come per la mappa Google). */
    night: Boolean,
    bottomPadding: Dp,
    onMapGesture: () -> Unit,
    onStationClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // Piastrelle: quelle già in cache subito; se mancano (o è ora di controllare
    // se ce ne sono di nuove) si scaricano in sottofondo. Senza rete si riprova
    // ogni 30 s finché la mappa resta aperta; intanto c'è lo stile "base".
    val tiles by MapTiles.file.collectAsState()
    LaunchedEffect(Unit) {
        while (MapTiles.update(context) == null) delay(30_000)
    }
    // Tracciato della linea, in background.
    val line by produceState(emptyList<Point>()) { value = withContext(Dispatchers.IO) { loadLinePoints(context) } }
    val onGesture by rememberUpdatedState(onMapGesture)
    val onStation by rememberUpdatedState(onStationClick)

    val mapView = remember {
        MapLibre.getInstance(context)   // va inizializzata prima di creare la MapView
        MapView(context).apply { onCreate(null) }
    }
    MapViewLifecycle(mapView)

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.apply {
                isCompassEnabled = false        // abbiamo la nostra bussola
                isLogoEnabled = false
                isTiltGesturesEnabled = false
                // © OpenStreetMap: obbligatorio per la licenza ODbL. In alto a destra,
                // sotto i pulsanti, perché in basso c'è la tendina.
                attributionGravity = Gravity.TOP or Gravity.END
                setAttributionMargins(0, with(density) { 96.dp.roundToPx() }, with(density) { 12.dp.roundToPx() }, 0)
            }
            m.setMinZoomPreference(7.0)
            m.setMaxZoomPreference(19.0)
            // Si parte già sopra la linea (niente mappamondo), poi si inquadra esatto.
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(stations.map { it.lat }.average(), stations.map { it.lon }.average()))
                .zoom(10.5).build()
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onGesture()
            }
            // Tocco su una stazione (con un po' di tolleranza intorno al pallino).
            m.addOnMapClickListener { latLng ->
                val p = m.projection.toScreenLocation(latLng)
                val r = with(density) { 22.dp.toPx() }
                m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), STATION_DOTS)
                    .firstOrNull()?.getStringProperty("id")
                    ?.let { onStation(it); true } ?: false
            }
            map = m
        }
    }

    // Stile: si ricarica quando cambia giorno/notte o quando arrivano le
    // piastrelle. Il percorso delle piastrelle si scrive nello stile al posto di
    // {TILES}; senza piastrelle si usa lo stile "base" (fondo e mare).
    var framed by remember { mutableStateOf(false) }
    LaunchedEffect(map, tiles, night) {
        val m = map ?: return@LaunchedEffect
        val f = tiles
        val name = (if (night) "map/style_dark" else "map/style_light") + (if (f == null) "_base" else "") + ".json"
        val json = withContext(Dispatchers.IO) {
            context.assets.open(name).bufferedReader().use { it.readText() }
                .let { if (f != null) it.replace("{TILES}", "pmtiles://file://" + f.absolutePath) else it }
        }
        style = null
        m.setStyle(Style.Builder().fromJson(json)) { s ->
            addOverlay(s, night)
            style = s
            logStartup("Mappa nuova: stile " + (if (f == null) "base (piastrelle non ancora scaricate)" else "completo") + " caricato")
            if (!framed) {
                framed = true
                val b = LatLngBounds.Builder().apply { stations.forEach { include(LatLng(it.lat, it.lon)) } }.build()
                val pad = with(density) { 48.dp.roundToPx() }
                val bottom = with(density) { bottomPadding.roundToPx() } + pad
                m.moveCamera(CameraUpdateFactory.newLatLngBounds(b, pad, pad * 2, pad, bottom))
            }
        }
    }

    // Dati sopra la mappa: si aggiornano senza ricaricare lo stile.
    LaunchedEffect(style, line) {
        val s = style ?: return@LaunchedEffect
        if (line.size > 1) s.getSourceAs<GeoJsonSource>(LINE_SOURCE)?.setGeoJson(LineString.fromLngLats(line))
    }
    LaunchedEffect(style, stations, highlightedIds) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(STATION_SOURCE)?.setGeoJson(
            FeatureCollection.fromFeatures(stations.map { st ->
                Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat)).apply {
                    addStringProperty("id", st.id)
                    addStringProperty("name", st.name)
                    addBooleanProperty("hl", st.id in highlightedIds)
                }
            })
        )
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.matchParentSize())
    }
}

/** La MapView vuole sapere quando l'app va in primo piano, in pausa, ecc. */
@Composable
private fun MapViewLifecycle(mapView: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        var destroyed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> { mapView.onDestroy(); destroyed = true }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            // La mappa sparisce (es. si torna a Google): si spegne in ordine.
            lifecycle.removeObserver(observer)
            if (!destroyed) {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
                mapView.onDestroy()
            }
        }
    }
}

/**
 * Linea Metromare e stazioni, sopra le strade ma SOTTO i sottopassi pedonali
 * (lo stile ha il segnaposto "app-overlay-anchor" proprio lì).
 */
private fun addOverlay(s: Style, night: Boolean) {
    val blue = (if (night) BlueDark else Blue).toArgb()
    val fillOff = if (night) BackgroundDark.toArgb() else android.graphics.Color.WHITE
    val zoom = Expression.zoom()
    fun stops(vararg zv: Pair<Number, Number>) = Expression.interpolate(
        Expression.linear(), zoom, *zv.map { Expression.stop(it.first, it.second) }.toTypedArray()
    )
    s.addSource(GeoJsonSource(LINE_SOURCE))
    s.addSource(GeoJsonSource(STATION_SOURCE))
    s.addLayerBelow(
        LineLayer(LINE_LAYER, LINE_SOURCE).withProperties(
            PropertyFactory.lineColor(blue),
            PropertyFactory.lineWidth(stops(9 to 3, 12 to 4, 15 to 5, 18 to 7)),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
        ANCHOR,
    )
    // Pallini: pieni = stazioni in primo piano, vuoti le altre (come sulla mappa Google).
    s.addLayerBelow(
        CircleLayer(STATION_DOTS, STATION_SOURCE).withProperties(
            PropertyFactory.circleRadius(stops(9 to 3.5, 12 to 5, 15 to 6.5)),
            PropertyFactory.circleColor(
                Expression.switchCase(Expression.get("hl"), Expression.color(blue), Expression.color(fillOff))
            ),
            PropertyFactory.circleStrokeColor(blue),
            PropertyFactory.circleStrokeWidth(stops(9 to 2, 15 to 3)),
        ),
        ANCHOR,
    )
    // Nomi: da zoom Google 13 (= 12 qui), con lo stesso blu, alone del colore di fondo.
    s.addLayer(
        SymbolLayer(STATION_NAMES, STATION_SOURCE).withProperties(
            PropertyFactory.textField(Expression.get("name")),
            PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
            PropertyFactory.textSize(stops(12 to 12.5, 16 to 14)),
            PropertyFactory.textColor(blue),
            PropertyFactory.textHaloColor(if (night) BackgroundDark.toArgb() else android.graphics.Color.WHITE),
            PropertyFactory.textHaloWidth(1.8f),
            PropertyFactory.textAnchor(Property.TEXT_ANCHOR_LEFT),
            PropertyFactory.textOffset(arrayOf(0.9f, -0.6f)),
            PropertyFactory.textOptional(true),
        ).apply { minZoom = 12f }
    )
}

/** Il tracciato della linea da assets/line.json: {"points": [[lat, lon], ...]}. */
private fun loadLinePoints(context: Context): List<Point> {
    val arr = JSONObject(context.assets.open("line.json").bufferedReader().use { it.readText() })
        .getJSONArray("points")
    return List(arr.length()) { i ->
        val p = arr.getJSONArray(i)
        Point.fromLngLat(p.getDouble(1), p.getDouble(0))
    }
}

private const val ANCHOR = "app-overlay-anchor"
private const val LINE_SOURCE = "app-line"
private const val LINE_LAYER = "app-line"
private const val STATION_SOURCE = "app-stations"
private const val STATION_DOTS = "app-stations-dots"
private const val STATION_NAMES = "app-stations-names"
