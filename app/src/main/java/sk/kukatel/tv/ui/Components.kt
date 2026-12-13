@file:OptIn(ExperimentalTvMaterial3Api::class)

package sk.kukatel.tv.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.tv.material3.MaterialTheme
import sk.kukatel.tv.ui.theme.TextMuted
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import sk.kukatel.tv.data.TmdbItem
import sk.kukatel.tv.ui.theme.Accent
import sk.kukatel.tv.ui.theme.CardShape
import sk.kukatel.tv.ui.theme.FocusBorder
import sk.kukatel.tv.ui.theme.SurfaceDark
import sk.kukatel.tv.ui.theme.TextPrimary

/** Puts D-pad focus on this element when it enters composition, so the remote works immediately. */
fun Modifier.autoFocus(): Modifier = composed {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    focusRequester(requester)
}

/**
 * Like [autoFocus], for items of a lazy list: call it at screen level, outside the list. A lazy item is composed
 * again when it scrolls back into view, and plain [autoFocus] would then pull the focus back to it.
 */
@Composable
fun rememberAutoFocus(): Modifier {
    val requester = remember { FocusRequester() }
    var done by remember { mutableStateOf(false) }
    // Only the screen's first frames count: a list reopened already scrolled must not grab the focus later.
    LaunchedEffect(Unit) { repeat(2) { withFrameNanos {} }; done = true }
    return Modifier.focusRequester(requester).onGloballyPositioned {
        if (!done) { done = true; requester.requestFocus() }
    }
}

/** Button whose focus state is obvious from across the room: it turns solid accent red and grows. */
@Composable
fun KButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        scale = ButtonDefaults.scale(focusedScale = 1.08f),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) Color(0xFF52252A) else SurfaceDark,
            contentColor = TextPrimary,
            focusedContainerColor = Accent,
            focusedContentColor = Color.White,
        ),
    ) { Text(text) }
}

/** Single-line text input with a thick accent border on focus. Enter on the TV keyboard or the phone page both work. */
@Composable
fun KTextField(
    value: String,
    hint: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    focusOnStart: Boolean = false,
    keyboardOnOk: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // With [keyboardOnOk] the field is read-only, so no keyboard opens, until OK is pressed on it.
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (editing) keyboard?.show() }
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        readOnly = keyboardOnOk && !editing,
        textStyle = TextStyle(color = TextPrimary, fontSize = MaterialTheme.typography.bodyLarge.fontSize),
        cursorBrush = SolidColor(Accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
        // "Done" on the TV keyboard continues to the next control instead of leaving focus stuck in the field.
        keyboardActions = KeyboardActions(onDone = { focusManager.moveFocus(FocusDirection.Next) }),
        modifier = modifier
            .then(if (focusOnStart) Modifier.autoFocus() else Modifier)
            // A text field would otherwise swallow D-pad up/down; left/right still move the cursor.
            .onPreviewKeyEvent { e ->
                if (keyboardOnOk && (e.key == Key.DirectionCenter || e.key == Key.Enter)) {
                    if (e.type == KeyEventType.KeyUp) { editing = true; keyboard?.show() }
                    return@onPreviewKeyEvent true
                }
                val dir = when (e.key) {
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionUp -> FocusDirection.Up
                    else -> null
                }
                if (dir != null && e.type == KeyEventType.KeyDown) { focusManager.moveFocus(dir); true } else dir != null
            }
            .onFocusChanged { focused = it.isFocused; if (!it.isFocused) editing = false }
            .background(SurfaceDark, CardShape)
            .border(BorderStroke(if (focused) 3.dp else 1.dp, if (focused) Accent else TextMuted), CardShape)
            .padding(16.dp),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = TextMuted); inner() } },
    )
}

@Composable
fun PosterCard(
    item: TmdbItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(116.dp).aspectRatio(2f / 3f).onFocusChanged { if (it.isFocused) onFocus() },
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.12f),
        border = CardDefaults.border(focusedBorder = FocusBorder),
    ) {
        AsyncImage(item.posterUrl, item.displayTitle, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        content()
    }
}

/** Route for a title; only movie/tv items are ever navigable. */
fun detailRoute(item: TmdbItem) = "${Routes.DETAIL}/${item.mediaType}/${item.id}"
