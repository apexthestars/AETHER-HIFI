package com.aether.hifi.core.database

import android.content.Context
import com.aether.hifi.core.common.AppEvent
import com.aether.hifi.core.common.EventLog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomEventLog(
    private val dao: AppEventDao,
    private val keep: Int = 500,
) : EventLog {

    override suspend fun record(category: String, message: String) {
        dao.insert(AppEventEntity(timestampMs = System.currentTimeMillis(), category = category, message = message))
        dao.trim(keep)
    }

    override fun observeRecent(limit: Int): Flow<List<AppEvent>> =
        dao.observeRecent(limit).map { rows ->
            rows.map { AppEvent(it.id, it.timestampMs, it.category, it.message) }
        }

    override suspend fun clear() = dao.clear()

    companion object {
        /** Creates the event log backed by the app database. Call once per process. */
        fun create(context: Context): EventLog = RoomEventLog(AetherDatabase.create(context).appEventDao())
    }
}
