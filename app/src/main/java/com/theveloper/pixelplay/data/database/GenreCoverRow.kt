package com.theveloper.pixelplay.data.database

/** A cover among the songs with the tag [genre], which may name several genres ("Rock, Pop"). */
data class GenreCoverRow(val genre: String, val cover: String, val songs: Int)
