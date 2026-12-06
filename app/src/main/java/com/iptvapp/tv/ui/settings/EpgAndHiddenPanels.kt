package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.db.ContentKind
import com.iptvapp.tv.data.db.GroupEntity
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.data.work.RefreshStatus
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Impostazioni › Guida TV: da dove arriva, com'è andato l'ultimo aggiornamento, aggiorna ora. */
@Composable
fun EpgPanel(onEditSource: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val settings = rememberAppSettings()
    val source = settings.activeSource
    if (source == null) {
        Text("Aggiungi prima una sorgente.", style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary)
        return
    }
    val url by produceState<String?>(null, source) { value = app.epgUrlFor(source) }
    val state by remember(source.id) { app.epgDb.epg().observeState(source.id) }.collectAsState(initial = null)
    val refresh by Refresh.observe(context).collectAsState(initial = RefreshStatus(false, null))
    val fmt = remember { SimpleDateFormat("d MMM 'alle' HH:mm", Locale.ITALIAN) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Guida TV", style = MaterialTheme.typography.headlineMedium)
        Text(
            "La guida (XMLTV) arriva dalla playlist o dal server. Se non c'è, o vuoi usarne un'altra, indica il suo URL nella sorgente.",
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.CardLarge).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleLarge)
            Text(
                when {
                    url == null -> "Nessuna guida indicata dalla playlist"
                    source.epgUrl.isNotBlank() -> "URL scelto da te: ${url!!.substringBefore('?')}"
                    else -> "Dalla playlist: ${url!!.substringBefore('?')}"
                },
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val st = state
            Text(
                when {
                    refresh.running -> refresh.message ?: "Aggiornamento in corso…"
                    st == null -> "Mai scaricata"
                    !st.ok -> "Errore: ${st.message}"
                    else -> "Aggiornata il ${fmt.format(Date(st.lastRefresh))} · ${st.programmes} programmi · ${st.matched} canali su ${st.total} abbinati"
                },
                style = MaterialTheme.typography.bodyMedium, color = if (st != null && !st.ok && !refresh.running) AppColors.Live else AppColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Aggiorna guida", Icons.Rounded.Refresh, onClick = { Refresh.runNow(context, epgOnly = true) })
                PillButton("Cambia URL guida", Icons.Rounded.Edit, onClick = { onEditSource(source.id) })
            }
        }
        Text(
            "Canali non abbinati: la guida usa il tvg-id della playlist o, in mancanza, il nome del canale. L'aggiornamento automatico segue l'intervallo scelto in Sorgenti.",
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
    }
}

private val kinds = listOf(ContentKind.LIVE to "Gruppi canali", ContentKind.MOVIE to "Film", ContentKind.SERIES to "Serie TV")

/**
 * Impostazioni › Contenuti nascosti: per ogni tipo, l'elenco dei gruppi con l'interruttore
 * Visibile/Nascosto, più i singoli canali nascosti (si nascondono tenendo premuto OK su un canale).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun HiddenPanel() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val settings = rememberAppSettings()
    val source = settings.activeSource ?: return
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val kind = kinds.getOrNull(tab)?.first
    val groups by produceState<List<GroupEntity>>(emptyList(), source.id, tab) {
        value = if (kind != null) app.db.content().groups(source.id, kind) else emptyList()
    }
    val hiddenChannels by produceState<List<ChannelEntity>>(emptyList(), settings.hiddenChannels) {
        value = settings.hiddenChannels.mapNotNull { app.db.content().channel(it) }.sortedBy { it.sort }
    }
    val first = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    val channelsTab = remember { FocusRequester() }

    // Entrando da sinistra si parte sempre dalle schede in alto.
    Column(Modifier.focusProperties { enter = { first } }.focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Contenuti nascosti", style = MaterialTheme.typography.headlineMedium)
        Text(
            "I gruppi nascosti spariscono da Home, Guida, ricerca e zapping. Per nascondere un singolo canale o una categoria, tieni premuto OK sulla sua card.",
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.focusProperties { down = listFocus }) {
            kinds.forEachIndexed { i, (_, label) ->
                PillButton(if (tab == i) "● $label" else label, null, onClick = { tab = i }, onFocus = { tab = i }, focusRequester = if (i == 0) first else null)
            }
            PillButton(
                (if (tab == kinds.size) "● " else "") + "Canali (${settings.hiddenChannels.size})", null,
                onClick = { tab = kinds.size }, onFocus = { tab = kinds.size }, focusRequester = channelsTab,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.focusRequester(listFocus)) {
            if (kind != null) {
                if (groups.isEmpty()) item { Text("Nessun gruppo in questa sorgente.", color = AppColors.TextTertiary) }
                items(groups, key = { it.name }) { g ->
                    val hidden = settings.isGroupHidden(kind, g.name)
                    ToggleRow(g.name, "${g.count} elementi", hidden) { scope.launch { app.settings.setGroupHidden(kind, g.name, !hidden) } }
                }
            } else {
                if (hiddenChannels.isEmpty()) item { Text("Nessun canale nascosto.", color = AppColors.TextTertiary) }
                items(hiddenChannels, key = { it.id }) { ch ->
                    ToggleRow(ch.name, ch.groupName, true) {
                        // La riga sta per sparire: il fuoco passa prima alla scheda, poi torna nell'elenco se resta qualcosa.
                        val more = hiddenChannels.size > 1
                        runCatching { channelsTab.requestFocus() }
                        scope.launch {
                            app.settings.setChannelHidden(ch.id, false)
                            if (more) { delay(250); runCatching { listFocus.requestFocus() } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, hidden: Boolean, onToggle: () -> Unit) {
    FocusSurface(onClick = onToggle, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp, modifier = Modifier.fillMaxWidth().height(58.dp)) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else if (hidden) AppColors.TextTertiary else AppColors.TextPrimary
        Row(
            Modifier.fillMaxWidth().height(58.dp).background(if (focused) AppColors.FocusFill else Color.White.copy(alpha = 0.05f), AppShapes.Card).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null, tint = if (focused) fg else if (hidden) AppColors.TextTertiary else AppColors.Primary, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f), maxLines = 1)
            }
            Text(if (hidden) "Nascosto" else "Visibile", style = MaterialTheme.typography.labelLarge, color = fg)
        }
    }
}
