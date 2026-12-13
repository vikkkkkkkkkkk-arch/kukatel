package sk.kukatel.tv.ui

import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import sk.kukatel.tv.R
import sk.kukatel.tv.ui.library.LibraryScreen
import sk.kukatel.tv.ui.theme.TextMuted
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
import sk.kukatel.tv.ui.settings.SettingsMenu
import sk.kukatel.tv.ui.settings.SettingsPage
import sk.kukatel.tv.ui.settings.SettingsPageScreen
import sk.kukatel.tv.ui.search.SearchScreen
import sk.kukatel.tv.ui.sources.SourcesScreen
import sk.kukatel.tv.ui.splash.SplashScreen
import sk.kukatel.tv.ui.wizard.WizardScreen

private fun settingsRoute(page: SettingsPage) = "${Routes.SETTINGS}/${page.name}"

object Routes {
    const val SPLASH = "splash"
    const val WIZARD = "wizard"
    const val HOME = "home"
    const val SEARCH = "search"
    const val DISCOVER = "discover"
    const val LIBRARY = "library"
    const val LIVE = "live"
    const val DETAIL = "detail"
    const val MODULES = "modules"
    const val SOURCES = "sources"
    const val PLAYER = "player"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val PHONE = "phone"
}

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun KukatelNav() {
    val nav = rememberNavController()
    // Tabs replace each other on top of Home, so Back from any tab returns there.
    fun select(tab: Tab) {
        if (tab == Tab.Home) nav.popBackStack(Routes.HOME, inclusive = false)
        else nav.navigate(tab.route) { popUpTo(Routes.HOME); launchSingleTop = true }
    }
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
            WithRail(Tab.Home, ::select) {
                HomeScreen(onOpen = { nav.navigate(detailRoute(it)) }, onUpdate = { nav.navigate(settingsRoute(SettingsPage.Updates)) })
            }
        }
        composable(Routes.SEARCH) {
            WithRail(Tab.Search, ::select) { SearchScreen(onOpen = { nav.navigate(detailRoute(it)) }) }
        }
        composable(Routes.DISCOVER) {
            WithRail(Tab.Discover, ::select) { SearchScreen(discover = true, onOpen = { nav.navigate(detailRoute(it)) }) }
        }
        composable(Routes.LIBRARY) {
            WithRail(Tab.Library, ::select) {
                LibraryScreen(onOpen = { nav.navigate(detailRoute(it)) }, onCalendar = { nav.navigate(Routes.CALENDAR) })
            }
        }
        composable(Routes.LIVE) {
            WithRail(Tab.Live, ::select, focusMenu = true) { Centered { Text(stringResource(R.string.live_soon), color = TextMuted) } }
        }
        composable(Routes.SETTINGS) {
            WithRail(Tab.Settings, ::select) {
                SettingsMenu(
                    onPhone = { nav.navigate(Routes.PHONE) },
                    onModules = { nav.navigate(Routes.MODULES) },
                    onPage = { nav.navigate(settingsRoute(it)) },
                )
            }
        }
        composable(Routes.PHONE) { PhoneSetupScreen() }
        SettingsPage.entries.forEach { page -> composable(settingsRoute(page)) { SettingsPageScreen(page) } }
        composable(Routes.CALENDAR) { CalendarScreen(onOpen = { nav.navigate(detailRoute(it)) }) }
        composable(Routes.MODULES) { ModulesScreen() }
        composable(
            "${Routes.DETAIL}/{type}/{id}",
            arguments = listOf(navArgument("type") { type = NavType.StringType }, navArgument("id") { type = NavType.IntType }),
            // Target of the system "Play Next" row.
            deepLinks = listOf(navDeepLink { uriPattern = "kukatel://detail/{type}/{id}" }),
        ) {
            DetailScreen(
                onSources = { type, id, season, episode -> nav.navigate("${Routes.SOURCES}/$type/$id/$season/$episode") },
                onOpenModules = { nav.navigate(Routes.MODULES) },
                onPlay = { nav.navigate(Routes.PLAYER) },
            )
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
