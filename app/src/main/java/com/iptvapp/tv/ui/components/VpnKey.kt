package com.iptvapp.tv.ui.components

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.Icon
import com.iptvapp.tv.app
import com.iptvapp.tv.data.vpn.NordVpn
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.LocalPalette
import com.iptvapp.tv.i18n.tr

/** Stato e azione della chiave: piena e gialla = VPN collegata, solo sagoma = no. */
class VpnKeyState(val on: Boolean, val toggle: () -> Unit)

/** null se su questa TV non c'è NordVPN: la chiave non si mostra. */
@Composable
fun rememberVpnKey(): VpnKeyState? {
    val activity = LocalContext.current as? Activity ?: return null
    val nord = activity.app.nord
    var resumed by remember { mutableIntStateOf(0) } // NordVPN può essere installata o tolta nel frattempo
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val installed = remember(resumed) { nord.installed() }
    val on by nord.connected.collectAsState()
    if (!installed) return null
    return remember(on, activity) {
        VpnKeyState(on) {
            val hint = if (on) { if (nord.disconnect(activity)) tr("Per scollegare premi «Disconnetti» in NordVPN") else tr("NordVPN non si apre") }
            else when (nord.launch(activity)) {
                NordVpn.Launch.CONNECT -> null
                NordVpn.Launch.APP -> tr("Premi «Connetti» in NordVPN")
                NordVpn.Launch.MISSING -> tr("NordVPN non si apre")
            }
            hint?.let { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() }
        }
    }
}

internal fun vpnIcon(on: Boolean): ImageVector = if (on) Icons.Rounded.VpnKey else Icons.Outlined.VpnKey
internal fun vpnLabel(on: Boolean) = if (on) tr("VPN attiva") else tr("VPN spenta")

/** Giallo acceso sugli sfondi scuri, più carico dove lo sfondo è chiaro. */
@Composable
internal fun vpnYellow(focused: Boolean): Color {
    val p = LocalPalette.current
    // A fuoco lo sfondo è la capsula: chiara quando la sua scritta è scura.
    val light = if (focused) p.onFocusFill.luminance() < 0.5f else p.isLight
    return if (light) Color(0xFFB87A00) else Color(0xFFFFD02E)
}

/** La chiave per le schermate senza barra in alto (lì è l'ultima voce, vedi [TopNav]). */
@Composable
fun VpnKey(modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null) {
    val key = rememberVpnKey() ?: return
    FocusSurface(onClick = key.toggle, modifier = modifier.size(40.dp), shape = AppShapes.Pill, focusedScale = 1.12f, ringWidth = 0.dp, onFocus = onFocus) { focused ->
        Box(Modifier.size(40.dp).background(if (focused) AppColors.FocusFill else Color.Transparent, AppShapes.Pill), contentAlignment = Alignment.Center) {
            Icon(
                vpnIcon(key.on), vpnLabel(key.on), modifier = Modifier.size(24.dp),
                tint = if (key.on) vpnYellow(focused) else if (focused) AppColors.OnFocusFill else AppColors.TextSecondary,
            )
        }
    }
}
