package com.aether.hifi.library

import androidx.room.EntityDeleteOrUpdateAdapter
import androidx.room.EntityInsertAdapter
import androidx.room.EntityUpsertAdapter
import androidx.room.RoomDatabase
import androidx.room.coroutines.createFlow
import androidx.room.util.appendPlaceholders
import androidx.room.util.getColumnIndexOrThrow
import androidx.room.util.performSuspending
import androidx.sqlite.SQLiteStatement
import javax.`annotation`.processing.Generated
import kotlin.Boolean
import kotlin.Int
import kotlin.Long
import kotlin.String
import kotlin.Suppress
import kotlin.Unit
import kotlin.collections.List
import kotlin.collections.MutableList
import kotlin.collections.mutableListOf
import kotlin.reflect.KClass
import kotlin.text.StringBuilder
import kotlinx.coroutines.flow.Flow

@Generated(value = ["androidx.room.RoomProcessor"])
@Suppress(names = ["UNCHECKED_CAST", "DEPRECATION", "REDUNDANT_PROJECTION", "REMOVAL"])
public class TrackDao_Impl(
  __db: RoomDatabase,
) : TrackDao {
  private val __db: RoomDatabase

  private val __upsertAdapterOfTrackEntity: EntityUpsertAdapter<TrackEntity>
  init {
    this.__db = __db
    this.__upsertAdapterOfTrackEntity = EntityUpsertAdapter<TrackEntity>(object : EntityInsertAdapter<TrackEntity>() {
      protected override fun createQuery(): String = "INSERT INTO `tracks` (`id`,`uri`,`treeUri`,`fileName`,`title`,`artist`,`album`,`albumArtist`,`genre`,`year`,`trackNumber`,`durationMs`,`codec`,`isLossless`,`sampleRateHz`,`bitDepth`,`channels`,`bitrateKbps`,`sizeBytes`,`lastModified`,`formatSource`,`quality`) VALUES (nullif(?, 0),?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: TrackEntity) {
        statement.bindLong(1, entity.id)
        statement.bindText(2, entity.uri)
        statement.bindText(3, entity.treeUri)
        statement.bindText(4, entity.fileName)
        statement.bindText(5, entity.title)
        val _tmpArtist: String? = entity.artist
        if (_tmpArtist == null) {
          statement.bindNull(6)
        } else {
          statement.bindText(6, _tmpArtist)
        }
        val _tmpAlbum: String? = entity.album
        if (_tmpAlbum == null) {
          statement.bindNull(7)
        } else {
          statement.bindText(7, _tmpAlbum)
        }
        val _tmpAlbumArtist: String? = entity.albumArtist
        if (_tmpAlbumArtist == null) {
          statement.bindNull(8)
        } else {
          statement.bindText(8, _tmpAlbumArtist)
        }
        val _tmpGenre: String? = entity.genre
        if (_tmpGenre == null) {
          statement.bindNull(9)
        } else {
          statement.bindText(9, _tmpGenre)
        }
        val _tmpYear: Int? = entity.year
        if (_tmpYear == null) {
          statement.bindNull(10)
        } else {
          statement.bindLong(10, _tmpYear.toLong())
        }
        val _tmpTrackNumber: Int? = entity.trackNumber
        if (_tmpTrackNumber == null) {
          statement.bindNull(11)
        } else {
          statement.bindLong(11, _tmpTrackNumber.toLong())
        }
        val _tmpDurationMs: Long? = entity.durationMs
        if (_tmpDurationMs == null) {
          statement.bindNull(12)
        } else {
          statement.bindLong(12, _tmpDurationMs)
        }
        val _tmpCodec: String? = entity.codec
        if (_tmpCodec == null) {
          statement.bindNull(13)
        } else {
          statement.bindText(13, _tmpCodec)
        }
        val _tmp: Int = if (entity.isLossless) 1 else 0
        statement.bindLong(14, _tmp.toLong())
        val _tmpSampleRateHz: Int? = entity.sampleRateHz
        if (_tmpSampleRateHz == null) {
          statement.bindNull(15)
        } else {
          statement.bindLong(15, _tmpSampleRateHz.toLong())
        }
        val _tmpBitDepth: Int? = entity.bitDepth
        if (_tmpBitDepth == null) {
          statement.bindNull(16)
        } else {
          statement.bindLong(16, _tmpBitDepth.toLong())
        }
        val _tmpChannels: Int? = entity.channels
        if (_tmpChannels == null) {
          statement.bindNull(17)
        } else {
          statement.bindLong(17, _tmpChannels.toLong())
        }
        val _tmpBitrateKbps: Int? = entity.bitrateKbps
        if (_tmpBitrateKbps == null) {
          statement.bindNull(18)
        } else {
          statement.bindLong(18, _tmpBitrateKbps.toLong())
        }
        statement.bindLong(19, entity.sizeBytes)
        statement.bindLong(20, entity.lastModified)
        statement.bindText(21, entity.formatSource)
        statement.bindText(22, entity.quality)
      }
    }, object : EntityDeleteOrUpdateAdapter<TrackEntity>() {
      protected override fun createQuery(): String = "UPDATE `tracks` SET `id` = ?,`uri` = ?,`treeUri` = ?,`fileName` = ?,`title` = ?,`artist` = ?,`album` = ?,`albumArtist` = ?,`genre` = ?,`year` = ?,`trackNumber` = ?,`durationMs` = ?,`codec` = ?,`isLossless` = ?,`sampleRateHz` = ?,`bitDepth` = ?,`channels` = ?,`bitrateKbps` = ?,`sizeBytes` = ?,`lastModified` = ?,`formatSource` = ?,`quality` = ? WHERE `id` = ?"

      protected override fun bind(statement: SQLiteStatement, entity: TrackEntity) {
        statement.bindLong(1, entity.id)
        statement.bindText(2, entity.uri)
        statement.bindText(3, entity.treeUri)
        statement.bindText(4, entity.fileName)
        statement.bindText(5, entity.title)
        val _tmpArtist: String? = entity.artist
        if (_tmpArtist == null) {
          statement.bindNull(6)
        } else {
          statement.bindText(6, _tmpArtist)
        }
        val _tmpAlbum: String? = entity.album
        if (_tmpAlbum == null) {
          statement.bindNull(7)
        } else {
          statement.bindText(7, _tmpAlbum)
        }
        val _tmpAlbumArtist: String? = entity.albumArtist
        if (_tmpAlbumArtist == null) {
          statement.bindNull(8)
        } else {
          statement.bindText(8, _tmpAlbumArtist)
        }
        val _tmpGenre: String? = entity.genre
        if (_tmpGenre == null) {
          statement.bindNull(9)
        } else {
          statement.bindText(9, _tmpGenre)
        }
        val _tmpYear: Int? = entity.year
        if (_tmpYear == null) {
          statement.bindNull(10)
        } else {
          statement.bindLong(10, _tmpYear.toLong())
        }
        val _tmpTrackNumber: Int? = entity.trackNumber
        if (_tmpTrackNumber == null) {
          statement.bindNull(11)
        } else {
          statement.bindLong(11, _tmpTrackNumber.toLong())
        }
        val _tmpDurationMs: Long? = entity.durationMs
        if (_tmpDurationMs == null) {
          statement.bindNull(12)
        } else {
          statement.bindLong(12, _tmpDurationMs)
        }
        val _tmpCodec: String? = entity.codec
        if (_tmpCodec == null) {
          statement.bindNull(13)
        } else {
          statement.bindText(13, _tmpCodec)
        }
        val _tmp: Int = if (entity.isLossless) 1 else 0
        statement.bindLong(14, _tmp.toLong())
        val _tmpSampleRateHz: Int? = entity.sampleRateHz
        if (_tmpSampleRateHz == null) {
          statement.bindNull(15)
        } else {
          statement.bindLong(15, _tmpSampleRateHz.toLong())
        }
        val _tmpBitDepth: Int? = entity.bitDepth
        if (_tmpBitDepth == null) {
          statement.bindNull(16)
        } else {
          statement.bindLong(16, _tmpBitDepth.toLong())
        }
        val _tmpChannels: Int? = entity.channels
        if (_tmpChannels == null) {
          statement.bindNull(17)
        } else {
          statement.bindLong(17, _tmpChannels.toLong())
        }
        val _tmpBitrateKbps: Int? = entity.bitrateKbps
        if (_tmpBitrateKbps == null) {
          statement.bindNull(18)
        } else {
          statement.bindLong(18, _tmpBitrateKbps.toLong())
        }
        statement.bindLong(19, entity.sizeBytes)
        statement.bindLong(20, entity.lastModified)
        statement.bindText(21, entity.formatSource)
        statement.bindText(22, entity.quality)
        statement.bindLong(23, entity.id)
      }
    })
  }

  public override suspend fun upsert(entity: TrackEntity): Unit = performSuspending(__db, false, true) { _connection ->
    __upsertAdapterOfTrackEntity.upsert(_connection, entity)
  }

  public override fun observeAll(): Flow<List<TrackEntity>> {
    val _sql: String = "SELECT * FROM tracks ORDER BY COALESCE(artist, '') COLLATE NOCASE, COALESCE(album, '') COLLATE NOCASE, COALESCE(trackNumber, 0), title COLLATE NOCASE"
    return createFlow(__db, false, arrayOf("tracks")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        val _columnIndexOfId: Int = getColumnIndexOrThrow(_stmt, "id")
        val _columnIndexOfUri: Int = getColumnIndexOrThrow(_stmt, "uri")
        val _columnIndexOfTreeUri: Int = getColumnIndexOrThrow(_stmt, "treeUri")
        val _columnIndexOfFileName: Int = getColumnIndexOrThrow(_stmt, "fileName")
        val _columnIndexOfTitle: Int = getColumnIndexOrThrow(_stmt, "title")
        val _columnIndexOfArtist: Int = getColumnIndexOrThrow(_stmt, "artist")
        val _columnIndexOfAlbum: Int = getColumnIndexOrThrow(_stmt, "album")
        val _columnIndexOfAlbumArtist: Int = getColumnIndexOrThrow(_stmt, "albumArtist")
        val _columnIndexOfGenre: Int = getColumnIndexOrThrow(_stmt, "genre")
        val _columnIndexOfYear: Int = getColumnIndexOrThrow(_stmt, "year")
        val _columnIndexOfTrackNumber: Int = getColumnIndexOrThrow(_stmt, "trackNumber")
        val _columnIndexOfDurationMs: Int = getColumnIndexOrThrow(_stmt, "durationMs")
        val _columnIndexOfCodec: Int = getColumnIndexOrThrow(_stmt, "codec")
        val _columnIndexOfIsLossless: Int = getColumnIndexOrThrow(_stmt, "isLossless")
        val _columnIndexOfSampleRateHz: Int = getColumnIndexOrThrow(_stmt, "sampleRateHz")
        val _columnIndexOfBitDepth: Int = getColumnIndexOrThrow(_stmt, "bitDepth")
        val _columnIndexOfChannels: Int = getColumnIndexOrThrow(_stmt, "channels")
        val _columnIndexOfBitrateKbps: Int = getColumnIndexOrThrow(_stmt, "bitrateKbps")
        val _columnIndexOfSizeBytes: Int = getColumnIndexOrThrow(_stmt, "sizeBytes")
        val _columnIndexOfLastModified: Int = getColumnIndexOrThrow(_stmt, "lastModified")
        val _columnIndexOfFormatSource: Int = getColumnIndexOrThrow(_stmt, "formatSource")
        val _columnIndexOfQuality: Int = getColumnIndexOrThrow(_stmt, "quality")
        val _result: MutableList<TrackEntity> = mutableListOf()
        while (_stmt.step()) {
          val _item: TrackEntity
          val _tmpId: Long
          _tmpId = _stmt.getLong(_columnIndexOfId)
          val _tmpUri: String
          _tmpUri = _stmt.getText(_columnIndexOfUri)
          val _tmpTreeUri: String
          _tmpTreeUri = _stmt.getText(_columnIndexOfTreeUri)
          val _tmpFileName: String
          _tmpFileName = _stmt.getText(_columnIndexOfFileName)
          val _tmpTitle: String
          _tmpTitle = _stmt.getText(_columnIndexOfTitle)
          val _tmpArtist: String?
          if (_stmt.isNull(_columnIndexOfArtist)) {
            _tmpArtist = null
          } else {
            _tmpArtist = _stmt.getText(_columnIndexOfArtist)
          }
          val _tmpAlbum: String?
          if (_stmt.isNull(_columnIndexOfAlbum)) {
            _tmpAlbum = null
          } else {
            _tmpAlbum = _stmt.getText(_columnIndexOfAlbum)
          }
          val _tmpAlbumArtist: String?
          if (_stmt.isNull(_columnIndexOfAlbumArtist)) {
            _tmpAlbumArtist = null
          } else {
            _tmpAlbumArtist = _stmt.getText(_columnIndexOfAlbumArtist)
          }
          val _tmpGenre: String?
          if (_stmt.isNull(_columnIndexOfGenre)) {
            _tmpGenre = null
          } else {
            _tmpGenre = _stmt.getText(_columnIndexOfGenre)
          }
          val _tmpYear: Int?
          if (_stmt.isNull(_columnIndexOfYear)) {
            _tmpYear = null
          } else {
            _tmpYear = _stmt.getLong(_columnIndexOfYear).toInt()
          }
          val _tmpTrackNumber: Int?
          if (_stmt.isNull(_columnIndexOfTrackNumber)) {
            _tmpTrackNumber = null
          } else {
            _tmpTrackNumber = _stmt.getLong(_columnIndexOfTrackNumber).toInt()
          }
          val _tmpDurationMs: Long?
          if (_stmt.isNull(_columnIndexOfDurationMs)) {
            _tmpDurationMs = null
          } else {
            _tmpDurationMs = _stmt.getLong(_columnIndexOfDurationMs)
          }
          val _tmpCodec: String?
          if (_stmt.isNull(_columnIndexOfCodec)) {
            _tmpCodec = null
          } else {
            _tmpCodec = _stmt.getText(_columnIndexOfCodec)
          }
          val _tmpIsLossless: Boolean
          val _tmp: Int
          _tmp = _stmt.getLong(_columnIndexOfIsLossless).toInt()
          _tmpIsLossless = _tmp != 0
          val _tmpSampleRateHz: Int?
          if (_stmt.isNull(_columnIndexOfSampleRateHz)) {
            _tmpSampleRateHz = null
          } else {
            _tmpSampleRateHz = _stmt.getLong(_columnIndexOfSampleRateHz).toInt()
          }
          val _tmpBitDepth: Int?
          if (_stmt.isNull(_columnIndexOfBitDepth)) {
            _tmpBitDepth = null
          } else {
            _tmpBitDepth = _stmt.getLong(_columnIndexOfBitDepth).toInt()
          }
          val _tmpChannels: Int?
          if (_stmt.isNull(_columnIndexOfChannels)) {
            _tmpChannels = null
          } else {
            _tmpChannels = _stmt.getLong(_columnIndexOfChannels).toInt()
          }
          val _tmpBitrateKbps: Int?
          if (_stmt.isNull(_columnIndexOfBitrateKbps)) {
            _tmpBitrateKbps = null
          } else {
            _tmpBitrateKbps = _stmt.getLong(_columnIndexOfBitrateKbps).toInt()
          }
          val _tmpSizeBytes: Long
          _tmpSizeBytes = _stmt.getLong(_columnIndexOfSizeBytes)
          val _tmpLastModified: Long
          _tmpLastModified = _stmt.getLong(_columnIndexOfLastModified)
          val _tmpFormatSource: String
          _tmpFormatSource = _stmt.getText(_columnIndexOfFormatSource)
          val _tmpQuality: String
          _tmpQuality = _stmt.getText(_columnIndexOfQuality)
          _item = TrackEntity(_tmpId,_tmpUri,_tmpTreeUri,_tmpFileName,_tmpTitle,_tmpArtist,_tmpAlbum,_tmpAlbumArtist,_tmpGenre,_tmpYear,_tmpTrackNumber,_tmpDurationMs,_tmpCodec,_tmpIsLossless,_tmpSampleRateHz,_tmpBitDepth,_tmpChannels,_tmpBitrateKbps,_tmpSizeBytes,_tmpLastModified,_tmpFormatSource,_tmpQuality)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun index(treeUri: String): List<TrackIndexRow> {
    val _sql: String = "SELECT id, uri, lastModified, sizeBytes FROM tracks WHERE treeUri = ?"
    return performSuspending(__db, true, false) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindText(_argIndex, treeUri)
        val _columnIndexOfId: Int = 0
        val _columnIndexOfUri: Int = 1
        val _columnIndexOfLastModified: Int = 2
        val _columnIndexOfSizeBytes: Int = 3
        val _result: MutableList<TrackIndexRow> = mutableListOf()
        while (_stmt.step()) {
          val _item: TrackIndexRow
          val _tmpId: Long
          _tmpId = _stmt.getLong(_columnIndexOfId)
          val _tmpUri: String
          _tmpUri = _stmt.getText(_columnIndexOfUri)
          val _tmpLastModified: Long
          _tmpLastModified = _stmt.getLong(_columnIndexOfLastModified)
          val _tmpSizeBytes: Long
          _tmpSizeBytes = _stmt.getLong(_columnIndexOfSizeBytes)
          _item = TrackIndexRow(_tmpId,_tmpUri,_tmpLastModified,_tmpSizeBytes)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun deleteByIds(ids: List<Long>) {
    val _stringBuilder: StringBuilder = StringBuilder()
    _stringBuilder.append("DELETE FROM tracks WHERE id IN (")
    val _inputSize: Int = ids.size
    appendPlaceholders(_stringBuilder, _inputSize)
    _stringBuilder.append(")")
    val _sql: String = _stringBuilder.toString()
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        for (_item: Long in ids) {
          _stmt.bindLong(_argIndex, _item)
          _argIndex++
        }
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun deleteByTree(treeUri: String) {
    val _sql: String = "DELETE FROM tracks WHERE treeUri = ?"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindText(_argIndex, treeUri)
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
