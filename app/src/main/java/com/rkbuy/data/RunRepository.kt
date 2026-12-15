package com.rkbuy.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Recording contract used by [com.rkbuy.engine.RunEngine] to persist every run and individual
 * purchase attempt (with raw final USSD/SMS text) to Room, while remaining unit-testable on JVM.
 */
interface RunHistoryRecorder {
    suspend fun startRun(run: RunEntity): Long
    suspend fun recordPurchase(purchase: PurchaseEntity): Long
    suspend fun finishRun(
        runId: Long,
        finishedAtMillis: Long,
        confirmedCount: Int,
        outcome: String,
        stopReason: String?,
        rawFinalText: String?,
    )
}

/**
 * Repository wrapping [RunDao] for history queries, filtering (`All`, `Confirmed`, `Failed`,
 * `Unconfirmed`), recent runs (`LIMIT 5`), and run/purchase persistence.
 */
class RunRepository(private val dao: RunDao) : RunHistoryRecorder {

    override suspend fun startRun(run: RunEntity): Long = dao.insertRun(run)

    override suspend fun recordPurchase(purchase: PurchaseEntity): Long =
        dao.insertPurchase(purchase)

    override suspend fun finishRun(
        runId: Long,
        finishedAtMillis: Long,
        confirmedCount: Int,
        outcome: String,
        stopReason: String?,
        rawFinalText: String?,
    ) {
        val existing = dao.getRunById(runId) ?: return
        dao.updateRun(
            existing.copy(
                finishedAtMillis = finishedAtMillis,
                confirmedCount = confirmedCount,
                outcome = outcome,
                stopReason = stopReason,
                rawFinalText = rawFinalText,
            )
        )
    }

    fun observeRuns(filter: HistoryFilter = HistoryFilter.ALL): Flow<List<RunWithPurchases>> {
        val targetOutcome = filter.outcomeValue
        val rawFlow = if (targetOutcome == null) {
            dao.observeAllRuns()
        } else {
            dao.observeRunsByOutcome(targetOutcome)
        }
        return rawFlow.sortChildPurchases()
    }

    fun observeRecentRuns(limit: Int = 5): Flow<List<RunWithPurchases>> =
        dao.observeRecentRuns(limit).sortChildPurchases()

    private fun Flow<List<RunWithPurchases>>.sortChildPurchases(): Flow<List<RunWithPurchases>> =
        map { list ->
            list.map { rwp ->
                if (rwp.purchases.size <= 1) rwp
                else rwp.copy(purchases = rwp.purchases.sortedBy { it.index })
            }
        }

    suspend fun deleteRun(runId: Long) = dao.deleteRunById(runId)

    suspend fun clearHistory() = dao.deleteAllRuns()

    companion object {
        fun from(context: Context): RunRepository =
            RunRepository(AppDatabase.getInstance(context).runDao())
    }
}
