package io.github.edoppiap.orarilido.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MapManifestTest {

    private val sha = "a".repeat(64)

    private fun json(
        version: String = "20261203-1015",
        file: String = "orari-20261203-1015.pmtiles",
        size: Long = 18_000_000,
        sha256: String = sha,
    ) = """{"version":"$version","file":"$file","size":$size,"sha256":"$sha256","osmDate":"2026-12-01","altro":1}"""

    @Test fun valido() {
        val m = MapManifest.parse(json())
        assertNotNull(m)
        m!!
        assertEquals("20261203-1015", m.version)
        assertEquals(18_000_000L, m.size)
        assertEquals("2026-12-01", m.osmDate)
    }

    @Test fun testoRovinato() {
        assertNull(MapManifest.parse("non è json"))
        assertNull(MapManifest.parse("""{"version":"1"}"""))
    }

    @Test fun nomiPericolosi() {
        assertNull(MapManifest.parse(json(file = "../orari.pmtiles")))
        assertNull(MapManifest.parse(json(file = "a/b.pmtiles")))
        assertNull(MapManifest.parse(json(file = "orari.exe")))
        assertNull(MapManifest.parse(json(version = "..")))
        assertNull(MapManifest.parse(json(version = "a/b")))
    }

    @Test fun dimensioneEImpronta() {
        assertNull(MapManifest.parse(json(size = 0)))
        assertNull(MapManifest.parse(json(size = MapManifest.MAX_SIZE + 1)))
        assertNull(MapManifest.parse(json(sha256 = "abc")))
        assertNull(MapManifest.parse(json(sha256 = "A".repeat(64))))
    }

    @Test fun nomeLocale() {
        val name = MapManifest.localName("20261203-1015")
        assertEquals("orari-20261203-1015.pmtiles", name)
        assertEquals("20261203-1015", MapManifest.versionOf(name))
        assertNull(MapManifest.versionOf("copia.tmp"))
        assertNull(MapManifest.versionOf("orari-a b.pmtiles"))
    }
}
