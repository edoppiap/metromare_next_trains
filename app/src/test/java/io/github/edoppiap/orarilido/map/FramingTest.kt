package io.github.edoppiap.orarilido.map

import io.github.edoppiap.orarilido.location.Geo
import io.github.edoppiap.orarilido.location.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FramingTest {

    // Coordinate delle stazioni (vedi schedule.json): niente posizioni vere di persone.
    private val portaSanPaolo = GeoPoint(41.8758, 12.4807)
    private val colombo = GeoPoint(41.7058, 12.2747)
    private val aciliaSud = GeoPoint(41.7650, 12.3700)

    @Test fun lineaInteraStaNelloSchermo() {
        val w = 411.0; val h = 400.0; val m = 48.0
        val v = Framing.fit(listOf(portaSanPaolo, colombo), w, h, m, 16.0)
        // Larghezza dei punti in dp a quello zoom: non oltre lo spazio utile.
        val mPerDp = Framing.metersPerDp(v.center.lat, v.zoom)
        val dx = Geo.distanceMeters(GeoPoint(v.center.lat, portaSanPaolo.lon), GeoPoint(v.center.lat, colombo.lon)) / mPerDp
        val dy = Geo.distanceMeters(GeoPoint(portaSanPaolo.lat, v.center.lon), GeoPoint(colombo.lat, v.center.lon)) / mPerDp
        assertTrue("larghezza $dx", dx <= w - 2 * m + 1)
        assertTrue("altezza $dy", dy <= h - 2 * m + 1)
        // ...e uno dei due lati la riempie quasi tutta (lo zoom non è "a caso").
        assertTrue(dx > (w - 2 * m) * 0.95 || dy > (h - 2 * m) * 0.95)
        // Zoom "da linea intera": tra 10 e 12 alla Google.
        assertTrue("zoom ${v.zoom}", v.zoom in 10.0..12.0)
    }

    @Test fun centroAMeta() {
        val v = Framing.fit(listOf(portaSanPaolo, colombo), 400.0, 400.0, 48.0, 16.0)
        assertEquals((portaSanPaolo.lon + colombo.lon) / 2, v.center.lon, 1e-9)
        // In Mercatore il centro è un filo più a nord della media delle latitudini.
        assertTrue(abs(v.center.lat - (portaSanPaolo.lat + colombo.lat) / 2) < 0.01)
    }

    @Test fun puntiVicinissimiNonZoomanoTroppo() {
        val accanto = GeoPoint(aciliaSud.lat + 0.0002, aciliaSud.lon)
        assertEquals(16.0, Framing.fit(listOf(aciliaSud, accanto), 400.0, 400.0, 72.0, 16.0).zoom, 0.0)
        assertEquals(16.0, Framing.fit(listOf(aciliaSud), 400.0, 400.0, 72.0, 16.0).zoom, 0.0)
    }

    @Test fun zoomMapLibre() {
        assertEquals(15.0, Framing.toMapLibre(16.0), 0.0)
        assertEquals(16.0, Framing.fromMapLibre(15.0), 0.0)
    }
}
