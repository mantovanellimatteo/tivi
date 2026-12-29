package com.iptvapp.tv.ui.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.iptvapp.tv.app
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.ui.components.PillButton

/** Lingua di TiVì su questa TV. I nomi delle lingue non si traducono: ognuno riconosce la propria. */
@Composable
fun LanguageChoice() {
    val app = LocalContext.current.app
    val activity = LocalActivity.current
    val choice = Lang.choice(app)
    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Lang.CHOICES.forEach { c ->
            PillButton(
                when (c) { Lang.IT -> "Italiano"; Lang.EN -> "English"; else -> tr("Come la TV") }, null, selected = c == choice,
                onClick = { if (c != choice) { app.setLanguage(c); activity?.recreate() } },
            )
        }
    }
}
