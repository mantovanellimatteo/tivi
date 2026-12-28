package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.update.LauncherInstaller
import com.iptvapp.tv.data.update.Updater.State
import com.iptvapp.tv.data.update.WhatsNew
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.WhatsNewDialog
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch

/** Versione installata e aggiornamento dall'app. */
@OptIn(ExperimentalComposeUiApi::class)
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

    val beta by updater.beta.collectAsState()
    var diagnostics by remember { mutableStateOf(false) }
    if (diagnostics) DiagnosticsPanel(onBack = { diagnostics = false })
    val whatsNew = context.app.whatsNew
    val installedNotes by whatsNew.notes.collectAsState()
    LaunchedEffect(Unit) { whatsNew.load() }
    var readingNews by remember { mutableStateOf(false) }
    if (readingNews) WhatsNewDialog(updater.installedVersion, installedNotes.orEmpty()) { readingNews = false; whatsNew.markSeen() }
    val action = remember { FocusRequester() }
    // Si entra sempre dal pulsante principale: per geometria toccherebbe all'interruttore delle beta.
    Column(Modifier.focusProperties { enter = { action } }.focusGroup().verticalScroll(rememberScrollState()).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

        if (context.app.launcherInstaller.supported) LauncherCard(resumed, canInstall)

        SourcesStatus()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Diagnostica", Icons.Rounded.BugReport, onClick = { diagnostics = true })
            if (installedNotes != null) PillButton("Novità di questa versione", Icons.Rounded.AutoAwesome, onClick = { readingNews = true })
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
            Text(WhatsNew.plainNotes(notes), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                maxLines = 8, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(max = 220.dp))
        }

        SwitchRow(
            "Ricevi le versioni beta", "Funzioni nuove in anteprima, ancora in prova: potrebbero avere difetti", beta, null, Modifier.padding(top = 8.dp),
        ) { scope.launch { updater.setBeta(!beta) } }
        Text(
            if (beta) "Vale solo per questa TV. Se la spegni, la beta installata resta fino alla prossima versione stabile." else "Vale solo per questa TV.",
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
    }
}

/** TiVì Launcher: si installa da qui e si trova già configurato, perché prende tutto da TiVì. */
@Composable
private fun LauncherCard(resumed: Int, canInstall: Boolean) {
    val context = LocalContext.current
    val launcher = context.app.launcherInstaller
    val scope = context.app.appScope
    val st by launcher.state.collectAsState()
    val installed = remember(resumed, st) { launcher.installed() }
    // Permesso concesso nelle impostazioni di sistema: si riprende da soli.
    LaunchedEffect(resumed, canInstall) { if (st is LauncherInstaller.State.Ready && canInstall) launcher.install() }
    Column(
        Modifier.padding(vertical = 8.dp).fillMaxWidth().background(AppColors.SurfaceHigh, AppShapes.CardLarge).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Home, null, tint = AppColors.Primary, modifier = Modifier.size(28.dp))
            Text("TiVì Launcher", style = MaterialTheme.typography.headlineSmall)
            if (!installed) Text(
                "NOVITÀ", style = MaterialTheme.typography.labelMedium, color = AppColors.OnBright,
                modifier = Modifier.background(AppColors.Bright, AppShapes.Pill).padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        Text(
            when (val s = st) {
                is LauncherInstaller.State.Downloading -> "Download: ${(s.progress * 100).toInt()}%"
                is LauncherInstaller.State.Ready -> if (canInstall) "Pronto: avvio dell'installazione…"
                    else "Scaricato. Per installarlo consenti a TiVì di installare app, poi torna qui."
                LauncherInstaller.State.Installing -> "Conferma l'installazione nella schermata di sistema."
                is LauncherInstaller.State.Error -> s.message
                LauncherInstaller.State.Idle -> if (installed) "Installato. Tema, canali preferiti e impostazioni condivise arrivano da TiVì."
                    else "La schermata Home della TV fatta per TiVì: i tuoi canali preferiti con il programma in onda, lo stesso tema e le ultime aggiunte nel salvaschermo. " +
                        "Niente da configurare: prende tutto da TiVì."
            },
            style = MaterialTheme.typography.bodyMedium, color = if (st is LauncherInstaller.State.Error) AppColors.Live else AppColors.TextSecondary,
        )
        // Un solo pulsante che cambia testo e azione: sostituirlo farebbe perdere il fuoco.
        val (label, icon, action) = when {
            st is LauncherInstaller.State.Downloading -> Triple("Download in corso…", Icons.Rounded.Download) {}
            st is LauncherInstaller.State.Installing -> Triple("In attesa di conferma…", Icons.Rounded.InstallMobile) {}
            st is LauncherInstaller.State.Ready -> if (canInstall) Triple("Installa", Icons.Rounded.InstallMobile) { scope.launch { launcher.install() }; Unit }
                else Triple("Apri impostazioni", Icons.Rounded.Settings) { context.app.updater.openInstallPermission(context) }
            installed -> Triple("Apri TiVì Launcher", Icons.Rounded.Home) { launcher.open(context); Unit }
            st is LauncherInstaller.State.Error -> Triple("Riprova", Icons.Rounded.Refresh) { scope.launch { launcher.download() }; Unit }
            else -> Triple("Installa TiVì Launcher", Icons.Rounded.Download) { scope.launch { launcher.download() }; Unit }
        }
        PillButton(label, icon, onClick = action)
    }
}

/**
 * Come stanno playlist, guida e share: quando si sono aggiornate, da dove, e l'errore se c'è.
 * Serve a capire al volo cosa non va (anche a chi chiede aiuto a distanza).
 */
@Composable
private fun SourcesStatus() {
    val app = LocalContext.current.app
    val settings = com.iptvapp.tv.ui.components.rememberAppSettings()
    val src = settings.activeSource
    val states by remember { app.db.content().observeStates() }.collectAsState(initial = emptyList())
    val playlist = states.firstOrNull { it.sourceId == src?.id }
    val epg by remember(src?.id) { app.epgDb.epg().observeState(src?.id.orEmpty()) }.collectAsState(initial = null)
    val share by app.sync.status.collectAsState()
    val drive by app.sync.driveStatus.collectAsState()
    val driveCfg by app.driveConfig.config.collectAsState(initial = null)
    val shareCfg by app.shareConfig.config.collectAsState(initial = null)
    val refresh by com.iptvapp.tv.data.work.Refresh.observe(LocalContext.current).collectAsState(initial = com.iptvapp.tv.data.work.RefreshStatus(false, null))
    val via = com.iptvapp.tv.data.source.SourceImporter.VIA_SHARE

    val rows = buildList {
        add("Playlist" to when {
            src == null -> "nessuna sorgente" to false
            playlist == null -> "mai scaricata" to false
            !playlist.ok -> "errore: ${playlist.message}" + (if (playlist.lastRefresh > 0) " (dati del ${whenText(playlist.lastRefresh)})" else "") to true
            else -> "aggiornata ${whenText(playlist.lastRefresh)}" + (if (playlist.message == via) " dalla share" else "") + " · ${playlist.channels} canali" to false
        })
        add("Guida TV" to when (val e = epg) {
            null -> "non scaricata" to false
            else -> if (!e.ok) "errore: ${e.message}" to true
                else "aggiornata ${whenText(e.lastRefresh)}" + (if (e.message == via) " dalla share" else "") + " · ${e.matched} canali con i programmi" to false
        })
        add("Share" to when {
            shareCfg?.active != true -> "non collegata" to false
            share.state == com.iptvapp.tv.data.sync.SyncManager.State.ERROR -> "errore: ${share.message}" to true
            share.lastSync > 0 -> "sincronizzata ${whenText(share.lastSync)}" to false
            else -> "collegata" to false
        })
        if (driveCfg?.active == true) add("Google Drive" to when {
            drive.state == com.iptvapp.tv.data.sync.SyncManager.State.ERROR -> "errore: ${drive.message}" to true
            drive.lastSync > 0 -> "sincronizzato ${whenText(drive.lastSync)}" to false
            else -> "collegato" to false
        })
        val next = playlist?.lastRefresh?.takeIf { it > 0 && settings.refreshHours > 0 }?.plus(settings.refreshHours * 3_600_000L)
        add("Aggiornamento" to when {
            refresh.running -> "in corso: ${refresh.message ?: "…"}" to false
            settings.refreshHours <= 0 -> "automatico spento" to false
            next != null -> "il prossimo: ${whenText(if (next > System.currentTimeMillis()) next else System.currentTimeMillis())}" to false
            else -> "automatico ogni ${settings.refreshHours} ore" to false
        })
    }
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Stato", style = MaterialTheme.typography.titleMedium)
        rows.forEach { (label, v) ->
            val (text, error) = v
            Row {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextTertiary, modifier = Modifier.width(150.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = if (error) AppColors.Live else AppColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val statusTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ITALIAN)
private val statusDay = java.text.SimpleDateFormat("d MMM 'alle' HH:mm", java.util.Locale.ITALIAN)

/** "oggi alle 19:51", "ieri alle 7:00", "domani alle 7:51", "16 dic alle 20:00". */
private fun whenText(t: Long): String {
    val c = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    return when (Math.floorDiv(t - c.timeInMillis, 86_400_000L)) {
        0L -> "oggi alle ${statusTime.format(java.util.Date(t))}"
        -1L -> "ieri alle ${statusTime.format(java.util.Date(t))}"
        1L -> "domani alle ${statusTime.format(java.util.Date(t))}"
        else -> "il " + statusDay.format(java.util.Date(t))
    }
}
