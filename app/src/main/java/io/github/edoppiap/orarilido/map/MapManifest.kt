package io.github.edoppiap.orarilido.map

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * mappa.json: la "carta d'identità" del file delle piastrelle pubblicato su
 * GitHub (ramo "mappa", scritto da tools/map/publish.py). L'app la legge per
 * sapere se c'è una mappa nuova e per controllare che il file scaricato sia
 * arrivato intero.
 *
 * Kotlin puro (niente Android): si prova coi test JUnit.
 */
@Serializable
data class MapManifest(
    /** Cambia a ogni pubblicazione (es. "20261203-1015"): versione nuova = si riscarica. */
    val version: String,
    /** Nome del file nel ramo (es. "orari-20261203-1015.pmtiles"). */
    val file: String,
    /** Dimensione esatta in byte. */
    val size: Long,
    /** Impronta SHA-256 del file (64 caratteri esadecimali). */
    val sha256: String,
    /** Data dei dati OpenStreetMap usati (solo informativa, es. "2026-12-01"). */
    val osmDate: String = "",
) {
    companion object {
        /** Oltre questa dimensione il file è sospetto: non lo scarichiamo. */
        const val MAX_SIZE = 200L * 1024 * 1024

        private val json = Json { ignoreUnknownKeys = true }

        /** Legge mappa.json; null se non è valido (campi strani, nome pericoloso, ...). */
        fun parse(text: String): MapManifest? {
            val m = runCatching { json.decodeFromString<MapManifest>(text) }.getOrNull() ?: return null
            return m.takeIf { it.isValid() }
        }

        /** Il nome che il file ha sul telefono: la versione dentro il nome. */
        fun localName(version: String) = "orari-$version.pmtiles"

        /** La versione dal nome del file sul telefono (null se il nome non è dei nostri). */
        fun versionOf(localName: String): String? =
            localName.removePrefix("orari-").removeSuffix(".pmtiles")
                .takeIf { localName.startsWith("orari-") && localName.endsWith(".pmtiles") && SAFE.matches(it) }

        // Solo lettere, cifre, punto, trattino, trattino basso: niente "/" o "..".
        private val SAFE = Regex("[A-Za-z0-9._-]{1,64}")
        private val HEX64 = Regex("[0-9a-f]{64}")
    }

    fun isValid(): Boolean =
        SAFE.matches(version) && version != "." && version != ".." &&
            SAFE.matches(file) && file.endsWith(".pmtiles") && !file.startsWith(".") &&
            size in 1..MAX_SIZE &&
            HEX64.matches(sha256)
}
