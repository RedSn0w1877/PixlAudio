package com.theveloper.pixelplay.presentation.screens.search

import android.content.ActivityNotFoundException
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.VoiceSearchAvailability
import com.theveloper.pixelplay.presentation.components.newlook.forBars
import kotlinx.coroutines.delay
import timber.log.Timber

internal val SearchFieldHeight = 56.dp
private val FieldShape = RoundedCornerShape(28.dp)

/**
 * Where the words are typed. Alone in reading them: a letter composes this field and nothing else of the
 * page. At its end it is emptied, or, as long as there is nothing in it, spoken to where the phone can listen.
 *
 * @param wanted the keyboard was asked for from outside; [onGiven] once it is there.
 * @param onSubmit the search key, or something was said.
 */
@Composable
internal fun SearchField(
    words: () -> String,
    onWords: (String) -> Unit,
    onSubmit: (String) -> Unit,
    wanted: Boolean,
    onGiven: () -> Unit,
    onFocus: (Boolean) -> Unit,
    colors: PageColors,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(wanted) {
        if (!wanted) return@LaunchedEffect
        // One frame for a field that has only just come with its page.
        delay(40L)
        runCatching { focus.requestFocus() }.onFailure { Timber.w(it, "The search field could not take the focus") }
        keyboard?.show()
        onGiven()
    }

    val text = words()
    val name = stringResource(R.string.nav_bar_search)
    val target = colors.target
    // Another colour only comes with another cover, so these may be made in composition.
    val readable = remember(target) { if (colors.dark) target.forBars() else target }
    val style = remember(readable) { PageText.Field.copy(color = readable.onSurface) }
    val hint = if (readable.onSurfaceVariant == target.onSurfaceVariant) colors.quiet else colors.onOff
    val cursor = remember(target) { SolidColor(target.primary) }
    // Words that come from elsewhere (a recent search, the voice) are followed by the cursor.
    var edited by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    BasicTextField(
        value = if (edited.text == text) edited else TextFieldValue(text, TextRange(text.length)),
        onValueChange = {
            edited = it
            if (it.text != words()) onWords(it.text)
        },
        singleLine = true,
        textStyle = style,
        cursorBrush = cursor,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            words().takeIf { it.isNotBlank() }?.let(onSubmit)
            keyboard?.hide()
        }),
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged { onFocus(it.isFocused) }
            .semantics { contentDescription = name },
    ) { field ->
        Row(
            modifier = Modifier.heightIn(min = SearchFieldHeight).clip(FieldShape).drawBehind { drawRect(colors.off()) }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.padding(start = 2.dp).size(48.dp), Alignment.Center) {
                Icon(painterResource(R.drawable.symbol_search_24), tint = colors.onOff, contentDescription = null)
            }
            Box(Modifier.weight(1f).padding(start = 2.dp, end = 4.dp), Alignment.CenterStart) {
                if (text.isEmpty()) BasicText(
                    text = stringResource(R.string.nav_search_placeholder),
                    style = PageText.FieldHint,
                    color = hint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                field()
            }
            if (text.isEmpty()) Listen(colors) {
                onWords(it)
                onSubmit(it)
            } else RowButton(R.drawable.symbol_close_24, stringResource(R.string.search_cd_clear_search_query), colors.onOff) { onWords("") }
        }
    }
}

/** Search by voice, on phones that have something to listen with. */
@Composable
private fun Listen(colors: PageColors, onSaid: (String) -> Unit) {
    val context = LocalContext.current
    val canListen by produceState(initialValue = VoiceSearchAvailability.cached ?: false, context) {
        value = VoiceSearchAvailability.resolve(context.applicationContext)
    }
    if (!canListen) return
    val said by rememberUpdatedState(onSaid)
    val listener = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(said)
    }
    val prompt = stringResource(R.string.nav_search_placeholder)
    RowButton(R.drawable.symbol_mic_24, stringResource(R.string.nav_search_cd_voice), colors.onOff) {
        try {
            listener.launch(VoiceSearchAvailability.intent(prompt))
        } catch (e: ActivityNotFoundException) {
            Timber.w(e, "No speech recognizer to handle voice search")
            VoiceSearchAvailability.cached = false
        }
    }
}
