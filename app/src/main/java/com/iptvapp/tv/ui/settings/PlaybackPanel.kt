package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.net.NetGrade
import com.iptvapp.tv.data.net.NetResult
import com.iptvapp.tv.data.net.NetTester
import com.iptvapp.tv.player.BufferProfile
import com.iptvapp.tv.data.user.PlayKind
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang

private val AUDIO by perLang { listOf("it" to tr("Italiano"), "en" to tr("Inglese"), "orig" to tr("Originale del flusso")) }
private val SUBS by perLang { listOf("off" to tr("Disattivati"), "it" to tr("Italiano"), "en" to tr("Inglese"), "it_en" to tr("Italiano, altrimenti inglese")) }

/** Impostazioni › Riproduzione: test della connessione, buffer, lingua audio e sottotitoli. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlaybackPanel() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val s = rememberAppSettings()
    val first = remember { FocusRequester() }
    val tester = remember { NetTester(app) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<NetTester.Progress?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        Modifier.focusProperties { enter = { first } }.focusGroup().verticalScroll(rememberScrollState()).padding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tr("Riproduzione"), style = MaterialTheme.typography.headlineMedium)

        // Test della connessione
        Section(tr("Connessione al server"), tr("Misura quanto velocemente arrivano i flussi dal server della sorgente attiva e quanto è pronto a rispondere. Dura una decina di secondi."))
        NetCard(s.netResult, progress, error)
        // Un solo pulsante che cambia scritta: se sparisse, il fuoco uscirebbe dal pannello (e la misura si fermerebbe).
        val running = progress != null
        PillButton(
            when { running -> tr("Interrompi"); s.netResult == null -> tr("Misura la connessione"); else -> tr("Misura di nuovo") },
            if (running) Icons.Rounded.Close else Icons.Rounded.NetworkCheck, focusRequester = first,
            onClick = {
                if (running) { job?.cancel(); progress = null; return@PillButton }
                error = null
                progress = NetTester.Progress(tr("Preparo la misura…"), 0f)
                job = scope.launch {
                    tester.run { p -> progress = p }.onFailure { e -> if (e !is kotlinx.coroutines.CancellationException) error = e.message ?: tr("Misura non riuscita") }
                    progress = null
                }
            },
        )

        // Buffer
        val (profile, why) = BufferProfile.resolve(s)
        Section(
            tr("Buffer"),
            tr("Quanto video tenere pronto. Breve: i canali partono prima. Ampio: un attimo in più all'avvio, ma regge meglio i cali della connessione. Automatico usa l'ampio se la misura è D o peggio, oppure per due giorni se la visione si blocca più volte."),
        )
        ValueRow(
            tr("Buffer"),
            if (s.bufferMode == "auto") tr("Automatico · {0}{1}", profile.label, why?.let { " ($it)" } ?: "") else BufferProfile.label(s.bufferMode),
        ) {
            val i = BufferProfile.CHOICES.indexOf(s.bufferMode)
            scope.launch { app.settings.setBufferMode(BufferProfile.CHOICES[(i + 1) % BufferProfile.CHOICES.size]) }
        }
        if (s.bufferBoostUntil > System.currentTimeMillis()) {
            PillButton(tr("Torna al buffer normale"), null, onClick = { scope.launch { app.settings.setBufferBoostUntil(0) } })
        }

        // Lingue
        Section(tr("Lingue"), tr("Scelte iniziali per ogni film e canale: durante la visione si cambiano da OK › Opzioni."))
        ValueRow(tr("Audio"), AUDIO.firstOrNull { it.first == s.audioLang }?.second ?: tr("Italiano")) {
            val i = AUDIO.indexOfFirst { it.first == s.audioLang }
            scope.launch { app.settings.setAudioLang(AUDIO[(i + 1) % AUDIO.size].first) }
        }
        ValueRow(tr("Sottotitoli"), SUBS.firstOrNull { it.first == s.subtitles }?.second ?: tr("Italiano")) {
            val i = SUBS.indexOfFirst { it.first == s.subtitles }
            scope.launch { app.settings.setSubtitles(SUBS[(i + 1) % SUBS.size].first) }
        }
        Text(tr("Valgono dal prossimo film o canale."), style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)

        // Cronologia
        Section(tr("Continua a guardare"), tr("Per togliere un solo titolo scendi sotto la sua card e scegli «Rimuovi». Qui si azzera tutto."))
        PillButton(tr("Azzera tutto"), Icons.Rounded.DeleteSweep, onClick = { confirmClear = true })
    }
    if (confirmClear) ActionDialog(
        tr("Azzerare «Continua a guardare»?"),
        tr("Si perdono i punti di visione di film e serie e gli episodi segnati come visti, anche sulle altre TV collegate alla share. Non si può annullare."),
        listOf(
            DialogAction(tr("Annulla"), null) {},
            DialogAction(tr("Azzera tutto"), Icons.Rounded.DeleteSweep) {
                app.appScope.launch { app.userDb.user().clearProgress(listOf(PlayKind.MOVIE, PlayKind.EPISODE)) }
            },
        ),
        onDismiss = { confirmClear = false },
    )
}

private fun gradeColor(g: String) = when (g) {
    "A", "B" -> Color(0xFF4CC38A)
    "C" -> Color(0xFFF5C518)
    "D" -> Color(0xFFFF9F43)
    else -> Color(0xFFFF5449)
}

@Composable
private fun NetCard(r: NetResult?, progress: NetTester.Progress?, error: String?) {
    Row(
        Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.CardLarge).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(84.dp).background((r?.grade?.let(::gradeColor) ?: AppColors.TextTertiary).copy(alpha = if (progress != null) 0.25f else 1f), AppShapes.Card),
            contentAlignment = Alignment.Center,
        ) {
            Text(r?.grade ?: "?", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color(0xFF101014))
        }
        Spacer(Modifier.width(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                progress != null -> {
                    Text(progress.text, style = MaterialTheme.typography.titleMedium)
                    Box(Modifier.width(420.dp).height(6.dp).background(AppColors.tint(0.12f), AppShapes.Pill)) {
                        Box(Modifier.fillMaxWidth(progress.fraction.coerceIn(0f, 1f)).height(6.dp).background(AppColors.Primary, AppShapes.Pill))
                    }
                }
                r == null -> Text(tr("Nessuna misura: premi \"Misura la connessione\"."), style = MaterialTheme.typography.titleMedium, color = AppColors.TextSecondary)
                else -> {
                    Text(NetGrade.describe(r.grade), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("Scaricamento {0} (nei momenti peggiori {1})  ·  risposta {2} ms (±{3})", mbps(r.downMbps), mbps(r.lowMbps), r.latencyMs, r.jitterMs),
                        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                    )
                    Text(
                        tr("Basta per:  ") + listOf("4K" to 25.0, "Full HD" to 10.0, "HD" to 5.0, "SD" to 2.5)
                            .joinToString("   ") { (n, need) -> "$n ${if (minOf(r.downMbps, r.lowMbps * 1.5) >= need) "✓" else "✗"}" },
                        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                    )
                    Text(
                        tr("Misurata il {0}", SimpleDateFormat(tr("d MMM 'alle' HH:mm"), Lang.locale).format(Date(r.at))) +
                            if (r.onLive) tr(" su un canale in diretta: il server invia solo quanto serve al canale, la banda reale può essere maggiore.") else tr(" su un film del catalogo."),
                        style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
                    )
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Live) }
        }
    }
}

private fun mbps(v: Double) = if (v >= 10) "${v.toInt()} Mbit/s" else String.format(Lang.locale, "%.1f Mbit/s", v)
