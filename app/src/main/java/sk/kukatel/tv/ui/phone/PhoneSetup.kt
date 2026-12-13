@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.phone

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import sk.kukatel.tv.data.ModuleRepository
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.ui.modules.AddedModules
import sk.kukatel.tv.ui.theme.Ok
import sk.kukatel.tv.R
import sk.kukatel.tv.data.LocalServer
import sk.kukatel.tv.ui.rememberQr
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

@HiltViewModel
class PhoneSetupViewModel @Inject constructor(
    private val server: LocalServer,
    store: SettingsStore,
    repo: ModuleRepository,
) : ViewModel() {
    val hasToken = store.token.map { !it.isNullOrBlank() }
    val modules = repo.modules
    val url: StateFlow<String?> = server.url
    fun start() = server.start()
    fun stop() = server.stop()
}

/** QR code + address of the local server. The server runs exactly as long as this is on screen. */
@Composable
fun PhoneSetupPanel(modifier: Modifier = Modifier, qrSize: Dp = 180.dp, vm: PhoneSetupViewModel = hiltViewModel()) {
    DisposableEffect(Unit) {
        vm.start()
        onDispose { vm.stop() }
    }
    val url by vm.url.collectAsStateWithLifecycle()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.phone_scan), style = MaterialTheme.typography.labelLarge)
        val u = url
        if (u == null) {
            Text(stringResource(R.string.phone_no_network), color = TextMuted)
        } else {
            Image(rememberQr(u), contentDescription = u, modifier = Modifier.size(qrSize))
            Text(u, color = TextMuted, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
}

/** Standalone screen (opened from Settings): large QR code plus what is already set up, updated live. */
@Composable
fun PhoneSetupScreen(vm: PhoneSetupViewModel = hiltViewModel()) {
    val hasToken by vm.hasToken.collectAsStateWithLifecycle(false)
    val modules by vm.modules.collectAsStateWithLifecycle(emptyList())
    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.phone_title), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.phone_body), color = TextMuted)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            PhoneSetupPanel(qrSize = 260.dp, vm = vm)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    if (hasToken) Text("✓ " + stringResource(R.string.web_token_ok), color = Ok)
                    else Text(stringResource(R.string.web_token_none), color = TextMuted)
                }
                item { AddedModules(modules) }
            }
        }
    }
}
