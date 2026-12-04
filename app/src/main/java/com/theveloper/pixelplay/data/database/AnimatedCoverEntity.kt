package com.theveloper.pixelplay.data.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * One animated-cover answer per ISRC (data/canvas): a hit with its HLS video, or a miss. Rows
 * expire (`expires_at`): hits after 30 days, misses after 7 ([com.theveloper.pixelplay.data.canvas.CanvasCachePolicy]).
 * The video segments themselves live in a separate size-capped media cache, not here.
 */
@Entity(tableName = "animated_cover_cache")
data class AnimatedCoverEntity(
    @PrimaryKey @ColumnInfo(name = "isrc") val isrc: String,
    @ColumnInfo(name = "source_id") val sourceId: String,
    @ColumnInfo(name = "found") val found: Boolean,
    @ColumnInfo(name = "video_url") val videoUrl: String?,
    @ColumnInfo(name = "shape") val shape: String?,
    @ColumnInfo(name = "preview_frame_url") val previewFrameUrl: String?,
    @ColumnInfo(name = "background_hex") val backgroundHex: String?,
    @ColumnInfo(name = "resolved_at") val resolvedAt: Long,
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
    @ColumnInfo(name = "cached_variant_url") val cachedVariantUrl: String?,
)

@Dao
interface AnimatedCoverDao {
    @Query("SELECT * FROM animated_cover_cache WHERE isrc = :isrc LIMIT 1")
    suspend fun get(isrc: String): AnimatedCoverEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnimatedCoverEntity)

    @Query("DELETE FROM animated_cover_cache WHERE isrc = :isrc")
    suspend fun delete(isrc: String)

    @Query("DELETE FROM animated_cover_cache WHERE expires_at <= :nowMs")
    suspend fun deleteExpired(nowMs: Long)

    @Query("UPDATE animated_cover_cache SET cached_variant_url = :variantUrl WHERE isrc = :isrc")
    suspend fun setCachedVariant(isrc: String, variantUrl: String?)
}
