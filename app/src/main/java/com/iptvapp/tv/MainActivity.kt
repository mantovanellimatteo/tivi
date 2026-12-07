package com.iptvapp.tv

import android.content.Intent
import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.activity.compose.setContent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.ui.AppNavHost
import com.iptvapp.tv.ui.theme.AppTheme
import com.iptvapp.tv.ui.theme.Palettes
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDevIntent(intent)
        val tv = isTv()
        if (!tv) hideSystemBars()
        setContent {
            val theme = com.iptvapp.tv.ui.components.rememberAppSettings().theme
            DeviceScale(tv) {
                CompositionLocalProvider(LocalTouchUi provides !tv) {
                    AppTheme(Palettes.byId(theme)) { AppNavHost() }
                }
            }
        }
        // Nuova versione su GitHub? (al massimo un controllo ogni 12 ore)
        app.appScope.launch { app.updater.check(auto = true) }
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

    override fun onStop() {
        super.onStop()
        // Uscendo dall'app si pubblica subito il punto di visione, così l'altra TV lo trova.
        app.appScope.launch { app.sync.push() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDevIntent(intent)
    }

    /**
     * Solo per sviluppo/test: `adb shell am start -n com.iptvapp.tv/.MainActivity --es m3u URL`
     * aggiunge e attiva una playlist senza usare il telecomando.
     */
    private fun handleDevIntent(intent: Intent?) {
        if (!BuildConfig.DEBUG_TOOLS) return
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
