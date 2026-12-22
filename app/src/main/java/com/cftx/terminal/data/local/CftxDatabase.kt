package com.cftx.terminal.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TradeJournalEntity::class,
        PositionEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CftxDatabase : RoomDatabase() {

    abstract fun tradeJournalDao(): TradeJournalDao

    companion object {
        private const val DB_NAME = "cftx_terminal.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE positions ADD COLUMN tradingMode TEXT NOT NULL DEFAULT 'LIVE'"
                )
            }
        }

        @Volatile
        private var instance: CftxDatabase? = null

        fun getInstance(context: Context): CftxDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CftxDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
