package com.iptvapp.tv.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import com.iptvapp.tv.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Motion
import com.iptvapp.tv.ui.theme.Spacing

/**
 * Barra superiore: Cerca · sezioni a pillola · Impostazioni.
 * Spostarsi su una sezione la seleziona (come Google TV); salendo dal contenuto
 * si torna sempre alla sezione attiva.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TopNav(
    sections: List<String>,
    selected: Int,
    tabRequesters: List<FocusRequester>,
    onSelect: (Int) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    contentRequester: FocusRequester,
    onUpdate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // La barra è sovrapposta al contenuto: la ricerca geometrica del focus non sa "scendere"
    // dentro una lista che le sta sotto, quindi il ▼ è esplicito.
    val down = Modifier.focusProperties { this.down = contentRequester }
    Row(
        modifier
            .fillMaxWidth()
            .height(Spacing.TopBarHeight)
            .padding(horizontal = Spacing.ScreenH)
            .focusRestorer(tabRequesters[selected]),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.logo), "TiVì", Modifier.height(34.dp), colorFilter = ColorFilter.tint(AppColors.Primary, BlendMode.Modulate))
        Spacer(Modifier.width(14.dp))
        IconPill(Icons.Rounded.Search, "Cerca", onSearch, modifier = down)
        Spacer(Modifier.width(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            sections.forEachIndexed { i, title ->
                NavTab(title, selected = i == selected, requester = tabRequesters[i], onFocus = { onSelect(i) }, modifier = down)
            }
        }
        Spacer(Modifier.weight(1f))
        if (onUpdate != null) {
            UpdateBadge(onUpdate, down)
            Spacer(Modifier.width(10.dp))
        }
        IconPill(Icons.Rounded.Settings, "Impostazioni", onSettings, modifier = down)
    }
}

@Composable
private fun NavTab(title: String, selected: Boolean, requester: FocusRequester, onFocus: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFocus() }
    val bg by animateColorAsState(
        when {
            focused -> AppColors.FocusFill
            selected -> AppColors.tint(0.14f)
            else -> Color.Transparent
        },
        tween(Motion.Fast), label = "tabBg",
    )
    val fg = when {
        focused -> AppColors.OnFocusFill
        selected -> AppColors.TextPrimary
        else -> AppColors.TextSecondary
    }
    Box(
        modifier
            .focusRequester(requester)
            .background(bg, AppShapes.Pill)
            .clickable(interactionSource = interaction, indication = null, onClick = onFocus)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/** Aggiornamento disponibile: freccia su un tondo del colore brillante del tema. */
@Composable
private fun UpdateBadge(onClick: () -> Unit, modifier: Modifier) {
    FocusSurface(onClick = onClick, modifier = modifier.size(33.dp), shape = AppShapes.Pill, focusedScale = 1.15f, ringWidth = 3.dp) { focused ->
        Box(Modifier.size(33.dp).background(AppColors.Bright, AppShapes.Pill), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ArrowUpward, "Aggiornamento disponibile", tint = AppColors.OnBright, modifier = Modifier.size(20.dp))
        }
    }
}
