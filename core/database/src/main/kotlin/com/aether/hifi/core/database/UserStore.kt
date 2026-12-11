package com.aether.hifi.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.aether.hifi.core.common.Playlist
import com.aether.hifi.core.common.PlaylistEntry
import com.aether.hifi.core.common.UserLibraryRepository
import com.aether.hifi.core.common.UserSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val trackUri: String, val addedAt: Long)

@Entity(tableName = "playlists")
data class PlaylistEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long)

@Entity(
    tableName = "playlist_entries",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["playlistId"])],
)
data class PlaylistEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val trackUri: String,
    val addedAt: Long,
)

@Entity(tableName = "play_stats")
data class PlayStatEntity(@PrimaryKey val trackUri: String, val playCount: Int, val lastPlayedAt: Long)

@Dao
interface UserDao {
    @Query("SELECT trackUri FROM favorites")
    fun observeFavorites(): Flow<List<String>>

    @Upsert
    suspend fun upsertFavorite(entity: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE trackUri = :trackUri")
    suspend fun deleteFavorite(trackUri: String)

    @Query("SELECT * FROM playlists ORDER BY createdAt, id")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_entries ORDER BY id")
    fun observeEntries(): Flow<List<PlaylistEntryEntity>>

    @Insert
    suspend fun insertPlaylist(entity: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert
    suspend fun insertEntry(entity: PlaylistEntryEntity)

    @Query("DELETE FROM playlist_entries WHERE id = :entryId")
    suspend fun deleteEntry(entryId: Long)

    @Query("SELECT trackUri FROM play_stats ORDER BY lastPlayedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<String>>

    @Query("SELECT trackUri FROM play_stats ORDER BY playCount DESC, lastPlayedAt DESC LIMIT 100")
    fun observeMostPlayed(): Flow<List<String>>

    @Query("SELECT * FROM play_stats WHERE trackUri = :trackUri")
    suspend fun getStat(trackUri: String): PlayStatEntity?

    @Upsert
    suspend fun upsertStat(entity: PlayStatEntity)
}

/** Separate from the scanned library on purpose: scan data can be rebuilt, favourites and playlists cannot. */
@Database(
    entities = [FavoriteEntity::class, PlaylistEntity::class, PlaylistEntryEntity::class, PlayStatEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
}

class RoomUserLibrary private constructor(private val dao: UserDao) : UserLibraryRepository {

    override val snapshot: Flow<UserSnapshot> = combine(
        dao.observeFavorites(),
        dao.observePlaylists(),
        dao.observeEntries(),
        dao.observeRecent(),
        dao.observeMostPlayed(),
    ) { favorites, playlists, entries, recent, mostPlayed ->
        val byPlaylist = entries.groupBy { it.playlistId }
        UserSnapshot(
            favorites = favorites.toSet(),
            playlists = playlists.map { p ->
                Playlist(p.id, p.name, byPlaylist[p.id].orEmpty().map { PlaylistEntry(it.id, it.trackUri) })
            },
            recentUris = recent,
            mostPlayedUris = mostPlayed,
        )
    }

    override suspend fun setFavorite(trackUri: String, favorite: Boolean) {
        if (favorite) dao.upsertFavorite(FavoriteEntity(trackUri, System.currentTimeMillis()))
        else dao.deleteFavorite(trackUri)
    }

    override suspend fun createPlaylist(name: String): Long =
        dao.insertPlaylist(
            PlaylistEntity(name = name.trim().take(60).ifEmpty { "Untitled playlist" }, createdAt = System.currentTimeMillis()),
        )

    override suspend fun deletePlaylist(id: Long) = dao.deletePlaylist(id)

    override suspend fun addToPlaylist(playlistId: Long, trackUri: String) =
        dao.insertEntry(PlaylistEntryEntity(playlistId = playlistId, trackUri = trackUri, addedAt = System.currentTimeMillis()))

    override suspend fun removeFromPlaylist(entryId: Long) = dao.deleteEntry(entryId)

    override suspend fun recordPlay(trackUri: String) {
        val previous = dao.getStat(trackUri)
        dao.upsertStat(PlayStatEntity(trackUri, (previous?.playCount ?: 0) + 1, System.currentTimeMillis()))
    }

    companion object {
        fun create(context: Context): UserLibraryRepository {
            val db = Room.databaseBuilder(context.applicationContext, UserDatabase::class.java, "user.db").build()
            return RoomUserLibrary(db.userDao())
        }
    }
}
