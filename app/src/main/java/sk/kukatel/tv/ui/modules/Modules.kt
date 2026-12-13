@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.AddResult
import sk.kukatel.tv.data.Module
import sk.kukatel.tv.data.ModuleRepository
import sk.kukatel.tv.ui.KButton
import sk.kukatel.tv.ui.KTextField
import sk.kukatel.tv.ui.autoFocus
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.Ok
import sk.kukatel.tv.ui.theme.SurfaceDark
import sk.kukatel.tv.ui.theme.TextMuted
import sk.kukatel.tv.ui.theme.safeArea
import javax.inject.Inject

enum class Check { Checking, Ok, Down }

@HiltViewModel
class ModulesViewModel @Inject constructor(private val repo: ModuleRepository) : ViewModel() {
    /** Null until the first database read, so the screen does not flash "no modules". */
    val modules: StateFlow<List<Module>?> =
        repo.modules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _addResult = MutableStateFlow<AddResult?>(null)
    val addResult: StateFlow<AddResult?> = _addResult
    private val _adding = MutableStateFlow(false)
    val adding: StateFlow<Boolean> = _adding
    private val _checks = MutableStateFlow<Map<String, Check>>(emptyMap())
    val checks: StateFlow<Map<String, Check>> = _checks

    fun add(url: String, onAdded: () -> Unit = {}) {
        if (_adding.value) return
        _adding.value = true
        _addResult.value = null
        viewModelScope.launch {
            val r = repo.add(url)
            _addResult.value = r
            _adding.value = false
            if (r == AddResult.Added) onAdded()
        }
    }

    fun setEnabled(m: Module) = viewModelScope.launch { repo.setEnabled(m, !m.enabled) }
    fun move(m: Module, delta: Int) = viewModelScope.launch { repo.move(m, delta) }
    fun remove(m: Module) = viewModelScope.launch { repo.remove(m) }

    fun check(m: Module) {
        _checks.value += (m.manifestUrl to Check.Checking)
        viewModelScope.launch {
            _checks.value += (m.manifestUrl to if (repo.isAvailable(m)) Check.Ok else Check.Down)
        }
    }
}

/** URL field + Add button + result line. Used on the modules screen and in the setup wizard. */
@Composable
fun AddModuleRow(vm: ModulesViewModel, modifier: Modifier = Modifier, focusButton: Boolean = false) {
    var url by rememberSaveable { mutableStateOf("") }
    val adding by vm.adding.collectAsStateWithLifecycle()
    val result by vm.addResult.collectAsStateWithLifecycle()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            KTextField(
                url, stringResource(R.string.modules_add_hint),
                onChange = { url = it },
                modifier = Modifier.weight(1f),
                keyboardType = KeyboardType.Uri,
            )
            KButton(
                stringResource(R.string.modules_add),
                onClick = { vm.add(url) { url = "" } },
                enabled = !adding,
                modifier = if (focusButton) Modifier.autoFocus() else Modifier,
            )
        }
        val msg = when (result) {
            AddResult.Added -> R.string.modules_add_ok
            AddResult.Exists -> R.string.modules_add_exists
            AddResult.Invalid -> R.string.modules_add_invalid
            AddResult.Network -> R.string.modules_add_network
            null -> null
        }
        if (msg != null) Text(stringResource(msg), color = if (result == AddResult.Added) TextMuted else Accent)
    }
}

/** Names of the modules already added, each with a check mark (greyed out when switched off). */
@Composable
fun AddedModules(modules: List<Module>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (modules.isNotEmpty()) Text(stringResource(R.string.modules_added, modules.size), style = MaterialTheme.typography.titleMedium)
        modules.forEach { Text("✓ " + it.name, color = if (it.enabled) Ok else TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
fun ModulesScreen(vm: ModulesViewModel = hiltViewModel()) {
    val modules by vm.modules.collectAsStateWithLifecycle()
    val checks by vm.checks.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().safeArea(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.modules_title), style = MaterialTheme.typography.headlineLarge)
        Text(stringResource(R.string.wizard_legal), color = TextMuted)
        AddModuleRow(vm, focusButton = true)
        val list = modules
        if (list != null && list.isEmpty()) Text(stringResource(R.string.modules_empty), color = TextMuted)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list.orEmpty(), key = { it.manifestUrl }) { m ->
                ModuleRow(m, checks[m.manifestUrl], vm)
            }
        }
    }
}

@Composable
private fun ModuleRow(m: Module, check: Check?, vm: ModulesViewModel) {
    Row(
        Modifier.fillMaxWidth().background(SurfaceDark, CardShape).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(m.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.manifestUrl, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (check) {
                Check.Checking -> Text(stringResource(R.string.modules_checking), color = TextMuted)
                Check.Ok -> Text(stringResource(R.string.modules_ok))
                Check.Down -> Text(stringResource(R.string.modules_unavailable), color = Accent)
                null -> {}
            }
        }
        KButton(stringResource(if (m.enabled) R.string.modules_on else R.string.modules_off), onClick = { vm.setEnabled(m) }, selected = m.enabled)
        KButton(stringResource(R.string.modules_up), onClick = { vm.move(m, -1) })
        KButton(stringResource(R.string.modules_down), onClick = { vm.move(m, 1) })
        KButton(stringResource(R.string.modules_check), onClick = { vm.check(m) })
        KButton(stringResource(R.string.modules_remove), onClick = { vm.remove(m) })
    }
}
