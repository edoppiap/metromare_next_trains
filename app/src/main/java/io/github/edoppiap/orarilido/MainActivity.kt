package io.github.edoppiap.orarilido

import android.Manifest
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.edoppiap.orarilido.location.LocationSource
import io.github.edoppiap.orarilido.schedule.Direction
import io.github.edoppiap.orarilido.ui.AlertsViewModel
import io.github.edoppiap.orarilido.ui.DayScreen
import io.github.edoppiap.orarilido.ui.InfoPage
import io.github.edoppiap.orarilido.ui.InfoScreen
import io.github.edoppiap.orarilido.ui.MainScreen
import io.github.edoppiap.orarilido.ui.MainViewModel
import io.github.edoppiap.orarilido.ui.SettingsPage
import io.github.edoppiap.orarilido.data.AppTheme
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.edoppiap.orarilido.ui.theme.OrariTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    /** Avvisi Cotral (menu, pallino rosso): separati da orari e mappa. */
    private val alertsViewModel: AlertsViewModel by viewModels()

    private val locationSource by lazy { LocationSource(this) }

    /** true se l'utente ci ha dato il permesso di posizione. */
    private val locationGranted = MutableStateFlow(false)

    /**
     * Quando l'app è andata in secondo piano (orologio di sistema, ms), null = è visibile.
     * Da Android 12 il tasto "indietro" non chiude l'app: la mette in secondo piano
     * e riaprendola la ritrovi com'era. Se però è rimasta via a lungo, al ritorno
     * si riparte come appena aperta (vedi [RESET_AFTER_MS]). Niente timer: si
     * segna l'ora all'uscita e al ritorno si fa la differenza.
     */
    private var stoppedAt: Long? = null

    /** Cresce di 1 a ogni "ritorno come appena aperta": schermate e mappa lo ascoltano. */
    private val resetKey = mutableIntStateOf(0)

    // Finestra di sistema "Consenti l'accesso alla posizione?".
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            locationGranted.value = locationSource.hasPermission()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val state by viewModel.state.collectAsState()
            // Tema dell'app scelto nelle Impostazioni (Sistema = come il telefono).
            val dark = when (state.settings.appTheme) {
                AppTheme.SYSTEM -> isSystemInDarkTheme()
                AppTheme.LIGHT -> false
                AppTheme.DARK -> true
            }
            OrariTheme(darkTheme = dark) {
                val day by viewModel.day.collectAsState()
                val alerts by alertsViewModel.view.collectAsState()
                // Sciopero di oggi: gli orari lo usano per la riga in cima e i pallini.
                androidx.compose.runtime.LaunchedEffect(alerts.strike) { viewModel.setStrike(alerts.strike) }
                // Pagina del menu aperta (null = chiuso). "Saveable": sopravvive alla rotazione.
                var infoPage by rememberSaveable { mutableStateOf<InfoPage?>(null) }
                // Pagina "Bus sostitutivi" aperta dalla giornata (non dal menu).
                var busInfoOpen by rememberSaveable { mutableStateOf(false) }
                // Chiusa la giornata, si chiude anche lei (se no riaprendo una giornata ricomparirebbe).
                androidx.compose.runtime.LaunchedEffect(day == null) { if (day == null) busInfoOpen = false }
                // Ritorno dopo tanto tempo: si chiudono giornata e menu (vedi stoppedAt).
                val reset = resetKey.intValue
                androidx.compose.runtime.LaunchedEffect(reset) {
                    if (reset == 0) return@LaunchedEffect
                    infoPage = null
                    busInfoOpen = false
                    viewModel.closeDay()
                }
                // La giornata si apre SOPRA la schermata principale: così la mappa
                // resta viva sotto e tornando indietro non va ricaricata.
                Box {
                    MainScreen(
                        state,
                        onOpenDay = viewModel::openDay,
                        onModeChange = viewModel::setMode,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onTravelMode = viewModel::setTravelMode,
                        onExitGo = viewModel::exitGo,
                        onStartGo = viewModel::startGo,
                        onGoDirection = viewModel::setGoDirection,
                        onPinStop = viewModel::togglePinnedStop,
                        onMenu = {
                            infoPage = InfoPage.MENU
                            alertsViewModel.onMenuOpened()  // pallino spento: gli avvisi ora li hai visti
                        },
                        overlayOpen = day != null || infoPage != null,
                        menuBadge = alerts.badge,
                        resetKey = reset,
                    )
                    // Giornata: entra da destra. "lastDay" la tiene disegnata mentre esce.
                    var lastDay by remember { mutableStateOf(day) }
                    if (day != null) lastDay = day
                    AnimatedVisibility(
                        visible = day != null,
                        enter = slideInHorizontally { it } + fadeIn(),
                        exit = slideOutHorizontally { it } + fadeOut(),
                    ) {
                        lastDay?.let {
                            DayScreen(
                                it,
                                pageFor = viewModel::dayPage,
                                onBack = viewModel::closeDay,
                                onSelectDay = viewModel::selectDay,
                                onDirection = viewModel::setDayDirection,
                                onBusInfo = { busInfoOpen = true },
                            )
                        }
                    }
                    // "Cos'è?" nella giornata: la pagina sui bus sostitutivi entra da destra,
                    // sopra la giornata; "indietro" torna lì.
                    AnimatedVisibility(
                        visible = busInfoOpen && day != null,
                        enter = slideInHorizontally { it } + fadeIn(),
                        exit = slideOutHorizontally { it } + fadeOut(),
                    ) {
                        InfoScreen(InfoPage.BUSES, onNavigate = { busInfoOpen = false }, standalone = true)
                    }

                    // Menu: entra da sinistra (dove sta il pulsante ☰) e lì ritorna.
                    var lastPage by remember { mutableStateOf(infoPage) }
                    if (infoPage != null) lastPage = infoPage
                    AnimatedVisibility(
                        visible = infoPage != null,
                        enter = slideInHorizontally { -it } + fadeIn(),
                        exit = slideOutHorizontally { -it } + fadeOut(),
                    ) {
                        // Tra le pagine del menu: avanti = da destra, indietro = verso destra.
                        AnimatedContent(
                            targetState = lastPage ?: InfoPage.MENU,
                            transitionSpec = {
                                val forward = initialState == InfoPage.MENU
                                (slideInHorizontally { if (forward) it else -it } + fadeIn()) togetherWith
                                    (slideOutHorizontally { if (forward) -it / 3 else it } + fadeOut())
                            },
                            label = "infoPages",
                        ) { page ->
                            InfoScreen(
                                page,
                                onNavigate = { infoPage = it },
                                debugActions = debugActions(state.simulating, state.newMap) {
                                    infoPage = null  // si chiude il menu per vedere la simulazione
                                },
                                settingsContent = {
                                    SettingsPage(
                                        settings = state.settings,
                                        validFrom = state.validFromLong,
                                        onChange = viewModel::updateSettings,
                                        onClearSaved = viewModel::clearSavedChoices,
                                    )
                                },
                                alerts = alerts,
                                onDismissAlert = alertsViewModel::dismiss,
                            )
                        }
                    }
                }
            }
        }

        holdFirstFrameUntilReady(askLocation = savedInstanceState == null)

        // Posizione: solo mentre l'app è visibile (STARTED) e solo con il permesso.
        // Se il permesso arriva dopo (dalla finestra di sistema), parte in quel momento.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                locationGranted.value = locationSource.hasPermission()  // può cambiare dalle Impostazioni
                // Se cambia il permesso o la frequenza voluta dalla modalità Go,
                // il GPS si riavvia con le impostazioni nuove.
                combine(locationGranted, viewModel.fastGps, ::Pair).collectLatest { (granted, fast) ->
                    if (granted) locationSource.updates(fast).collect { viewModel.onLocation(it) }
                }
            }
        }

        // Aggiornamento: ogni 20 secondi e allo scoccare di ogni minuto (così
        // "tra 3 min" cambia puntuale), ma solo mentre l'app è visibile.
        // repeatOnLifecycle riparte da capo quando l'app torna in primo piano,
        // quindi c'è anche un aggiornamento immediato al ritorno.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Ritorno in primo piano: avvisi Cotral (scarica solo se l'ultima
                // volta è stata più di 10 minuti fa; mai prima degli orari).
                alertsViewModel.onForeground()
                // Via da almeno 10 minuti? Allora si riparte come appena aperta.
                // Prima refresh(): chiude la modalità Go se nel frattempo è scaduta;
                // se invece è ancora attiva non si tocca niente (stai viaggiando).
                val away = stoppedAt?.let { SystemClock.elapsedRealtime() - it }
                stoppedAt = null
                if (away != null && away >= RESET_AFTER_MS) {
                    viewModel.refresh()
                    if (viewModel.state.value.go == null) resetKey.intValue++
                }
                while (true) {
                    viewModel.refresh()
                    alertsViewModel.tick()
                    val toNextMinute = 60_000 - System.currentTimeMillis() % 60_000
                    // In Go ogni secondo: il pallino avanza sui binari tra una
                    // posizione GPS e l'altra (vedi GoDetector.estimateAlong).
                    val step = if (viewModel.state.value.go != null) 1_000L else minOf(20_000, toNextMinute + 50)
                    delay(step)  // +50 ms: per sicurezza oltre il minuto
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()  // conta anche il telefono in standby
    }

    /**
     * Voci in più nel menu, riquadro "In prova": il simulatore di viaggio per
     * provare la modalità Go da casa (SOLO build di prova) e, finché non
     * sostituisce Google, la mappa nuova (anche nella release).
     */
    private fun debugActions(simulating: Boolean, newMap: Boolean, closeMenu: () -> Unit): List<Pair<String, () -> Unit>> {
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val sim = if (!debuggable) emptyList() else if (simulating) {
            listOf("Ferma la simulazione" to { viewModel.stopSimulation(); closeMenu() })
        } else {
            listOf(
                "Simula viaggio verso Ostia (da Vitinia)" to { viewModel.simulateRide(Direction.TO_OSTIA); closeMenu() },
                "Simula viaggio verso Roma (da Lido Centro)" to { viewModel.simulateRide(Direction.TO_ROMA); closeMenu() },
            )
        }
        // Mappa nuova (MapLibre + OpenStreetMap), in prova accanto a quella Google:
        // anche nella release (deciso 02/12), finché non la sostituisce.
        val map = (if (newMap) "Torna alla mappa Google" else "Mappa nuova (prova)") to {
            viewModel.toggleNewMap(); closeMenu()
        }
        return sim + map
    }

    /**
     * Non disegna il primo fotogramma finché gli orari non sono pronti
     * (pochi millisecondi): così l'utente non vede mai una schermata vuota
     * seguita da un "salto", ma direttamente gli orari.
     */
    private fun holdFirstFrameUntilReady(askLocation: Boolean) {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!viewModel.state.value.ready) return false  // non ancora: salta il disegno
                content.viewTreeObserver.removeOnPreDrawListener(this)
                // Misura per noi: millisecondi dall'avvio del processo al primo fotogramma utile.
                val ms = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
                Log.i("OrariAvvio", "Orari visibili dopo $ms ms dall'avvio del processo")
                reportFullyDrawn()
                // Solo ORA, con gli orari già a schermo, chiediamo il permesso di posizione
                // (se manca). Android stesso smette di chiederlo dopo due rifiuti.
                if (askLocation && !locationSource.hasPermission()) {
                    content.post {
                        permissionRequest.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                        )
                    }
                }
                return true
            }
        })
    }
}

/** Dopo quanto tempo in secondo piano si riparte come appena aperta (10 minuti, scelto dall'utente). */
private const val RESET_AFTER_MS = 10 * 60_000L
