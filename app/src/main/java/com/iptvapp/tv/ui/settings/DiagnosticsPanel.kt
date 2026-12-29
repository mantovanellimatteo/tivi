package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.diag.Diagnostics
import com.iptvapp.tv.data.diag.ReportSender
import com.iptvapp.tv.data.diag.ReportServer
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.QrCode
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

/** Righe per riquadro: ognuno prende il fuoco, così col telecomando si scorre fino in fondo. */
private const val ROWS = 6
/** Sullo schermo bastano gli ultimi eventi: nel rapporto ce ne sono di più. */
private const val MAX_ROWS = 20

/**
 * Che cosa succede su questa TV, e il rapporto da mandare a chi aiuta. In una finestra sopra le Impostazioni: così il fuoco
 * del pannello resta dov'era, invece di finire sulla prima categoria.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsPanel(onBack: () -> Unit) {
    val app = LocalContext.current.app
    val sections by produceState<List<Diagnostics.Section>?>(null) { value = Diagnostics.collect(app) }
    var server by remember { mutableStateOf<ReportServer?>(null) }
    var failed by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    DisposableEffect(Unit) { onDispose { server?.stop() } }

    var asking by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var topic by remember { mutableStateOf<String?>(null) }
    val note = rememberTextFieldState()
    val topicFocus = remember { FocusRequester() }
    // Il campo è largo tutta la riga e la ricerca del fuoco guarda i centri: ▲▼ lo salterebbero, o finirebbero su «Annulla».
    val confirmFocus = remember { FocusRequester() }
    val noteFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    fun send() {
        val s = sections ?: return
        if (sending) return
        val what = topic
        sent = ReportSender.missing(what, note.text.toString())?.let { it to false }
        if (what == null || sent != null) return
        sending = true
        scope.launch {
            val code = ReportSender.newCode()
            val error = ReportSender(app.http).send(code, ReportSender.compose(code, what, Diagnostics.note(app, note.text.toString()), Diagnostics.text(s)))
            sending = false
            sent = (error ?: tr("Inviato. Il codice del rapporto è {0}: comunicalo a chi ti aiuta.", code)) to (error == null)
            if (error == null) { runCatching { first.requestFocus() }; asking = false; topic = null; note.clearText() }
        }
    }
    fun toggle() {
        asking = false
        val s = sections ?: return
        if (server != null) { server?.stop(); server = null; return }
        val tv = s.first().rows.first().text
        val new = runCatching { ReportServer(Diagnostics.text(s), tv).start() }.getOrNull()
        failed = new?.address == null
        if (failed) new?.stop() else server = new
    }

    Dialog(
        onDismissRequest = { if (asking) { runCatching { first.requestFocus() }; asking = false } else if (server != null) { server?.stop(); server = null } else onBack() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) { Box(Modifier.fillMaxSize().background(AppColors.Background)) { LazyColumn(
        contentPadding = PaddingValues(start = Spacing.ScreenH, end = Spacing.ScreenH, top = Spacing.ScreenV, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Diagnostica"), style = MaterialTheme.typography.headlineMedium)
                Text(
                    tr("Se qualcosa non va, manda il rapporto a chi ti aiuta. Password e indirizzi non ci sono; i titoli visti di recente sì."),
                    style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(
                        if (sections == null) tr("Raccolgo i dati…") else tr("Invia rapporto"), Icons.AutoMirrored.Rounded.Send, focusRequester = first,
                        onClick = { if (sections != null) { server?.stop(); server = null; sent = null; asking = true } },
                    )
                    PillButton(
                        if (server != null) tr("Chiudi il codice QR") else tr("Apri dal telefono"), if (server != null) Icons.Rounded.Close else Icons.Rounded.QrCode2, onClick = ::toggle,
                    )
                    PillButton(tr("Indietro"), Icons.AutoMirrored.Rounded.ArrowBack, onClick = onBack)
                }
                if (asking) Column(
                    Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.Card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Il fuoco va sulla prima scelta e non sulla conferma: un doppio OK non deve spedire nulla.
                    LaunchedEffect(Unit) { awaitFrame(); runCatching { topicFocus.requestFocus() } }
                    Text(tr("Che cosa non funziona?"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("Arriva per email a chi sviluppa TiVì. Contiene i titoli visti di recente, anche sulle altre TV collegate, lo stato che vedi qui sotto e gli ultimi eventi dell'app. Informativa: mantovanelli.org/tivi/privacy.html"),
                        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                    )
                    FlowRow(Modifier.focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Down) noteFocus.requestFocus() } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ReportSender.TOPICS.forEachIndexed { i, t ->
                            PillButton(tr(t), null, onClick = { if (!sending) { topic = t; sent = null } }, selected = topic == t, focusRequester = if (i == 0) topicFocus else null)
                        }
                    }
                    TvTextField(if (topic == ReportSender.OTHER) tr("Descrivi il problema") else tr("Dettagli (facoltativi, ma aiutano)"), note, placeholder = tr("Es. la serie iniziata in sala non compare in camera"), focusRequester = noteFocus)
                    sent?.let { (text, _) -> Text(text, style = MaterialTheme.typography.bodyLarge, color = AppColors.Live) }
                    Row(Modifier.focusProperties {
                        onEnter = { confirmFocus.requestFocus() }
                        onExit = { if (requestedFocusDirection == FocusDirection.Up) noteFocus.requestFocus() }
                    }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton(if (sending) tr("Invio in corso…") else tr("Conferma e invia"), Icons.Rounded.Check, onClick = ::send, focusRequester = confirmFocus)
                        PillButton(tr("Annulla"), Icons.Rounded.Close, onClick = { if (!sending) { runCatching { first.requestFocus() }; asking = false } })
                    }
                }
                if (!asking) sent?.let { (text, ok) -> Text(text, style = MaterialTheme.typography.titleMedium, color = if (ok) AppColors.TextPrimary else AppColors.Live) }
                if (failed) Text(tr("Questa TV non risulta collegata alla rete di casa: il rapporto non si può aprire dal telefono."), style = MaterialTheme.typography.bodyMedium, color = AppColors.Live)
                server?.address?.let { a ->
                    Row(
                        Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.Card).padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QrCode(a, 132.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("Inquadra il codice con il telefono"), style = MaterialTheme.typography.titleMedium)
                            Text(tr("Il telefono deve usare la stessa rete Wi-Fi della TV. Scarica il file o copia il testo, poi invialo a chi ti aiuta."), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
                            Text(tr("La pagina si chiude quando esci da qui."), style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
                        }
                    }
                }
            }
        }
        for (s in sections.orEmpty()) items(s.rows.take(MAX_ROWS).chunked(ROWS)) { rows ->
            val start = rows.first() === s.rows.first()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (start) Text(s.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
                FocusSurface(onClick = {}, focusedScale = 1f, shape = AppShapes.Card, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.Card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        rows.forEach { r ->
                            Column {
                                Text(r.label, style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(r.text, style = MaterialTheme.typography.bodyMedium, color = if (r.problem) AppColors.Live else AppColors.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    } } }
}
