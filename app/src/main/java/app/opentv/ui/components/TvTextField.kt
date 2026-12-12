package app.opentv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import app.opentv.isRunningOnTelevision
import app.opentv.ui.theme.tvFocus

/** Test/host override for D-pad navigation, never an alternate keyboard implementation. */
val LocalRemoteTextEntry = compositionLocalOf<Boolean?> { null }

/** A standard editable Compose field backed by Android's installed IME and hardware input. */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TvOutlinedTextField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, readOnly: Boolean = false,
    label: @Composable (() -> Unit)? = null, placeholder: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null, leadingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false, isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
) {
    val remote = LocalRemoteTextEntry.current ?: isRunningOnTelevision(LocalContext.current)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val imeVisible = WindowInsets.isImeVisible
    var editing by remember { mutableStateOf(false) }
    var sawIme by remember { mutableStateOf(false) }
    var activationKey by remember { mutableStateOf<Key?>(null) }
    fun finish() { editing = false; keyboard?.hide() }
    LaunchedEffect(focused, editing, imeVisible) {
        if (!focused) { editing = false; sawIme = false; activationKey = null }
        else if (!editing) sawIme = false
        else if (imeVisible) sawIme = true
        else if (sawIme) { editing = false; sawIme = false }
    }
    BackHandler(enabled = focused && editing) { finish() }
    val actions = KeyboardActions(
        onDone = { finish(); keyboardActions.onDone?.invoke(this) },
        onSearch = { finish(); keyboardActions.onSearch?.invoke(this) },
        onGo = { finish(); keyboardActions.onGo?.invoke(this) },
        onSend = { finish(); keyboardActions.onSend?.invoke(this) },
        onNext = { finish(); keyboardActions.onNext?.invoke(this) ?: focusManager.moveFocus(FocusDirection.Next) },
        onPrevious = { finish(); keyboardActions.onPrevious?.invoke(this) ?: focusManager.moveFocus(FocusDirection.Previous) },
    )
    OutlinedTextField(value, onValueChange,
        modifier = modifier.tvFocus().onPreviewKeyEvent { event ->
            if (!remote || !focused || !enabled || readOnly) false
            else if (event.key == Key.Tab) {
                if (event.type == KeyEventType.KeyDown) {
                    finish()
                    focusManager.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                }
                true
            } else if (event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter) &&
                (activationKey == event.key || (event.type == KeyEventType.KeyDown && (event.key == Key.DirectionCenter || !editing)))) {
                // Decide activation on key-down. A submitting Enter may finish editing before
                // key-up arrives; that release must not reopen the IME.
                if (event.type == KeyEventType.KeyDown) activationKey = event.key
                if (event.type == KeyEventType.KeyUp) {
                    activationKey = null
                    editing = true
                    keyboard?.show()
                }
                true
            } else if (!editing && event.type == KeyEventType.KeyDown) {
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionLeft -> FocusDirection.Left
                    Key.DirectionRight -> FocusDirection.Right
                    else -> null
                }
                if (direction != null) { focusManager.moveFocus(direction); true }
                else { if (event.nativeKeyEvent.unicodeChar != 0) editing = true; false }
            } else false
        },
        enabled = enabled, readOnly = readOnly,
        label = label, placeholder = placeholder, supportingText = supportingText,
        trailingIcon = trailingIcon, leadingIcon = leadingIcon,
        singleLine = singleLine, maxLines = maxLines, isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions.copy(
            showKeyboardOnFocus = !remote,
            imeAction = if (singleLine && keyboardOptions.imeAction in listOf(ImeAction.Default, ImeAction.Unspecified)) ImeAction.Done else keyboardOptions.imeAction,
        ),
        keyboardActions = actions, interactionSource = interaction)
}
