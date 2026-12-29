package com.iptvapp.tv.ui.components

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.AppColors
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

/** Novità della versione installata. Il fuoco resta sul pulsante e ▲ ▼ scorrono il testo. */
@Composable
fun WhatsNewDialog(version: String, notes: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val button = remember { FocusRequester() }
        LaunchedEffect(Unit) { awaitFrame(); runCatching { button.requestFocus() } }
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        val step = with(LocalDensity.current) { 110.dp.toPx() }
        Column(
            Modifier
                .onPreviewKeyEvent { e ->
                    val d = when (e.key) { Key.DirectionDown -> step; Key.DirectionUp -> -step; else -> return@onPreviewKeyEvent false }
                    if (e.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(d) }
                    true
                }
                .width(660.dp).then(dialogPanel()).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(tr("Novità della versione {0}", version), style = MaterialTheme.typography.headlineSmall)
            Text(notes, style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary, modifier = Modifier.heightIn(max = 300.dp).verticalScroll(scroll))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(tr("Ho capito"), Icons.Rounded.Check, onClick = onClose, focusRequester = button)
                if (scroll.maxValue > 0) Text(tr("▲ ▼ per scorrere"), style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
            }
        }
    }
}
