package com.reisarthurdev.karaokez

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.reisarthurdev.karaokez.ui.library.LibraryScreen
import com.reisarthurdev.karaokez.ui.library.LibraryViewModel
import com.reisarthurdev.karaokez.ui.player.PlayerScreen
import com.reisarthurdev.karaokez.ui.player.PlayerViewModel
import com.reisarthurdev.karaokez.ui.search.SearchScreen
import com.reisarthurdev.karaokez.ui.search.SearchViewModel
import com.reisarthurdev.karaokez.ui.theme.KaraokezTheme
import com.reisarthurdev.karaokez.tools.ToolsViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = appContainer
        setContent {
            KaraokezTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    KaraokezNavHost(container)
                }
            }
        }
    }
}

private const val TRANSITION_MS = 320

private object Routes {
    const val LIBRARY = "library"
    const val SEARCH = "search"
    const val PLAYER = "player/{videoId}"
    fun player(videoId: String) = "player/$videoId"
}

@Composable
private fun KaraokezNavHost(container: AppContainer) {
    val nav = rememberNavController()
    val toolsViewModel = viewModel { ToolsViewModel(container.tools) }
    // Transições estilo Android: a tela nova entra pela direita empurrando a atual para a
    // esquerda; ao voltar, o contrário.
    NavHost(
        navController = nav,
        startDestination = Routes.LIBRARY,
        enterTransition = { slideInHorizontally(tween(TRANSITION_MS)) { it } },
        exitTransition = { slideOutHorizontally(tween(TRANSITION_MS)) { -it / 4 } + fadeOut(tween(TRANSITION_MS)) },
        popEnterTransition = { slideInHorizontally(tween(TRANSITION_MS)) { -it / 4 } + fadeIn(tween(TRANSITION_MS)) },
        popExitTransition = { slideOutHorizontally(tween(TRANSITION_MS)) { it } },
    ) {
        composable(Routes.LIBRARY) {
            LibraryScreen(
                viewModel = viewModel { LibraryViewModel(container) },
                toolsViewModel = toolsViewModel,
                onSearch = { nav.navigate(Routes.SEARCH) },
                onOpen = { nav.navigate(Routes.player(it.videoId)) },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                viewModel = viewModel { SearchViewModel(container) },
                onBack = { nav.popBackStack() },
                onOpenTrack = { videoId ->
                    nav.navigate(Routes.player(videoId)) { popUpTo(Routes.LIBRARY) }
                },
                onQueued = { nav.popBackStack(Routes.LIBRARY, inclusive = false) },
            )
        }
        composable(Routes.PLAYER, arguments = listOf(navArgument("videoId") { type = NavType.StringType })) { entry ->
            val videoId = entry.arguments?.getString("videoId").orEmpty()
            PlayerScreen(
                viewModel = viewModel(key = videoId) { PlayerViewModel(container, videoId) },
                onBack = { nav.popBackStack() },
            )
        }
    }
}
