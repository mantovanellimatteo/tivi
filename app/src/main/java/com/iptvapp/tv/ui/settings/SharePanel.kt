package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.sync.DriveConfig
import com.iptvapp.tv.data.sync.ShareConfig
import com.iptvapp.tv.data.sync.ShareLocation
import com.iptvapp.tv.data.sync.SmbStore
import com.iptvapp.tv.data.sync.SyncManager
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.QrCode
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.sources.PhoneInputServer
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Dopo quanti giorni senza farsi vive le altre TV vengono dimenticate. */
private val FORGET_CHOICES = listOf(15, 30, 60, 120)

private const val PHONE_FIELDS = """
<label>Percorso della cartella</label><input name="path" autocapitalize="off" autocomplete="off" placeholder="smb://nas/condivisa/IPTV">
<label>Utente (vuoto = ospite)</label><input name="username" autocapitalize="off" autocomplete="off">
<label>Password</label><input name="password" type="password">
"""

/** Share di rete (Impostazioni › Condivisione e procedura iniziale): percorso e credenziali (solo su questa TV), prova e stato della sincronizzazione. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SharePanel(showHeader: Boolean = true, showOthers: Boolean = showHeader) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val path = rememberTextFieldState()
    val user = rememberTextFieldState()
    val pass = rememberTextFieldState()
    val firstField = remember { FocusRequester() }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val config by app.shareConfig.config.collectAsState(initial = null)
    val drive by app.driveConfig.config.collectAsState(initial = null)
    val status by app.sync.status.collectAsState()
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.ITALIAN) }
    val dayFmt = remember { SimpleDateFormat("d MMM HH:mm", Locale.ITALIAN) }

    LaunchedEffect(Unit) {
        val c = app.shareConfig.current()
        path.setTextAndPlaceCursorAtEnd(c.path)
        user.setTextAndPlaceCursorAtEnd(c.username)
        pass.setTextAndPlaceCursorAtEnd(c.password)
    }

    fun save() = scope.launch {
        val p = path.text.toString().trim()
        val loc = ShareLocation.parse(p)
        if (loc == null) { message = "Percorso non valido: scrivi ad esempio smb://nas/condivisa/IPTV" to false; return@launch }
        message = "Provo a collegarmi a $loc…" to true
        val candidate = app.shareConfig.current().copy(path = p, username = user.text.toString().trim(), password = pass.text.toString(), enabled = true)
        // Prova: crea la cartella, scrive e cancella un file, così si scoprono subito permessi mancanti.
        val test = runCatching { SmbStore(candidate).use { ensure("sync"); write("sync/.prova", "ok".encodeToByteArray()); delete("sync/.prova") } }
        if (test.isFailure) {
            message = "Non riesco a usare la share: ${test.exceptionOrNull()?.message}" to false
            return@launch
        }
        app.sync.syncDrive() // passando da Drive: prima si prendono le ultime novità delle altre TV
        app.shareConfig.update { candidate }
        app.driveConfig.save(DriveConfig()) // la share prende il posto di Google Drive
        val r = app.sync.syncShare()
        message = if (r.isSuccess) "Collegata ✓  Impostazioni e punti di visione ora si sincronizzano." to true
        else "Collegata, ma la sincronizzazione non è riuscita: ${r.exceptionOrNull()?.message}" to false
    }

    val phone = remember {
        PhoneInputServer(title = "Share di rete", fieldsHtml = PHONE_FIELDS, sentMessage = "Dati inviati: la TV prova a collegarsi.") { form ->
            scope.launch {
                form["path"]?.trim()?.takeIf { it.isNotEmpty() }?.let(path::setTextAndPlaceCursorAtEnd)
                form["username"]?.let { user.setTextAndPlaceCursorAtEnd(it.trim()) }
                form["password"]?.let(pass::setTextAndPlaceCursorAtEnd)
                save()
            }
        }
    }
    var phoneAddress by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        phone.start()
        phoneAddress = phone.address
        onDispose { phone.stop() }
    }

    Column(
        Modifier.focusProperties { enter = { firstField } }.focusGroup().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showHeader) {
            Text("Share di rete", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Una cartella sul NAS o su un computer di casa. Lì l'app salva impostazioni e punti di visione, " +
                    "così tutte le TV di casa restano allineate.",
                style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
            )
        }
        StatusCard(config, status, fmt, dayFmt, onDrive = drive?.active == true)
        if (drive?.active == true && config?.active != true) Text(
            "Ora questa TV usa Google Drive. Collegando la share, Drive si scollega e si attivano le registrazioni.",
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
        )
        phoneAddress?.let {
            Row(
                Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.Card).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QrCode(it, 104.dp)
                Spacer(Modifier.width(18.dp))
                Column {
                    Text("Più comodo dal telefono", style = MaterialTheme.typography.titleMedium)
                    Text("Inquadra il codice oppure apri $it e scrivi lì percorso e credenziali.", style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
                }
            }
        }
        TvTextField("Percorso della cartella", path, placeholder = "smb://nas/condivisa/IPTV", keyboardType = KeyboardType.Uri, focusRequester = firstField)
        TvTextField("Utente (vuoto = ospite)", user, placeholder = "Es. utente oppure DOMINIO\\utente")
        TvTextField("Password", pass, secure = true)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Salva e collega", Icons.Rounded.Check, onClick = { save() })
            if (config?.enabled == true) {
                PillButton("Sincronizza ora", Icons.Rounded.Sync, onClick = {
                    scope.launch {
                        val r = app.sync.syncShare()
                        message = if (r.isSuccess) "Sincronizzato." to true else (r.exceptionOrNull()?.message ?: "Errore") to false
                    }
                })
                PillButton("Scollega", Icons.Rounded.LinkOff, onClick = {
                    scope.launch {
                        app.shareConfig.update { it.copy(enabled = false) }
                        app.sync.syncShare() // aggiorna lo stato a "non collegata"
                        message = "Share scollegata: i file sulla share restano, questa TV smette di usarli." to true
                    }
                })
            }
        }
        message?.let { (m, ok) -> Text(m, style = MaterialTheme.typography.bodyMedium, color = if (ok) AppColors.TextSecondary else AppColors.Live) }
        if (showOthers && config?.active == true) OtherTvs(status) { message = it }
    }
}

/** Le altre TV sulla share: si dimenticano da sole dopo un po' che non si collegano, oppure subito. */
@Composable
private fun OtherTvs(status: SyncManager.Status, onMessage: (Pair<String, Boolean>) -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val days = rememberAppSettings().forgetDays
    var confirm by remember { mutableStateOf(false) }
    // Dopo "Dimentica ora" il pulsante sparisce: il fuoco passa qui invece di uscire dal pannello.
    val daysFocus = remember { FocusRequester() }
    Text("Altre TV", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Ogni TV lascia sulla share i propri file. Quelle che non si collegano da $days giorni vengono dimenticate " +
            "e i loro file cancellati. Una TV dimenticata ma ancora in uso ricompare alla sua prossima sincronizzazione, senza perdere nulla.",
        style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("Dimentica dopo $days giorni", Icons.Rounded.Schedule, focusRequester = daysFocus, onClick = {
            val i = FORGET_CHOICES.indexOf(days)
            scope.launch { app.settings.setForgetDays(FORGET_CHOICES[(i + 1) % FORGET_CHOICES.size]) }
        })
        if (status.devices.isNotEmpty()) {
            val n = status.devices.size
            PillButton(
                if (confirm) "Confermi? Dimentica ${if (n == 1) "1 TV" else "$n TV"}" else "Dimentica ora le altre TV",
                Icons.Rounded.DeleteSweep,
                onClick = {
                    if (!confirm) { confirm = true; return@PillButton }
                    confirm = false
                    scope.launch {
                        daysFocus.requestFocus()
                        val r = app.sync.forgetOthers()
                        onMessage(
                            r.fold(
                                { k -> (if (k == 1) "Dimenticata 1 TV." else "Dimenticate $k TV.") + " Quelle ancora in uso ricompariranno da sole." to true },
                                { e -> "Non riesco a cancellare i file: ${e.message}" to false },
                            )
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun StatusCard(config: ShareConfig?, status: SyncManager.Status, fmt: SimpleDateFormat, dayFmt: SimpleDateFormat, onDrive: Boolean) {
    val c = config ?: return
    Column(Modifier.fillMaxWidth().background(AppColors.Surface, AppShapes.CardLarge).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val (title, color) = when {
            !c.active && onDrive -> "Share non collegata" to AppColors.TextSecondary
            !c.active -> "Non collegata: tutto resta solo su questa TV" to AppColors.TextSecondary
            status.state == SyncManager.State.ERROR -> "Errore: ${status.message}" to AppColors.Live
            status.state == SyncManager.State.SYNCING -> "Sincronizzazione in corso…" to AppColors.TextSecondary
            status.lastSync > 0 -> "Collegata · ultima sincronizzazione alle ${fmt.format(Date(status.lastSync))}" to AppColors.TextPrimary
            else -> "Collegata" to AppColors.TextPrimary
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = color)
        if (c.active) Text(c.location.toString(), style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
        Text("Questa TV: ${c.deviceName}", style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary)
        status.warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.Live) }
        if (status.devices.isNotEmpty()) {
            Text(
                "Altre TV sulla share: " + status.devices.joinToString { "${it.name} (vista ${dayFmt.format(Date(it.lastSeen))})" },
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
            )
        }
    }
}
