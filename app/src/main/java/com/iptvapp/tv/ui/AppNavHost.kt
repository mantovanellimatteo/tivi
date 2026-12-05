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
import com.iptvapp.tv.ui.search.SearchScreen
import com.iptvapp.tv.ui.settings.SettingsScreen
import com.iptvapp.tv.ui.sources.SourceEditScreen
import kotlinx.serialization.Serializable

@Serializable object MainRoute
@Serializable data class DetailRoute(val id: String)
@Serializable object SearchRoute
@Serializable object SettingsRoute
@Serializable data class SourceEditRoute(val id: String? = null)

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
                onOpenChannel = { /* Player live: Step 3 */ },
                onSearch = { nav.navigate(SearchRoute) },
                onSettings = { nav.navigate(SettingsRoute) },
            )
        }
        composable<DetailRoute> { DetailScreen(it.toRoute<DetailRoute>().id) }
        composable<SearchRoute> { SearchScreen(onOpenItem = { nav.navigate(DetailRoute(it)) }, onOpenChannel = { }) }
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
