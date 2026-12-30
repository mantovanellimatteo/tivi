package com.iptvapp.tv

import android.content.Intent
import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.iptvapp.tv.ui.player.LocalTouchUi
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.vpn.VpnStatus
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.ui.AppNavHost
import com.iptvapp.tv.ui.theme.AppTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app.updateLanguage()
        handleDevIntent(intent)
        // Registrato per primo: vale solo quando nessuna schermata usa Indietro, cioè per uscire dall'app.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (app.nord.behind) { goHome(); return }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
        // Non riaprendo l'app dalle recenti né ricreando la schermata: il titolo ripartirebbe da solo.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) handleHomeLink(intent)
        val tv = isTv()
        if (!tv) hideSystemBars()
        setContent {
            val palette by app.palette.collectAsState()
            DeviceScale(tv) {
                CompositionLocalProvider(LocalTouchUi provides !tv) {
                    AppTheme(palette) { AppNavHost() }
                }
            }
        }
        // Timer di spegnimento scaduto senza permesso di standby: si chiude l'app, così il video si ferma
        // e Google TV va in standby da sola con i suoi tempi.
        lifecycleScope.launch { app.sleepTimer.closeApp.collect { if (app.nord.behind) goHome(); finishAndRemoveTask() } }
        // VPN collegata o scollegata mentre davanti c'è NordVPN, aperta da qui: si torna su TiVì.
        lifecycleScope.launch {
            app.nord.connected.drop(1).collect {
                if (app.nord.takeReturn() && !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    startActivity(Intent(this@MainActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
        }
        // Nuova versione su GitHub? (al massimo un controllo ogni 12 ore)
        app.appScope.launch { app.updater.check(auto = true) }
        app.appScope.launch { app.whatsNew.start() }
        // Finché l'app è in primo piano: sincronizza con la share all'apertura e poi ogni 5 minuti.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    app.sync.syncNow()
                    delay(5 * 60_000L)
                }
            }
        }
    }

    private fun goHome() {
        app.nord.behind = false
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Google TV / Android TV; altrimenti telefono o tablet (comandi a tocco, interfaccia in scala). */
    private fun isTv(): Boolean = !BuildConfig.FORCE_TOUCH && (
        (getSystemService(UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK))

    /** Su telefono: schermo intero, le barre di sistema ricompaiono scorrendo dal bordo. */
    private fun hideSystemBars() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isTv()) hideSystemBars()
    }

    /** Ogni tasto conta come attività; con il salvaschermo acceso il primo tasto lo chiude e basta. */
    private var swallowUp = false
    private var swallowTouch = false
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        app.idle.touch()
        if (event.action == android.view.KeyEvent.ACTION_DOWN && app.idle.screensaver.value) {
            app.idle.screensaver.value = false
            app.idle.covering.value = false
            swallowUp = true
            return true
        }
        if (event.action == android.view.KeyEvent.ACTION_UP && swallowUp) { swallowUp = false; return true }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        app.idle.touch()
        // Il gesto che chiude il salvaschermo non arriva all'interfaccia sotto.
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && app.idle.screensaver.value) {
            app.idle.screensaver.value = false
            app.idle.covering.value = false
            swallowTouch = true
        }
        if (swallowTouch) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) swallowTouch = false
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onStart() {
        super.onStart()
        app.idle.reset()
        if (app.nord.onOpen()) lifecycleScope.launch {
            delay(1_000) // se NordVPN si sta già collegando da sola, non serve aprirla
            if (app.nord.status.value == VpnStatus.WAITING && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) app.nord.launch(this@MainActivity)
        }
    }

    override fun onPause() {
        super.onPause()
        // Prima che compaia la Home della TV, che legge la riga appena torna davanti.
        app.appScope.launch { app.homeRow.publish() }
    }

    override fun onStop() {
        super.onStop()
        app.nord.onClose()
        // Uscendo dall'app si pubblica subito il punto di visione, così l'altra TV lo trova.
        app.appScope.launch { app.sync.push() }
        app.appScope.launch { app.homeRow.publish() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDevIntent(intent)
        handleHomeLink(intent)
    }

    /** Aperti da una card della Home della TV: si va lì, non sull'ultimo canale. */
    private fun handleHomeLink(intent: Intent?) {
        val link = com.iptvapp.tv.data.home.HomeLink.parse(intent?.data?.toString()) ?: return
        app.openLiveOnStart.value = false
        app.openFromHome.value = link
    }

    /**
     * Solo per sviluppo/test: `adb shell am start -n com.iptvapp.tv/.MainActivity --es m3u URL`
     * aggiunge e attiva una playlist senza usare il telecomando.
     */
    private fun handleDevIntent(intent: Intent?) {
        if (!BuildConfig.DEBUG_TOOLS) return
        // `--ei sleepMin 2`: timer di spegnimento breve, per le prove.
        intent?.getIntExtra("sleepMin", 0)?.takeIf { it > 0 }?.let { app.sleepTimer.start(it) }
        // `--ez wizard true`: apre la procedura guidata anche con una playlist già presente.
        if (intent?.getBooleanExtra("wizard", false) == true) app.wizardActive.value = true
        // `--es refresh epg|all`: aggiornamento della sola guida o di tutto, senza passare dal menu.
        when (intent?.getStringExtra("refresh")) {
            "epg" -> Refresh.runNow(this, epgOnly = true)
            "all" -> Refresh.runNow(this)
            "epg-manual" -> Refresh.runNow(this, epgOnly = true, manual = true)
            "all-manual" -> Refresh.runNow(this, manual = true)
            "all-share" -> Refresh.runNow(this, testShare = true)
        }
        val url = intent?.getStringExtra("m3u") ?: return
        lifecycleScope.launch {
            val existing = app.settings.current().sources.firstOrNull { it.url == url }
            val src = (existing ?: Source(name = intent.getStringExtra("name") ?: "Test", kind = SourceKind.M3U, url = url))
                .let { s -> intent.getStringExtra("epg")?.let { s.copy(epgUrl = it) } ?: s }
            app.settings.upsertSource(src, makeActive = true)
            Refresh.runNow(this@MainActivity)
        }
    }
}

/**
 * L'interfaccia è disegnata per uno schermo TV di 960×540 dp. Su telefono e tablet si sceglie la
 * densità che fa stare quell'area nello schermo (in orizzontale): tutto resta proporzionato e niente
 * esce dai bordi. Sulla TV non cambia nulla.
 */
@Composable
private fun DeviceScale(tv: Boolean, content: @Composable () -> Unit) {
    if (tv) { content(); return }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val d = minOf(constraints.maxWidth / 960f, constraints.maxHeight / 540f)
        CompositionLocalProvider(LocalDensity provides Density(d, base.fontScale.coerceAtMost(1.1f))) { content() }
    }
}
