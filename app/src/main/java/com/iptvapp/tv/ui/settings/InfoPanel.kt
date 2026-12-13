package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.update.Updater.State
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch

/** Versione installata e aggiornamento dall'app. */
@Composable
fun InfoPanel(focusAction: Boolean = false) {
    val context = LocalContext.current
    val updater = context.app.updater
    val scope = context.app.appScope
    val st by updater.state.collectAsState()
    // Tornando dalle impostazioni di sistema (permesso concesso) si riprende da soli.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val canInstall = remember(resumed, st) { updater.canInstall() }
    LaunchedEffect(resumed, canInstall) { if (st is State.Ready && canInstall) updater.install() }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Informazioni", style = MaterialTheme.typography.headlineMedium)
        Text("TiVì versione ${updater.installedVersion}", style = MaterialTheme.typography.titleLarge)
        val line: String = when (val s = st) {
            State.Idle -> "Gli aggiornamenti si controllano da soli all'avvio, al massimo due volte al giorno."
            State.Checking -> "Controllo in corso…"
            State.UpToDate -> "Hai già l'ultima versione."
            is State.Available -> "È disponibile la versione ${s.info.version}."
            is State.Downloading -> "Download della versione ${s.info.version}: ${(s.progress * 100).toInt()}%"
            is State.Ready -> if (canInstall) "Versione ${s.info.version} pronta: avvio dell'installazione…"
                else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                    "Versione ${s.info.version} scaricata. Per installarla consenti a TiVì di installare app " +
                        "(Impostazioni › App › Sicurezza e limitazioni › Origini sconosciute), poi torna qui."
                // Fino ad Android 7.1 il permesso è uno solo, per tutte le app.
                else "Versione ${s.info.version} scaricata. Per installarla attiva le origini sconosciute " +
                    "(Impostazioni › Sicurezza e limitazioni › Origini sconosciute), poi torna qui."
            is State.Installing -> "Conferma l'installazione nella schermata di sistema. Al termine riapri TiVì."
            is State.Error -> s.message
        }
        Text(line, style = MaterialTheme.typography.bodyLarge, color = if (st is State.Error) AppColors.Live else AppColors.TextSecondary)

        (st as? State.Downloading)?.let { d ->
            Box(Modifier.width(420.dp).height(6.dp).background(AppColors.tint(0.15f), AppShapes.Pill)) {
                Box(Modifier.fillMaxWidth(d.progress.coerceIn(0f, 1f)).height(6.dp).background(AppColors.Primary, AppShapes.Pill))
            }
        }

        // Aperto dall'avviso di aggiornamento: il fuoco va subito sull'azione principale.
        val action = remember { FocusRequester() }
        // Se il fuoco era qui, segue il pulsante che cambia (download, installazione): non deve finire sulle categorie.
        var panelFocused by remember { mutableStateOf(false) }
        val hasAction = st !is State.Idle && st !is State.UpToDate && st !is State.Checking && !(st is State.Error && (st as State.Error).info == null)
        LaunchedEffect(focusAction, hasAction, st::class) {
            if (hasAction && (focusAction || panelFocused)) runCatching { awaitFrame(); action.requestFocus() }
        }
        // Un solo pulsante principale che cambia testo e azione, anche "Cerca aggiornamenti": sostituirlo
        // farebbe perdere il fuoco, che finirebbe sulla prima categoria (e il pannello cambierebbe).
        val main: Triple<String, androidx.compose.ui.graphics.vector.ImageVector, () -> Unit> = when (val s = st) {
            is State.Available -> Triple("Scarica e installa", Icons.Rounded.Download) { scope.launch { updater.download(s.info) } }
            is State.Downloading -> Triple("Download in corso…", Icons.Rounded.Download) {}
            is State.Ready -> if (canInstall) Triple("Installa", Icons.Rounded.InstallMobile) { scope.launch { updater.install() } }
                else Triple("Apri impostazioni", Icons.Rounded.Settings) { updater.openInstallPermission(context) }
            is State.Installing -> Triple("In attesa di conferma…", Icons.Rounded.InstallMobile) {}
            is State.Error -> if (s.info != null) Triple("Riprova", Icons.Rounded.Refresh) { scope.launch { updater.download(s.info) } }
                else Triple("Cerca aggiornamenti", Icons.Rounded.Refresh) { scope.launch { updater.check() } }
            State.Checking -> Triple("Controllo in corso…", Icons.Rounded.Refresh) {}
            State.Idle, State.UpToDate -> Triple("Cerca aggiornamenti", Icons.Rounded.Refresh) { scope.launch { updater.check() } }
        }
        Row(Modifier.padding(top = 4.dp).onFocusChanged { if (it.hasFocus) panelFocused = true }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(main.first, main.second, onClick = main.third, focusRequester = action)
            if (st is State.Ready && !canInstall) PillButton("Installa", Icons.Rounded.InstallMobile, onClick = { scope.launch { updater.install() } })
        }

        val notes = when (val s = st) {
            is State.Available -> s.info.notes
            is State.Downloading -> s.info.notes
            is State.Ready -> s.info.notes
            is State.Installing -> s.info.notes
            is State.Error -> s.info?.notes
            else -> null
        }
        if (!notes.isNullOrBlank()) {
            Text("Novità", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            Text(plainNotes(notes), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                maxLines = 12, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(max = 300.dp))
        }
    }
}

/** Note della release in testo semplice: solo la parte "Novità", senza Markdown. */
private fun plainNotes(md: String): String =
    md.substringBefore("**Installazione").lineSequence()
        .filterNot { it.trim().startsWith("```") || it.trim().equals("**Novità**", ignoreCase = true) }
        .joinToString("\n") { it.replace("**", "").replace(Regex("""\[([^]]+)]\([^)]+\)"""), "$1") }
        .trim()
