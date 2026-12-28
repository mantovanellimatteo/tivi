package com.iptvapp.tv.ui.rec

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.data.rec.RecInfo
import com.iptvapp.tv.data.rec.RecStatus
import com.iptvapp.tv.data.rec.RecType
import com.iptvapp.tv.data.rec.Recording
import com.iptvapp.tv.player.Catchup
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dayFmt = SimpleDateFormat("EEE d MMM", Locale.ITALIAN)
private val timeFmt = SimpleDateFormat("HH:mm", Locale.ITALIAN)
private fun hhmm(t: Long) = timeFmt.format(Date(t))
private fun day(t: Long) = dayFmt.format(Date(t)).replaceFirstChar { it.titlecase(Locale.ITALIAN) }
private fun mb(b: Long) = if (b >= 1_073_741_824L) String.format(Locale.ITALIAN, "%.1f GB", b / 1_073_741_824.0) else "${b / 1_048_576} MB"

/**
 * Prima di aprire un flusso del provider: se le registrazioni in corso occupano tutte le connessioni,
 * si chiede se fermarle. Il player conta come connessione finché è in primo piano.
 */
@Composable
fun StreamGuard(onCancel: () -> Unit, content: @Composable () -> Unit) {
    val app = LocalContext.current.app
    val rec = app.recordings
    val scope = rememberCoroutineScope()
    val busy = remember { rec.state.value.items.filter { it.status == RecStatus.RECORDING } }
    var allowed by remember { mutableStateOf(busy.size < app.settingsState.value.recConnections) }
    if (!allowed) {
        var chosen by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Color.Black))
        ActionDialog(
            "Stai registrando",
            "${busy.joinToString { "${it.title} (${it.channelName})" }}. L'abbonamento permette ${app.settingsState.value.recConnections} " +
                "${if (app.settingsState.value.recConnections == 1) "flusso" else "flussi"} alla volta: per guardare va fermata la registrazione (quanto registrato resta).",
            listOf(
                DialogAction("Ferma la registrazione e guarda", Icons.Rounded.Stop) {
                    chosen = true
                    rec.stopAll()
                    // Si aspetta che la connessione si liberi, poi parte il video.
                    scope.launch {
                        var waited = 0
                        while (rec.anyRecording && waited < 40) { delay(100); waited++ }
                        allowed = true
                    }
                },
                DialogAction("Annulla", null) {},
            ),
            onDismiss = { if (!chosen) onCancel() },
            focusIndex = 1,
        )
        return
    }
    val started by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = started.isAtLeast(Lifecycle.State.STARTED)
    DisposableEffect(active) {
        if (active) rec.playersActive.value++
        onDispose { if (active) rec.playersActive.value-- }
    }
    content()
}

/**
 * Una registrazione deve partire mentre si guarda la TV: si chiede se interrompere la visione.
 * Senza risposta entro 30 s si registra (è stata programmata apposta).
 */
@Composable
fun RecStartPrompt(closePlayer: () -> Unit) {
    val app = LocalContext.current.app
    val p = app.recordings.prompt.collectAsState().value ?: return
    var now by remember(p) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(p) {
        while (now < p.deadline) { delay(1_000); now = System.currentTimeMillis() }
        closePlayer(); p.answer.complete(true)
    }
    val left = ((p.deadline - now) / 1000).coerceAtLeast(0)
    ActionDialog(
        "Sta per iniziare una registrazione",
        "${p.rec.title} su ${p.rec.channelName}${if (p.rec.type == RecType.SCHEDULED) ", alle ${hhmm(p.rec.start)}" else ""}. Le connessioni dell'abbonamento non bastano per registrare e guardare insieme. " +
            "Fra $left s la visione si interrompe e parte la registrazione.",
        listOf(
            DialogAction("Registra (chiude il video)", Icons.Rounded.FiberManualRecord) { closePlayer(); p.answer.complete(true) },
            DialogAction("Continua a guardare (salta la registrazione)", null) { p.answer.complete(false) },
        ),
        onDismiss = { p.answer.complete(false) },
    )
}

/** Azioni di registrazione per un programma della guida (o del player). Vuoto se non c'è nulla da proporre. */
fun recActions(app: com.iptvapp.tv.IptvApp, ch: ChannelEntity, p: ChannelProgramme, now: Long, notify: (String) -> Unit): List<DialogAction> {
    val rec = app.recordings
    fun run(block: suspend () -> String) { app.appScope.launch { notify(block()) } }
    val scheduled = rec.scheduledAt(ch.id, p.start) ?: if (p.start <= now) rec.recordingOn(ch.id) else null
    val series = rec.seriesFor(ch.id, p.title)
    return buildList {
        when {
            scheduled?.status == RecStatus.RECORDING -> add(DialogAction("Ferma la registrazione", Icons.Rounded.Stop) { run { rec.cancel(scheduled.id); "Registrazione fermata: quanto registrato è sulla share" } })
            scheduled != null -> add(DialogAction("Annulla la registrazione", Icons.Rounded.Delete) { run { rec.cancel(scheduled.id); "Registrazione annullata" } })
            p.stop <= now && Catchup.isAvailable(ch, p.start, now) -> add(DialogAction("Scarica sulla share", Icons.Rounded.FiberManualRecord) { run { rec.download(ch, p) } })
            p.stop > now -> add(DialogAction(if (p.start <= now) "Registra da adesso" else "Registra", Icons.Rounded.FiberManualRecord) { run { rec.schedule(ch, p) } })
        }
        if (series != null) add(DialogAction("Non registrare più tutti gli episodi", Icons.Rounded.Delete) { run { rec.removeSeries(series.id); "Non registrerò più ${series.title}" } })
        else add(DialogAction("Registra tutti gli episodi", Icons.Rounded.FiberManualRecord) { run { rec.addSeries(ch, p) } })
    }
}

private sealed interface RecMenu {
    data class Local(val r: Recording) : RecMenu
    data class Saved(val i: RecInfo) : RecMenu
    data class Series(val id: String, val title: String) : RecMenu
}

private val MARGINS = listOf(0 to 0, 1 to 3, 2 to 5, 5 to 10, 10 to 20)

/** Sezione "Registrazioni": in corso, in programma, serie, registrate sulla share, non riuscite. */
@Composable
fun RecordingsContent(onPlay: (String) -> Unit, modifier: Modifier = Modifier) {
    val app = LocalContext.current.app
    val rec = app.recordings
    val s = rememberAppSettings()
    val scope = rememberCoroutineScope()
    val state by rec.state.collectAsState()
    val version by rec.libraryVersion.collectAsState()
    val share by app.shareConfig.config.collectAsState(initial = null)
    val driveCfg by app.driveConfig.config.collectAsState(initial = null)
    val onDrive = driveCfg?.active == true && share?.active == false
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); tick++ } }
    val library by produceState<List<RecInfo>?>(null, version, tick, share?.active, state.items.count { it.status == RecStatus.RECORDING }) {
        value = runCatching { rec.library() }.getOrElse { emptyList() }
    }
    var menu by remember { mutableStateOf<RecMenu?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    // Pulsante che resta sempre: riceve il fuoco quando la riga scelta sparisce (fermata, annullata, eliminata).
    val headFocus = remember { FocusRequester() }
    fun afterRemoval() = scope.launch { delay(150); runCatching { headFocus.requestFocus() } }
    LaunchedEffect(notice) { if (notice != null) { delay(4_000); notice = null } }

    val running = state.items.filter { it.status == RecStatus.RECORDING }
    val pending = state.items.filter { it.status == RecStatus.PENDING }.sortedBy { it.start }
    val failed = state.items.filter { it.status == RecStatus.FAILED }.sortedByDescending { it.start }
    val saved = library.orEmpty().filter { i -> running.none { it.file == i.file } }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Spacing.ScreenH, end = Spacing.ScreenH, top = Spacing.TopBarHeight + 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillButton("Flussi contemporanei: ${s.recConnections}", null, focusRequester = headFocus, onClick = {
                        scope.launch { app.settings.setRecConnections(s.recConnections % 4 + 1) }
                    })
                    PillButton("Margini: ${s.recBefore} min prima, ${s.recAfter} dopo", null, onClick = {
                        val i = MARGINS.indexOf(s.recBefore to s.recAfter)
                        val (b, a) = MARGINS[(i + 1) % MARGINS.size]
                        scope.launch { app.settings.setRecMargins(b, a) }
                    })
                }
                if (onDrive) Column(Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.CardLarge).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Registrazioni non attive con Google Drive", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Questa TV si allinea con Google Drive, che non è adatto ai video registrati. Per registrare serve una cartella sul NAS o su un computer di casa: " +
                            "collegala in Impostazioni › Condivisione, prenderà il posto di Drive.",
                        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                    )
                } else Text(
                    if (share?.active == true) "Si registra dalla Guida TV (OK su un programma futuro, o tieni premuto OK) e dalla diretta (OK › Registra). " +
                        "I video vanno nella cartella \"registrazioni\" della share e li vedono tutte le TV collegate. Flussi contemporanei: quanti ne permette l'abbonamento, contando anche la visione."
                    else "Per registrare serve la share di rete: configurala in Impostazioni › Condivisione.",
                    style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
                )
                notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Primary) }
            }
        }
        if (running.isNotEmpty()) {
            item(key = "h-run") { Header("In corso") }
            items(running, key = { "r" + it.id }) { r ->
                RecRow(r.title, r.channelName, r.logo, if (r.type == RecType.CATCHUP) "↓ Download dal catchup  ·  ${mb(r.bytes)}" else "● REC  ·  ${mb(r.bytes)}  ·  fino alle ${hhmm(r.stop + s.recAfter * 60_000L)}", live = true) { menu = RecMenu.Local(r) }
            }
        }
        if (pending.isNotEmpty()) {
            item(key = "h-pend") { Header("In programma") }
            items(pending, key = { "p" + it.id }) { r ->
                RecRow(r.title, r.channelName, r.logo, "${day(r.start)}  ${hhmm(r.start)} – ${hhmm(r.stop)}" + (r.message?.let { "  ·  $it" } ?: "") + (if (r.seriesId != null) "  ·  serie" else "")) { menu = RecMenu.Local(r) }
            }
        }
        if (state.series.isNotEmpty()) {
            item(key = "h-ser") { Header("Tutti gli episodi") }
            items(state.series, key = { "s" + it.id }) { r ->
                RecRow(r.title, r.channelName, r.logo, "Ogni passaggio su ${r.channelName}") { menu = RecMenu.Series(r.id, r.title) }
            }
        }
        if (!onDrive) item(key = "h-saved") { Header("Registrate") }
        when {
            onDrive -> Unit
            library == null -> item(key = "load") { Text("Lettura dalla share…", style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary) }
            saved.isEmpty() -> item(key = "none") { Text("Nessuna registrazione sulla share.", style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary) }
            else -> items(saved, key = { "f" + it.file }) { i ->
                RecRow(
                    i.title, i.channelName, i.logo,
                    "${day(i.start)}  ${hhmm(i.start)}  ·  ${mb(i.bytes)}" + (if (!i.complete) "  ·  incompleta" else "") + (i.message?.let { "  ·  $it" } ?: ""),
                    onLongClick = { menu = RecMenu.Saved(i) }, focusKey = "rec/" + i.file,
                ) { onPlay(i.id) }
            }
        }
        if (failed.isNotEmpty()) {
            item(key = "h-fail") { Header("Non riuscite") }
            items(failed, key = { "x" + it.id }) { r ->
                RecRow(r.title, r.channelName, r.logo, "${day(r.start)}  ${hhmm(r.start)}  ·  ${r.message ?: "errore"}") { menu = RecMenu.Local(r) }
            }
        }
    }

    when (val m = menu) {
        is RecMenu.Local -> {
            val r = m.r
            ActionDialog(
                r.title, "${r.channelName} · ${day(r.start)} ${hhmm(r.start)}",
                listOf(
                    when (r.status) {
                        RecStatus.RECORDING -> DialogAction("Ferma la registrazione", Icons.Rounded.Stop) { scope.launch { rec.cancel(r.id); notice = "Registrazione fermata: quanto registrato è sulla share" }; afterRemoval() }
                        RecStatus.FAILED -> DialogAction("Togli dall'elenco", Icons.Rounded.Delete) { scope.launch { rec.cancel(r.id) }; afterRemoval() }
                        else -> DialogAction("Annulla la registrazione", Icons.Rounded.Delete) { scope.launch { rec.cancel(r.id) }; afterRemoval() }
                    },
                    DialogAction("Indietro", null) {},
                ),
                onDismiss = { menu = null },
            )
        }
        is RecMenu.Saved -> ActionDialog(
            m.i.title, "${m.i.channelName} · ${day(m.i.start)} ${hhmm(m.i.start)} · ${mb(m.i.bytes)}",
            listOf(
                DialogAction("Guarda", Icons.Rounded.PlayArrow) { onPlay(m.i.id) },
                DialogAction("Elimina dalla share", Icons.Rounded.Delete) {
                    scope.launch { notice = runCatching { rec.deleteFromLibrary(m.i); "Registrazione eliminata" }.getOrElse { "Non eliminata: ${it.message}" } }
                    afterRemoval()
                },
            ),
            onDismiss = { menu = null },
        )
        is RecMenu.Series -> ActionDialog(
            m.title, "Registrazione di tutti gli episodi",
            listOf(
                DialogAction("Non registrare più", Icons.Rounded.Delete) { scope.launch { rec.removeSeries(m.id) }; afterRemoval() },
                DialogAction("Indietro", null) {},
            ),
            onDismiss = { menu = null },
        )
        null -> Unit
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 14.dp))
}

@Composable
private fun RecRow(title: String, channel: String, logo: String?, detail: String, live: Boolean = false, onLongClick: (() -> Unit)? = null, focusKey: String? = null, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, onLongClick = onLongClick, focusKey = focusKey, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp, modifier = Modifier.fillMaxWidth().height(72.dp)) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        Row(
            Modifier.fillMaxSize().background(if (focused) AppColors.FocusFill else AppColors.tint(0.05f), AppShapes.Card).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(80.dp, 48.dp).background(Color.White.copy(alpha = 0.08f), AppShapes.Small), contentAlignment = Alignment.Center) {
                if (logo.isNullOrBlank()) Text(channel.take(3).uppercase(), style = MaterialTheme.typography.labelLarge, color = AppColors.TextSecondary)
                else RemoteImage(logo, 72.dp, 40.dp, Modifier.size(72.dp, 40.dp), contentScale = ContentScale.Fit)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "$channel  ·  $detail", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (live && !focused) AppColors.Live else fg.copy(alpha = 0.7f),
                )
            }
        }
    }
}
