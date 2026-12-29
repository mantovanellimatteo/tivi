package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.app
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.i18n.tr

/** Google Drive c'è solo nelle versioni con l'identità dell'app presso Google. */
val DRIVE_AVAILABLE = BuildConfig.GOOGLE_CLIENT_ID.isNotBlank() && BuildConfig.GOOGLE_CLIENT_SECRET.isNotBlank()

/** Impostazioni › Condivisione: le TV si allineano con la share di rete oppure con Google Drive, mai tutti e due. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SharingPanel() {
    if (!DRIVE_AVAILABLE) { SharePanel(); return }
    val app = LocalContext.current.app
    val drive by app.driveConfig.config.collectAsState(initial = null)
    val share by app.shareConfig.config.collectAsState(initial = null)
    if (drive == null || share == null) return // si apre già sulla scheda giusta, senza cambiarla sotto gli occhi
    var driveTab by rememberSaveable { mutableStateOf(drive?.active == true && share?.active != true) }
    val pill = remember { FocusRequester() }
    Column(Modifier.focusProperties { enter = { pill } }.focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Condivisione"), style = MaterialTheme.typography.headlineMedium)
        SharingChoice(driveTab, pill) { driveTab = it }
        Text(
            if (driveTab) tr("Per chi non ha un NAS: tiene allineati impostazioni, playlist, preferiti e punti di visione fra le TV collegate allo stesso account Google. Non permette le registrazioni.")
            else tr("Una cartella sul NAS o su un computer di casa: tiene allineate le TV e raccoglie le registrazioni. Se ce l'hai, è la scelta migliore."),
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        )
        if (driveTab) DrivePanel() else SharePanel(showHeader = false, showOthers = true)
    }
}

/** Le due pillole: quella scelta resta colorata. Cambiare scheda non collega né scollega nulla. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SharingChoice(driveTab: Boolean, selected: FocusRequester = remember { FocusRequester() }, onChange: (drive: Boolean) -> Unit) {
    // Arrivando da sotto o da sopra il fuoco va sulla scheda aperta, non su quella più vicina.
    Row(Modifier.focusProperties { enter = { selected } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton(tr("Share di rete"), Icons.Rounded.Folder, onClick = { onChange(false) }, selected = !driveTab, focusRequester = selected.takeIf { !driveTab })
        PillButton("Google Drive", Icons.Rounded.Cloud, onClick = { onChange(true) }, selected = driveTab, focusRequester = selected.takeIf { driveTab })
    }
}
