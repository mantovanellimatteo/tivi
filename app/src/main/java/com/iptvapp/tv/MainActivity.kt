package com.iptvapp.tv

import android.content.Intent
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
        setContent {
            val theme = com.iptvapp.tv.ui.components.rememberAppSettings().theme
            AppTheme(Palettes.byId(theme)) { AppNavHost() }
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
