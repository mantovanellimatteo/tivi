package com.iptvapp.tv.ui.sources

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.data.work.RefreshStatus
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

private val intervals = listOf(0, 3, 6, 12, 24)
private fun intervalLabel(h: Int) = if (h == 0) tr("Disattivato") else tr("Ogni {0} ore", h)

/** Pannello "Sorgenti" delle impostazioni: elenco, stato, aggiornamento, modifica. */
@Composable
fun SourcesPanel(onAdd: () -> Unit, onEdit: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val settings by app.settings.settings.collectAsState(initial = AppSettings())
    val states by app.db.content().observeStates().collectAsState(initial = emptyList())
    val refresh by Refresh.observe(context).collectAsState(initial = RefreshStatus(false, null))
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    val fmt = remember { SimpleDateFormat(tr("d MMM 'alle' HH:mm"), Lang.locale) }

    // Entrando nel pannello da sinistra si parte sempre dal primo pulsante in alto.
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.focusRestorer(first), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text(tr("Sorgenti"), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                tr("La sorgente attiva alimenta Live TV, Film, Serie e Catchup."),
                style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
            )
        }
        itemsIndexed(settings.sources, key = { _, it -> it.id }) { index, src ->
            val active = src.id == settings.activeSource?.id
            val st = states.firstOrNull { it.sourceId == src.id }
            SourceCard(
                src = src, active = active,
                status = when {
                    active && refresh.running -> refresh.message ?: tr("Aggiornamento in corso…")
                    st == null -> tr("Mai aggiornata")
                    !st.ok -> tr("Errore: {0}", st.message)
                    else -> tr("Aggiornata il {0} · {1} canali · {2} film · {3} serie", fmt.format(Date(st.lastRefresh)), st.channels, st.movies, st.series)
                },
                error = st != null && !st.ok && !(active && refresh.running),
                firstRequester = if (index == 0) first else null,
                confirmingDelete = confirmDelete == src.id,
                onUse = { scope.launch { app.settings.update("activeSourceId") { it.copy(activeSourceId = src.id) }; Refresh.runNow(context) } },
                onRefresh = { scope.launch { app.settings.update("activeSourceId") { it.copy(activeSourceId = src.id) }; Refresh.runNow(context, manual = true) } },
                onEdit = { onEdit(src.id) },
                onDelete = {
                    if (confirmDelete == src.id) {
                        scope.launch { app.settings.removeSource(src.id); app.importer.clear(src.id) }
                        confirmDelete = null
                    } else confirmDelete = src.id
                },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(tr("Aggiungi sorgente"), Icons.Rounded.Add, onAdd, focusRequester = if (settings.sources.isEmpty()) first else null)
                PillButton(
                    tr("Aggiornamento automatico: {0}", intervalLabel(settings.refreshHours)), Icons.Rounded.Schedule,
                    onClick = {
                        val next = intervals[(intervals.indexOf(settings.refreshHours) + 1).mod(intervals.size)]
                        scope.launch { app.settings.update("refreshHours") { it.copy(refreshHours = next) } }
                    },
                )
            }
        }
    }
}

@Composable
private fun SourceCard(
    src: Source, active: Boolean, status: String, error: Boolean, confirmingDelete: Boolean, firstRequester: FocusRequester?,
    onUse: () -> Unit, onRefresh: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (active) AppColors.SurfaceHigh else AppColors.Surface, AppShapes.CardLarge)
            .padding(20.dp),
    ) {
        Row {
            Text(src.name, style = MaterialTheme.typography.titleLarge)
            if (active) Text(tr("  ·  attiva"), style = MaterialTheme.typography.titleLarge, color = AppColors.Primary)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            if (src.kind == SourceKind.XTREAM) tr("Xtream · {0} · {1}", src.url, src.username) else "M3U · ${src.url.substringBefore('?')}",
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1,
        )
        Spacer(Modifier.height(8.dp))
        Text(status, style = MaterialTheme.typography.bodyMedium, color = if (error) AppColors.Live else AppColors.TextSecondary)
        Spacer(Modifier.height(14.dp))
        // Con quattro pulsanti (sorgente non attiva) la riga non basta: si va a capo invece di tagliare "Elimina".
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!active) PillButton(tr("Usa questa"), Icons.Rounded.CheckCircle, onUse, focusRequester = firstRequester)
            PillButton(tr("Aggiorna ora"), Icons.Rounded.Refresh, onRefresh, focusRequester = if (active) firstRequester else null)
            PillButton(tr("Modifica"), Icons.Rounded.Edit, onEdit)
            PillButton(if (confirmingDelete) tr("Conferma eliminazione") else tr("Elimina"), Icons.Rounded.Delete, onDelete)
        }
    }
}
