package sk.kukatel.tv.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import sk.kukatel.tv.ui.calendar.CalendarScreen
import sk.kukatel.tv.ui.detail.DetailScreen
import sk.kukatel.tv.ui.home.HomeScreen
import sk.kukatel.tv.ui.modules.ModulesScreen
import sk.kukatel.tv.ui.phone.PhoneSetupScreen
import sk.kukatel.tv.ui.player.PlayerScreen
import sk.kukatel.tv.ui.settings.SettingsScreen
import sk.kukatel.tv.ui.search.SearchScreen
import sk.kukatel.tv.ui.sources.SourcesScreen
import sk.kukatel.tv.ui.splash.SplashScreen
import sk.kukatel.tv.ui.wizard.WizardScreen

object Routes {
    const val SPLASH = "splash"
    const val WIZARD = "wizard"
    const val HOME = "home"
    const val SEARCH = "search"
    const val DETAIL = "detail"
    const val MODULES = "modules"
    const val SOURCES = "sources"
    const val PLAYER = "player"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val PHONE = "phone"
}

@Composable
fun KukatelNav() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = Routes.SPLASH) {
        composable(Routes.SPLASH) {
            SplashScreen { route ->
                nav.navigate(route) { popUpTo(Routes.SPLASH) { inclusive = true } }
            }
        }
        composable(Routes.WIZARD) {
            WizardScreen {
                nav.navigate(Routes.HOME) { popUpTo(Routes.WIZARD) { inclusive = true } }
            }
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpen = { nav.navigate(detailRoute(it)) },
                onSearch = { nav.navigate(Routes.SEARCH) },
                onModules = { nav.navigate(Routes.MODULES) },
                onCalendar = { nav.navigate(Routes.CALENDAR) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.SETTINGS) { SettingsScreen(onPhone = { nav.navigate(Routes.PHONE) }) }
        composable(Routes.PHONE) { PhoneSetupScreen() }
        composable(Routes.CALENDAR) { CalendarScreen(onOpen = { nav.navigate(detailRoute(it)) }) }
        composable(Routes.SEARCH) {
            SearchScreen(onOpen = { nav.navigate(detailRoute(it)) })
        }
        composable(Routes.MODULES) { ModulesScreen() }
        composable(
            "${Routes.DETAIL}/{type}/{id}",
            arguments = listOf(navArgument("type") { type = NavType.StringType }, navArgument("id") { type = NavType.IntType }),
            // Target of the system "Play Next" row.
            deepLinks = listOf(navDeepLink { uriPattern = "kukatel://detail/{type}/{id}" }),
        ) {
            DetailScreen(onSources = { type, id, season, episode ->
                nav.navigate("${Routes.SOURCES}/$type/$id/$season/$episode")
            })
        }
        composable(
            "${Routes.SOURCES}/{type}/{id}/{season}/{episode}",
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("id") { type = NavType.IntType },
                navArgument("season") { type = NavType.IntType },
                navArgument("episode") { type = NavType.IntType },
            ),
        ) {
            SourcesScreen(
                onOpenModules = { nav.navigate(Routes.MODULES) },
                onPlay = { nav.navigate(Routes.PLAYER) },
            )
        }
        composable(Routes.PLAYER) {
            PlayerScreen(
                onExit = { nav.popBackStack() },
                // Same route again: pop the finished episode so Back from the next one returns to the sources list.
                onNext = { nav.navigate(Routes.PLAYER) { popUpTo(Routes.PLAYER) { inclusive = true } } },
            )
        }
    }
}
