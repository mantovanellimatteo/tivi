package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.iptvapp.tv.ui.theme.glassBackdrop
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Palette
import com.iptvapp.tv.ui.theme.Palettes
import com.iptvapp.tv.ui.theme.Sun
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.i18n.Lang
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

/** Scelta del tema: si applica subito a tutta l'app (e alle altre TV con la share). */
@Composable
fun AppearancePanel(showHeader: Boolean = true) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val settings = rememberAppSettings()
    val palette by app.palette.collectAsState()
    val selected = Palettes.idOf(settings.theme)
    val mode = Palettes.modeOf(settings)
    // Anteprime nella versione che si vedrebbe adesso, anche se il tema in uso non è un Material.
    val light = remember(settings, palette) {
        val (lat, lon) = Palettes.place(settings)
        mode == Palettes.MODE_LIGHT || mode == Palettes.MODE_AUTO && Sun.isUp(System.currentTimeMillis(), lat, lon)
    }
    val first = remember { FocusRequester() }
    fun pick(id: String) = scope.launch { app.settings.setTheme(id) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showHeader) {
            Text(tr("Aspetto"), style = MaterialTheme.typography.headlineMedium)
            Text(tr("Lingua"), style = MaterialTheme.typography.titleMedium)
            LanguageChoice()
        }
        Text(tr("Material"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((m, label) in listOf(Palettes.MODE_AUTO to tr("Automatico"), Palettes.MODE_LIGHT to tr("Chiaro"), Palettes.MODE_DARK to tr("Scuro"))) {
                PillButton(label, null, selected = mode == m, onClick = { scope.launch { app.settings.setThemeMode(selected, m) } })
            }
        }
        if (mode == Palettes.MODE_AUTO) {
            val next = remember(settings.weather, light) {
                val (lat, lon) = Palettes.place(settings)
                Sun.nextChange(System.currentTimeMillis(), lat, lon)?.let { SimpleDateFormat("HH:mm", Lang.locale).format(Date(it)) }
            }
            val where = settings.weather?.name?.substringBefore(',') ?: tr("ora stimata dal fuso orario")
            Text(
                when {
                    next == null -> tr("Chiaro di giorno, scuro dal tramonto.")
                    light -> tr("Chiaro di giorno, scuro dal tramonto: oggi alle {0} ({1}).", next, where)
                    else -> tr("Scuro fino all'alba: alle {0} torna chiaro ({1}).", next, where)
                },
                style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
            )
        }
        Palettes.material.forEachIndexed { i, p -> ThemeRow(Palettes.version(p.id, light), p.id == selected, if (i == 0) first else null) { pick(p.id) } }
        Text(tr("Speciali"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Palettes.special.forEach { p -> ThemeRow(p, p.id == selected, null) { pick(p.id) } }
    }
}

@Composable
private fun ThemeRow(p: Palette, checked: Boolean, requester: FocusRequester?, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp, focusRequester = requester, modifier = Modifier.fillMaxWidth().height(76.dp)) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        Row(
            Modifier.fillMaxSize().background(if (focused) AppColors.FocusFill else AppColors.tint(0.05f), AppShapes.Card).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Anteprima: sfondo del tema con una "card" e il colore principale.
            Box(Modifier.size(112.dp, 52.dp).clip(AppShapes.Small).then(if (p.drawn) Modifier.glassBackdrop(p) else Modifier.background(p.background)).border(1.dp, fg.copy(alpha = 0.25f), AppShapes.Small).padding(8.dp)) {
                Box(Modifier.size(44.dp, 36.dp).background(p.surfaceHigh, AppShapes.Small))
                Box(Modifier.align(Alignment.CenterEnd).size(36.dp, 14.dp).background(p.primary, AppShapes.Pill))
                Box(Modifier.align(Alignment.BottomEnd).size(22.dp, 6.dp).background(p.textPrimary.copy(alpha = 0.7f), AppShapes.Pill))
            }
            Column(Modifier.weight(1f)) {
                Text(tr(p.name), style = MaterialTheme.typography.titleMedium, color = fg)
                Text(
                    if (p.glass) tr("Lastre trasparenti, curve ampie e riflessi") else if (p.beam) tr("Da decoder: angoli vivi e bagliori") else if (p.isLight) tr("Tema chiaro") else tr("Tema scuro"),
                    style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f),
                )
            }
            if (checked) Icon(Icons.Rounded.Check, tr("In uso"), tint = if (focused) fg else AppColors.Primary, modifier = Modifier.size(26.dp))
            else Box(Modifier.width(26.dp))
        }
    }
}
