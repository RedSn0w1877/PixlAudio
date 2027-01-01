package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import java.text.NumberFormat

/** "1,204 songs": the number as it is written here. */
@Composable
internal fun countText(@PluralsRes words: Int, count: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale, count) { NumberFormat.getIntegerInstance(locale).format(count) }
    return pluralStringResource(words, count, number)
}
