package com.theveloper.pixelplay.presentation.components.newlook

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.ui.theme.accentFill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Speech recognizer presence, resolved once per process off the main thread. */
internal object VoiceSearchAvailability {
    @Volatile
    var cached: Boolean? = null

    fun intent(prompt: String?): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .apply { if (prompt != null) putExtra(RecognizerIntent.EXTRA_PROMPT, prompt) }

    suspend fun resolve(context: Context): Boolean {
        cached?.let { return it }
        val available = withContext(Dispatchers.IO) {
            runCatching { intent(null).resolveActivity(context.packageManager) != null }.getOrDefault(false)
        }
        cached = available
        return available
    }
}

private enum class SearchTrailing { None, Clear, Voice }

/**
 * The search field in the menu bar: same query as the search screen (the view model's), search
 * IME action, clear, and voice input when a recognizer is installed. A text field takes its colours
 * as values, so here they change once per page, without a fade.
 */
@Composable
internal fun MenuSearchField(
    query: () -> String,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    enabled: Boolean,
    compactMode: Boolean,
    colors: PageColors,
    pendingFocus: Boolean,
    onPendingFocusConsumed: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val contentColor = colors.target.onSecondaryContainer
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val text = query()
    val placeholder = stringResource(R.string.nav_search_placeholder)
    val searchLabel = stringResource(R.string.nav_bar_search)
    val voiceLabel = stringResource(R.string.nav_search_cd_voice)
    val bodyStyle = MaterialTheme.typography.bodyLarge
    val textStyle = remember(bodyStyle, contentColor) {
        bodyStyle.copy(fontSize = 15.sp, lineHeight = 20.sp, color = contentColor)
    }
    val cursorBrush = remember(contentColor) { SolidColor(contentColor) }

    val voiceAvailable by produceState(initialValue = VoiceSearchAvailability.cached ?: false, context) {
        value = VoiceSearchAvailability.resolve(context.applicationContext)
    }
    val latestOnQueryChange by rememberUpdatedState(onQueryChange)
    val latestOnSubmit by rememberUpdatedState(onSubmit)
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
        if (!spoken.isNullOrEmpty()) {
            latestOnQueryChange(spoken)
            latestOnSubmit(spoken)
        }
    }

    LaunchedEffect(pendingFocus, enabled) {
        if (pendingFocus && enabled) {
            // One frame for the field to attach after the route change.
            delay(40L)
            runCatching { focusRequester.requestFocus() }
                .onFailure { Timber.w(it, "Nav search field could not take focus") }
            keyboard?.show()
            onPendingFocusConsumed()
        }
    }

    val trailing = when {
        text.isNotEmpty() -> SearchTrailing.Clear
        voiceAvailable -> SearchTrailing.Voice
        else -> SearchTrailing.None
    }
    val trailingSize = if (compactMode) 40.dp else 46.dp

    Row(
        modifier = modifier.padding(start = 16.dp, end = if (compactMode) 6.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.symbol_search_24),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(24.dp)
        )
        BasicTextField(
            value = text,
            onValueChange = onQueryChange,
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = cursorBrush,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    val current = query()
                    if (current.isNotBlank()) onSubmit(current)
                    keyboard?.hide()
                }
            ),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .semantics { contentDescription = searchLabel },
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = textStyle,
                            color = contentColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )
        Crossfade(
            targetState = trailing,
            label = "NavSearchTrailing",
            modifier = Modifier.size(trailingSize)
        ) { kind ->
            when (kind) {
                SearchTrailing.Clear -> FilledIconButton(
                    onClick = { onQueryChange("") },
                    enabled = enabled,
                    modifier = Modifier.size(trailingSize),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = contentColor.copy(alpha = 0.14f),
                        contentColor = contentColor
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.search_cd_clear_search_query)
                    )
                }
                SearchTrailing.Voice -> FilledIconButton(
                    onClick = {
                        try {
                            voiceLauncher.launch(VoiceSearchAvailability.intent(placeholder))
                        } catch (e: ActivityNotFoundException) {
                            Timber.w(e, "No speech recognizer to handle voice search")
                            VoiceSearchAvailability.cached = false
                        }
                    },
                    enabled = enabled,
                    modifier = Modifier.size(trailingSize),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.target.accentFill,
                        contentColor = colors.target.onPrimary
                    )
                ) {
                    Icon(imageVector = Icons.Rounded.Mic, contentDescription = voiceLabel)
                }
                SearchTrailing.None -> Box(Modifier.size(trailingSize))
            }
        }
    }
}
