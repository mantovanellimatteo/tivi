package com.iptvapp.tv.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.iptvapp.tv.ui.theme.LocalPalette
import com.iptvapp.tv.ui.theme.liquidGlass
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.settings.AppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.android.awaitFrame

class DialogAction(val label: String, val icon: ImageVector?, val onClick: () -> Unit)

/** Piccolo menu di azioni (es. tenendo premuto OK su una card). Il fuoco resta dentro il dialogo. */
@Composable
fun ActionDialog(title: String, subtitle: String?, actions: List<DialogAction>, onDismiss: () -> Unit, focusIndex: Int = 0) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { awaitFrame(); runCatching { first.requestFocus() } }
        // Aperto tenendo premuto OK: le ripetizioni e il rilascio di quel tasto non devono premere il primo
        // pulsante. OK vale solo dopo una pressione nuova, iniziata con il menu già aperto.
        var okArmed by remember { mutableStateOf(false) }
        val panel = dialogPanel()
        Column(
            Modifier
                .onPreviewKeyEvent { ev ->
                    if (ev.key != Key.DirectionCenter && ev.key != Key.Enter && ev.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) okArmed = true
                    !okArmed
                }
                .width(520.dp).then(panel).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            // Elenco scorrevole: serve anche per scegliere fra molti gruppi.
            LazyColumn(Modifier.heightIn(max = 380.dp), state = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 2).coerceAtLeast(0)), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)) {
                itemsIndexed(actions) { i, a ->
                    PillButton(a.label, a.icon, onClick = { a.onClick(); onDismiss() }, focusRequester = if (i == focusIndex) first else null, fill = LocalPalette.current.glass)
                }
            }
        }
    }
}

/** Sfondo comune dei dialoghi. Va chiamato dentro il [Dialog]: col tema Vetro ne sfoca la finestra. */
@Composable
internal fun dialogPanel(): Modifier {
    val glass = LocalPalette.current.glass
    val blur = rememberDialogBlur(glass)
    return when {
        LocalPalette.current.beam -> Modifier.background(AppColors.SurfaceHigh, AppShapes.CardLarge).border(1.dp, Color(0xFF79AEFF), AppShapes.CardLarge)
        !glass -> Modifier.background(AppColors.SurfaceHigh, AppShapes.CardLarge)
        // Vetro: grigio trasparente sopra la schermata sfocata, quasi pieno dove la sfocatura non c'è.
        else -> Modifier.background(if (blur) Color(0x992C2C2E) else Color(0xF528282B), AppShapes.CardLarge)
            .liquidGlass(AppShapes.CardLarge)
    }
}

/** Impostazioni correnti (la prima lettura è immediata: DataStore le tiene in memoria). */
@Composable
fun rememberAppSettings(): AppSettings {
    val app = LocalContext.current.app
    return app.settingsState.collectAsState().value
}

/**
 * Tema vetro: sfoca la schermata dietro il menu con la sfocatura del sistema (Android 12+, se il
 * dispositivo la offre). È un'immagine ferma composta dal sistema: non pesa sull'app.
 */
@Composable
private fun rememberDialogBlur(glass: Boolean): Boolean {
    val view = LocalView.current
    return remember(glass) {
        if (!glass || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@remember false
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@remember false
        val wm = view.context.getSystemService(WindowManager::class.java)
        if (wm?.isCrossWindowBlurEnabled != true) return@remember false
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply { blurBehindRadius = 56 }
        window.setDimAmount(0.3f)
        true
    }
}
