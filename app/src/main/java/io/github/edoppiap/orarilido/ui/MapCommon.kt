package io.github.edoppiap.orarilido.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import io.github.edoppiap.orarilido.location.Geo
import io.github.edoppiap.orarilido.location.GeoPoint
import io.github.edoppiap.orarilido.ui.theme.Blue
import io.github.edoppiap.orarilido.ui.theme.BlueDark
import io.github.edoppiap.orarilido.ui.theme.Ink
import io.github.edoppiap.orarilido.ui.theme.InkDark

/*
 * Pezzi della mappa (OsmLineMap) che non dipendono da MapLibre: pulsanti
 * "centra" e bussola, scivolamento del pallino, posizione delle etichette dei
 * cerchi e le costanti delle regole decise con l'utente. (Nati con la mappa
 * Google, tolta il 02/12: le regole sono rimaste le stesse.)
 *
 * ZOOM: le costanti di zoom sono "alla Google" (256 dp per il mondo a zoom 0),
 * come nel resto dell'app. La mappa nuova (MapLibre) le converte togliendo 1.
 */

/**
 * Il punto mostrato mentre scivola verso [target]: a ogni posizione nuova
 * riparte da dove è ADESSO e ci arriva in [GLIDE_MS], a velocità costante.
 * Salti grandi (prima posizione, GPS ritrovato) non scivolano: il punto ci va subito.
 */
@Composable
internal fun rememberGlidingPoint(target: GeoPoint): GeoPoint {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    fun shown() = GeoPoint(
        from.lat + (to.lat - from.lat) * progress.value,
        from.lon + (to.lon - from.lon) * progress.value,
    )
    LaunchedEffect(target) {
        val start = shown()
        from = start
        to = target
        if (Geo.distanceMeters(start, target) > GLIDE_MAX_M) {
            progress.snapTo(1f)
            from = target
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(GLIDE_MS, easing = androidx.compose.animation.core.LinearEasing))
    }
    return shown()
}

/** Durata della scivolata del pallino: come l'intervallo del GPS in Go (1 s). */
internal const val GLIDE_MS = 1000
/** Oltre questa distanza il pallino non scivola, salta. */
internal const val GLIDE_MAX_M = 500.0

/** Da questo zoom in su compaiono i punti di interesse (15 ≈ isolato). */
internal const val PLACES_MIN_ZOOM = 15f
/**
 * Fermate dei bus: da questo zoom il cartello è grande e ha "→ Ostia". Le
 * inquadrature automatiche arrivano al massimo a 16 (MAX_ZOOM): a 17 ci arrivi
 * solo allargando con le dita, cioè quando stai cercando dove salire.
 */
internal const val BUS_BIG_ZOOM = 17f
internal const val BUS_SMALL_DP = 14f
internal const val BUS_BIG_DP = 24f

/** Durata dell'animazione del percorso che cresce dal pallino alla stazione. */
internal const val ROUTE_DRAW_MS = 800

/** Cerchi intorno all'utente: minuti a piedi o in bici. */
internal val WALK_MINUTES = listOf(5, 10, 15)
/** Metri in un grado di latitudine. */
internal const val M_PER_DEG = 111_320.0
/** Misure approssimate (dp) delle etichette "🚶 15 min" e "🚶 12 min", più un po' di aria. */
internal const val CIRCLE_LABEL_W = 54f
internal const val CIRCLE_LABEL_H = 16f
internal const val ROUTE_LABEL_W = 74f
internal const val ROUTE_LABEL_H = 28f
internal const val LABEL_GAP = 6f

/**
 * Angolo (gradi dal nord, senso orario) della linea su cui mettere le tre
 * etichette dei cerchi. Si prova prima il nord (0°), poi 20°, −20°, 40°, −40°…
 * e si sceglie il primo in cui nessuna delle tre si sovrappone all'etichetta del
 * percorso [routeLabel]. Il confronto si fa in dp sullo schermo: dipende dallo
 * zoom e dalla rotazione della mappa ([bearing]), perché le etichette restano
 * sempre dritte sullo schermo mentre la mappa gira.
 * Inoltre la linea non deve mettere le tre etichette una sull'altra (succede se
 * è quasi orizzontale con lo zoom lontano), a meno che non succeda già col nord.
 */
internal fun circleLabelAngle(user: GeoPoint, radiiM: List<Double>, routeLabel: GeoPoint?, zoom: Float, bearing: Float): Float {
    if (routeLabel == null) return 0f
    // Metri per dp a questo zoom (le mappe Google: 256 dp per il mondo intero a zoom 0).
    val cosLat = kotlin.math.cos(Math.toRadians(user.lat))
    val metersPerDp = 156_543.034 * cosLat / Math.pow(2.0, zoom.toDouble())
    val b = Math.toRadians(bearing.toDouble())
    // Da (est, nord) in metri a (x a destra, y in su) in dp sullo schermo.
    fun toScreen(east: Double, north: Double): Pair<Double, Double> =
        Pair((east * kotlin.math.cos(b) - north * kotlin.math.sin(b)) / metersPerDp,
             (east * kotlin.math.sin(b) + north * kotlin.math.cos(b)) / metersPerDp)
    val route = toScreen((routeLabel.lon - user.lon) * M_PER_DEG * cosLat, (routeLabel.lat - user.lat) * M_PER_DEG)

    fun labels(deg: Double): List<Pair<Double, Double>> {
        val a = Math.toRadians(deg)
        return radiiM.map { r -> toScreen(r * kotlin.math.sin(a), r * kotlin.math.cos(a)) }
    }
    fun overlap(p: Pair<Double, Double>, q: Pair<Double, Double>, w: Float, h: Float) =
        kotlin.math.abs(p.first - q.first) < w + LABEL_GAP && kotlin.math.abs(p.second - q.second) < h + LABEL_GAP
    fun hitsRoute(deg: Double) = labels(deg).any {
        overlap(it, route, (CIRCLE_LABEL_W + ROUTE_LABEL_W) / 2, (CIRCLE_LABEL_H + ROUTE_LABEL_H) / 2)
    }
    fun stacked(deg: Double) = labels(deg).zipWithNext().any { (p, q) -> overlap(p, q, CIRCLE_LABEL_W, CIRCLE_LABEL_H) }

    val stackedAtNorth = stacked(0.0)
    val candidates = listOf(0.0) + (1..9).flatMap { listOf(it * 20.0, -it * 20.0) }
    val best = candidates.firstOrNull { !hitsRoute(it) && (stackedAtNorth || !stacked(it)) } ?: 0.0
    return ((best + 360.0) % 360.0).toFloat()
}
/** Oltre questa distanza dalla stazione più vicina, niente zoom automatico. */
internal const val MAX_ZOOM_DISTANCE_M = 30_000.0
internal const val MAX_ZOOM = 16f
/** Per quanto resta visibile il nome di una stazione toccata da lontano. */
internal const val NAME_REVEAL_MS = 4_000L

/**
 * Le inquadrature del pulsante "centra": tu, tu + stazione più vicina,
 * solo la stazione (senza GPS), tutta la linea.
 */
internal enum class RecenterTarget { USER, USER_AND_STATION, STATION, LINE }

/** Zoom "di quartiere" per centrare su di te o su una stazione. */
internal const val USER_ZOOM = 16f

/**
 * Pulsante "centra". L'icona mostra cosa succede al prossimo tocco:
 *   mirino = su di te · due punti = tu + stazione · un punto = stazione · linea = tutta la linea.
 * Blu quando la mappa è centrata su di te.
 */
@Composable
internal fun RecenterButton(
    next: RecenterTarget,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Colori dal tema dell'app, non dalla mappa (vedi MapButtonStyle.kt).
    val dark = io.github.edoppiap.orarilido.ui.theme.LocalDarkTheme.current
    val blue = if (dark) BlueDark else Blue
    Box(
        modifier
            .size(44.dp)
            .mapButtonSurface()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val color = if (active) blue else if (dark) InkDark else Ink
        // Crossfade: quando cambia, la vecchia icona sfuma nella nuova.
        Crossfade(targetState = next, animationSpec = tween(250), label = "recenterIcon") { target ->
            if (target == RecenterTarget.USER) RecenterIcon(color) else FitIcon(target, color)
        }
    }
}

/** Icona "mirino": anello, puntino centrale e quattro tacche. */
@Composable
internal fun RecenterIcon(color: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
        val stroke = 2.dp.toPx()
        val c = center
        val r = size.minDimension * 0.30f
        drawCircle(color, radius = r, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawCircle(color, radius = size.minDimension * 0.11f, center = c)
        val inner = r
        val outer = size.minDimension * 0.48f
        listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f).forEach { (dx, dy) ->
            drawLine(
                color,
                start = androidx.compose.ui.geometry.Offset(c.x + dx * inner, c.y + dy * inner),
                end = androidx.compose.ui.geometry.Offset(c.x + dx * outer, c.y + dy * outer),
                strokeWidth = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
    }
}

/** Bussola: l'ago (punta rossa = nord) ruota con la mappa. */
@Composable
internal fun CompassButton(bearing: Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val dark = io.github.edoppiap.orarilido.ui.theme.LocalDarkTheme.current
    Box(
        modifier
            .size(44.dp)
            .mapButtonSurface()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val grey = if (dark) InkDark else Ink
        androidx.compose.foundation.Canvas(Modifier.size(24.dp)) {
            // La mappa ruotata di "bearing" gradi: il nord sta a −bearing.
            rotate(-bearing) {
                val w = size.width
                val h = size.height
                val north = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w / 2, 0f); lineTo(w * 0.68f, h / 2); lineTo(w * 0.32f, h / 2); close()
                }
                val south = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w / 2, h); lineTo(w * 0.68f, h / 2); lineTo(w * 0.32f, h / 2); close()
                }
                drawPath(north, androidx.compose.ui.graphics.Color(0xFFE03A3E))
                drawPath(south, grey.copy(alpha = 0.6f))
            }
        }
    }
}

/**
 * Icone "inquadra": quattro angoli di cornice e, dentro, cosa verrà inquadrato
 * (tu + stazione, la stazione, oppure un tratto di linea).
 */
@Composable
internal fun FitIcon(target: RecenterTarget, color: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
        val s = size.minDimension
        val stroke = 2.dp.toPx()
        val k = s * 0.28f  // lunghezza dei tratti degli angoli
        val cap = androidx.compose.ui.graphics.StrokeCap.Round
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float = stroke) = drawLine(
            color, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), w, cap,
        )
        // Cornice: quattro angoli
        line(0f, 0f, k, 0f); line(0f, 0f, 0f, k)
        line(s, 0f, s - k, 0f); line(s, 0f, s, k)
        line(0f, s, k, s); line(0f, s, 0f, s - k)
        line(s, s, s - k, s); line(s, s, s, s - k)
        val ring = androidx.compose.ui.graphics.drawscope.Stroke(stroke * 0.9f)
        when (target) {
            RecenterTarget.USER_AND_STATION -> {
                drawCircle(color, s * 0.10f, androidx.compose.ui.geometry.Offset(s * 0.34f, s * 0.64f))  // tu
                drawCircle(color, s * 0.11f, androidx.compose.ui.geometry.Offset(s * 0.66f, s * 0.36f), style = ring)  // stazione
            }
            RecenterTarget.STATION ->
                drawCircle(color, s * 0.14f, center, style = ring)
            RecenterTarget.LINE -> {
                line(s * 0.28f, s * 0.72f, s * 0.72f, s * 0.28f, stroke * 0.9f)
                listOf(0.28f, 0.5f, 0.72f).forEach { t ->
                    drawCircle(color, s * 0.07f, androidx.compose.ui.geometry.Offset(s * t, s * (1f - t)))
                }
            }
            RecenterTarget.USER -> Unit
        }
    }
}
