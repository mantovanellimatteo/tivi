package com.iptvapp.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.ui.AppNavHost
import com.iptvapp.tv.ui.theme.AppTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDevIntent(intent)
        setContent { AppTheme { AppNavHost() } }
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
