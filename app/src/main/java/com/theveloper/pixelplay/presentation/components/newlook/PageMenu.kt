package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion

private val MenuShape = RoundedCornerShape(16.dp)

/**
 * The menu behind the three dots of a page, in the page's colours. Put it into one Box with its button
 * and fill it with [PageMenuItem]s.
 */
@Composable
internal fun PageMenu(open: Boolean, onDismiss: () -> Unit, colors: PageColors, items: @Composable ColumnScope.() -> Unit) {
    PageTheme(colors) {
        DropdownMenu(
            expanded = open,
            onDismissRequest = onDismiss,
            offset = DpOffset(0.dp, 4.dp),
            shape = MenuShape,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            content = items,
        )
    }
}

@Composable
internal fun PageMenuItem(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSecondaryContainer
    val motion = rememberIconMotion()
    DropdownMenuItem(
        text = { Text(text, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = { Icon(movingIcon(icon, motion), contentDescription = null, modifier = Modifier.size(22.dp)) },
        colors = MenuDefaults.itemColors(textColor = ink, leadingIconColor = ink),
        onClick = {
            motion.play()
            onClick()
        },
    )
}
