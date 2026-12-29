package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.sync.SyncManager
import com.iptvapp.tv.data.sync.TvIdentity
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang

/** Dopo quanti giorni senza farsi vive le altre TV vengono dimenticate. */
private val FORGET_CHOICES = listOf(15, 30, 60, 120)
private val ROOMS by perLang { listOf(tr("Salotto"), tr("Cucina"), tr("Camera"), tr("Cameretta"), tr("Studio")) }

/** Il nome con cui le altre TV vedono questa: una stanza pronta oppure un testo libero. */
@Composable
fun TvNamePanel(others: List<SyncManager.Device> = emptyList()) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val name by app.tv.name.collectAsState(initial = null)
    val field = rememberTextFieldState()
    LaunchedEffect(name) { name?.let(field::setTextAndPlaceCursorAtEnd) }
    fun save(n: String) {
        // In appScope: il nome arriva alle altre TV anche uscendo subito dalla pagina.
        app.appScope.launch { app.tv.setName(n); app.sync.push(settings = true, progress = false) }
    }
    // Scritto ma non salvato (es. "Avanti" nella procedura iniziale): vale lo stesso.
    val current by rememberUpdatedState(name)
    DisposableEffect(Unit) {
        onDispose {
            val n = TvIdentity.clean(field.text.toString())
            if (current != null && n.isNotEmpty() && n != current) save(n)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.focusGroup()) {
            ROOMS.forEach { r -> PillButton(r, null, onClick = { save(r) }, selected = name == r) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            TvTextField(tr("Nome di questa TV"), field, Modifier.weight(1f), placeholder = tr("Es. Salotto"))
            PillButton(tr("Salva il nome"), Icons.Rounded.Check, onClick = {
                val n = TvIdentity.clean(field.text.toString())
                scope.launch { save(n); field.setTextAndPlaceCursorAtEnd(n.ifEmpty { app.tv.defaultName }) }
            })
        }
        if (others.any { it.name.equals(name, ignoreCase = true) }) Text(
            tr("Un'altra TV si chiama «{0}»: dai a ognuna un nome diverso. Se è questa stessa TV prima di una reinstallazione, dimenticala qui sotto.", name),
            style = MaterialTheme.typography.bodyMedium, color = AppColors.Live,
        )
    }
}

/** Sotto la share o Google Drive: nome di questa TV ed elenco delle altre, da cui togliere quelle che non ci sono più. */
@Composable
fun TvsPanel(status: SyncManager.Status) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val days = rememberAppSettings().forgetDays
    val fmt = remember { SimpleDateFormat("d MMM, HH:mm", Lang.locale) }
    /** Id della TV da confermare; vuoto = tutte. */
    var confirm by remember { mutableStateOf<String?>(null) }
    // Il pulsante premuto sparisce con la TV: il fuoco passa qui invece di uscire dal pannello.
    val daysFocus = remember { FocusRequester() }

    /** Accanto ai pulsanti: il messaggio del pannello di sopra resterebbe fuori dallo schermo. */
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    fun forget(id: String) {
        if (confirm != id) { confirm = id; return }
        confirm = null
        scope.launch {
            daysFocus.requestFocus()
            message = app.sync.forgetOthers(id.ifEmpty { null }).fold(
                { k -> (if (k == 1) tr("Dimenticata. Se è ancora in uso ricomparirà da sola.") else tr("Dimenticate {0} TV. Quelle ancora in uso ricompariranno da sole.", k)) to true },
                { e -> tr("Non riesco a cancellare i file: {0}", e.message) to false },
            )
        }
    }

    /** Spostandosi altrove la conferma si annulla: più tardi non deve bastare un OK solo. */
    fun cancelOnLeave(id: String) = Modifier.onFocusChanged { if (!it.hasFocus && confirm == id) confirm = null }

    Text(tr("Questa TV"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    TvNamePanel(status.devices)
    Text(tr("Altre TV"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        if (status.devices.isEmpty()) tr("Nessun'altra TV per ora. Compaiono qui dopo la loro prima sincronizzazione.")
        else tr("Una TV compare due volte? Dimentica quella che non si collega da più tempo. Se sbagli non si perde nulla: una TV ancora in uso ricompare da sola. Quelle ferme da {0} giorni vengono dimenticate in automatico.", days),
        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
    )
    status.devices.forEach { d ->
        key(d.id) {
            Row(
                Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.Card).padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.titleMedium)
                    Text(tr("Vista l'ultima volta: {0}", fmt.format(Date(d.lastSeen))), style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
                }
                PillButton(if (confirm == d.id) tr("Confermi?") else tr("Dimentica"), Icons.Rounded.Close, onClick = { forget(d.id) }, modifier = cancelOnLeave(d.id))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton(tr("Dimentica dopo {0} giorni", days), Icons.Rounded.Schedule, focusRequester = daysFocus, onClick = {
            val i = FORGET_CHOICES.indexOf(days)
            scope.launch { app.settings.setForgetDays(FORGET_CHOICES[(i + 1) % FORGET_CHOICES.size]) }
        })
        if (status.devices.size > 1) PillButton(
            if (confirm == "") tr("Confermi? Dimentica {0} TV", status.devices.size) else tr("Dimentica tutte le altre"),
            Icons.Rounded.DeleteSweep, onClick = { forget("") }, modifier = cancelOnLeave(""),
        )
    }
    message?.let { (m, ok) -> Text(m, style = MaterialTheme.typography.bodyMedium, color = if (ok) AppColors.TextSecondary else AppColors.Live) }
}
