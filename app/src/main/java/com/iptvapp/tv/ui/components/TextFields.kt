package com.iptvapp.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.android.awaitFrame
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.password
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes

/**
 * Campo di testo per TV. Col telecomando ci si passa sopra senza aprire la tastiera (le frecce
 * restano libere di spostarsi fra i campi); OK la apre, Indietro / su / giù / "Avanti" la chiudono.
 */
@Composable
fun TvTextField(
    label: String,
    state: TextFieldState,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    secure: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    focusRequester: FocusRequester? = null,
    /** Entra subito in scrittura (e apre la tastiera) appena il campo compare. */
    startEditing: Boolean = false,
    /** Tasto di invio della tastiera: se c'è, la tastiera mostra "Cerca" e lo chiama prima di chiudersi. */
    onSearch: (() -> Unit)? = null,
) {
    val outer = focusRequester ?: remember { FocusRequester() }
    val inner = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var editing by remember { mutableStateOf(startEditing) }
    val innerHadFocus = remember { booleanArrayOf(false) } // non è stato: non deve ridisegnare
    val outerInteraction = remember { MutableInteractionSource() }
    val innerInteraction = remember { MutableInteractionSource() }
    val outerFocused by outerInteraction.collectIsFocusedAsState()
    val innerFocused by innerInteraction.collectIsFocusedAsState()
    val focused = outerFocused || innerFocused
    LaunchedEffect(editing) { if (editing) { awaitFrame(); runCatching { inner.requestFocus() } } }
    fun stopEditing(move: FocusDirection? = null) {
        editing = false
        runCatching { outer.requestFocus() }
        if (move != null) focusManager.moveFocus(move)
    }

    val boxModifier = Modifier
        .fillMaxWidth()
        .focusRequester(outer)
        .onPreviewKeyEvent { e ->
            if (!editing || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.Back -> { stopEditing(); true }
                Key.DirectionDown -> { stopEditing(FocusDirection.Down); true }
                Key.DirectionUp -> { stopEditing(FocusDirection.Up); true }
                else -> false
            }
        }
        .clickable(interactionSource = outerInteraction, indication = null) { editing = true }
        .background(if (focused) AppColors.SurfaceHighest else AppColors.SurfaceHigh, AppShapes.Card)
        .border(2.dp, if (focused) AppColors.FocusRing else Color.Transparent, AppShapes.Card)
        .padding(horizontal = 18.dp, vertical = 12.dp)
    val fieldModifier = Modifier
        .fillMaxWidth()
        .focusRequester(inner)
        .focusProperties { canFocus = editing }
        .onFocusChanged {
            // Il primo avviso arriva prima che il campo abbia mai avuto il fuoco: con [startEditing]
            // chiuderebbe subito la scrittura. Si esce solo perdendo un fuoco già avuto.
            if (it.isFocused) innerHadFocus[0] = true
            else if (editing && innerHadFocus[0] && !it.hasFocus) { editing = false; innerHadFocus[0] = false }
        }
    val style = MaterialTheme.typography.titleMedium.copy(color = AppColors.TextPrimary)
    val keyboard = KeyboardOptions(keyboardType = if (secure) KeyboardType.Password else keyboardType, imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Next, autoCorrectEnabled = false)
    val onAction = KeyboardActionHandler { onSearch?.invoke(); stopEditing(FocusDirection.Down) }
    val decorator: @Composable (@Composable () -> Unit) -> Unit = { innerField ->
        Box {
            if (state.text.isEmpty() && placeholder.isNotEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.titleMedium, color = AppColors.TextTertiary, maxLines = 1)
            }
            innerField()
        }
    }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (focused) AppColors.TextPrimary else AppColors.TextSecondary)
        Spacer(Modifier.height(6.dp))
        Box(boxModifier) {
            if (secure) {
                // Il testo della password non va esposto ai servizi di accessibilità (lo leggerebbero in chiaro):
                // resta solo "campo password" con la sua etichetta. La tastiera scrive comunque nel campo.
                Box(Modifier.clearAndSetSemantics { password(); contentDescription = label }) {
                    BasicSecureTextField(
                        state = state, modifier = fieldModifier, textStyle = style, interactionSource = innerInteraction,
                        cursorBrush = SolidColor(AppColors.Primary), keyboardOptions = keyboard, onKeyboardAction = onAction,
                        textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                        decorator = { decorator(it) },
                    )
                }
            } else {
                BasicTextField(
                    state = state, modifier = fieldModifier, textStyle = style, interactionSource = innerInteraction,
                    cursorBrush = SolidColor(AppColors.Primary), keyboardOptions = keyboard, onKeyboardAction = onAction,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    decorator = { decorator(it) },
                )
            }
        }
    }
}
