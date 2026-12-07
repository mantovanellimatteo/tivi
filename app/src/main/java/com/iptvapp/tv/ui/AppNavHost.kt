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

@Serializable object MainRoute
@Serializable data class DetailRoute(val id: String)
@Serializable object SearchRoute
/** [category]: categoria aperta all'ingresso (5 = Share di rete). */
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
            UpdatePrompt(onUpdate = { nav.navigate(SettingsRoute(category = 7)) })
            HomeRoot(
                onAddSource = { nav.navigate(SourceEditRoute()) },
                onOpenItem = { nav.navigate(DetailRoute(it)) },
                onOpenChannel = { nav.navigate(PlayerRoute(live = true, id = it)) },
                onPlay = { nav.navigate(PlayerRoute(live = false, id = it)) },
                onSearch = { nav.navigate(SearchRoute) },
                onSettings = { nav.navigate(SettingsRoute()) },
                onShare = { nav.navigate(SettingsRoute(category = 5)) },
                onUpdate = { nav.navigate(SettingsRoute(category = 7)) },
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
                if (r.live) LivePlayerScreen(r.id, onExit = { nav.popBackStack() })
                else VodPlayerScreen(r.id, r.startMs, onExit = { nav.popBackStack() })
            }
        }
        composable<CatchupRoute>(
            enterTransition = { fadeIn(tween(0)) }, exitTransition = { fadeOut(tween(0)) },
            popEnterTransition = { fadeIn(tween(0)) }, popExitTransition = { fadeOut(tween(0)) },
        ) {
            val r = it.toRoute<CatchupRoute>()
            VideoTheme { CatchupPlayerScreen(r.channelId, r.start, r.stop, onExit = { nav.popBackStack() }, onLive = { id -> replaceTop(PlayerRoute(live = true, id = id)) }) }
        }
        composable<CatchupChannelRoute> { CatchupChannelScreen(it.toRoute<CatchupChannelRoute>().channelId) }
        composable<SettingsRoute> {
            SettingsScreen(
                initialCategory = it.toRoute<SettingsRoute>().category,
                onAddSource = { nav.navigate(SourceEditRoute()) },
                onEditSource = { id -> nav.navigate(SourceEditRoute(id)) },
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

/** Avviso di nuova versione sulla Home (una volta per sessione: "Più tardi" lo rimanda al prossimo avvio). */
@androidx.compose.runtime.Composable
private fun UpdatePrompt(onUpdate: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.app
    val st by app.updater.state.collectAsState()
    val info = (st as? com.iptvapp.tv.data.update.Updater.State.Available)?.info ?: return
    if (app.updater.postponed == info.version) return
    com.iptvapp.tv.ui.components.ActionDialog(
        title = "Nuova versione di TiVì",
        subtitle = "È disponibile la versione ${info.version} (installata: ${app.updater.installedVersion}).",
        actions = listOf(
            com.iptvapp.tv.ui.components.DialogAction("Aggiorna", androidx.compose.material.icons.Icons.Rounded.Download) {
                app.appScope.launch { app.updater.download(info) }
                onUpdate()
            },
            com.iptvapp.tv.ui.components.DialogAction("Più tardi", null) {},
        ),
        onDismiss = { app.updater.postponed = info.version },
    )
}
