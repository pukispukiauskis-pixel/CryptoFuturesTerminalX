package com.cftx.terminal.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TradeJournalDao {

    @Query("SELECT * FROM trade_journal WHERE positionKey = :positionKey LIMIT 1")
    fun observeJournal(positionKey: String): Flow<TradeJournalEntity?>

    @Query("SELECT * FROM trade_journal WHERE positionKey = :positionKey LIMIT 1")
    suspend fun getJournalOnce(positionKey: String): TradeJournalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJournal(entity: TradeJournalEntity)

    @Query("SELECT * FROM positions WHERE isOpen = 1 ORDER BY openedAtMs DESC")
    fun observeOpenPositions(): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions WHERE isOpen = 1 AND tradingMode = :tradingMode ORDER BY openedAtMs DESC")
    fun observeOpenPositionsByMode(tradingMode: String): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions WHERE isOpen = 0 ORDER BY closedAtMs DESC")
    fun observeClosedPositions(): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions WHERE isOpen = 0 AND tradingMode = :tradingMode ORDER BY closedAtMs DESC")
    fun observeClosedPositionsByMode(tradingMode: String): Flow<List<PositionEntity>>

    @Query("SELECT * FROM positions ORDER BY openedAtMs DESC")
    suspend fun getAllPositionsOnce(): List<PositionEntity>

    @Query("SELECT * FROM positions WHERE tradingMode = :tradingMode ORDER BY openedAtMs DESC")
    suspend fun getPositionsByModeOnce(tradingMode: String): List<PositionEntity>

    @Query("SELECT * FROM trade_journal ORDER BY updatedAtMs DESC")
    suspend fun getAllJournalsOnce(): List<TradeJournalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPosition(position: PositionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPositions(positions: List<PositionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJournals(journals: List<TradeJournalEntity>)

    @Update
    suspend fun updatePosition(position: PositionEntity)

    @Query("DELETE FROM positions WHERE id = :id")
    suspend fun deletePositionById(id: String)
}
