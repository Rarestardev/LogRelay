package com.rarestardev.logrelay.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Room database backing the LogRelay offline queue.
 */
@Database(entities = [LogEntity::class], version = 2, exportSchema = false)
abstract class LogRelayDatabase : RoomDatabase() {

    /** Returns the [LogRelayDao] for queue operations. */
    abstract fun logRelayDao(): LogRelayDao

    /**
     * Singleton provider for [LogRelayDatabase].
     */
    companion object {
        private const val DB_NAME = "LOG_RELAY"

        @Volatile
        private var INSTANCE: LogRelayDatabase? = null

        /**
         * Returns the process-wide [LogRelayDatabase] instance, creating it lazily if needed.
         */
        fun getInstance(context: Context): LogRelayDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    LogRelayDatabase::class.java,
                    DB_NAME,
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
