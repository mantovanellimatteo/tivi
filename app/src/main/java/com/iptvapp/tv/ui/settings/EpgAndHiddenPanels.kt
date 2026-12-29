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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

/** Impostazioni › Guida TV: da dove arriva, com'è andato l'ultimo aggiornamento, aggiorna ora. */
@Composable
fun EpgPanel(onEditSource: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val settings = rememberAppSettings()
    val source = settings.activeSource
    if (source == null) {
        Text(tr("Aggiungi prima una sorgente."), style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary)
        return
    }
    val url by produceState<String?>(null, source) { value = app.epgUrlFor(source) }
    val state by remember(source.id) { app.epgDb.epg().observeState(source.id) }.collectAsState(initial = null)
    val refresh by Refresh.observe(context).collectAsState(initial = RefreshStatus(false, null))
    val fmt = remember { SimpleDateFormat(tr("d MMM 'alle' HH:mm"), Lang.locale) }
    val scope = rememberCoroutineScope()

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Guida TV"), style = MaterialTheme.typography.headlineMedium)
        Text(
            tr("La guida (XMLTV) arriva dalla playlist o dal server. Se non c'è, o vuoi usarne un'altra, indica il suo URL nella sorgente."),
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        )
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.CardLarge).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(source.name, style = MaterialTheme.typography.titleLarge)
            Text(
                when {
                    url == null -> tr("Nessuna guida indicata dalla playlist")
                    source.epgUrl.isNotBlank() -> tr("URL scelto da te: {0}", url!!.substringBefore('?'))
                    else -> tr("Dalla playlist: {0}", url!!.substringBefore('?'))
                },
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val st = state
            Text(
                when {
                    refresh.running -> refresh.message ?: tr("Aggiornamento in corso…")
                    st == null -> tr("Mai scaricata")
                    !st.ok -> tr("Errore: {0}", st.message)
                    else -> tr("Aggiornata il {0} · {1} programmi · {2} canali su {3} abbinati", fmt.format(Date(st.lastRefresh)), st.programmes, st.matched, st.total)
                },
                style = MaterialTheme.typography.bodyMedium, color = if (st != null && !st.ok && !refresh.running) AppColors.Live else AppColors.TextSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(tr("Aggiorna guida"), Icons.Rounded.Refresh, onClick = { Refresh.runNow(context, epgOnly = true, manual = true) })
                PillButton(tr("Cambia URL guida"), Icons.Rounded.Edit, onClick = { onEditSource(source.id) })
            }
        }
        Text(
            tr("Canali non abbinati: la guida usa il tvg-id della playlist o, in mancanza, il nome del canale. L'aggiornamento automatico segue l'intervallo scelto in Sorgenti."),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
        Spacer(Modifier.height(6.dp))
        SwitchRow(
            tr("Anteprima in diretta"), tr("Nella guida, un riquadro in alto a destra mostra il canale su cui ti fermi. Spegnila se la TV rallenta. Vale solo per questa TV."),
            settings.guidePreview, null,
        ) { scope.launch { app.settings.setGuidePreview(!settings.guidePreview) } }
        if (settings.guidePreview) SwitchRow(
            tr("Audio dell'anteprima"), tr("Si sente il canale su cui ti fermi nella guida"),
            settings.guidePreviewAudio, null,
        ) { scope.launch { app.settings.setGuidePreviewAudio(!settings.guidePreviewAudio) } }
    }
}
