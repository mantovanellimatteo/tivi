package com.iptvapp.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.liquidGlass

/** Pulsante a pillola: a riposo traslucido, a fuoco pieno chiaro (stile Apple TV). */
@Composable
fun PillButton(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusKey: String? = null,
    focusRequester: FocusRequester? = null,
    onFocus: (() -> Unit)? = null,
    /** Voce scelta in un gruppo (stagione, giorno, scheda): resta colorata anche senza fuoco. */
    selected: Boolean = false,
    /** Sopra un'immagine: col tema di vetro è una lastra trasparente. */
    onMedia: Boolean = false,
    /** Largo quanto il contenitore, scritta al centro (menu). */
    fill: Boolean = false,
) {
    val glass = onMedia && com.iptvapp.tv.ui.theme.LocalPalette.current.glass
    FocusSurface(
        onClick = onClick,
        onFocus = onFocus,
        modifier = modifier.height(44.dp),
        shape = AppShapes.Pill,
        focusedScale = 1.06f,
        ringWidth = 0.dp,
        focusKey = focusKey,
        focusRequester = focusRequester,
    ) { focused ->
        val fg = when { focused -> AppColors.OnFocusFill; selected -> AppColors.OnSelectedFill; else -> AppColors.TextPrimary }
        Row(
            Modifier
                .then(if (fill) Modifier.fillMaxWidth() else Modifier)
                .background(when { focused -> AppColors.FocusFill; glass -> Color(0x47FFFFFF); selected -> AppColors.SelectedFill; else -> AppColors.tint(0.14f) }, AppShapes.Pill)
                .then(if (glass && !focused) Modifier.liquidGlass(AppShapes.Pill) else Modifier)
                .padding(horizontal = 22.dp)
                .height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (fill) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(22.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
        }
    }
}

/** Pulsante tondo solo icona (barra superiore, azioni secondarie). */
@Composable
fun IconPill(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, focusRequester: FocusRequester? = null) {
    FocusSurface(
        onClick = onClick,
        modifier = modifier.size(44.dp),
        shape = AppShapes.Pill,
        focusedScale = 1.1f,
        ringWidth = 0.dp,
        focusRequester = focusRequester,
    ) { focused ->
        Box(
            Modifier.size(44.dp).background(if (focused) AppColors.FocusFill else Color.Transparent, AppShapes.Pill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription, tint = if (focused) AppColors.OnFocusFill else AppColors.TextSecondary, modifier = Modifier.size(24.dp))
        }
    }
}
