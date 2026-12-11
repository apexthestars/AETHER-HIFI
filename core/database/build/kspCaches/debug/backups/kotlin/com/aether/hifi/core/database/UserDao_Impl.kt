package com.aether.hifi.core.database

import androidx.room.EntityDeleteOrUpdateAdapter
import androidx.room.EntityInsertAdapter
import androidx.room.EntityUpsertAdapter
import androidx.room.RoomDatabase
import androidx.room.coroutines.createFlow
import androidx.room.util.getColumnIndexOrThrow
import androidx.room.util.performSuspending
import androidx.sqlite.SQLiteStatement
import javax.`annotation`.processing.Generated
import kotlin.Int
import kotlin.Long
import kotlin.String
import kotlin.Suppress
import kotlin.Unit
import kotlin.collections.List
import kotlin.collections.MutableList
import kotlin.collections.mutableListOf
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.Flow

@Generated(value = ["androidx.room.RoomProcessor"])
@Suppress(names = ["UNCHECKED_CAST", "DEPRECATION", "REDUNDANT_PROJECTION", "REMOVAL"])
public class UserDao_Impl(
  __db: RoomDatabase,
) : UserDao {
  private val __db: RoomDatabase

  private val __insertAdapterOfPlaylistEntity: EntityInsertAdapter<PlaylistEntity>

  private val __insertAdapterOfPlaylistEntryEntity: EntityInsertAdapter<PlaylistEntryEntity>

  private val __upsertAdapterOfFavoriteEntity: EntityUpsertAdapter<FavoriteEntity>

  private val __upsertAdapterOfPlayStatEntity: EntityUpsertAdapter<PlayStatEntity>
  init {
    this.__db = __db
    this.__insertAdapterOfPlaylistEntity = object : EntityInsertAdapter<PlaylistEntity>() {
      protected override fun createQuery(): String = "INSERT OR ABORT INTO `playlists` (`id`,`name`,`createdAt`) VALUES (nullif(?, 0),?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: PlaylistEntity) {
        statement.bindLong(1, entity.id)
        statement.bindText(2, entity.name)
        statement.bindLong(3, entity.createdAt)
      }
    }
    this.__insertAdapterOfPlaylistEntryEntity = object : EntityInsertAdapter<PlaylistEntryEntity>() {
      protected override fun createQuery(): String = "INSERT OR ABORT INTO `playlist_entries` (`id`,`playlistId`,`trackUri`,`addedAt`) VALUES (nullif(?, 0),?,?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: PlaylistEntryEntity) {
        statement.bindLong(1, entity.id)
        statement.bindLong(2, entity.playlistId)
        statement.bindText(3, entity.trackUri)
        statement.bindLong(4, entity.addedAt)
      }
    }
    this.__upsertAdapterOfFavoriteEntity = EntityUpsertAdapter<FavoriteEntity>(object : EntityInsertAdapter<FavoriteEntity>() {
      protected override fun createQuery(): String = "INSERT INTO `favorites` (`trackUri`,`addedAt`) VALUES (?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: FavoriteEntity) {
        statement.bindText(1, entity.trackUri)
        statement.bindLong(2, entity.addedAt)
      }
    }, object : EntityDeleteOrUpdateAdapter<FavoriteEntity>() {
      protected override fun createQuery(): String = "UPDATE `favorites` SET `trackUri` = ?,`addedAt` = ? WHERE `trackUri` = ?"

      protected override fun bind(statement: SQLiteStatement, entity: FavoriteEntity) {
        statement.bindText(1, entity.trackUri)
        statement.bindLong(2, entity.addedAt)
        statement.bindText(3, entity.trackUri)
      }
    })
    this.__upsertAdapterOfPlayStatEntity = EntityUpsertAdapter<PlayStatEntity>(object : EntityInsertAdapter<PlayStatEntity>() {
      protected override fun createQuery(): String = "INSERT INTO `play_stats` (`trackUri`,`playCount`,`lastPlayedAt`) VALUES (?,?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: PlayStatEntity) {
        statement.bindText(1, entity.trackUri)
        statement.bindLong(2, entity.playCount.toLong())
        statement.bindLong(3, entity.lastPlayedAt)
      }
    }, object : EntityDeleteOrUpdateAdapter<PlayStatEntity>() {
      protected override fun createQuery(): String = "UPDATE `play_stats` SET `trackUri` = ?,`playCount` = ?,`lastPlayedAt` = ? WHERE `trackUri` = ?"

      protected override fun bind(statement: SQLiteStatement, entity: PlayStatEntity) {
        statement.bindText(1, entity.trackUri)
        statement.bindLong(2, entity.playCount.toLong())
        statement.bindLong(3, entity.lastPlayedAt)
        statement.bindText(4, entity.trackUri)
      }
    })
  }

  public override suspend fun insertPlaylist(entity: PlaylistEntity): Long = performSuspending(__db, false, true) { _connection ->
    val _result: Long = __insertAdapterOfPlaylistEntity.insertAndReturnId(_connection, entity)
    _result
  }

  public override suspend fun insertEntry(entity: PlaylistEntryEntity): Unit = performSuspending(__db, false, true) { _connection ->
    __insertAdapterOfPlaylistEntryEntity.insert(_connection, entity)
  }

  public override suspend fun upsertFavorite(entity: FavoriteEntity): Unit = performSuspending(__db, false, true) { _connection ->
    __upsertAdapterOfFavoriteEntity.upsert(_connection, entity)
  }

  public override suspend fun upsertStat(entity: PlayStatEntity): Unit = performSuspending(__db, false, true) { _connection ->
    __upsertAdapterOfPlayStatEntity.upsert(_connection, entity)
  }

  public override fun observeFavorites(): Flow<List<String>> {
    val _sql: String = "SELECT trackUri FROM favorites"
    return createFlow(__db, false, arrayOf("favorites")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _result: MutableList<String> = mutableListOf()
        while (_stmt.step()) {
          val _item: String
          _item = _stmt.getText(0)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override fun observePlaylists(): Flow<List<PlaylistEntity>> {
    val _sql: String = "SELECT * FROM playlists ORDER BY createdAt, id"
    return createFlow(__db, false, arrayOf("playlists")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _columnIndexOfId: Int = getColumnIndexOrThrow(_stmt, "id")
        val _columnIndexOfName: Int = getColumnIndexOrThrow(_stmt, "name")
        val _columnIndexOfCreatedAt: Int = getColumnIndexOrThrow(_stmt, "createdAt")
        val _result: MutableList<PlaylistEntity> = mutableListOf()
        while (_stmt.step()) {
          val _item: PlaylistEntity
          val _tmpId: Long
          _tmpId = _stmt.getLong(_columnIndexOfId)
          val _tmpName: String
          _tmpName = _stmt.getText(_columnIndexOfName)
          val _tmpCreatedAt: Long
          _tmpCreatedAt = _stmt.getLong(_columnIndexOfCreatedAt)
          _item = PlaylistEntity(_tmpId,_tmpName,_tmpCreatedAt)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override fun observeEntries(): Flow<List<PlaylistEntryEntity>> {
    val _sql: String = "SELECT * FROM playlist_entries ORDER BY id"
    return createFlow(__db, false, arrayOf("playlist_entries")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _columnIndexOfId: Int = getColumnIndexOrThrow(_stmt, "id")
        val _columnIndexOfPlaylistId: Int = getColumnIndexOrThrow(_stmt, "playlistId")
        val _columnIndexOfTrackUri: Int = getColumnIndexOrThrow(_stmt, "trackUri")
        val _columnIndexOfAddedAt: Int = getColumnIndexOrThrow(_stmt, "addedAt")
        val _result: MutableList<PlaylistEntryEntity> = mutableListOf()
        while (_stmt.step()) {
          val _item: PlaylistEntryEntity
          val _tmpId: Long
          _tmpId = _stmt.getLong(_columnIndexOfId)
          val _tmpPlaylistId: Long
          _tmpPlaylistId = _stmt.getLong(_columnIndexOfPlaylistId)
          val _tmpTrackUri: String
          _tmpTrackUri = _stmt.getText(_columnIndexOfTrackUri)
          val _tmpAddedAt: Long
          _tmpAddedAt = _stmt.getLong(_columnIndexOfAddedAt)
          _item = PlaylistEntryEntity(_tmpId,_tmpPlaylistId,_tmpTrackUri,_tmpAddedAt)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override fun observeRecent(): Flow<List<String>> {
    val _sql: String = "SELECT trackUri FROM play_stats ORDER BY lastPlayedAt DESC LIMIT 100"
    return createFlow(__db, false, arrayOf("play_stats")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _result: MutableList<String> = mutableListOf()
        while (_stmt.step()) {
          val _item: String
          _item = _stmt.getText(0)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override fun observeMostPlayed(): Flow<List<String>> {
    val _sql: String = "SELECT trackUri FROM play_stats ORDER BY playCount DESC, lastPlayedAt DESC LIMIT 100"
    return createFlow(__db, false, arrayOf("play_stats")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _result: MutableList<String> = mutableListOf()
        while (_stmt.step()) {
          val _item: String
          _item = _stmt.getText(0)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun getStat(trackUri: String): PlayStatEntity? {
    val _sql: String = "SELECT * FROM play_stats WHERE trackUri = ?"
    return performSuspending(__db, true, false) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindText(_argIndex, trackUri)
        val _columnIndexOfTrackUri: Int = getColumnIndexOrThrow(_stmt, "trackUri")
        val _columnIndexOfPlayCount: Int = getColumnIndexOrThrow(_stmt, "playCount")
        val _columnIndexOfLastPlayedAt: Int = getColumnIndexOrThrow(_stmt, "lastPlayedAt")
        val _result: PlayStatEntity?
        if (_stmt.step()) {
          val _tmpTrackUri: String
          _tmpTrackUri = _stmt.getText(_columnIndexOfTrackUri)
          val _tmpPlayCount: Int
          _tmpPlayCount = _stmt.getLong(_columnIndexOfPlayCount).toInt()
          val _tmpLastPlayedAt: Long
          _tmpLastPlayedAt = _stmt.getLong(_columnIndexOfLastPlayedAt)
          _result = PlayStatEntity(_tmpTrackUri,_tmpPlayCount,_tmpLastPlayedAt)
        } else {
          _result = null
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun deleteFavorite(trackUri: String) {
    val _sql: String = "DELETE FROM favorites WHERE trackUri = ?"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindText(_argIndex, trackUri)
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun deletePlaylist(id: Long) {
    val _sql: String = "DELETE FROM playlists WHERE id = ?"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindLong(_argIndex, id)
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun deleteEntry(entryId: Long) {
    val _sql: String = "DELETE FROM playlist_entries WHERE id = ?"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindLong(_argIndex, entryId)
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public companion object {
    public fun getRequiredConverters(): List<KClass<*>> = emptyList()
  }
}
