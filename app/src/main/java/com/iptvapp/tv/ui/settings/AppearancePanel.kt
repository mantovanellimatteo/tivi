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
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

/** Scelta della combinazione di colori: si applica subito a tutta l'app (e alle altre TV con la share). */
@Composable
fun AppearancePanel(showHeader: Boolean = true) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val selected = Palettes.byId(rememberAppSettings().theme)
    val first = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showHeader) Text(tr("Aspetto"), style = MaterialTheme.typography.headlineMedium)
        if (showHeader) {
            Text(tr("Lingua"), style = MaterialTheme.typography.titleMedium)
            LanguageChoice()
            Text(tr("Colori"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        }
        if (showHeader) Text(tr("Combinazione di colori dell'interfaccia. Il video resta sempre su fondo nero."), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Palettes.all.forEachIndexed { i, p ->
                ThemeRow(p, p.id == selected.id, if (i == 0) first else null) { scope.launch { app.settings.setTheme(p.id) } }
            }
        }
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
            Box(Modifier.size(112.dp, 52.dp).clip(AppShapes.Small).then(if (p.glass || p.festive) Modifier.glassBackdrop(p) else Modifier.background(p.background)).border(1.dp, fg.copy(alpha = 0.25f), AppShapes.Small).padding(8.dp)) {
                Box(Modifier.size(44.dp, 36.dp).background(p.surfaceHigh, AppShapes.Small))
                Box(Modifier.align(Alignment.CenterEnd).size(36.dp, 14.dp).background(p.primary, AppShapes.Pill))
                Box(Modifier.align(Alignment.BottomEnd).size(22.dp, 6.dp).background(p.textPrimary.copy(alpha = 0.7f), AppShapes.Pill))
            }
            Column(Modifier.weight(1f)) {
                Text(tr(p.name), style = MaterialTheme.typography.titleMedium, color = fg)
                Text(if (p.festive) tr("Verde, rosso e oro, con la neve") else if (p.glass) tr("Effetto vetro, scuro") else if (p.isLight) tr("Tema chiaro") else tr("Tema scuro"), style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f))
            }
            if (checked) Icon(Icons.Rounded.Check, tr("In uso"), tint = if (focused) fg else AppColors.Primary, modifier = Modifier.size(26.dp))
            else Box(Modifier.width(26.dp))
        }
    }
}
