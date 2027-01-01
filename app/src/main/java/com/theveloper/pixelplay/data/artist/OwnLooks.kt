package com.theveloper.pixelplay.data.artist

import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Fetches a small file. Null when it cannot be had, or is larger than it may be. */
fun interface SmallFiles {
    suspend fun get(url: String, atMost: Int): ByteArray?
}

/**
 * Lettering the app's owner has drawn for artists that have none of their own. It lies in a public folder, so a
 * new one needs no new app. The index says which artist each is for, by id, and the sum every picture must have.
 */
internal object OwnLooks {
    const val FOLDER = "https://raw.githubusercontent.com/RedSn0w1877/PixlAudio-iOS/main/remote/artist-looks/"
    const val INDEX = FOLDER + "index.json"
    const val INDEX_BYTES = 512 * 1024
    const val PICTURE_BYTES = 1024 * 1024

    @Serializable
    private class Index(val version: Int = 0, val artists: List<Look> = emptyList())

    @Serializable
    data class Look(
        val name: String = "",
        val spotifyId: String? = null,
        val catalogId: String? = null,
        val image: String = "",
        val sha256: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val Path = Regex("""v\d{1,3}/[a-z0-9][a-z0-9._-]{0,80}\.(webp|png)""")
    private val Sum = Regex("[0-9a-f]{64}")

    /** Null when it cannot be read. What leads out of the folder, or has no sum, is left out. */
    fun read(index: String): List<Look>? = runCatching { json.decodeFromString(Index.serializer(), index) }.getOrNull()
        ?.takeIf { it.version == 1 }
        ?.artists?.filter { Path.matches(it.image) && ".." !in it.image && Sum.matches(it.sha256.lowercase()) }

    /** By id only. A name can belong to somebody else. */
    fun of(looks: List<Look>, catalogId: String): Look? = looks.firstOrNull { it.catalogId == catalogId }

    fun isWhole(look: Look, bytes: ByteArray): Boolean = sha256(bytes) == look.sha256.lowercase()

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
