package sk.kukatel.tv.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.darkColorScheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.RectangleShape

val Bg = Color(0xFF09090B)
val SurfaceDark = Color(0xFF18181B)
val Accent = Color(0xFFFF3B3B)
val Ok = Color(0xFF3DDC84)
val TextPrimary = Color(0xFFFAFAFA)
val TextMuted = Color(0xFFA1A1AA)

val CardShape = RoundedCornerShape(12.dp)
val FocusBorder = Border(BorderStroke(3.dp, Accent), shape = CardShape)

/** TV overscan-safe margins (5% horizontally, 5% vertically on a 1080p screen). */
fun Modifier.safeArea(): Modifier = composed {
    // Next to the side menu the overscan margin on the left is already used up by the menu.
    padding(start = LocalStartMargin.current, end = 48.dp, top = 27.dp, bottom = 27.dp)
}

val LocalStartMargin = compositionLocalOf { 48.dp }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KukatelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Bg,
            onBackground = TextPrimary,
            surface = SurfaceDark,
            onSurface = TextPrimary,
            surfaceVariant = SurfaceDark,
            onSurfaceVariant = TextMuted,
        ),
    ) {
        // Surface provides the default text colour; without it headlines render black on black.
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RectangleShape,
            colors = SurfaceDefaults.colors(containerColor = Bg, contentColor = TextPrimary),
            content = { content() },
        )
    }
}
