@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)

package sk.kukatel.tv.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import sk.kukatel.tv.R
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.LocalStartMargin
import sk.kukatel.tv.ui.theme.TextPrimary

/** The destinations of the side menu, top to bottom. */
enum class Tab(val route: String, @DrawableRes val icon: Int, @StringRes val label: Int) {
    Home(Routes.HOME, R.drawable.ic_nav_home, R.string.nav_home),
    Search(Routes.SEARCH, R.drawable.ic_nav_search, R.string.search_title),
    Discover(Routes.DISCOVER, R.drawable.ic_nav_discover, R.string.nav_discover),
    Library(Routes.LIBRARY, R.drawable.ic_nav_library, R.string.nav_library),
    Live(Routes.LIVE, R.drawable.ic_nav_live, R.string.nav_live),
    Settings(Routes.SETTINGS, R.drawable.ic_nav_settings, R.string.settings_title),
}

/** Side menu plus the screen of the selected tab. [focusMenu] is for screens with nothing else to focus. */
@Composable
fun WithRail(current: Tab, onSelect: (Tab) -> Unit, focusMenu: Boolean = false, content: @Composable () -> Unit) {
    val selected = remember { FocusRequester() }
    var inContent by remember { mutableStateOf(false) }
    // Back from the content steps out to the menu; only Back on the menu leaves the tab.
    BackHandler(enabled = inContent) { selected.requestFocus() }
    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxHeight().width(80.dp).padding(start = 20.dp)
                // Coming from the content, the focus lands on the open tab, not on whichever icon is level with it.
                .focusProperties { enter = { selected } }.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Tab.entries.forEach { tab ->
                Surface(
                    onClick = { if (tab != current) onSelect(tab) },
                    modifier = Modifier.size(40.dp)
                        .then(if (tab == current) Modifier.focusRequester(selected) else Modifier)
                        .then(if (focusMenu && tab == current) Modifier.autoFocus() else Modifier),
                    shape = ClickableSurfaceDefaults.shape(CircleShape),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (tab == current) Accent else Color.Transparent,
                        contentColor = TextPrimary,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black,
                    ),
                ) {
                    Icon(painterResource(tab.icon), stringResource(tab.label), Modifier.align(Alignment.Center).size(24.dp))
                }
            }
        }
        Box(Modifier.weight(1f).onFocusChanged { inContent = it.hasFocus }) { CompositionLocalProvider(LocalStartMargin provides 20.dp) { content() } }
    }
}
