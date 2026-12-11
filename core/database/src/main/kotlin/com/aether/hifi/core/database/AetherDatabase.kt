package com.aether.hifi.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [AppEventEntity::class], version = 1, exportSchema = true)
abstract class AetherDatabase : RoomDatabase() {
    abstract fun appEventDao(): AppEventDao

    companion object {
        fun create(context: Context): AetherDatabase =
            Room.databaseBuilder(context.applicationContext, AetherDatabase::class.java, "aether.db").build()
    }
}
