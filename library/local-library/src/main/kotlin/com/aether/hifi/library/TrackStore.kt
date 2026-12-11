package com.aether.hifi.library

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.aether.hifi.core.common.AudioQuality
import com.aether.hifi.core.common.FormatSource
import com.aether.hifi.core.common.Track
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "tracks",
    indices = [Index(value = ["uri"], unique = true), Index(value = ["treeUri"])],
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val treeUri: String,
    val fileName: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val genre: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long?,
    val codec: String?,
    val isLossless: Boolean,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
    val channels: Int?,
    val bitrateKbps: Int?,
    val sizeBytes: Long,
    val lastModified: Long,
    val formatSource: String,
    val quality: String,
)

data class TrackIndexRow(val id: Long, val uri: String, val lastModified: Long, val sizeBytes: Long)

@Dao
interface TrackDao {
    @Query(
        "SELECT * FROM tracks ORDER BY COALESCE(artist, '') COLLATE NOCASE, " +
            "COALESCE(album, '') COLLATE NOCASE, COALESCE(trackNumber, 0), title COLLATE NOCASE",
    )
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT id, uri, lastModified, sizeBytes FROM tracks WHERE treeUri = :treeUri")
    suspend fun index(treeUri: String): List<TrackIndexRow>

    @Upsert
    suspend fun upsert(entity: TrackEntity)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM tracks WHERE treeUri = :treeUri")
    suspend fun deleteByTree(treeUri: String)
}

@Database(entities = [TrackEntity::class], version = 1, exportSchema = true)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
}

internal fun TrackEntity.toTrack() = Track(
    id = id, uri = uri, treeUri = treeUri, fileName = fileName, title = title, artist = artist,
    album = album, albumArtist = albumArtist, genre = genre, year = year, trackNumber = trackNumber,
    durationMs = durationMs, codec = codec, isLossless = isLossless, sampleRateHz = sampleRateHz,
    bitDepth = bitDepth, channels = channels, bitrateKbps = bitrateKbps, sizeBytes = sizeBytes,
    formatSource = FormatSource.entries.firstOrNull { it.name == formatSource } ?: FormatSource.Unknown,
    quality = AudioQuality.entries.firstOrNull { it.name == quality } ?: AudioQuality.Standard,
    lastModifiedMs = lastModified,
)
