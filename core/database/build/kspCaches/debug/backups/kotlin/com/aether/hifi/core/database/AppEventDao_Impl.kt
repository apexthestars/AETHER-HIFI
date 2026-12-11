package com.aether.hifi.core.database

import androidx.room.EntityInsertAdapter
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
public class AppEventDao_Impl(
  __db: RoomDatabase,
) : AppEventDao {
  private val __db: RoomDatabase

  private val __insertAdapterOfAppEventEntity: EntityInsertAdapter<AppEventEntity>
  init {
    this.__db = __db
    this.__insertAdapterOfAppEventEntity = object : EntityInsertAdapter<AppEventEntity>() {
      protected override fun createQuery(): String = "INSERT OR ABORT INTO `app_events` (`id`,`timestampMs`,`category`,`message`) VALUES (nullif(?, 0),?,?,?)"

      protected override fun bind(statement: SQLiteStatement, entity: AppEventEntity) {
        statement.bindLong(1, entity.id)
        statement.bindLong(2, entity.timestampMs)
        statement.bindText(3, entity.category)
        statement.bindText(4, entity.message)
      }
    }
  }

  public override suspend fun insert(event: AppEventEntity): Unit = performSuspending(__db, false, true) { _connection ->
    __insertAdapterOfAppEventEntity.insert(_connection, event)
  }

  public override fun observeRecent(limit: Int): Flow<List<AppEventEntity>> {
    val _sql: String = "SELECT * FROM app_events ORDER BY timestampMs DESC, id DESC LIMIT ?"
    return createFlow(__db, false, arrayOf("app_events")) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindLong(_argIndex, limit.toLong())
        val _columnIndexOfId: Int = getColumnIndexOrThrow(_stmt, "id")
        val _columnIndexOfTimestampMs: Int = getColumnIndexOrThrow(_stmt, "timestampMs")
        val _columnIndexOfCategory: Int = getColumnIndexOrThrow(_stmt, "category")
        val _columnIndexOfMessage: Int = getColumnIndexOrThrow(_stmt, "message")
        val _result: MutableList<AppEventEntity> = mutableListOf()
        while (_stmt.step()) {
          val _item: AppEventEntity
          val _tmpId: Long
          _tmpId = _stmt.getLong(_columnIndexOfId)
          val _tmpTimestampMs: Long
          _tmpTimestampMs = _stmt.getLong(_columnIndexOfTimestampMs)
          val _tmpCategory: String
          _tmpCategory = _stmt.getText(_columnIndexOfCategory)
          val _tmpMessage: String
          _tmpMessage = _stmt.getText(_columnIndexOfMessage)
          _item = AppEventEntity(_tmpId,_tmpTimestampMs,_tmpCategory,_tmpMessage)
          _result.add(_item)
        }
        _result
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun trim(keep: Int) {
    val _sql: String = "DELETE FROM app_events WHERE id NOT IN (SELECT id FROM app_events ORDER BY timestampMs DESC, id DESC LIMIT ?)"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
        var _argIndex: Int = 1
        _stmt.bindLong(_argIndex, keep.toLong())
        _stmt.step()
      } finally {
        _stmt.close()
      }
    }
  }

  public override suspend fun clear() {
    val _sql: String = "DELETE FROM app_events"
    return performSuspending(__db, false, true) { _connection ->
      val _stmt: SQLiteStatement = _connection.prepare(_sql)
      try {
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
