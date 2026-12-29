package com.iptvapp.tv.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.SourceStateEntity
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.data.work.RefreshStatus
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import com.iptvapp.tv.i18n.tr

/** Decide cosa mostrare all'avvio: benvenuto, caricamento/errore della playlist, oppure la Home. */
@Composable
fun HomeRoot(
    onAddSource: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlay: (String) -> Unit,
    onRestart: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onShare: () -> Unit,
    onUpdate: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.app
    val settings by app.settings.settings.collectAsState(initial = null)
    val states by app.db.content().observeStates().collectAsState(initial = null)
    val refresh by Refresh.observe(context).collectAsState(initial = RefreshStatus(false, null))

    val s: AppSettings = settings ?: return // primo frame: impostazioni non ancora lette
    val source = s.activeSource
    // Senza playlist parte la procedura guidata, che resta aperta fino all'ultimo passo
    // anche dopo aver aggiunto la playlist (o ricevuto tutto dalla share).
    if (source == null) androidx.compose.runtime.LaunchedEffect(Unit) { app.wizardActive.value = true }
    if (source == null || app.wizardActive.value) {
        com.iptvapp.tv.ui.wizard.SetupWizard(onFinish = { app.wizardActive.value = false })
        return
    }
    val st: SourceStateEntity? = states?.firstOrNull { it.sourceId == source.id }
    if (states == null) return
    val hasData = st != null && st.channels + st.movies + st.series > 0
    if (!hasData) {
        StatusPanel(
            title = if (refresh.running || st == null) tr("Carico la playlist…") else tr("Non riesco a caricare la playlist"),
            message = if (refresh.running || st == null) refresh.message ?: tr("Un momento, sto contattando il server.") else (st.message.ifBlank { tr("Nessun contenuto trovato.") }),
            showActions = !refresh.running && st != null,
            onRetry = { Refresh.runNow(context, manual = true) },
            onSettings = onSettings,
        )
        return
    }
    // Tutorial: una volta sola, appena la playlist è pronta (anche a chi aggiorna l'app).
    var tutorial by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.iptvapp.tv.ui.tutorial.Tutorial.pending(context)) }
    if (tutorial) {
        com.iptvapp.tv.ui.tutorial.TutorialScreen(onDone = { com.iptvapp.tv.ui.tutorial.Tutorial.markSeen(context); tutorial = false })
        return
    }
    // Novità: chi aggiorna l'app (e il tutorial l'ha già visto) le vede una volta.
    var news by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.iptvapp.tv.ui.tutorial.Tutorial.newsPending(context)) }
    if (news) {
        com.iptvapp.tv.ui.tutorial.TutorialScreen(
            onDone = { com.iptvapp.tv.ui.tutorial.Tutorial.markNewsSeen(context); news = false },
            kind = com.iptvapp.tv.ui.tutorial.TutorialKind.News,
        )
        return
    }
    MainScreen(
        contentContext = ContentContext(source.id, st!!.lastRefresh),
        onOpenItem = onOpenItem,
        onOpenChannel = onOpenChannel,
        onPlay = onPlay,
        onRestart = onRestart,
        onSearch = onSearch,
        onSettings = onSettings,
        onUpdate = onUpdate,
    )
}

@Composable
private fun StatusPanel(title: String, message: String, showActions: Boolean, onRetry: () -> Unit, onSettings: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(showActions) { if (showActions) { awaitFrame(); focus.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
        com.iptvapp.tv.ui.components.VpnKey(Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = com.iptvapp.tv.ui.theme.Spacing.ScreenH))
        Column(Modifier.padding(start = 96.dp).width(620.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            Text(message, style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary)
            if (showActions) {
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(tr("Riprova"), Icons.Rounded.Refresh, onRetry, focusRequester = focus)
                    PillButton(tr("Impostazioni"), Icons.Rounded.Settings, onSettings)
                }
            }
        }
    }
}
