package io.github.edoppiap.orarilido.ui

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.edoppiap.orarilido.data.TravelMode
import io.github.edoppiap.orarilido.location.Geo
import io.github.edoppiap.orarilido.location.GeoPoint
import io.github.edoppiap.orarilido.location.rememberHeading
import io.github.edoppiap.orarilido.logStartup
import io.github.edoppiap.orarilido.map.Framing
import io.github.edoppiap.orarilido.map.MapTiles
import io.github.edoppiap.orarilido.places.Place
import io.github.edoppiap.orarilido.places.PlaceKind
import io.github.edoppiap.orarilido.places.Places
import io.github.edoppiap.orarilido.schedule.Station
import io.github.edoppiap.orarilido.ui.theme.BackgroundDark
import io.github.edoppiap.orarilido.ui.theme.Blue
import io.github.edoppiap.orarilido.ui.theme.BlueDark
import io.github.edoppiap.orarilido.ui.theme.Card
import io.github.edoppiap.orarilido.ui.theme.Coral
import io.github.edoppiap.orarilido.ui.theme.CoralDark
import io.github.edoppiap.orarilido.ui.theme.CardDark
import io.github.edoppiap.orarilido.ui.theme.Grey
import io.github.edoppiap.orarilido.ui.theme.GreyDark
import io.github.edoppiap.orarilido.ui.theme.Ink
import io.github.edoppiap.orarilido.ui.theme.InkDark
import io.github.edoppiap.orarilido.walk.WalkGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.sin

/**
 * La mappa NUOVA: disegnata da noi con MapLibre sui dati OpenStreetMap
 * (piastrelle scaricate una volta e tenute in cache, vedi [MapTiles]; stile in
 * assets/map/style_*.json generato da tools/map/style.py). Prende il posto di
 * [LineMap] (Google): stessi parametri e stesse regole (vedi CLAUDE.md), così
 * MainScreen le usa allo stesso modo.
 *
 * Tutto quello che sta SULLA mappa (linea, stazioni, tu, cerchi, percorso,
 * punti di interesse, bus) è un "livello" di MapLibre con la sua sorgente di
 * dati (GeoJSON): resta attaccato alla mappa mentre la sposti, e lo stesso
 * schema si potrà rifare su iOS. I pulsanti (centra, bussola) sono Compose,
 * sopra la mappa.
 *
 * ZOOM: le regole sono scritte "alla Google" (come nel resto dell'app);
 * MapLibre usa piastrelle da 512 px, il suo zoom è UNO IN MENO ([Framing.toMapLibre]).
 */
@Composable
fun OsmLineMap(
    stations: List<Station>,
    highlightedIds: Set<String>,
    night: Boolean,
    userLocation: GeoPoint?,
    nearestStation: Station?,
    travelMode: TravelMode,
    metersPerMinute: Double,
    showCircles: Boolean,
    goStations: List<Station> = emptyList(),
    goPinnedId: String? = null,
    route: RouteUi? = null,
    onLineFraming: (Boolean) -> Unit = {},
    onRouteVisible: (Boolean) -> Unit = {},
    showPlaces: Boolean = false,
    placeKinds: Set<PlaceKind> = PlaceKind.entries.toSet(),
    busStops: List<BusStopUi> = emptyList(),
    showBusStops: Boolean = true,
    onUserClick: () -> Unit,
    bottomPadding: Dp,
    controlsLift: () -> Int,
    /** Come [controlsLift] ma senza lo spazio del pulsante "Vai" (per la scritta © a sinistra). */
    sheetLift: () -> Int = controlsLift,
    onMapGesture: () -> Unit,
    onStationClick: (String) -> Unit,
    resetKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // ---- Piastrelle: quelle in cache subito; se mancano (o è ora di controllare
    // se ce ne sono di nuove) si scaricano in sottofondo. Senza rete si riprova
    // ogni 30 s finché la mappa resta aperta; intanto c'è lo stile "base".
    val tiles by MapTiles.file.collectAsState()
    LaunchedEffect(Unit) {
        while (MapTiles.update(context) == null) delay(30_000)
    }
    val line by produceState(emptyList<Point>()) { value = withContext(Dispatchers.IO) { loadLinePoints(context) } }

    // Funzioni passate dall'esterno: sempre l'ultima versione (i listener della mappa si registrano una volta).
    val onGesture by rememberUpdatedState(onMapGesture)
    val onStation by rememberUpdatedState(onStationClick)
    val onUser by rememberUpdatedState(onUserClick)

    val mapView = remember {
        MapLibre.getInstance(context)   // va inizializzata prima di creare la MapView
        MapView(context).apply { onCreate(null) }
    }
    MapViewLifecycle(mapView)

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    /** Il primo stile è caricato: da qui la mappa "c'è" (come onMapLoaded di Google). */
    var mapLoaded by remember { mutableStateOf(false) }
    /**
     * Le piastrelle sullo schermo sono DISEGNATE (non solo lo stile caricato).
     * Lo zoom iniziale aspetta questo: partendo prima si muoverebbe un fondo
     * uniforme e l'animazione non si vedrebbe.
     */
    var mapDrawn by remember { mutableStateOf(false) }
    // Stato della camera, aggiornato dai listener della mappa.
    var moving by remember { mutableStateOf(false) }
    var gestureMoving by remember { mutableStateOf(false) }
    val bearing = remember { mutableFloatStateOf(0f) }
    /** Cresce a ogni fermata della camera: fa ricalcolare ciò che dipende da zoom e rotazione. */
    var idleTick by remember { mutableIntStateOf(0) }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    // Spazio coperto dalla tendina ATTUALMENTE applicato alla camera (vedi più giù).
    var appliedPadding by remember { mutableStateOf(bottomPadding) }

    // Inquadratura ATTUALE (null = spostata col dito). All'apertura: la linea intera.
    var framing by remember { mutableStateOf<RecenterTarget?>(RecenterTarget.LINE) }

    // Cose toccate sulla mappa (il nome o il fumetto compare per qualche secondo).
    var revealedId by remember { mutableStateOf<String?>(null) }
    var tappedPlace by remember { mutableStateOf<Place?>(null) }
    var tappedBus by remember { mutableStateOf<BusStopUi?>(null) }
    var routeOn by remember { mutableStateOf(false) }

    val configuration = LocalConfiguration.current
    LaunchedEffect(mapView) {
        // Primo fotogramma "completo" (tutte le piastrelle sullo schermo caricate)
        // dopo lo stile = linea intera disegnata. NON si usa "mappa ferma" (idle):
        // il pallino e il cono si aggiornano di continuo e quella arrivava dopo 3 s.
        val drawnListener = object : MapView.OnDidFinishRenderingFrameListener {
            override fun onDidFinishRenderingFrame(fully: Boolean, encodingMs: Double, renderingMs: Double) {
                if (fully && mapLoaded && !mapDrawn) {
                    mapDrawn = true
                    logStartup("Mappa nuova: piastrelle disegnate")
                    mapView.post { mapView.removeOnDidFinishRenderingFrameListener(this) }
                }
            }
        }
        mapView.addOnDidFinishRenderingFrameListener(drawnListener)
        mapView.getMapAsync { m ->
            m.uiSettings.apply {
                isCompassEnabled = false        // abbiamo la nostra bussola
                isLogoEnabled = false
                isTiltGesturesEnabled = false
                // La "i" di MapLibre (in alto a destra) è sostituita dalla nostra
                // scritta "© OpenStreetMap ⓘ" in basso a sinistra (OsmAttribution).
                isAttributionEnabled = false
            }
            m.setMinZoomPreference(7.0)
            m.setMaxZoomPreference(19.0)
            // La mappa nasce GIÀ inquadrata sulla linea intera (niente mappamondo):
            // il conto si fa a mano con la misura dello schermo.
            val view = Framing.fit(
                stations.map { GeoPoint(it.lat, it.lon) },
                configuration.screenWidthDp.toDouble(),
                configuration.screenHeightDp - bottomPadding.value.toDouble(),
                48.0,
                MAX_ZOOM.toDouble(),
            )
            m.cameraPosition = cameraFor(view, with(density) { bottomPadding.roundToPx() })
            m.addOnCameraMoveStartedListener { reason ->
                moving = true
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    // L'utente sposta la mappa col dito: niente più inquadratura "attuale".
                    gestureMoving = true
                    framing = null
                    onGesture()
                }
            }
            m.addOnCameraMoveListener { bearing.floatValue = m.cameraPosition.bearing.toFloat() }
            m.addOnCameraIdleListener {
                moving = false
                gestureMoving = false
                bearing.floatValue = m.cameraPosition.bearing.toFloat()
                idleTick++
            }
            map = m
        }
    }

    // ---- Stile: si ricarica quando cambia giorno/notte o quando arrivano le
    // piastrelle. Il percorso delle piastrelle si scrive nello stile al posto di
    // {TILES}; senza piastrelle si usa lo stile "base" (fondo e mare).
    LaunchedEffect(map, tiles, night) {
        val m = map ?: return@LaunchedEffect
        // Al primo giro tiles è ancora null: si guarda subito se c'è una copia in
        // cache, così si carica una volta sola lo stile completo.
        val f = tiles ?: MapTiles.cached(context)
        if (f != null && tiles == null) return@LaunchedEffect   // tiles cambia: l'effetto riparte con il file
        val name = (if (night) "map/style_dark" else "map/style_light") + (if (f == null) "_base" else "") + ".json"
        val json = withContext(Dispatchers.IO) {
            context.assets.open(name).bufferedReader().use { it.readText() }
                .let { if (f != null) it.replace("{TILES}", "pmtiles://file://" + f.absolutePath) else it }
        }
        style = null
        m.setStyle(Style.Builder().fromJson(json)) { s ->
            addOverlay(s, night, density)
            style = s
            if (!mapLoaded) logStartup("Mappa nuova: " + (if (f == null) "stile base" else "stile completo") + " caricato")
            mapLoaded = true
        }
    }

    // ---- Linea e stazioni
    LaunchedEffect(style, line) {
        val s = style ?: return@LaunchedEffect
        if (line.size > 1) s.source(LINE_SOURCE)?.setGeoJson(LineString.fromLngLats(line))
    }
    LaunchedEffect(style, stations, highlightedIds) {
        style?.source(STATION_SOURCE)?.setGeoJson(
            FeatureCollection.fromFeatures(stations.map { st ->
                Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat)).apply {
                    addStringProperty("id", st.id)
                    addStringProperty("name", st.name)
                    addBooleanProperty("hl", st.id in highlightedIds)
                }
            })
        )
    }
    // Stazione toccata con lo zoom lontano: il suo nome compare per qualche secondo.
    LaunchedEffect(style, revealedId) {
        val s = style ?: return@LaunchedEffect
        val layer = s.getLayer(STATION_REVEAL) ?: return@LaunchedEffect
        val id = revealedId
        if (id != null) {
            layer.setProperties(PropertyFactory.textOpacity(0f))
            (layer as SymbolLayer).setFilter(Expression.eq(Expression.get("id"), id))
            fade(layer, 1f, 200)
            delay(NAME_REVEAL_MS)
            fade(layer, 0f, 800)
            revealedId = null
        }
    }

    // ---- Percorso suggerito (stesse regole della mappa Google, decise il 13/11) ----
    val drawn = remember { Animatable(0f) }
    var lastRoute by remember { mutableStateOf<RouteUi?>(null) }
    if (route != null && route != lastRoute) lastRoute = route
    val shownRoute = lastRoute
    val routeCumulative = remember(shownRoute) {
        val pts = shownRoute?.points.orEmpty()
        DoubleArray(pts.size).also { acc ->
            for (i in 1 until pts.size) acc[i] = acc[i - 1] + WalkGraph.distanceM(pts[i - 1], pts[i])
        }
    }
    var zoomedToUser by remember { mutableStateOf(false) }
    var routeReady by remember { mutableStateOf(false) }

    // ---- Camera ----
    // La stazione di riferimento è UNA sola: la più vicina, o in Preferite la
    // preferita più vicina. Senza GPS: la prima in primo piano.
    val focusStation = nearestStation ?: stations.firstOrNull { it.id in highlightedIds }
    val cycle = buildList {
        if (focusStation != null) add(if (userLocation != null) RecenterTarget.USER_AND_STATION else RecenterTarget.STATION)
        if (userLocation != null) add(RecenterTarget.USER)
        add(RecenterTarget.LINE)
    }
    val nextTarget = when (val current = framing) {
        null -> cycle.first()
        else -> cycle[(cycle.indexOf(current) + 1) % cycle.size]
    }

    /** Porta la mappa sull'inquadratura [target], nello spazio visibile sopra la tendina. */
    suspend fun applyFraming(target: RecenterTarget, durationMs: Int) {
        val m = map ?: return
        val user = userLocation
        val station = focusStation?.let { GeoPoint(it.lat, it.lon) }
        val points = when (target) {
            RecenterTarget.USER -> listOfNotNull(user)
            RecenterTarget.USER_AND_STATION ->
                if (goStations.isNotEmpty()) listOfNotNull(user) + goStations.map { GeoPoint(it.lat, it.lon) }
                else listOfNotNull(station, user)
            RecenterTarget.STATION -> listOfNotNull(station)
            RecenterTarget.LINE -> stations.map { GeoPoint(it.lat, it.lon) }
        }
        val pad = with(density) { appliedPadding.roundToPx() }
        val view = when (points.size) {
            0 -> return
            1 -> Framing.View(points.first(), USER_ZOOM.toDouble())
            else -> {
                if (mapSize.height == 0) return
                with(density) {
                    Framing.fit(
                        points,
                        mapSize.width.toDp().value.toDouble(),
                        (mapSize.height.toDp() - appliedPadding).value.toDouble(),
                        72.0,
                        MAX_ZOOM.toDouble(),
                    )
                }
            }
        }
        m.animateTo(cameraFor(view, pad), durationMs)
    }

    // Alla prima posizione: zoom su te e la stazione più vicina, una volta sola.
    LaunchedEffect(mapLoaded, userLocation != null) {
        val user = userLocation ?: return@LaunchedEffect
        val station = nearestStation ?: return@LaunchedEffect
        if (!mapLoaded || zoomedToUser) return@LaunchedEffect
        // Prima si lascia VEDERE la linea intera disegnata, poi si zooma. Tetto di
        // 1 s: se le piastrelle tardano (es. primo avvio senza mappa) si parte lo stesso.
        withTimeoutOrNull(FIRST_DRAW_WAIT_MS) { snapshotFlow { mapDrawn }.first { it } }
        zoomedToUser = true
        try {
            if (framing != RecenterTarget.LINE) return@LaunchedEffect   // l'hai già spostata tu
            if (Geo.distanceMeters(user, station) > MAX_ZOOM_DISTANCE_M) return@LaunchedEffect
            logStartup("Mappa nuova: zoom iniziale partito" + if (mapDrawn) "" else " (senza aspettare le piastrelle)")
            framing = RecenterTarget.USER_AND_STATION
            applyFraming(RecenterTarget.USER_AND_STATION, 800)
        } finally {
            routeReady = true
        }
    }

    LaunchedEffect(framing) { framing?.let { onLineFraming(it == RecenterTarget.LINE) } }
    LaunchedEffect(framing, routeReady) {
        when (framing) {
            RecenterTarget.USER_AND_STATION -> if (routeReady) routeOn = true
            RecenterTarget.USER, RecenterTarget.LINE -> routeOn = false
            else -> Unit
        }
    }
    var lastRouteFor by remember { mutableStateOf<Pair<String, TravelMode>?>(null) }
    val routeFor = route?.let { it.stationId to it.mode }
    LaunchedEffect(routeFor) {
        if (routeFor != null && lastRouteFor != null && routeFor != lastRouteFor && routeReady) routeOn = true
        if (routeFor != null) lastRouteFor = routeFor
    }
    val routeVisible = route != null && routeOn && goStations.isEmpty()
    LaunchedEffect(routeVisible) { onRouteVisible(routeVisible) }
    val routeKey = route?.takeIf { routeVisible }?.let { it.stationId to it.mode }
    var animatedRouteKey by remember { mutableStateOf<Pair<String, TravelMode>?>(null) }
    LaunchedEffect(routeKey) {
        if (routeKey != null) {
            // Cresce a mappa FERMA: durante uno zoom non si vedrebbe.
            snapshotFlow { moving }.first { !it }
            drawn.snapTo(0f)
            animatedRouteKey = routeKey
            drawn.animateTo(1f, tween(ROUTE_DRAW_MS, easing = FastOutSlowInEasing))
        } else {
            drawn.animateTo(0f, tween(300))
        }
    }

    val onRecenter: () -> Unit = {
        val target = nextTarget
        framing = target
        scope.launch { applyFraming(target, 600) }
    }

    // Cambio d'inquadratura che nessuno deve interrompere (vedi LineMap: in Go
    // arriva una posizione al secondo e ognuna faceva ripartire lo zoom).
    var transitionJob by remember { mutableStateOf<Job?>(null) }
    fun startTransition(target: RecenterTarget, durationMs: Int) {
        transitionJob?.cancel()
        transitionJob = scope.launch { applyFraming(target, durationMs) }
    }
    val goActive = goStations.isNotEmpty()
    var lastGoKey by remember { mutableStateOf<Pair<Boolean, String?>>(false to null) }

    // "Tu" o "tu + stazione" attiva: la mappa ti segue (in Go anche le fermate davanti).
    LaunchedEffect(userLocation, goStations, goPinnedId, mapLoaded, nearestStation?.id) {
        if (!mapLoaded) return@LaunchedEffect
        val goKey = goActive to goPinnedId
        val goChanged = goActive && goKey != lastGoKey
        lastGoKey = goKey
        if (goChanged) {
            framing = RecenterTarget.USER_AND_STATION
            startTransition(RecenterTarget.USER_AND_STATION, 900)
            return@LaunchedEffect
        }
        if (transitionJob?.isActive == true) return@LaunchedEffect
        val current = framing
        if (current == RecenterTarget.USER || current == RecenterTarget.USER_AND_STATION) {
            // In Go 1,1 s: ogni movimento è raggiunto dal successivo, la mappa scorre.
            applyFraming(current, if (goActive) 1100 else 500)
        }
    }

    // Ritorno dopo tanto tempo in secondo piano: come all'apertura.
    val initialReset = remember { resetKey }
    LaunchedEffect(resetKey) {
        if (resetKey == initialReset || !mapLoaded) return@LaunchedEffect
        val user = userLocation
        val station = nearestStation
        val near = user != null && station != null && Geo.distanceMeters(user, station) <= MAX_ZOOM_DISTANCE_M
        val target = if (near) RecenterTarget.USER_AND_STATION else RecenterTarget.LINE
        framing = target
        if (target == RecenterTarget.USER_AND_STATION && routeReady) routeOn = true
        applyFraming(target, 600)
    }

    // La tendina ha cambiato altezza: cambia lo spazio visibile. Nello stesso
    // istante si mette la camera in modo che a occhio non si muova niente, poi
    // (se c'è un'inquadratura attiva) la si rifà con un'animazione.
    LaunchedEffect(bottomPadding, mapLoaded) {
        val m = map ?: return@LaunchedEffect
        if (!mapLoaded || bottomPadding == appliedPadding) return@LaunchedEffect
        snapshotFlow { gestureMoving }.first { !it }   // se il dito sta spostando la mappa, aspetta
        val newPx = with(density) { bottomPadding.roundToPx() }
        if (mapSize.height > 0) {
            val keep = m.projection.fromScreenLocation(PointF(mapSize.width / 2f, (mapSize.height - newPx) / 2f))
            val pos = m.cameraPosition
            m.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(keep).zoom(pos.zoom).bearing(pos.bearing).tilt(0.0)
                        .padding(0.0, 0.0, 0.0, newPx.toDouble()).build()
                )
            )
        }
        appliedPadding = bottomPadding
        framing?.let { startTransition(it, 500) }
    }

    // ---- Tocchi sulla mappa: dal più "piccolo e sopra" al più grande ----
    val tapState = rememberUpdatedState(Triple(routeVisible, showPlaces, busStops))
    val placesState = remember { mutableStateOf(emptyList<Place>()) }
    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        m.addOnMapClickListener { latLng ->
            val p = m.projection.toScreenLocation(latLng)
            fun hit(radiusDp: Int, vararg layers: String): Feature? {
                val r = with(density) { radiusDp.dp.toPx() }
                return m.queryRenderedFeatures(RectF(p.x - r, p.y - r, p.x + r, p.y + r), *layers).firstOrNull()
            }
            val (routeShown, _, stops) = tapState.value
            when {
                routeShown && hit(16, ROUTE_LABEL) != null -> routeOn = false   // "ho capito, toglilo"
                hit(14, USER_DOT, USER_CONE) != null -> onUser()
                else -> {
                    val st = hit(22, STATION_DOTS, STATION_NAMES)?.getStringProperty("id")
                    val bus = hit(16, BUS_SMALL, BUS_BIG, BUS_TAG)?.getNumberProperty("i")?.toInt()
                    val place = hit(14, PLACES)?.getNumberProperty("i")?.toInt()
                    when {
                        st != null -> { onStation(st); revealedId = st }
                        bus != null -> tappedBus = stops.getOrNull(bus)
                        place != null -> tappedPlace = placesState.value.getOrNull(place)
                        else -> return@addOnMapClickListener false
                    }
                }
            }
            true
        }
    }

    // ---- Tu, cerchi, percorso: livelli che cambiano a ogni fotogramma (funzioni a parte,
    // così l'animazione ridisegna solo loro e non tutta la mappa) ----
    val heading by rememberHeading(userLocation)
    style?.let { s ->
        UserLayer(s, userLocation, heading)
        CirclesLayer(
            style = s,
            user = userLocation,
            visible = showCircles && userLocation != null,
            metersPerMinute = metersPerMinute,
            travelMode = travelMode,
            night = night,
            routeMid = shownRoute?.takeIf { routeVisible && it.points.size >= 2 }?.let {
                routePrefix(it.points, routeCumulative, routeCumulative.last() / 2).last()
            },
            idleTick = idleTick,
            zoomBearing = { map?.cameraPosition?.let { Framing.fromMapLibre(it.zoom) to it.bearing } },
        )
        RouteLayer(
            style = s,
            route = shownRoute,
            cumulative = routeCumulative,
            progress = drawn,
            hidden = routeKey != null && routeKey != animatedRouteKey,
            night = night,
        )
    }

    // ---- Punti di interesse: tutti nella sorgente (la mappa sa disegnarne
    // migliaia), filtrati per categoria; da zoom 15 e solo se ammessi (mappa
    // piena, mai in Go). Quando si sovrappongono la mappa ne nasconde qualcuno
    // da sola: niente "macello" e niente limite fisso di 150.
    LaunchedEffect(mapLoaded) {
        if (mapLoaded && placesState.value.isEmpty()) {
            placesState.value = withContext(Dispatchers.IO) {
                Places.parse(context.assets.open("pois.bin").use { it.readBytes() })
            }
        }
    }
    LaunchedEffect(style, placesState.value, placeKinds) {
        val s = style ?: return@LaunchedEffect
        val all = placesState.value
        s.source(PLACES_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(
            all.withIndex().filter { it.value.kind in placeKinds }.map { (i, pl) ->
                Feature.fromGeometry(Point.fromLngLat(pl.point.lon, pl.point.lat)).apply {
                    addStringProperty("img", placeImage(pl.kind))
                    addNumberProperty("i", i)
                }
            }
        ))
    }
    LaunchedEffect(style, showPlaces) {
        val layer = style?.getLayer(PLACES) ?: return@LaunchedEffect
        layer.setProperties(PropertyFactory.iconOpacity(if (showPlaces) zoomFade(PLACES_MIN_ZOOM) else Expression.literal(0f)))
        if (!showPlaces) tappedPlace = null
    }
    // Punto toccato: il suo nome per qualche secondo, sopra l'icona.
    LaunchedEffect(style, tappedPlace) {
        val s = style ?: return@LaunchedEffect
        val pl = tappedPlace ?: return@LaunchedEffect
        val layer = s.getLayer(PLACE_NAME) ?: return@LaunchedEffect
        val n = night
        s.addImage(PLACE_NAME_IMG, labelBitmap(
            pl.name.ifEmpty { pl.kind.label }, 12f, 600,
            (if (n) InkDark else Ink).toArgb(), (if (n) CardDark else Card).toArgb(),
            6f, 2f, 6f, density,
        ))
        s.source(PLACE_NAME_SOURCE)?.setGeoJson(Point.fromLngLat(pl.point.lon, pl.point.lat))
        layer.setProperties(PropertyFactory.iconOpacity(0f))
        fade(layer, 1f, 200)
        delay(NAME_REVEAL_MS)
        fade(layer, 0f, 600)
        delay(600)
        tappedPlace = null
    }

    // ---- Bus sostitutivi: sempre (a ogni ora), da zoom 15, mai in Go.
    LaunchedEffect(style, busStops) {
        val s = style ?: return@LaunchedEffect
        val n = night
        s.source(BUS_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(
            busStops.mapIndexed { i, stop ->
                Feature.fromGeometry(Point.fromLngLat(stop.point.lon, stop.point.lat)).apply {
                    addNumberProperty("i", i)
                    stop.dirTag?.let { tag ->
                        val img = "bus-tag-$tag"
                        if (s.getImage(img) == null) s.addImage(img, labelBitmap(
                            tag, 11f, 600, (if (n) GreyDark else Grey).toArgb(), (if (n) CardDark else Card).toArgb(),
                            6f, 1f, null, density,
                        ))
                        addStringProperty("tag", img)
                    }
                }
            }
        ))
    }
    LaunchedEffect(style, showBusStops) {
        val s = style ?: return@LaunchedEffect
        val on = showBusStops
        // Piccolo da 15 a 17, poi grande con "→ Ostia" (dissolvenza tra i due).
        s.getLayer(BUS_SMALL)?.setProperties(PropertyFactory.iconOpacity(
            if (on) zoomStops(PLACES_MIN_ZOOM - 0.25f to 0f, PLACES_MIN_ZOOM to 1f, BUS_BIG_ZOOM - 0.15f to 1f, BUS_BIG_ZOOM to 0f)
            else Expression.literal(0f)
        ))
        val big = if (on) zoomFade(BUS_BIG_ZOOM) else Expression.literal(0f)
        s.getLayer(BUS_BIG)?.setProperties(PropertyFactory.iconOpacity(big))
        s.getLayer(BUS_TAG)?.setProperties(PropertyFactory.iconOpacity(big))
        if (!on) tappedBus = null
    }
    LaunchedEffect(style, tappedBus) {
        val s = style ?: return@LaunchedEffect
        val stop = tappedBus ?: return@LaunchedEffect
        val layer = s.getLayer(BUS_POPUP) ?: return@LaunchedEffect
        val n = night
        s.addImage(BUS_POPUP_IMG, twoLineBitmap(
            stop.title, stop.detail, (if (n) InkDark else Ink).toArgb(), (if (n) GreyDark else Grey).toArgb(),
            (if (n) CardDark else Card).toArgb(), 230f, density,
        ))
        s.source(BUS_POPUP_SOURCE)?.setGeoJson(Point.fromLngLat(stop.point.lon, stop.point.lat))
        layer.setProperties(PropertyFactory.iconOpacity(0f))
        fade(layer, 1f, 200)
        delay(NAME_REVEAL_MS)
        fade(layer, 0f, 600)
        delay(600)
        tappedBus = null
    }

    Box(modifier.onSizeChanged { mapSize = it }) {
        AndroidView(factory = { mapView }, modifier = Modifier.matchParentSize())
        CompassOverlay(
            bearing = bearing,
            onClick = { map?.animateCamera(CameraUpdateFactory.bearingTo(0.0), 400) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset { IntOffset(0, -controlsLift()) }
                .padding(end = 12.dp, bottom = 12.dp + 44.dp + 10.dp),
        )
        // © OpenStreetMap: obbligatorio per la licenza ODbL dei dati. In basso a
        // sinistra, sale con la tendina come i pulsanti (02/12, richiesta dell'utente).
        OsmAttribution(
            night = night,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset { IntOffset(0, -sheetLift()) }
                .padding(start = 10.dp, bottom = 8.dp),
        )
        RecenterButton(
            next = nextTarget,
            active = framing != null,
            onClick = onRecenter,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset { IntOffset(0, -controlsLift()) }
                .padding(end = 12.dp, bottom = 12.dp),
        )
    }
}

/**
 * "© OpenStreetMap ⓘ": i dati della mappa sono di OpenStreetMap (licenza ODbL,
 * che chiede di citarli SULLA mappa). Toccandola si apre nel browser la loro
 * pagina sui diritti. MapLibre (il motore che disegna) non chiede crediti sulla
 * mappa: è citato in "Fonti e licenze". Colori della mappa (giorno/notte), non
 * del tema dell'app: sta sopra la mappa, non sopra la tendina.
 */
@Composable
private fun OsmAttribution(night: Boolean, modifier: Modifier) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    androidx.compose.material3.Text(
        "© OpenStreetMap ⓘ",
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
            .background((if (night) CardDark else Card).copy(alpha = 0.75f))
            .clickable { runCatching { uriHandler.openUri("https://www.openstreetmap.org/copyright") } }
            .padding(horizontal = 6.dp, vertical = 1.dp),
        fontSize = 10.sp,
        color = if (night) GreyDark else Grey,
    )
}

/** Bussola: compare solo se la mappa è ruotata. Funzione a parte: la rotazione ridisegna solo lei. */
@Composable
private fun CompassOverlay(bearing: FloatState, onClick: () -> Unit, modifier: Modifier) {
    val b = bearing.floatValue
    // Compare subito, sparisce con calma: attesa di 0,8 s e dissolvenza di 0,6 s.
    AnimatedVisibility(
        visible = kotlin.math.abs(b) > 0.5f && kotlin.math.abs(b - 360f) > 0.5f,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(durationMillis = 600, delayMillis = 800)),
        modifier = modifier,
    ) {
        CompassButton(bearing = b, onClick = onClick)
    }
}

/**
 * Pallino dell'utente e cono di orientamento. Il pallino SCIVOLA in un secondo
 * verso ogni posizione nuova (come nella mappa Google).
 */
@Composable
private fun UserLayer(style: Style, user: GeoPoint?, heading: Float?) {
    val glided = user?.let { rememberGlidingPoint(it) }
    SideEffect {
        val src = style.source(USER_SOURCE) ?: return@SideEffect
        if (glided == null) {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        } else {
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(glided.lon, glided.lat)).apply {
                addNumberProperty("rot", heading ?: 0f)
                addBooleanProperty("cone", heading != null)
            })
        }
    }
}

/**
 * Cerchi 5/10/15 minuti (a piedi o in bici) con le loro etichette. Compaiono
 * allargandosi dal pallino e spariscono rimpicciolendosi; le etichette stanno
 * su una linea che parte da te e ruota per non finire sotto quella del percorso.
 */
@Composable
private fun CirclesLayer(
    style: Style,
    user: GeoPoint?,
    visible: Boolean,
    metersPerMinute: Double,
    travelMode: TravelMode,
    night: Boolean,
    routeMid: GeoPoint?,
    idleTick: Int,
    zoomBearing: () -> Pair<Double, Double>?,
) {
    val density = LocalDensity.current
    val growth = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        growth.animateTo(
            if (visible) 1f else 0f,
            tween(durationMillis = if (visible) 600 else 350, easing = FastOutSlowInEasing),
        )
    }
    val mpm by animateFloatAsState(metersPerMinute.toFloat(), tween(500, easing = FastOutSlowInEasing), label = "mpm")
    val labelAngle = remember { Animatable(0f) }
    LaunchedEffect(idleTick, user, routeMid, metersPerMinute) {
        val u = user ?: return@LaunchedEffect
        val (zoom, bearing) = zoomBearing() ?: return@LaunchedEffect
        val target = circleLabelAngle(u, WALK_MINUTES.map { it * metersPerMinute }, routeMid, zoom.toFloat(), bearing.toFloat())
        val delta = ((target - labelAngle.value) % 360f + 540f) % 360f - 180f
        if (growth.value < 0.01f) labelAngle.snapTo(target)
        else labelAngle.animateTo(labelAngle.value + delta, tween(450, easing = FastOutSlowInEasing))
    }
    // Letti QUI (durante la composizione) e non dentro SideEffect: solo così
    // ogni fotogramma delle animazioni ridisegna i cerchi. Prima mpm era letto
    // nel SideEffect: passando 🚶 → 🚲 le etichette cambiavano subito ma i
    // cerchi restavano della misura vecchia ("scambiati", 03/12).
    val g = growth.value
    val angle = labelAngle.value
    val m = mpm.toDouble()
    SideEffect {
        val rings = style.source(CIRCLES_SOURCE) ?: return@SideEffect
        val labels = style.source(CIRCLE_LABELS_SOURCE) ?: return@SideEffect
        if (user == null || g < 0.01f) {
            rings.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            labels.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return@SideEffect
        }
        val emoji = if (travelMode == TravelMode.BIKE) "🚲" else "🚶"
        val cosLat = cos(Math.toRadians(user.lat))
        fun at(r: Double, deg: Double): Point {
            val a = Math.toRadians(deg)
            return Point.fromLngLat(user.lon + r * sin(a) / (M_PER_DEG * cosLat), user.lat + r * cos(a) / M_PER_DEG)
        }
        val ringFeatures = ArrayList<Feature>()
        val labelFeatures = ArrayList<Feature>()
        WALK_MINUTES.forEach { minutes ->
            val r = minutes * m * g
            // 256 lati: con 64 si vedevano gli angoli sui cerchi grandi (02/12).
            ringFeatures += Feature.fromGeometry(LineString.fromLngLats((0..CIRCLE_SIDES).map { at(r, it * 360.0 / CIRCLE_SIDES) }))
            val img = "walk-$emoji-$minutes-$night"
            if (style.getImage(img) == null) style.addImage(img, labelBitmap(
                "$emoji $minutes min", 10f, 500,
                (if (night) BlueDark else Blue).copy(alpha = 0.8f).toArgb(), (if (night) CardDark else Card).toArgb(),
                5f, 0f, null, density,
            ))
            labelFeatures += Feature.fromGeometry(at(r, angle.toDouble())).apply {
                addStringProperty("img", img)
                addNumberProperty("a", g)
            }
        }
        rings.setGeoJson(FeatureCollection.fromFeatures(ringFeatures))
        labels.setGeoJson(FeatureCollection.fromFeatures(labelFeatures))
    }
}

/**
 * Percorso suggerito: puntini grigi che "crescono" da te alla stazione, con il
 * tempo a metà strada. Se il primo tratto è un "salto" (sei lontano dalle strade
 * conosciute): trattini sottili fino a un anello, da lì i puntini.
 */
@Composable
private fun RouteLayer(
    style: Style,
    route: RouteUi?,
    cumulative: DoubleArray,
    progress: Animatable<Float, *>,
    hidden: Boolean,
    night: Boolean,
) {
    val density = LocalDensity.current
    val f = if (hidden) 0f else progress.value
    SideEffect {
        val dots = style.source(ROUTE_SOURCE) ?: return@SideEffect
        val gap = style.source(ROUTE_GAP_SOURCE) ?: return@SideEffect
        val start = style.source(ROUTE_START_SOURCE) ?: return@SideEffect
        val label = style.source(ROUTE_LABEL_SOURCE) ?: return@SideEffect
        val empty = FeatureCollection.fromFeatures(emptyList())
        if (route == null || f < 0.001f || route.points.size < 2) {
            dots.setGeoJson(empty); gap.setGeoJson(empty); start.setGeoJson(empty); label.setGeoJson(empty)
            return@SideEffect
        }
        val total = cumulative.last()
        val partial = routePrefix(route.points, cumulative, total * f).map { Point.fromLngLat(it.lon, it.lat) }
        val known = if (route.gap && partial.size >= 2) {
            gap.setGeoJson(LineString.fromLngLats(partial.take(2)))
            if (partial.size >= 3 || f >= 0.999f) start.setGeoJson(partial[1]) else start.setGeoJson(empty)
            partial.drop(1)
        } else {
            gap.setGeoJson(empty); start.setGeoJson(empty)
            partial
        }
        if (known.size >= 2) dots.setGeoJson(LineString.fromLngLats(known)) else dots.setGeoJson(empty)
        // Etichetta col tempo a metà strada: compare quando la linea ci arriva.
        val labelAlpha = ((f - 0.5f) * 4f).coerceIn(0f, 1f)
        if (labelAlpha > 0.01f) {
            val mid = routePrefix(route.points, cumulative, total / 2).last()
            val emoji = if (route.mode == TravelMode.BIKE) "🚲" else "🚶"
            val img = "route-$emoji-${route.minutes}-$night"
            if (style.getImage(img) == null) style.addImage(img, labelBitmap(
                "$emoji ${route.minutes} min", 12f, 600,
                (if (night) GreyDark else Grey).toArgb(), (if (night) CardDark else Card).toArgb(),
                7f, 2f, null, density,
            ))
            label.setGeoJson(Feature.fromGeometry(Point.fromLngLat(mid.lon, mid.lat)).apply {
                addStringProperty("img", img)
                addNumberProperty("a", labelAlpha)
            })
        } else label.setGeoJson(empty)
    }
}

/** I primi [meters] metri del percorso [points] ([cumulative] = metri fino a ogni punto). */
private fun routePrefix(points: List<GeoPoint>, cumulative: DoubleArray, meters: Double): List<GeoPoint> {
    val out = ArrayList<GeoPoint>()
    out.add(points[0])
    for (i in 1 until points.size) {
        if (cumulative[i] <= meters) {
            out.add(points[i])
        } else {
            val seg = cumulative[i] - cumulative[i - 1]
            val t = if (seg > 0) (meters - cumulative[i - 1]) / seg else 0.0
            val a = points[i - 1]
            val b = points[i]
            out.add(GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
            break
        }
    }
    return out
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

// ---------------------------------------------------------------------------
// Camera

/** Posizione della camera per un'inquadratura, con la tendina che copre [bottomPx] in basso. */
private fun cameraFor(view: Framing.View, bottomPx: Int): CameraPosition =
    CameraPosition.Builder()
        .target(LatLng(view.center.lat, view.center.lon))
        .zoom(Framing.toMapLibre(view.zoom))
        .bearing(0.0)
        .tilt(0.0)
        .padding(0.0, 0.0, 0.0, bottomPx.toDouble())
        .build()

/** Movimento animato della camera, che "aspetta" la fine (come cameraState.animate di Google). */
private suspend fun MapLibreMap.animateTo(pos: CameraPosition, durationMs: Int) {
    if (durationMs <= 0) {
        moveCamera(CameraUpdateFactory.newCameraPosition(pos))
        return
    }
    suspendCancellableCoroutine { c ->
        animateCamera(CameraUpdateFactory.newCameraPosition(pos), durationMs, object : MapLibreMap.CancelableCallback {
            override fun onCancel() { if (c.isActive) c.resume(Unit) }
            override fun onFinish() { if (c.isActive) c.resume(Unit) }
        })
    }
}

// ---------------------------------------------------------------------------
// Livelli

private fun Style.source(id: String): GeoJsonSource? = getSourceAs(id)

/** Dissolvenza di un livello verso [opacity] in [ms] (la fa MapLibre, senza ridisegnare Compose). */
private fun fade(layer: Layer, opacity: Float, ms: Int) {
    val t = TransitionOptions(ms.toLong(), 0)
    when (layer) {
        is SymbolLayer -> {
            layer.iconOpacityTransition = t
            layer.textOpacityTransition = t
            layer.setProperties(PropertyFactory.iconOpacity(opacity), PropertyFactory.textOpacity(opacity))
        }
        is CircleLayer -> {
            layer.circleOpacityTransition = t
            layer.setProperties(PropertyFactory.circleOpacity(opacity))
        }
        else -> Unit
    }
}

/** Opacità in funzione dello zoom (alla Google): stop (zoom, opacità). */
private fun zoomStops(vararg zv: Pair<Float, Float>): Expression = Expression.interpolate(
    Expression.linear(), Expression.zoom(),
    *zv.map { Expression.stop(Framing.toMapLibre(it.first.toDouble()), it.second) }.toTypedArray(),
)

/** Compare in dissolvenza arrivando allo zoom [from] (alla Google). */
private fun zoomFade(from: Float): Expression = zoomStops(from - 0.25f to 0f, from to 1f)

private fun placeImage(kind: PlaceKind) = "poi-${kind.name}"

/**
 * Sorgenti e livelli dell'app, aggiunti a ogni caricamento dello stile (cambio
 * giorno/notte, arrivo delle piastrelle). Linea e pallini delle stazioni stanno
 * La linea sta sopra strade e sottopassi ma sotto ponti e scritte (segnaposto
 * "app-overlay-anchor"); tutto il resto, pallini compresi, sopra a tutto, nell'ordine della mappa Google (cerchi, percorso, punti di
 * interesse, bus, nomi, fumetti, tu).
 */
private fun addOverlay(s: Style, night: Boolean, density: Density) {
    val blue = (if (night) BlueDark else Blue).toArgb()
    val card = (if (night) CardDark else Card).toArgb()
    val grey = (if (night) GreyDark else Grey).toArgb()
    val fillOff = if (night) BackgroundDark.toArgb() else android.graphics.Color.WHITE
    val coral = (if (night) CoralDark else Coral).toArgb()
    fun stops(vararg zv: Pair<Number, Number>) = Expression.interpolate(
        Expression.linear(), Expression.zoom(), *zv.map { Expression.stop(it.first, it.second) }.toTypedArray()
    )
    // Linee disegnate esattamente come le calcoliamo: di suo MapLibre le
    // semplifica (toglie punti), e i cerchi diventavano poligoni "spigolosi" (02/12).
    val exact = GeoJsonOptions().withTolerance(0f)
    listOf(LINE_SOURCE, CIRCLES_SOURCE, ROUTE_SOURCE, ROUTE_GAP_SOURCE).forEach { s.addSource(GeoJsonSource(it, exact)) }
    listOf(
        STATION_SOURCE, CIRCLE_LABELS_SOURCE, ROUTE_START_SOURCE, ROUTE_LABEL_SOURCE, PLACES_SOURCE,
        PLACE_NAME_SOURCE, BUS_SOURCE, BUS_POPUP_SOURCE, USER_SOURCE,
    ).forEach { s.addSource(GeoJsonSource(it)) }

    // Immagini fisse (le etichette si aggiungono quando servono).
    PlaceKind.entries.forEach { s.addImage(placeImage(it), drawPlaceIcon(it, night, card, density.density)) }
    fun badge(sizeDp: Float) = busBadgeBitmap(
        sizeDp = sizeDp, density = density.density, bg = blue,
        fg = (if (night) BackgroundDark else Card).toArgb(), border = card,
    )
    s.addImage("bus-small", badge(BUS_SMALL_DP))
    s.addImage("bus-big", badge(BUS_BIG_DP))
    s.addImage("cone", coneBitmap(blue, density))

    // ---- linea: sopra strade e sottopassi, sotto ponti e scritte della mappa
    fun lineLayer(id: String) = LineLayer(id, LINE_SOURCE).withProperties(
        PropertyFactory.lineColor(blue),
        PropertyFactory.lineWidth(stops(9 to 3, 12 to 4, 15 to 5, 18 to 7)),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )
    s.addLayerBelow(lineLayer(LINE_LAYER), ANCHOR)
    // Da LONTANO (tutta la linea) la linea va in PRIMO PIANO: una copia identica
    // sopra ponti e passerelle, così non ha "interruzioni" (da lontano non si
    // capisce che sono ponti). Da VICINO la copia sparisce in dissolvenza tra
    // zoom 14 e 14,5 e i ponti tornano sopra (dicono dove si attraversa). 03/12.
    s.addLayerBelow(
        lineLayer(LINE_TOP_LAYER).withProperties(PropertyFactory.lineOpacity(zoomStops(14f to 1f, 14.5f to 0f))),
        TOP_ANCHOR,
    )
    // ---- sopra a tutto. Pallini delle stazioni per primi: sopra i ponti e le
    // passerelle (che a Lido Centro e Lido Nord scavalcano proprio la stazione).
    s.addLayer(
        CircleLayer(STATION_DOTS, STATION_SOURCE).withProperties(
            PropertyFactory.circleRadius(stops(9 to 3.5, 12 to 5, 15 to 6.5)),
            // Come sul cartello nelle stazioni: tutte vuote dentro, quella
            // evidenziata (una sola) col bordo corallo invece che blu.
            PropertyFactory.circleColor(fillOff),
            PropertyFactory.circleStrokeColor(
                Expression.switchCase(Expression.get("hl"), Expression.color(coral), Expression.color(blue))
            ),
            PropertyFactory.circleStrokeWidth(stops(9 to 2, 15 to 3)),
        ),
    )
    s.addLayer(LineLayer(CIRCLES, CIRCLES_SOURCE).withProperties(
        PropertyFactory.lineColor((if (night) BlueDark else Blue).copy(alpha = 0.30f).toArgb()),
        PropertyFactory.lineWidth(1f),
    ))
    s.addLayer(LineLayer(ROUTE_GAP, ROUTE_GAP_SOURCE).withProperties(
        PropertyFactory.lineColor(grey),
        PropertyFactory.lineOpacity(0.7f),
        PropertyFactory.lineWidth(2f),
        PropertyFactory.lineDasharray(arrayOf(2f, 2.5f)),
    ))
    // Puntini: un pallino da 5 dp ogni 12 dp lungo il percorso, come su Google.
    // (Il tratteggio "a lunghezza zero con le estremità tonde" in MapLibre
    // allungava i puntini e ne cambiava la distanza con lo zoom, 02/12.)
    s.addImage(ROUTE_DOT_IMG, dotBitmap(grey, 5f, density))
    s.addLayer(SymbolLayer(ROUTE, ROUTE_SOURCE).withProperties(
        PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
        PropertyFactory.symbolSpacing(12f),
        PropertyFactory.iconImage(ROUTE_DOT_IMG),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
    ))
    s.addLayer(CircleLayer(ROUTE_START, ROUTE_START_SOURCE).withProperties(
        PropertyFactory.circleRadius(3.5f),
        PropertyFactory.circleColor(card),
        PropertyFactory.circleStrokeColor(grey),
        PropertyFactory.circleStrokeWidth(2.5f),
    ))
    s.addLayer(SymbolLayer(PLACES, PLACES_SOURCE).withProperties(
        PropertyFactory.iconImage(Expression.get("img")),
        PropertyFactory.iconOpacity(0f),
        PropertyFactory.iconPadding(1f),
    ).apply { minZoom = Framing.toMapLibre(PLACES_MIN_ZOOM - 0.25).toFloat() })
    s.addLayer(SymbolLayer(BUS_SMALL, BUS_SOURCE).withProperties(
        PropertyFactory.iconImage("bus-small"),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconOpacity(0f),
    ).apply { minZoom = Framing.toMapLibre(PLACES_MIN_ZOOM - 0.25).toFloat() })
    s.addLayer(SymbolLayer(BUS_TAG, BUS_SOURCE).withProperties(
        PropertyFactory.iconImage(Expression.get("tag")),
        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_LEFT),
        PropertyFactory.iconOffset(arrayOf(15f, 0f)),   // metà cartello (12 dp) + un po' d'aria
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconOpacity(0f),
    ).apply { minZoom = Framing.toMapLibre(BUS_BIG_ZOOM - 0.25).toFloat() })
    s.addLayer(SymbolLayer(BUS_BIG, BUS_SOURCE).withProperties(
        PropertyFactory.iconImage("bus-big"),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconOpacity(0f),
    ).apply { minZoom = Framing.toMapLibre(BUS_BIG_ZOOM - 0.25).toFloat() })
    // Nomi delle stazioni: da zoom 13 (alla Google), in dissolvenza.
    fun stationNames(id: String) = SymbolLayer(id, STATION_SOURCE).withProperties(
        PropertyFactory.textField(Expression.get("name")),
        PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
        PropertyFactory.textSize(stops(12 to 12.5, 16 to 14)),
        PropertyFactory.textColor(blue),
        PropertyFactory.textHaloColor(fillOff),
        PropertyFactory.textHaloWidth(1.8f),
        PropertyFactory.textAnchor(Property.TEXT_ANCHOR_LEFT),
        PropertyFactory.textOffset(arrayOf(0.9f, -0.6f)),
        PropertyFactory.textOptional(true),
    )
    s.addLayer(stationNames(STATION_NAMES).withProperties(
        PropertyFactory.textOpacity(zoomFade(NAMES_MIN_ZOOM_G)),
    ).apply { minZoom = Framing.toMapLibre(NAMES_MIN_ZOOM_G - 0.25).toFloat() })
    // Nome di una stazione toccata con lo zoom lontano (solo sotto lo zoom dei nomi).
    s.addLayer(stationNames(STATION_REVEAL).withProperties(
        PropertyFactory.textOpacity(0f),
        PropertyFactory.textAllowOverlap(true),
    ).apply {
        maxZoom = Framing.toMapLibre(NAMES_MIN_ZOOM_G.toDouble()).toFloat()
        setFilter(Expression.literal(false))
    })
    s.addLayer(SymbolLayer(CIRCLE_LABELS, CIRCLE_LABELS_SOURCE).withProperties(
        PropertyFactory.iconImage(Expression.get("img")),
        PropertyFactory.iconOpacity(Expression.get("a")),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
    ))
    s.addLayer(SymbolLayer(ROUTE_LABEL, ROUTE_LABEL_SOURCE).withProperties(
        PropertyFactory.iconImage(Expression.get("img")),
        PropertyFactory.iconOpacity(Expression.get("a")),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
    ))
    s.addLayer(SymbolLayer(PLACE_NAME, PLACE_NAME_SOURCE).withProperties(
        PropertyFactory.iconImage(PLACE_NAME_IMG),
        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        PropertyFactory.iconOffset(arrayOf(0f, -12f)),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconOpacity(0f),
    ))
    s.addLayer(SymbolLayer(BUS_POPUP, BUS_POPUP_SOURCE).withProperties(
        PropertyFactory.iconImage(BUS_POPUP_IMG),
        PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        PropertyFactory.iconOffset(arrayOf(0f, -14f)),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconOpacity(0f),
    ))
    // Tu: cono (gira con la mappa: è "disteso" sopra) e pallino blu bordato di bianco.
    s.addLayer(SymbolLayer(USER_CONE, USER_SOURCE).withProperties(
        PropertyFactory.iconImage("cone"),
        PropertyFactory.iconRotate(Expression.get("rot")),
        PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
        PropertyFactory.iconAllowOverlap(true),
        PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconOpacity(Expression.switchCase(Expression.get("cone"), Expression.literal(1f), Expression.literal(0f))),
    ))
    s.addLayer(CircleLayer(USER_DOT, USER_SOURCE).withProperties(
        PropertyFactory.circleRadius(6f),
        PropertyFactory.circleColor(blue),
        PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
        PropertyFactory.circleStrokeWidth(3f),
        PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
    ))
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

/** Da questo zoom (alla Google) compaiono i nomi delle stazioni. */
private const val NAMES_MIN_ZOOM_G = 13f
/** Attesa massima delle piastrelle disegnate prima dello zoom iniziale. */
private const val FIRST_DRAW_WAIT_MS = 1000L

private const val ANCHOR = "app-overlay-anchor"
private const val LINE_SOURCE = "app-line"
private const val LINE_LAYER = "app-line"
private const val LINE_TOP_LAYER = "app-line-top"
private const val TOP_ANCHOR = "app-overlay-top-anchor"
private const val STATION_SOURCE = "app-stations"
private const val STATION_DOTS = "app-stations-dots"
private const val STATION_NAMES = "app-stations-names"
private const val STATION_REVEAL = "app-stations-reveal"
private const val CIRCLES_SOURCE = "app-circles"
private const val CIRCLES = "app-circles"
private const val CIRCLE_LABELS_SOURCE = "app-circle-labels"
private const val CIRCLE_LABELS = "app-circle-labels"
private const val ROUTE_SOURCE = "app-route"
private const val ROUTE_DOT_IMG = "route-dot"
private const val CIRCLE_SIDES = 256
private const val ROUTE = "app-route"
private const val ROUTE_GAP_SOURCE = "app-route-gap"
private const val ROUTE_GAP = "app-route-gap"
private const val ROUTE_START_SOURCE = "app-route-start"
private const val ROUTE_START = "app-route-start"
private const val ROUTE_LABEL_SOURCE = "app-route-label"
private const val ROUTE_LABEL = "app-route-label"
private const val PLACES_SOURCE = "app-places"
private const val PLACES = "app-places"
private const val PLACE_NAME_SOURCE = "app-place-name"
private const val PLACE_NAME = "app-place-name"
private const val PLACE_NAME_IMG = "place-name"
private const val BUS_SOURCE = "app-bus"
private const val BUS_SMALL = "app-bus-small"
private const val BUS_BIG = "app-bus-big"
private const val BUS_TAG = "app-bus-tag"
private const val BUS_POPUP_SOURCE = "app-bus-popup"
private const val BUS_POPUP = "app-bus-popup"
private const val BUS_POPUP_IMG = "bus-popup"
private const val USER_SOURCE = "app-user"
private const val USER_CONE = "app-user-cone"
private const val USER_DOT = "app-user-dot"
