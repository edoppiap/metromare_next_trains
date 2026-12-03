package io.github.edoppiap.orarilido.map

import io.github.edoppiap.orarilido.location.GeoPoint
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.tan

/**
 * Conti delle inquadrature, senza mappa (Kotlin puro: si provano coi test).
 *
 * ZOOM "alla Google": a zoom z il mondo intero è largo 256 · 2^z dp. MapLibre
 * usa piastrelle da 512, quindi il suo zoom è questo MENO 1 ([toMapLibre]).
 */
object Framing {

    /** Un'inquadratura: punto al centro dello spazio visibile e zoom (alla Google). */
    data class View(val center: GeoPoint, val zoom: Double)

    /** Dove si parte senza punti (centro della linea). */
    val DEFAULT = View(GeoPoint(41.78, 12.40), 10.0)

    fun toMapLibre(googleZoom: Double) = googleZoom - 1.0
    fun fromMapLibre(mapLibreZoom: Double) = mapLibreZoom + 1.0

    private fun mercatorY(lat: Double) = ln(tan(PI / 4 + Math.toRadians(lat) / 2))
    private fun latFromMercatorY(y: Double) = Math.toDegrees(2 * atan(exp(y)) - PI / 2)

    /**
     * Centro e zoom che fanno stare tutti i [points] in un riquadro di
     * [widthDp] × [heightDp] (lo spazio VISIBILE, sopra la tendina) con
     * [marginDp] di aria su ogni lato. Lo zoom non supera [maxZoom]: con te
     * quasi sopra la stazione non si zooma fino ai singoli marciapiedi.
     * In verticale si usa la proiezione di Mercatore, come fa la mappa.
     */
    fun fit(points: List<GeoPoint>, widthDp: Double, heightDp: Double, marginDp: Double, maxZoom: Double): View {
        if (points.isEmpty()) return DEFAULT
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLon = points.minOf { it.lon }
        val maxLon = points.maxOf { it.lon }
        // Frazione del mondo occupata dai punti, in orizzontale e in verticale.
        val fracX = (maxLon - minLon) / 360.0
        val fracY = (mercatorY(maxLat) - mercatorY(minLat)) / (2 * PI)
        val w = (widthDp - 2 * marginDp).coerceAtLeast(1.0)
        val h = (heightDp - 2 * marginDp).coerceAtLeast(1.0)
        // Un punto solo (o punti coincidenti): frazione zero = zoom infinito, poi limitato.
        val zx = if (fracX > 0) log2(w / (256 * fracX)) else Double.MAX_VALUE
        val zy = if (fracY > 0) log2(h / (256 * fracY)) else Double.MAX_VALUE
        val zoom = minOf(zx, zy, maxZoom).coerceAtLeast(2.0)
        // Centro: a metà in longitudine, e a metà "in Mercatore" in latitudine.
        val center = GeoPoint(latFromMercatorY((mercatorY(minLat) + mercatorY(maxLat)) / 2), (minLon + maxLon) / 2)
        return View(center, zoom)
    }

    /** Metri per dp sullo schermo a una certa latitudine e zoom (alla Google). */
    fun metersPerDp(lat: Double, googleZoom: Double): Double =
        156_543.034 * cos(Math.toRadians(lat)) / 2.0.pow(googleZoom)
}
