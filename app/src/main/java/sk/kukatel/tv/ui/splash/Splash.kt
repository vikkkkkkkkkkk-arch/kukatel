@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui.splash

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import sk.kukatel.tv.R
import sk.kukatel.tv.data.SettingsStore
import sk.kukatel.tv.ui.Routes
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.TextMuted
import javax.inject.Inject

@HiltViewModel
class SplashViewModel @Inject constructor(private val store: SettingsStore) : ViewModel() {
    suspend fun nextRoute(): String = if (store.setupDone.first()) Routes.HOME else Routes.WIZARD
}

@Composable
fun SplashScreen(vm: SplashViewModel = hiltViewModel(), onDone: (String) -> Unit) {
    LaunchedEffect(Unit) {
        delay(1200)
        onDone(vm.nextRoute())
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.size(96.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.2f, size.height * 0.1f)
                    lineTo(size.width * 0.2f, size.height * 0.9f)
                    lineTo(size.width * 0.9f, size.height * 0.5f)
                    close()
                }
                drawPath(p, Accent)
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displayMedium)
            Text(stringResource(R.string.app_tagline), color = TextMuted, style = MaterialTheme.typography.titleMedium)
        }
    }
}
