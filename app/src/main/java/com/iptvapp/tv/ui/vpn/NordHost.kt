package com.iptvapp.tv.ui.vpn

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.vpn.VpnStatus
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes

/** Sopra ogni schermata: avviso mentre si aspetta NordVPN, e scelta se non si è collegata. */
@Composable
fun NordHost() {
    val activity = LocalContext.current as? Activity ?: return
    val nord = activity.app.nord
    val status by nord.status.collectAsState()
    // Chiuso con Indietro: non si ripresenta finché lo stato non cambia.
    var closed by remember(status) { mutableStateOf(false) }

    if (status == VpnStatus.WAITING) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            "Aspetto NordVPN…", style = MaterialTheme.typography.bodyMedium, color = AppColors.TextPrimary,
            modifier = Modifier.background(AppColors.SurfaceHigh, AppShapes.Pill).padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
    if (status == VpnStatus.FAILED && !closed) ActionDialog(
        title = "NordVPN non è attiva",
        subtitle = if (nord.installed()) "Senza VPN canali e film restano fermi. Controlla anche che in NordVPN TiVì non sia fra le app escluse."
        else "Su questa TV non trovo l'app NordVPN. Installala, oppure spegni l'opzione in Impostazioni › VPN.",
        actions = buildList {
            if (nord.installed()) {
                add(DialogAction("Riprova", Icons.Rounded.VpnKey) { nord.launch(activity) })
                add(DialogAction("Apri NordVPN", null) { nord.openApp(activity) })
            }
            add(DialogAction("Continua senza VPN", null) { nord.continueWithout() })
        },
        onDismiss = { closed = true },
    )
}
