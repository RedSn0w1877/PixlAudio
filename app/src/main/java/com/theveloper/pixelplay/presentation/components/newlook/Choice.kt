package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.runtime.Immutable

/** What is chosen in a list. [placeOf] says as which one, counted from 1. */
@Immutable
internal class Choice<T>(val isActive: Boolean, val ids: Set<T>, val placeOf: (T) -> Int?) {
    /** Null while nobody is choosing. */
    fun of(id: T): Boolean? = if (isActive) id in ids else null
    fun numberOf(id: T): Int? = if (isActive && id in ids) placeOf(id) else null
}
