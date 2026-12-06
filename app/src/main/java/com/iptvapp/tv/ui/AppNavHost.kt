package com.iptvapp.tv.ui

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
import com.iptvapp.tv.ui.player.LivePlayerScreen
import com.iptvapp.tv.ui.player.VodPlayerScreen
import com.iptvapp.tv.ui.search.SearchScreen
import com.iptvapp.tv.ui.settings.SettingsScreen
import com.iptvapp.tv.ui.sources.SourceEditScreen
import kotlinx.serialization.Serializable

@Serializable object MainRoute
@Serializable data class DetailRoute(val id: String)
@Serializable object SearchRoute
@Serializable object SettingsRoute
@Serializable data class SourceEditRoute(val id: String? = null)
/** [startMs] < 0: riprendi dal punto salvato. */
@Serializable data class PlayerRoute(val live: Boolean, val id: String, val startMs: Long = -1)

@Composable
fun AppNavHost() {
    val nav = rememberNavController()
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
            HomeRoot(
                onAddSource = { nav.navigate(SourceEditRoute()) },
                onOpenItem = { nav.navigate(DetailRoute(it)) },
                onOpenChannel = { nav.navigate(PlayerRoute(live = true, id = it)) },
                onPlay = { nav.navigate(PlayerRoute(live = false, id = it)) },
                onSearch = { nav.navigate(SearchRoute) },
                onSettings = { nav.navigate(SettingsRoute) },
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
            if (r.live) LivePlayerScreen(r.id, onExit = { nav.popBackStack() })
            else VodPlayerScreen(r.id, r.startMs, onExit = { nav.popBackStack() })
        }
        composable<SettingsRoute> {
            SettingsScreen(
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
