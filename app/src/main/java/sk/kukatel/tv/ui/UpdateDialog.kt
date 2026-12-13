@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import sk.kukatel.tv.R
import sk.kukatel.tv.data.UpdateInstaller
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.SurfaceDark
import javax.inject.Inject

/** Percent while downloading; [FAILED] after an error; null when idle. */
private const val FAILED = -1

@HiltViewModel
class UpdateViewModel @Inject constructor(private val installer: UpdateInstaller) : ViewModel() {
    private val _progress = MutableStateFlow<Int?>(null)
    val progress: StateFlow<Int?> = _progress

    fun install(url: String, onHandedOver: () -> Unit) {
        if (_progress.value.let { it != null && it != FAILED }) return
        _progress.value = 0
        viewModelScope.launch {
            val ok = installer.installFrom(url) { _progress.value = it }
            _progress.value = if (ok) null else FAILED
            if (ok) onHandedOver()
        }
    }
}

/** "Update this app?" Yes downloads the new version and opens the system installer. */
@Composable
fun UpdateDialog(version: String, apkUrl: String, onDismiss: () -> Unit, vm: UpdateViewModel = hiltViewModel()) {
    val progress by vm.progress.collectAsStateWithLifecycle()
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(460.dp).background(SurfaceDark, CardShape).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.update_dialog_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.update_available, version))
            when (val p = progress) {
                null -> {}
                FAILED -> Text(stringResource(R.string.update_download_failed), color = Accent)
                else -> Text(stringResource(R.string.update_downloading, p))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                KButton(stringResource(R.string.update_now), onClick = { vm.install(apkUrl, onDismiss) }, modifier = Modifier.autoFocus())
                KButton(stringResource(R.string.update_later), onClick = onDismiss)
            }
        }
    }
}
