package io.github.edoppiap.orarilido.map

import android.content.Context
import android.util.Log
import io.github.edoppiap.orarilido.data.readNBytesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Le piastrelle della mappa (strade, verde, edifici… della zona di Roma, dati
 * OpenStreetMap: vedi tools/map/LEGGIMI.md).
 *
 * NON stanno nell'APK (pesano ~18 MB): si scaricano da GitHub la prima volta
 * e restano nella CACHE dell'app. Se Android la svuota (poco spazio, o
 * "Svuota cache" nelle impostazioni) si riscaricano da sole; nel frattempo la
 * mappa mostra solo fondo, mare, linea e stazioni (stile "base").
 *
 * PRIVACY: si scarica sempre lo STESSO file intero, uguale per tutti. Mai
 * piastrelle singole: quelle direbbero al server quale zona stai guardando.
 * GitHub vede solo l'indirizzo IP, come per gli avvisi.
 *
 * Una volta al giorno si controlla mappa.json: se la versione è cambiata (es.
 * dopo nuove modifiche su OSM) si scarica il file nuovo.
 */
object MapTiles {
    /** Ramo "mappa" del repository pubblico (scritto da tools/map/publish.py). */
    private const val BASE_URL = "https://raw.githubusercontent.com/edoppiap/metromare_next_trains/mappa/"
    private const val MANIFEST = "mappa.json"
    private const val CHECK_EVERY_MS = 24L * 60 * 60 * 1000
    private const val TAG = "OrariMappa"

    private val current = MutableStateFlow<File?>(null)

    /** Il file delle piastrelle pronto da usare, o null se non c'è ancora. */
    val file: StateFlow<File?> = current

    private val mutex = Mutex()

    /**
     * Solo la copia già scaricata, senza rete (un elenco di file: pochi ms).
     * Serve PRIMA del primo stile: senza, la mappa partiva con lo stile "base" e
     * poco dopo ricaricava tutto con quello completo (mappa lenta ad arrivare, 03/12).
     */
    suspend fun cached(context: Context): File? = current.value ?: withContext(Dispatchers.IO) {
        File(context.cacheDir, "map").listFiles().orEmpty()
            .filter { MapManifest.versionOf(it.name) != null }
            .maxByOrNull { it.lastModified() }
            ?.also { if (current.value == null) current.value = it }
    }

    /**
     * Trova la copia già scaricata e, se è passato un giorno dall'ultimo
     * controllo (o non c'è nessuna copia), guarda se ce n'è una nuova e la
     * scarica. Restituisce il file disponibile alla fine (null = ancora niente,
     * es. senza rete al primo avvio). Si può chiamare più volte: un giro alla volta.
     */
    suspend fun update(context: Context): File? = mutex.withLock {
        withContext(Dispatchers.IO) { updateLocked(context) }
    }

    private fun updateLocked(context: Context): File? {
        // Le prime prove (02/12) copiavano le piastrelle dall'APK nella memoria
        // fissa: quella copia non serve più. (Riga da togliere tra qualche versione.)
        File(context.filesDir, "map").takeIf { it.exists() }?.deleteRecursively()
        val dir = File(context.cacheDir, "map").apply { mkdirs() }
        val checked = File(dir, "ultimo-controllo")

        // Copia già scaricata: la più recente. Le altre (versioni vecchie, file
        // a metà) si cancellano qui, all'inizio, quando nessuno le sta usando.
        val copies = dir.listFiles().orEmpty().filter { MapManifest.versionOf(it.name) != null }
        val local = copies.maxByOrNull { it.lastModified() }
        dir.listFiles().orEmpty().forEach { if (it != local && it != checked) it.delete() }
        if (current.value == null && local != null) current.value = local

        val now = System.currentTimeMillis()
        // Dopo un aggiornamento dell'app si ricontrolla subito (03/12: una mappa
        // pubblicata a mano non arrivava fino al giorno dopo).
        val updatedAt = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        }.getOrDefault(0L)
        val fresh = now - checked.lastModified() < CHECK_EVERY_MS && checked.lastModified() > updatedAt
        if (local != null && fresh) return local

        val manifest = fetchManifest() ?: return local
        checked.writeText("")           // scrivere = aggiornare la data del controllo
        if (local != null && MapManifest.versionOf(local.name) == manifest.version) return local

        val target = File(dir, MapManifest.localName(manifest.version))
        Log.i(TAG, "Scarico la mappa ${manifest.version} (${manifest.size / 1024} kB)")
        if (!download(manifest, target)) return local
        Log.i(TAG, "Mappa ${manifest.version} pronta")
        current.value = target
        return target
    }

    /** Scarica e legge mappa.json (pochi byte); null se manca la rete o non è valido. */
    private fun fetchManifest(): MapManifest? = runCatching {
        val conn = URL(BASE_URL + MANIFEST).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.useCaches = false
            if (conn.responseCode != 200) return null
            val bytes = conn.inputStream.use { it.readNBytesCompat(4 * 1024) } ?: return null
            MapManifest.parse(bytes.toString(Charsets.UTF_8))
        } finally {
            conn.disconnect()
        }
    }.onFailure { Log.i(TAG, "mappa.json non raggiungibile: ${it.message}") }.getOrNull()

    /**
     * Scarica il file in un file temporaneo, controllando strada facendo la
     * dimensione e alla fine l'impronta SHA-256: solo se tutto torna lo rinomina
     * col nome definitivo. Così non resta mai un file a metà o rovinato.
     */
    private fun download(m: MapManifest, target: File): Boolean {
        val tmp = File(target.parentFile, "scaricamento.tmp")
        return runCatching {
            val conn = URL(BASE_URL + m.file).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                conn.useCaches = false
                if (conn.responseCode != 200) return false
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > m.size) return false   // più lungo del previsto
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (total != m.size || hex != m.sha256) {
                    Log.w(TAG, "Mappa scartata: $total byte, impronta $hex")
                    return false
                }
                tmp.renameTo(target)
            } finally {
                conn.disconnect()
                if (tmp.exists()) tmp.delete()
            }
        }.onFailure { Log.i(TAG, "Download interrotto: ${it.message}") }.getOrDefault(false)
    }
}
