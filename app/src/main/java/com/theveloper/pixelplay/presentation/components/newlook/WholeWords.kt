package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** The largest letters, from [largest] down to [smallest] sp, with which a text fits and no word is broken in two. */
internal data class WholeWords(private val largest: Int, private val smallest: Int) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit =
        (largest downTo smallest + 1).firstOrNull { size ->
            val set = performLayout(constraints, text, size.sp)
            !set.hasVisualOverflow && (0 until set.lineCount - 1).none { line -> isInWord(text, set.getLineEnd(line)) }
        }?.sp ?: smallest.sp

    /** Chinese and its like may be broken between any two signs. */
    private fun isInWord(text: AnnotatedString, at: Int): Boolean {
        if (at !in 1 until text.length) return false
        fun isPart(sign: Char) = sign.isLetterOrDigit() && !Character.isIdeographic(sign.code) && Character.UnicodeScript.of(sign.code).let { it != Character.UnicodeScript.HIRAGANA && it != Character.UnicodeScript.KATAKANA }
        return isPart(text[at - 1]) && isPart(text[at])
    }
}
