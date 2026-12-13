@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.wizard

import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.data.TmdbAuth
import sk.kukatel.tv.data.TokenState
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.KTextField
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.modules.AddModuleRow
import sk.kukatel.tv.ui.modules.AddedModules
import sk.kukatel.tv.ui.theme.Ok
import sk.kukatel.tv.ui.modules.ModulesViewModel
import sk.kukatel.tv.ui.phone.PhoneSetupPanel
import sk.kukatel.tv.ui.rememberQr
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

private const val TMDB_API_PAGE = "https://www.themoviedb.org/settings/api"
private const val STEPS = 3

@HiltViewModel
class WizardViewModel @Inject constructor(
    private val auth: TmdbAuth,
    private val store: SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow(TokenState.Idle)
    val state: StateFlow<TokenState> = _state

    /** Emits when the token is saved from somewhere else, e.g. the phone page. The first value (current) is skipped. */
    val tokenChanges: Flow<String?> = store.token.drop(1)
    val hasToken: Flow<Boolean> = store.token.map { !it.isNullOrBlank() }

    fun verify(token: String) {
        _state.value = TokenState.Checking
        viewModelScope.launch { _state.value = auth.verifyAndSave(token) }
    }

    fun resetToken() { _state.value = TokenState.Idle }

    fun finish(onDone: () -> Unit) {
        viewModelScope.launch { store.setSetupDone(); onDone() }
    }
}

@Composable
fun WizardScreen(vm: WizardViewModel = hiltViewModel(), onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(1) }
    BackHandler(enabled = step > 1) {
        if (step == 3) vm.resetToken()
        step--
    }
    Column(Modifier.fillMaxSize().safeArea()) {
        Text(stringResource(R.string.wizard_step_of, step, STEPS), color = TextMuted)
        Spacer(Modifier.height(8.dp))
        when (step) {
            1 -> LanguageStep { step = 2 }
            2 -> TokenStep(vm) { step = 3 }
            else -> FinishStep(onFinish = { vm.finish(onDone) })
        }
    }
}

@Composable
private fun LanguageStep(onNext: () -> Unit) {
    // Empty tag = follow the system language.
    val options = listOf(
        "" to R.string.wizard_lang_system,
        "en" to R.string.lang_en,
        "cs" to R.string.lang_cs,
        "sk" to R.string.lang_sk,
    )
    Text(stringResource(R.string.wizard_lang_title), style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(24.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        options.forEachIndexed { i, (tag, label) ->
            KButton(stringResource(label), onClick = {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                onNext()
            }, modifier = Modifier.width(320.dp).then(if (i == 0) Modifier.autoFocus() else Modifier))
        }
    }
}

@Composable
private fun TokenStep(vm: WizardViewModel, onNext: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var token by rememberSaveable { mutableStateOf("") }
    val next by rememberUpdatedState(onNext)
    LaunchedEffect(state) { if (state == TokenState.Ok) next() }
    // The token may also arrive from the phone page; then there is nothing left to do on this step.
    LaunchedEffect(Unit) { vm.tokenChanges.collect { if (!it.isNullOrBlank()) next() } }

    Text(stringResource(R.string.wizard_token_title), style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.wizard_token_help), color = TextMuted)
            KTextField(
                token, stringResource(R.string.wizard_token_hint),
                onChange = {
                    token = it
                    if (state != TokenState.Idle && state != TokenState.Checking) vm.resetToken()
                },
                modifier = Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Ascii,
                focusOnStart = true,
            )
            val saved by vm.hasToken.collectAsStateWithLifecycle(false)
            if (saved && state == TokenState.Idle) Text("✓ " + stringResource(R.string.web_token_ok), color = Ok)
            when (state) {
                TokenState.Invalid -> Text(stringResource(R.string.wizard_token_invalid), color = Accent)
                TokenState.NetworkError -> Text(stringResource(R.string.wizard_token_network_error), color = Accent)
                TokenState.Checking -> Text(stringResource(R.string.wizard_token_checking), color = TextMuted)
                else -> {}
            }
            KButton(
                stringResource(R.string.wizard_token_verify),
                onClick = { if (saved && token.isBlank()) next() else vm.verify(token) }, // no retyping a saved token
                enabled = state != TokenState.Checking,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.wizard_token_qr_tmdb), style = MaterialTheme.typography.labelLarge)
                Image(rememberQr(TMDB_API_PAGE), contentDescription = TMDB_API_PAGE, modifier = Modifier.size(180.dp))
            }
            PhoneSetupPanel(modifier = Modifier.width(300.dp), qrSize = 180.dp)
        }
    }
}

@Composable
private fun FinishStep(onFinish: () -> Unit, modules: ModulesViewModel = hiltViewModel()) {
    Text(stringResource(R.string.wizard_modules_title), style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.wizard_modules_body))
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.wizard_legal), color = TextMuted)
            Spacer(Modifier.height(16.dp))
            AddModuleRow(modules)
            Spacer(Modifier.height(24.dp))
            KButton(stringResource(R.string.action_finish), onClick = onFinish, modifier = Modifier.autoFocus())
            Spacer(Modifier.height(16.dp))
            val added by modules.modules.collectAsStateWithLifecycle()
            AddedModules(added.orEmpty())
        }
        PhoneSetupPanel(modifier = Modifier.width(260.dp), qrSize = 180.dp)
    }
}
