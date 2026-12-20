package com.cftx.terminal.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TradeJournalEntity::class,
        PositionEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CftxDatabase : RoomDatabase() {

    abstract fun tradeJournalDao(): TradeJournalDao

    companion object {
        private const val DB_NAME = "cftx_terminal.db"

        @Volatile
        private var instance: CftxDatabase? = null

        fun getInstance(context: Context): CftxDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CftxDatabase::class.java,
                    DB_NAME
                ).build().also { instance = it }
            }
        }
    }
}
