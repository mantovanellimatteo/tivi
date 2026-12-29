package com.iptvapp.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import com.iptvapp.tv.app
import androidx.compose.material.icons.rounded.Download
import com.iptvapp.tv.ui.theme.VideoTheme
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.iptvapp.tv.ui.detail.DetailScreen
import com.iptvapp.tv.ui.main.HomeRoot
import com.iptvapp.tv.ui.catchup.CatchupChannelScreen
import com.iptvapp.tv.ui.catchup.CatchupNav
import com.iptvapp.tv.ui.catchup.LocalCatchupNav
import com.iptvapp.tv.ui.player.CatchupPlayerScreen
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.navigation.NavDestination.Companion.hasRoute
import com.iptvapp.tv.ui.player.LivePlayerScreen
import com.iptvapp.tv.ui.player.VodPlayerScreen
import com.iptvapp.tv.ui.search.SearchScreen
import com.iptvapp.tv.ui.settings.SettingsScreen
import com.iptvapp.tv.ui.sources.SourceEditScreen
import kotlinx.serialization.Serializable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import com.iptvapp.tv.ui.screensaver.ScreensaverHost
import com.iptvapp.tv.ui.screensaver.SleepWarning
import com.iptvapp.tv.data.rec.Recordings
import com.iptvapp.tv.ui.rec.RecStartPrompt
import com.iptvapp.tv.ui.rec.StreamGuard
import com.iptvapp.tv.i18n.tr

@Serializable object MainRoute
@Serializable data class DetailRoute(val id: String)
@Serializable object SearchRoute
@Serializable data class TutorialRoute(val news: Boolean = false)
/** [category]: categoria aperta all'ingresso (5 = Condivisione, 8 = Informazioni). */
@Serializable data class SettingsRoute(val category: Int = 0)
@Serializable data class SourceEditRoute(val id: String? = null)
@Serializable data class CatchupRoute(val channelId: String, val start: Long, val stop: Long)
@Serializable data class CatchupChannelRoute(val channelId: String)
/** [startMs] < 0: riprendi dal punto salvato. */
@Serializable data class PlayerRoute(val live: Boolean, val id: String, val startMs: Long = -1)

@Composable
fun AppNavHost() {
    val nav = rememberNavController()
    // Dal player si passa da diretta a catchup (e viceversa) sostituendo la schermata, senza accumularle.
    fun replaceTop(route: Any) {
        val current = nav.currentBackStackEntry?.destination?.id
        nav.navigate(route) { if (current != null) popUpTo(current) { inclusive = true } }
    }
    val catchupNav = remember(nav) {
        object : CatchupNav {
            override fun play(channelId: String, start: Long, stop: Long) {
                val top = nav.currentBackStackEntry?.destination
                if (top?.hasRoute<PlayerRoute>() == true || top?.hasRoute<CatchupRoute>() == true) replaceTop(CatchupRoute(channelId, start, stop))
                else nav.navigate(CatchupRoute(channelId, start, stop))
            }
            override fun channel(channelId: String) = nav.navigate(CatchupChannelRoute(channelId))
        }
    }
    OpenLastChannel(nav)
    val top = nav.currentBackStackEntryAsState().value?.destination
    val video = top?.hasRoute<PlayerRoute>() == true || top?.hasRoute<CatchupRoute>() == true
    val app = LocalContext.current.app
    Box(Modifier.fillMaxSize()) {
    // Coperta dal salvaschermo, l'interfaccia non si disegna (la GPU della Chromecast ringrazia).
    Box(Modifier.fillMaxSize().drawWithContent { if (!app.idle.covering.value) drawContent() }) {
    CompositionLocalProvider(LocalCatchupNav provides catchupNav) {
    NavHost(
        navController = nav,
        startDestination = MainRoute,
        // Solo dissolvenze: le transizioni a scorrimento costano troppo sulla GPU della Chromecast.
        enterTransition = { fadeIn(tween(220)) },
        exitTransition = { fadeOut(tween(120)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(120)) },
    ) {
        composable<MainRoute> {
            UpdatePrompt(onUpdate = { nav.navigate(SettingsRoute(category = 8)) })
            HomeRoot(
                onAddSource = { nav.navigate(SourceEditRoute()) },
                onOpenItem = { nav.navigate(DetailRoute(it)) },
                onOpenChannel = { nav.navigate(PlayerRoute(live = true, id = it)) },
                onPlay = { nav.navigate(PlayerRoute(live = false, id = it)) },
                onRestart = { nav.navigate(PlayerRoute(live = false, id = it, startMs = 0)) },
                onSearch = { nav.navigate(SearchRoute) },
                onSettings = { nav.navigate(SettingsRoute()) },
                onShare = { nav.navigate(SettingsRoute(category = 5)) },
                onUpdate = { nav.navigate(SettingsRoute(category = 8)) },
            )
        }
        composable<DetailRoute> { DetailScreen(it.toRoute<DetailRoute>().id, onPlay = { id, start -> nav.navigate(PlayerRoute(false, id, start)) }) }
        composable<SearchRoute> { SearchScreen(onOpenItem = { nav.navigate(DetailRoute(it)) }, onOpenChannel = { nav.navigate(PlayerRoute(live = true, id = it)) }) }
        composable<PlayerRoute>(
            // Il video entra ed esce senza dissolvenza: niente fotogrammi composti sopra la SurfaceView.
            enterTransition = { fadeIn(tween(0)) }, exitTransition = { fadeOut(tween(0)) },
            popEnterTransition = { fadeIn(tween(0)) }, popExitTransition = { fadeOut(tween(0)) },
        ) {
            val r = it.toRoute<PlayerRoute>()
            VideoTheme {
                // Le registrazioni si leggono dalla share: non occupano connessioni del provider.
                if (!r.live && r.id.startsWith(Recordings.PLAY_PREFIX)) VodPlayerScreen(r.id, r.startMs, onExit = { nav.popBackStack() })
                else StreamGuard(onCancel = { nav.popBackStack() }) {
                    if (r.live) LivePlayerScreen(r.id, onExit = { nav.popBackStack() })
                    else VodPlayerScreen(r.id, r.startMs, onExit = { nav.popBackStack() })
                }
            }
        }
        composable<CatchupRoute>(
            enterTransition = { fadeIn(tween(0)) }, exitTransition = { fadeOut(tween(0)) },
            popEnterTransition = { fadeIn(tween(0)) }, popExitTransition = { fadeOut(tween(0)) },
        ) {
            val r = it.toRoute<CatchupRoute>()
            VideoTheme {
                StreamGuard(onCancel = { nav.popBackStack() }) {
                    CatchupPlayerScreen(r.channelId, r.start, r.stop, onExit = { nav.popBackStack() }, onLive = { id -> replaceTop(PlayerRoute(live = true, id = id)) })
                }
            }
        }
        composable<CatchupChannelRoute> { CatchupChannelScreen(it.toRoute<CatchupChannelRoute>().channelId) }
        composable<SettingsRoute> {
            SettingsScreen(
                initialCategory = it.toRoute<SettingsRoute>().category,
                onAddSource = { nav.navigate(SourceEditRoute()) },
                onEditSource = { id -> nav.navigate(SourceEditRoute(id)) },
                onTutorial = { news -> nav.navigate(TutorialRoute(news)) },
            )
        }
        composable<TutorialRoute> {
            val news = it.toRoute<TutorialRoute>().news
            com.iptvapp.tv.ui.tutorial.TutorialScreen(
                onDone = { nav.popBackStack() },
                kind = if (news) com.iptvapp.tv.ui.tutorial.TutorialKind.News else com.iptvapp.tv.ui.tutorial.TutorialKind.Full,
            )
        }
        composable<SourceEditRoute> {
            SourceEditScreen(it.toRoute<SourceEditRoute>().id, onDone = {
                nav.navigate(MainRoute) { popUpTo(MainRoute) { inclusive = true } }
            })
        }
    }
    }
    }
    ScreensaverHost(video)
    SleepWarning()
    com.iptvapp.tv.ui.vpn.NordHost()
    com.iptvapp.tv.ui.reminder.ReminderHost(onOpenChannel = { id ->
        val top = nav.currentBackStackEntry?.destination
        if (top?.hasRoute<PlayerRoute>() == true || top?.hasRoute<CatchupRoute>() == true) replaceTop(PlayerRoute(live = true, id = id))
        else nav.navigate(PlayerRoute(live = true, id = id))
    })
    // Card scelta dalla Home della TV: diretta, film o episodio, dal punto salvato.
    LaunchedEffect(nav) {
        app.openFromHome.filterNotNull().collect { link ->
            app.openFromHome.value = null
            val route = PlayerRoute(live = link.live, id = link.id)
            // Il canale può essere sparito dalla playlist: si resta nell'app (un titolo mancante lo dice il player).
            if (link.live && app.db.content().channel(link.id) == null) return@collect
            val at = nav.currentBackStackEntry
            if (at?.destination?.hasRoute<PlayerRoute>() == true && at.toRoute<PlayerRoute>() == route) return@collect
            if (at?.destination?.hasRoute<PlayerRoute>() == true || at?.destination?.hasRoute<CatchupRoute>() == true) replaceTop(route)
            else nav.navigate(route)
        }
    }
    RecStartPrompt(closePlayer = {
        // Si chiudono i video aperti (diretta, film, catchup): la connessione passa alla registrazione.
        while (nav.currentBackStackEntry?.destination?.let { d -> d.hasRoute<PlayerRoute>() || d.hasRoute<CatchupRoute>() } == true) {
            if (!nav.popBackStack()) break
        }
    })
    }
}

/**
 * All'apertura (e dopo uno standby) si riparte dall'ultimo canale live visto, se l'opzione è attiva.
 * Indietro dalla diretta porta alla Home.
 */
@Composable
private fun OpenLastChannel(nav: NavHostController) {
    val app = LocalContext.current.app
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(nav) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            app.openLiveOnStart.filter { it }.collect {
                app.openLiveOnStart.value = false
                val s = app.settings.current()
                if (!s.openLastChannel) return@collect
                val dest = nav.currentBackStackEntry?.destination
                if (dest?.hasRoute<PlayerRoute>() == true || dest?.hasRoute<CatchupRoute>() == true) return@collect
                val src = s.activeSource ?: return@collect
                val dao = app.db.content()
                val ch = app.userDb.user().history(10).firstNotNullOfOrNull { h -> dao.channel(h.channelId)?.takeIf { it.sourceId == src.id } }
                    ?: return@collect
                if (app.openFromHome.value != null || nav.currentBackStackEntry?.destination?.hasRoute<PlayerRoute>() == true) return@collect // intanto è arrivata una card dalla Home
                nav.navigate(PlayerRoute(live = true, id = ch.id)) { launchSingleTop = true }
            }
        }
    }
}

/** Avviso di nuova versione sulla Home (una volta per sessione: "Più tardi" lo rimanda al prossimo avvio). */
@androidx.compose.runtime.Composable
private fun UpdatePrompt(onUpdate: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.app
    val st by app.updater.state.collectAsState()
    val info = (st as? com.iptvapp.tv.data.update.Updater.State.Available)?.info ?: return
    if (app.updater.postponed == info.version) return
    if (com.iptvapp.tv.ui.tutorial.Tutorial.showing) return
    com.iptvapp.tv.ui.components.ActionDialog(
        title = tr("Nuova versione di TiVì"),
        subtitle = tr("È disponibile la versione {0} (installata: {1}).", info.version, app.updater.installedVersion),
        actions = listOf(
            com.iptvapp.tv.ui.components.DialogAction(tr("Aggiorna"), androidx.compose.material.icons.Icons.Rounded.Download) {
                app.appScope.launch { app.updater.download(info) }
                onUpdate()
            },
            com.iptvapp.tv.ui.components.DialogAction(tr("Più tardi"), null) {},
        ),
        onDismiss = { app.updater.postponed = info.version },
    )
}
