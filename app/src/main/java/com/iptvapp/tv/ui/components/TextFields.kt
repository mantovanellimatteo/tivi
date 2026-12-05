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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes

/** Campo di testo per TV: anello di focus evidente, OK apre la tastiera di sistema. */
@Composable
fun TvTextField(
    label: String,
    state: TextFieldState,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    secure: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fieldModifier = Modifier
        .fillMaxWidth()
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .background(if (focused) AppColors.SurfaceHighest else AppColors.SurfaceHigh, AppShapes.Card)
        .border(2.dp, if (focused) AppColors.FocusRing else Color.Transparent, AppShapes.Card)
        .padding(horizontal = 18.dp, vertical = 12.dp)
    val style = MaterialTheme.typography.titleMedium.copy(color = AppColors.TextPrimary)
    val keyboard = KeyboardOptions(keyboardType = if (secure) KeyboardType.Password else keyboardType, imeAction = ImeAction.Next, autoCorrectEnabled = false)
    val decorator: @Composable (@Composable () -> Unit) -> Unit = { inner ->
        Box {
            if (state.text.isEmpty() && placeholder.isNotEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.titleMedium, color = AppColors.TextTertiary, maxLines = 1)
            }
            inner()
        }
    }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (focused) AppColors.TextPrimary else AppColors.TextSecondary)
        Spacer(Modifier.height(6.dp))
        if (secure) {
            BasicSecureTextField(
                state = state, modifier = fieldModifier, textStyle = style, interactionSource = interaction,
                cursorBrush = SolidColor(AppColors.Primary), keyboardOptions = keyboard,
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                decorator = { decorator(it) },
            )
        } else {
            BasicTextField(
                state = state, modifier = fieldModifier, textStyle = style, interactionSource = interaction,
                cursorBrush = SolidColor(AppColors.Primary), keyboardOptions = keyboard,
                lineLimits = TextFieldLineLimits.SingleLine,
                decorator = { decorator(it) },
            )
        }
    }
}
