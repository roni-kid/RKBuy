package com.rkbuy.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RunDao {

    @Insert
    suspend fun insertRun(run: RunEntity): Long

    @Update
    suspend fun updateRun(run: RunEntity)

    @Query("SELECT * FROM runs WHERE id = :runId LIMIT 1")
    suspend fun getRunById(runId: Long): RunEntity?

    @Insert
    suspend fun insertPurchase(purchase: PurchaseEntity): Long

    @Update
    suspend fun updatePurchase(purchase: PurchaseEntity)

    @Transaction
    @Query("SELECT * FROM runs ORDER BY startedAtMillis DESC, id DESC")
    fun observeAllRuns(): Flow<List<RunWithPurchases>>

    @Transaction
    @Query("SELECT * FROM runs WHERE outcome = :outcome ORDER BY startedAtMillis DESC, id DESC")
    fun observeRunsByOutcome(outcome: String): Flow<List<RunWithPurchases>>

    @Transaction
    @Query("SELECT * FROM runs ORDER BY startedAtMillis DESC, id DESC LIMIT :limit")
    fun observeRecentRuns(limit: Int = 5): Flow<List<RunWithPurchases>>

    @Query("DELETE FROM runs WHERE id = :runId")
    suspend fun deleteRunById(runId: Long)

    @Query("DELETE FROM runs")
    suspend fun deleteAllRuns()
}
