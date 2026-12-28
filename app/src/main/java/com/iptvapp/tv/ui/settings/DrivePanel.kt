package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.sync.DriveConfig
import com.iptvapp.tv.data.sync.GoogleAuth
import com.iptvapp.tv.data.sync.SyncManager
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.QrCode
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Google Drive (Impostazioni › Condivisione e procedura iniziale): accesso con codice dal telefono e stato della sincronizzazione. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DrivePanel() {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val config by app.driveConfig.config.collectAsState(initial = null)
    val share by app.shareConfig.config.collectAsState(initial = null)
    val onShare = share?.active == true
    var confirm by remember { mutableStateOf(false) }
    val status by app.sync.driveStatus.collectAsState()
    val main = remember { FocusRequester() }
    // Uscendo dal pannello l'attesa si interrompe: il codice non confermato scade da solo.
    var linking by remember { mutableStateOf<Job?>(null) }
    var code by remember { mutableStateOf<GoogleAuth.DeviceCode?>(null) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val linked = config?.active == true && !onShare

    fun link() {
        message = null
        if (onShare) {
            // Con la share si perdono le registrazioni: si chiede conferma, e mai mentre ne è in corso una.
            if (app.recordings.anyRecording) { message = "C'è una registrazione in corso: fermala o aspetta che finisca" to false; return }
            if (!confirm) { confirm = true; return }
            confirm = false
        }
        linking = scope.launch {
            try {
                val c = app.googleAuth.start()
                code = c
                val token = app.googleAuth.await(c)
                code = null
                val tv = app.shareConfig.current() // stessa identità e stesso nome che questa TV ha sulla share
                if (tv.active) app.sync.syncShare() // le ultime novità delle altre TV: con Drive non arriverebbero più
                app.driveConfig.save(DriveConfig(token, tv.deviceId, tv.deviceName))
                app.shareConfig.update { it.copy(enabled = false) } // Drive prende il posto della share
                app.sync.syncShare() // aggiorna lo stato della share a "non collegata"
                message = "Collegato. Prima sincronizzazione in corso…" to true
                message = app.sync.syncDrive().fold(
                    { "Collegato ✓  Impostazioni e punti di visione ora si sincronizzano." to true },
                    { "Collegato, ma la sincronizzazione non è riuscita: ${it.message}" to false },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (if (e is java.net.UnknownHostException) "Google non raggiungibile: controlla internet" else e.message ?: "Collegamento non riuscito") to false
            } finally {
                code = null; linking = null
            }
        }
    }

    Column(
        Modifier.focusProperties { enter = { main } }.focusGroup().verticalScroll(rememberScrollState()).padding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.CardLarge).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val c = code
            if (c != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                QrCode(c.url, 120.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Inquadra il codice o apri ${c.url.removePrefix("https://www.").removePrefix("https://")}", style = MaterialTheme.typography.titleMedium)
                    Text("Accedi con il tuo account Google e scrivi:", style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
                    Text(c.userCode, style = MaterialTheme.typography.displaySmall, color = AppColors.Primary)
                    Text("In attesa della conferma dal telefono…", style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
                }
            } else if (onShare) {
                Text("Stai già usando la share di rete", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Ti conviene restare così: la share fa tutto quello che fa Drive, più le registrazioni e la copia comune di playlist e guida. Drive inoltre per ora è solo su invito. " +
                        "Se passi a Drive questa TV scollega la share: i file restano lì, ma le registrazioni in programma non partiranno.",
                    style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                )
            } else {
                DriveStatus(linked, config, status)
                if (!linked) Text(
                    "Per ora è su invito: funziona solo con gli account Google invitati, e il collegamento va rifatto ogni 7 giorni.",
                    style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
                )
            }
        }
        Text(
            "TiVì crea sul tuo Drive la cartella «TiVì» e vede solo i file che ha creato. I dati sono cifrati: li leggono solo le TV collegate al tuo account.",
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Un solo pulsante principale che cambia testo e azione: sostituirlo farebbe perdere il fuoco.
            val (label, icon, action) = when {
                linked -> Triple("Sincronizza ora", Icons.Rounded.Sync) {
                    scope.launch { message = app.sync.syncDrive().fold({ "Sincronizzato." to true }, { (it.message ?: "Errore") to false }) }; Unit
                }
                linking != null -> Triple("Annulla", Icons.Rounded.Close) { linking?.cancel(); Unit }
                confirm && onShare -> Triple("Confermi? Scollega la share e passa a Drive", Icons.Rounded.Cloud) { link() }
                onShare -> Triple("Passa a Google Drive", Icons.Rounded.Cloud) { link() }
                else -> Triple("Collega Google Drive", Icons.Rounded.Cloud) { link() }
            }
            PillButton(label, icon, focusRequester = main, onClick = action)
            if (linked) PillButton("Scollega", Icons.Rounded.LinkOff, onClick = {
                scope.launch {
                    main.requestFocus()
                    // L'accesso non si revoca presso Google: lo perderebbero tutte le TV dell'account.
                    app.driveConfig.save(DriveConfig())
                    app.sync.syncDrive() // aggiorna lo stato a "non collegato"
                    message = "Questa TV è scollegata. I file su Drive restano. Per togliere l'accesso a tutte le TV apri myaccount.google.com/connections." to true
                }
            })
        }
        message?.let { (m, ok) -> Text(m, style = MaterialTheme.typography.bodyMedium, color = if (ok) AppColors.TextSecondary else AppColors.Live) }
    }
}

@Composable
private fun DriveStatus(linked: Boolean, config: DriveConfig?, status: SyncManager.Status) {
    val time = remember { SimpleDateFormat("HH:mm", Locale.ITALIAN) }
    val day = remember { SimpleDateFormat("d MMM HH:mm", Locale.ITALIAN) }
    val (title, color) = when {
        !linked -> "Non collegato" to AppColors.TextSecondary
        status.state == SyncManager.State.ERROR -> "Errore: ${status.message}" to AppColors.Live
        status.state == SyncManager.State.SYNCING -> "Sincronizzazione in corso…" to AppColors.TextSecondary
        status.lastSync > 0 -> "Collegato · ultima sincronizzazione alle ${time.format(Date(status.lastSync))}" to AppColors.TextPrimary
        else -> "Collegato" to AppColors.TextPrimary
    }
    Text(title, style = MaterialTheme.typography.titleMedium, color = color)
    if (!linked) return
    Text("Questa TV: ${config?.deviceName}", style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
    status.warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.Live) }
    if (status.devices.isNotEmpty()) Text(
        "Altre TV su Drive: " + status.devices.joinToString { "${it.name} (vista ${day.format(Date(it.lastSeen))})" },
        style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
    )
}
