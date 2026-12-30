package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.VpnKey
import com.iptvapp.tv.ui.sources.SourcesPanel
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.liquidGlass
import com.iptvapp.tv.ui.theme.Spacing
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.perLang

private data class Category(val title: String, val icon: ImageVector, val description: String)

private val categories by perLang { listOf(
    Category(tr("Sorgenti"), Icons.Rounded.Link, tr("Playlist M3U o server Xtream: URL completo oppure URL base con utente e password.")),
    Category(tr("Guida TV"), Icons.Rounded.CalendarMonth, tr("URL della guida XMLTV e intervallo di aggiornamento automatico.")),
    Category(tr("Canali e gruppi"), Icons.Rounded.VisibilityOff, tr("Nascondi e riordina gruppi e canali, scegli i canali preferiti.")),
    Category(tr("Copertine e trame"), Icons.Rounded.Movie, tr("Chiavi TMDB e OMDb per trame, cast, voti e trailer.")),
    Category(tr("Riproduzione"), Icons.Rounded.PlayCircle, tr("Test della connessione, buffer, lingua audio e sottotitoli predefiniti.")),
    Category(tr("Condivisione"), Icons.Rounded.Sync, tr("Share di rete o Google Drive: impostazioni e punti di visione uguali su tutte le TV.")),
    Category(tr("Aspetto"), Icons.Rounded.Palette, tr("Lingua e colori dell'interfaccia.")),
    Category(tr("Avvio e spegnimento"), Icons.Rounded.PowerSettingsNew, tr("Ultimo canale all'apertura, salvaschermo, meteo e timer di spegnimento.")),
    Category(tr("Informazioni"), Icons.Rounded.Info, tr("Versione dell'app e aggiornamenti.")),
    Category("VPN", Icons.Rounded.VpnKey, tr("Avvia NordVPN quando apri TiVì.")),
    Category(tr("Tutorial"), Icons.Rounded.School, tr("Rivedi la guida a fumetti su come si usa TiVì.")),
) }

/** Impostazioni a due colonne: categorie a sinistra, dettaglio a destra (stile Google TV). */
@Composable
fun SettingsScreen(onAddSource: () -> Unit, onEditSource: (String) -> Unit, onTutorial: (news: Boolean) -> Unit = {}, initialCategory: Int = 0) {
    var current by rememberSaveable { mutableIntStateOf(initialCategory) }
    val first = remember { FocusRequester() }
    // Anche tornando da una schermata aperta da qui (tutorial, sorgente): il fuoco riprende la voce di prima.
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    val glass = com.iptvapp.tv.ui.theme.LocalPalette.current.glass
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .width(340.dp)
                .fillMaxHeight()
                // Vetro: la colonna è una lastra staccata dai bordi dello schermo; le voci restano dove sono.
                .then(
                    if (!glass) Modifier.background(AppColors.Surface)
                    else Modifier.padding(start = 26.dp, top = 10.dp, bottom = 14.dp).background(AppColors.SurfaceHigh, AppShapes.CardLarge).liquidGlass(AppShapes.CardLarge),
                )
                .padding(start = if (glass) Spacing.ScreenH - 26.dp else Spacing.ScreenH, end = 20.dp, top = if (glass) Spacing.ScreenV - 10.dp else Spacing.ScreenV),
        ) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Impostazioni"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                VpnKey() // qui, e non a destra: là scorrono i pannelli
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(categories) { i, c ->
                    SettingsEntry(c, selected = i == current, onFocus = { current = i }, requester = if (i == current) first else null)
                }
            }
        }
        Box(Modifier.padding(start = 40.dp, top = Spacing.ScreenV, end = Spacing.ScreenH)) {
            when (current) {
                0 -> SourcesPanel(onAdd = onAddSource, onEdit = onEditSource)
                1 -> EpgPanel(onEditSource = onEditSource)
                2 -> ChannelsPanel()
                3 -> MetaPanel()
                4 -> PlaybackPanel()
                5 -> SharingPanel()
                6 -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) { AppearancePanel() }
                7 -> StartupPanel()
                8 -> InfoPanel(focusAction = initialCategory == 8)
                9 -> VpnPanel()
                else -> TutorialPanel(onTutorial)
            }
        }
    }
}

@Composable
private fun SettingsEntry(c: Category, selected: Boolean, onFocus: () -> Unit, requester: FocusRequester?) {
    FocusSurface(
        onClick = onFocus, onFocus = onFocus, shape = AppShapes.Card, focusedScale = 1.03f, ringWidth = 0.dp,
        focusRequester = requester, modifier = Modifier.fillMaxWidth().height(52.dp),
    ) { focused ->
        Row(
            Modifier
                .fillMaxSize()
                .background(
                    when {
                        focused -> AppColors.FocusFill
                        selected -> AppColors.tint(0.08f)
                        else -> Color.Transparent
                    },
                    AppShapes.Card,
                )
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
            Icon(c.icon, null, tint = fg, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
            Text(c.title, style = MaterialTheme.typography.titleMedium, color = fg)
        }
    }
}

@Composable
private fun TutorialPanel(onStart: (news: Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Tutorial"), style = MaterialTheme.typography.headlineMedium)
        Text(tr("Una guida a fumetti, scheda per scheda: cambiare canale, recenti e preferiti, guida TV e catchup, film e serie da guardare, gruppi da nascondere o riordinare, registrazioni, telefono e share, aggiornamenti."),
            style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, modifier = Modifier.width(620.dp))
        androidx.compose.foundation.layout.Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            com.iptvapp.tv.ui.components.PillButton(tr("Avvia il tutorial"), Icons.Rounded.School, onClick = { onStart(false) })
            com.iptvapp.tv.ui.components.PillButton(tr("Novità: sezioni e temi"), Icons.Rounded.School, onClick = { onStart(true) })
        }
    }
}
