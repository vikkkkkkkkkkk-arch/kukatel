package sk.kukatel.tv

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.AndroidEntryPoint
import sk.kukatel.tv.ui.KukatelNav
import sk.kukatel.tv.ui.theme.KukatelTheme

// AppCompatActivity (not ComponentActivity) so AppCompatDelegate.setApplicationLocales works below API 33.
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KukatelTheme { KukatelNav() } }
    }
}
