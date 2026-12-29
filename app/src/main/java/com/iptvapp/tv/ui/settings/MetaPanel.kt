package com.iptvapp.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import com.iptvapp.tv.ui.components.QrCode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.BuildConfig
import com.iptvapp.tv.app
import com.iptvapp.tv.data.meta.OmdbClient
import com.iptvapp.tv.data.meta.TmdbClient
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.sources.PhoneInputServer
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.launch
import com.iptvapp.tv.i18n.tr

private val PHONE_FIELDS get() = """
<label>${tr("Chiave TMDB (API key v3 o token di lettura v4)")}</label><input name="tmdb" autocapitalize="off" autocomplete="off">
<label>${tr("Chiave OMDb (facoltativa)")}</label><input name="omdb" autocapitalize="off" autocomplete="off">
"""

/** Impostazioni › Copertine e trame: chiavi TMDB/OMDb, verifica e cache. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MetaPanel(showHeader: Boolean = true) {
    val firstField = remember { FocusRequester() }
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val tmdb = rememberTextFieldState()
    val omdb = rememberTextFieldState()
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val found by produceState(0, tick) { value = app.metaDb.meta().countFound() }

    LaunchedEffect(Unit) {
        val s = app.settings.current()
        tmdb.setTextAndPlaceCursorAtEnd(s.tmdbKey)
        omdb.setTextAndPlaceCursorAtEnd(s.omdbKey)
    }

    fun save() = scope.launch {
        val t = tmdb.text.toString().trim()
        val o = omdb.text.toString().trim()
        status = tr("Verifico le chiavi…") to true
        val errors = buildList {
            if (t.isNotEmpty()) runCatching { TmdbClient(app.http, t).check() }.onFailure { add(if (it is TmdbClient.AuthException) tr("la chiave TMDB non è valida") else tr("TMDB non raggiungibile ({0})", it.message)) }
            if (o.isNotEmpty()) runCatching { OmdbClient(app.http, o).check() }.onFailure { add("OMDb: ${it.message}") }
        }
        app.settings.update("tmdbKey", "omdbKey") { it.copy(tmdbKey = t, omdbKey = o) }
        status = when {
            errors.isNotEmpty() -> tr("Salvate, ma ") + errors.joinToString("; ") to false
            t.isEmpty() && o.isEmpty() -> tr("Chiavi rimosse: verranno usati solo i dati del provider.") to true
            else -> tr("Chiavi salvate e verificate ✓  Le schede si aggiornano quando le apri.") to true
        }
    }

    val phone = remember {
        PhoneInputServer(title = tr("Chiavi per copertine e trame"), fieldsHtml = PHONE_FIELDS, sentMessage = tr("Chiavi inviate: la TV le verifica e le salva.")) { form ->
            scope.launch {
                form["tmdb"]?.trim()?.takeIf { it.isNotEmpty() }?.let(tmdb::setTextAndPlaceCursorAtEnd)
                form["omdb"]?.trim()?.takeIf { it.isNotEmpty() }?.let(omdb::setTextAndPlaceCursorAtEnd)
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

    // Entrando da sinistra si parte sempre dalla chiave TMDB.
    Column(Modifier.focusProperties { enter = { firstField } }.focusGroup().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showHeader) Text(tr("Copertine e trame"), style = MaterialTheme.typography.headlineMedium)
        if (showHeader) Text(
            tr("Con una chiave TMDB (gratuita: themoviedb.org › Impostazioni › API) film e serie mostrano trama in italiano, cast, voti, sfondi e trailer. Con OMDb (facoltativa) anche i voti IMDb e Rotten Tomatoes."),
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
                    Text(tr("Più comodo dal telefono"), style = MaterialTheme.typography.titleMedium)
                    Text(tr("Inquadra il codice oppure apri {0} e incolla le chiavi.", it), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
                }
            }
        }
        TvTextField(tr("Chiave TMDB"), tmdb, placeholder = tr("API key v3 o token v4"), focusRequester = firstField)
        TvTextField(tr("Chiave OMDb (facoltativa)"), omdb, placeholder = tr("Per i voti IMDb e Rotten Tomatoes"))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Salva e verifica"), Icons.Rounded.Check, onClick = { save() })
            PillButton(tr("Svuota cache schede"), Icons.Rounded.DeleteSweep, onClick = {
                scope.launch { app.meta.clear(); tick++; status = tr("Cache svuotata: le schede verranno scaricate di nuovo.") to true }
            })
        }
        status?.let { (msg, ok) -> Text(msg, style = MaterialTheme.typography.bodyMedium, color = if (ok) AppColors.TextSecondary else AppColors.Live) }
        Spacer(Modifier.height(4.dp))
        Text(
            buildString {
                append(tr("Schede trovate su TMDB: {0}.", found))
                if (BuildConfig.TMDB_KEY.isNotBlank() && tmdb.text.isEmpty()) append(tr(" In uso la chiave di sviluppo (local.properties)."))
            },
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
    }
}
