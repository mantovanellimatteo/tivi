package com.iptvapp.tv.ui.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.iptvapp.tv.app
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.ui.components.PillButton

/** Lingua appena cambiata: la schermata ricreata deve riprendere il fuoco da qui. */
private var refocus = false

/** Lingua di TiVì su questa TV. I nomi delle lingue non si traducono: ognuno riconosce la propria. */
@Composable
fun LanguageChoice() {
    val app = LocalContext.current.app
    val activity = LocalActivity.current
    val choice = Lang.choice(app)
    val chosen = remember { FocusRequester() }
    // La schermata si ricrea per cambiare i testi: il fuoco torna sulla lingua appena scelta, non all'inizio.
    LaunchedEffect(Unit) {
        if (!refocus) return@LaunchedEffect
        refocus = false
        repeat(3) { withFrameNanos { } } // dopo il fuoco iniziale della schermata
        runCatching { chosen.requestFocus() }
    }
    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Lang.CHOICES.forEach { c ->
            PillButton(
                when (c) { Lang.IT -> "Italiano"; Lang.EN -> "English"; else -> tr("Come la TV") }, null, selected = c == choice, focusRequester = if (c == choice) chosen else null,
                onClick = { if (c != choice) { app.setLanguage(c); refocus = true; activity?.recreate() } },
            )
        }
    }
}
