package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R

private val FieldShape = RoundedCornerShape(24.dp)

/** A line to search in, as high as the buttons at the top of a page. */
@Composable
internal fun PageField(
    text: String,
    onText: (String) -> Unit,
    hint: String,
    onDone: () -> Unit,
    colors: PageColors,
    modifier: Modifier = Modifier,
) {
    val ink = colors.target.onSecondaryContainer
    BasicTextField(
        value = text,
        onValueChange = onText,
        modifier = modifier.semantics { contentDescription = hint },
        singleLine = true,
        textStyle = PageText.RowTitle.copy(color = ink),
        cursorBrush = SolidColor(ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
    ) { field ->
        Row(
            modifier = Modifier.heightIn(min = 48.dp).clip(FieldShape).drawBehind { drawRect(colors.box()) }.padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.symbol_search_24), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(22.dp))
            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                if (text.isEmpty()) BasicText(hint, style = PageText.RowTitle, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            if (text.isNotEmpty()) RowButton(R.drawable.symbol_close_24, stringResource(R.string.common_clear), colors.onBox) { onText("") }
        }
    }
}
