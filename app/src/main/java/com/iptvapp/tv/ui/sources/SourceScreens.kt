package com.iptvapp.tv.ui.sources

import com.iptvapp.tv.ui.components.QrCode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.settings.Source
import com.iptvapp.tv.data.settings.SourceKind
import com.iptvapp.tv.data.source.SourceUrls
import com.iptvapp.tv.data.work.Refresh
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Prima apertura senza sorgenti. */
@Composable
fun WelcomeScreen(onAdd: () -> Unit, onShare: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); focus.requestFocus() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
        Column(Modifier.padding(start = 96.dp).width(560.dp)) {
            Icon(Icons.Rounded.Tv, null, tint = AppColors.Primary, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(20.dp))
            Text("Benvenuto", style = MaterialTheme.typography.displayMedium)
            Spacer(Modifier.height(12.dp))
            Text(
                "Per iniziare aggiungi la tua playlist: un link M3U oppure i dati del server Xtream (indirizzo, utente e password). " +
                    "Potrai inserirli col telecomando o, più comodamente, dal telefono. " +
                    "Se in casa c'è già un'altra TV con TiVì collegata a una share di rete, collega la stessa share: le impostazioni arrivano da lì.",
                style = MaterialTheme.typography.bodyLarge, color = AppColors.TextSecondary,
            )
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Aggiungi playlist", Icons.Rounded.Add, onAdd, focusRequester = focus)
                PillButton("Collega share di rete", Icons.Rounded.Folder, onShare)
            }
        }
    }
}

private fun TextFieldState.value() = text.toString().trim()

/** Aggiunta / modifica di una sorgente. */
@Composable
fun SourceEditScreen(sourceId: String?, onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()

    var kind by rememberSaveable { mutableStateOf(SourceKind.M3U) }
    val name = rememberTextFieldState()
    val url = rememberTextFieldState()
    val server = rememberTextFieldState()
    val user = rememberTextFieldState()
    val pass = rememberTextFieldState()
    val epg = rememberTextFieldState()
    var existing by remember { mutableStateOf<Source?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var phoneMsg by remember { mutableStateOf<String?>(null) }
    var detected by remember { mutableStateOf(false) }
    val firstField = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }

    LaunchedEffect(sourceId) {
        if (sourceId != null) {
            app.settings.current().sources.firstOrNull { it.id == sourceId }?.let { s ->
                existing = s; kind = s.kind
                name.setTextAndPlaceCursorAtEnd(s.name); epg.setTextAndPlaceCursorAtEnd(s.epgUrl)
                if (s.kind == SourceKind.M3U) url.setTextAndPlaceCursorAtEnd(s.url)
                else { server.setTextAndPlaceCursorAtEnd(s.url); user.setTextAndPlaceCursorAtEnd(s.username); pass.setTextAndPlaceCursorAtEnd(s.password) }
            }
        }
        awaitFrame()
        firstField.requestFocus()
    }
    LaunchedEffect(Unit) { snapshotFlow { url.text.toString() }.collect { detected = SourceUrls.detectXtream(it) != null } }

    // Inserimento dal telefono
    val server0 = remember {
        PhoneInputServer { form ->
            scope.launch {
                kind = if (form["kind"] == "xtream") SourceKind.XTREAM else SourceKind.M3U
                form["url"]?.takeIf { it.isNotBlank() }?.let(url::setTextAndPlaceCursorAtEnd)
                form["server"]?.takeIf { it.isNotBlank() }?.let(server::setTextAndPlaceCursorAtEnd)
                form["username"]?.takeIf { it.isNotBlank() }?.let(user::setTextAndPlaceCursorAtEnd)
                form["password"]?.takeIf { it.isNotBlank() }?.let(pass::setTextAndPlaceCursorAtEnd)
                form["epg"]?.takeIf { it.isNotBlank() }?.let(epg::setTextAndPlaceCursorAtEnd)
                form["name"]?.takeIf { it.isNotBlank() }?.let(name::setTextAndPlaceCursorAtEnd)
                phoneMsg = "Dati ricevuti dal telefono."
                awaitFrame()
                saveFocus.requestFocus()
            }
        }
    }
    var phoneAddress by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        server0.start()
        phoneAddress = server0.address
        onDispose { server0.stop() }
    }

    fun save() {
        error = null
        val src = when (kind) {
            SourceKind.M3U -> {
                val u = url.value()
                if (u.toHttpUrlOrNull() == null) { error = "Inserisci un URL valido (http:// o https://)"; return }
                Source(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    name = name.value().ifBlank { u.toHttpUrlOrNull()?.host ?: "Playlist" },
                    kind = SourceKind.M3U, url = u, epgUrl = epg.value(), userAgent = existing?.userAgent.orEmpty(),
                )
            }
            SourceKind.XTREAM -> {
                val srv = SourceUrls.normalizeServer(server.value())
                if (server.value().isBlank() || srv.toHttpUrlOrNull() == null) { error = "Inserisci l'indirizzo del server"; return }
                if (user.value().isBlank() || pass.value().isBlank()) { error = "Inserisci utente e password"; return }
                Source(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    name = name.value().ifBlank { srv.toHttpUrlOrNull()?.host ?: "Server" },
                    kind = SourceKind.XTREAM, url = srv, username = user.value(), password = pass.value(),
                    epgUrl = epg.value(), userAgent = existing?.userAgent.orEmpty(),
                )
            }
        }
        scope.launch {
            app.settings.upsertSource(src, makeActive = true)
            Refresh.runNow(context)
            onDone()
        }
    }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(start = Spacing.ScreenH, end = 32.dp, top = Spacing.ScreenV, bottom = Spacing.ScreenV),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(if (existing == null) "Aggiungi sorgente" else "Modifica sorgente", style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KindPill("Link M3U", kind == SourceKind.M3U, firstField) { kind = SourceKind.M3U }
                KindPill("Xtream Codes", kind == SourceKind.XTREAM, null) { kind = SourceKind.XTREAM }
            }
            if (kind == SourceKind.M3U) {
                TvTextField("URL playlist", url, placeholder = "http://…/playlist.m3u", keyboardType = KeyboardType.Uri)
                if (detected) Hint("Link Xtream riconosciuto: verranno caricati anche serie con episodi e catchup.")
            } else {
                TvTextField("Server", server, placeholder = "http://host:porta", keyboardType = KeyboardType.Uri)
                TvTextField("Utente", user)
                TvTextField("Password", pass, secure = true)
            }
            TvTextField("URL guida TV (facoltativo)", epg, placeholder = "Vuoto = quella indicata dalla playlist", keyboardType = KeyboardType.Uri)
            TvTextField("Nome (facoltativo)", name, placeholder = "Es. Casa")
            error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Live) }
            phoneMsg?.let { Hint(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Salva e carica", Icons.Rounded.Check, ::save, focusRequester = saveFocus)
            }
        }
        // Pannello "dal telefono"
        Column(
            Modifier
                .width(340.dp)
                .fillMaxHeight()
                .background(AppColors.Surface)
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.Smartphone, null, tint = AppColors.Primary, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(14.dp))
            Text("Più comodo dal telefono", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "Collegati alla stessa rete Wi-Fi, inquadra il codice con la fotocamera oppure apri nel browser:",
                style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
            )
            phoneAddress?.let {
                Spacer(Modifier.height(16.dp))
                QrCode(it, 168.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                phoneAddress ?: "Rete non disponibile",
                style = MaterialTheme.typography.titleLarge, color = AppColors.Primary,
                modifier = Modifier.background(AppColors.SurfaceHigh, AppShapes.Small).padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Incolla lì URL e credenziali: compariranno qui automaticamente.",
                style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextPrimary,
        modifier = Modifier.fillMaxWidth().background(Color(0xFF1E3B2C), AppShapes.Small).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
private fun KindPill(text: String, selected: Boolean, requester: FocusRequester?, onClick: () -> Unit) {
    PillButton(if (selected) "● $text" else text, null, onClick, focusRequester = requester)
}
