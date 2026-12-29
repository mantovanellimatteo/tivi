package com.iptvapp.tv.ui.settings

import android.app.Activity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.app
import com.iptvapp.tv.data.vpn.NordVpn
import com.iptvapp.tv.data.vpn.VpnStatus
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.theme.AppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

/** Impostazioni › VPN: avvio di NordVPN all'apertura e verifica. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VpnPanel() {
    val context = LocalContext.current
    val app = context.app
    val nord = app.nord
    val scope = rememberCoroutineScope()
    val status by nord.status.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }

    fun connect() {
        val a = context as? Activity ?: return
        message = when (nord.launch(a)) {
            NordVpn.Launch.CONNECT -> null
            NordVpn.Launch.APP -> tr("Questa versione di NordVPN non si lascia avviare da TiVì: premi tu «Connetti», oppure accendi la connessione automatica nelle sue impostazioni.")
            NordVpn.Launch.MISSING -> tr("Su questa TV non trovo l'app NordVPN.")
        }
    }

    Column(Modifier.focusProperties { enter = { first } }.focusGroup().verticalScroll(rememberScrollState()).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("VPN", style = MaterialTheme.typography.headlineMedium)
        SwitchRow(tr("Avvia NordVPN all'apertura"), tr("Canali e film aspettano che la VPN sia attiva"), status != VpnStatus.OFF, first) {
            message = null
            when {
                status != VpnStatus.OFF -> nord.setEnabled(false)
                !nord.installed() -> message = tr("Prima installa l'app NordVPN su questa TV e accedi al tuo account.")
                else -> { nord.setEnabled(true); if (nord.status.value != VpnStatus.ON) connect() }
            }
        }
        if (status != VpnStatus.OFF) Text(
            when (status) {
                VpnStatus.ON -> tr("VPN attiva")
                VpnStatus.WAITING -> tr("Aspetto NordVPN…")
                VpnStatus.BYPASS -> tr("VPN non attiva: stai continuando senza, fino alla prossima apertura")
                else -> tr("VPN non attiva: canali e film sono fermi")
            },
            style = MaterialTheme.typography.titleMedium,
            color = when (status) { VpnStatus.ON -> AppColors.Primary; VpnStatus.FAILED -> AppColors.Live; else -> AppColors.TextSecondary },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Verifica"), Icons.Rounded.NetworkCheck, onClick = { message = tr("Verifico…"); scope.launch { message = whereAmI(app) } })
            PillButton(tr("Collega ora"), Icons.Rounded.VpnKey, onClick = { connect() })
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Section(tr("Solo per TiVì"), tr("NordVPN vale per tutta la TV. Per lasciare fuori le altre app, in NordVPN apri Impostazioni › Split tunneling e scegli quelle da escludere (TiVì no)."))
        Section(tr("Quando esci"), tr("La VPN resta accesa: la spegni con la chiave in alto, che apre NordVPN. Se è spenta, le registrazioni e gli aggiornamenti programmati non partono."))
    }
}

/** Indirizzo e paese con cui l'app si presenta su Internet adesso. */
private suspend fun whereAmI(app: IptvApp): String = withContext(Dispatchers.IO) {
    runCatching {
        app.http.newCall(Request.Builder().url("https://www.cloudflare.com/cdn-cgi/trace").build()).execute().use { r ->
            val v = r.body.string().lines().associate { it.substringBefore('=') to it.substringAfter('=', "") }
            tr("Su Internet TiVì risulta in: {0} ({1})", Locale("", v["loc"].orEmpty()).getDisplayCountry(Lang.locale), v["ip"])
        }
    }.getOrElse { tr("Verifica non riuscita: {0}", it.message ?: tr("nessuna risposta")) }
}
