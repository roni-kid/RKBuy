package com.rkbuy.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * In-memory [RunDao] implementation used by JVM unit tests to verify [RunRepository] and
 * [com.rkbuy.engine.RunEngine] history recording without Android framework mocks.
 */
class FakeRunDao : RunDao {
    private var nextRunId = 1L
    private var nextPurchaseId = 1L

    private val runsState = MutableStateFlow<List<RunEntity>>(emptyList())
    private val purchasesState = MutableStateFlow<List<PurchaseEntity>>(emptyList())

    val currentRuns: List<RunEntity> get() = runsState.value
    val currentPurchases: List<PurchaseEntity> get() = purchasesState.value

    override suspend fun insertRun(run: RunEntity): Long {
        val id = if (run.id == 0L) nextRunId++ else run.id
        runsState.value = runsState.value + run.copy(id = id)
        return id
    }

    override suspend fun updateRun(run: RunEntity) {
        runsState.value = runsState.value.map { if (it.id == run.id) run else it }
    }

    override suspend fun getRunById(runId: Long): RunEntity? =
        runsState.value.firstOrNull { it.id == runId }

    override suspend fun insertPurchase(purchase: PurchaseEntity): Long {
        val id = if (purchase.id == 0L) nextPurchaseId++ else purchase.id
        purchasesState.value = purchasesState.value + purchase.copy(id = id)
        return id
    }

    override suspend fun updatePurchase(purchase: PurchaseEntity) {
        purchasesState.value = purchasesState.value.map { if (it.id == purchase.id) purchase else it }
    }

    override fun observeAllRuns(): Flow<List<RunWithPurchases>> =
        runsState.map { runs -> joinSorted(runs) }

    override fun observeRunsByOutcome(outcome: String): Flow<List<RunWithPurchases>> =
        runsState.map { runs -> joinSorted(runs.filter { it.outcome == outcome }) }

    override fun observeRecentRuns(limit: Int): Flow<List<RunWithPurchases>> =
        runsState.map { runs -> joinSorted(runs).take(limit) }

    override suspend fun deleteRunById(runId: Long) {
        runsState.value = runsState.value.filterNot { it.id == runId }
        purchasesState.value = purchasesState.value.filterNot { it.runId == runId }
    }

    override suspend fun deleteAllRuns() {
        runsState.value = emptyList()
        purchasesState.value = emptyList()
    }

    private fun joinSorted(runs: List<RunEntity>): List<RunWithPurchases> {
        val allPurchases = purchasesState.value
        return runs
            .sortedWith(compareByDescending<RunEntity> { it.startedAtMillis }.thenByDescending { it.id })
            .map { r ->
                RunWithPurchases(
                    run = r,
                    purchases = allPurchases.filter { it.runId == r.id }.sortedBy { it.index },
                )
            }
    }
}

class RunRepositoryTest {

    @Test
    fun repositoryPersistsRunsAndPurchasesAndFiltersByOutcome() = runBlocking {
        val dao = FakeRunDao()
        val repo = RunRepository(dao)

        // 1. Confirmed 2x run
        val r1 = repo.startRun(
            RunEntity(
                startedAtMillis = 1_000L,
                finishedAtMillis = 1_000L,
                networkId = "telecel",
                flowId = "night_king",
                flowTitle = "Night data",
                bundleLabel = "4.02GB (GHS 2)",
                unitPrice = 2.0,
                totalPrice = 4.0,
                paymentMethod = "airtime",
                dryRun = false,
                targetCount = 2,
                confirmedCount = 0,
                outcome = RunOutcome.FAILED,
                stopReason = null,
                rawFinalText = null,
            )
        )
        repo.recordPurchase(
            PurchaseEntity(
                runId = r1,
                index = 1,
                timestampMillis = 1_500L,
                bundleLabel = "4.02GB (GHS 2)",
                price = 2.0,
                paymentMethod = "airtime",
                outcome = RunOutcome.CONFIRMED,
                stopReason = null,
                rawFinalText = "You have successfully bought 4.02GB (#1)",
            )
        )
        repo.recordPurchase(
            PurchaseEntity(
                runId = r1,
                index = 2,
                timestampMillis = 2_500L,
                bundleLabel = "4.02GB (GHS 2)",
                price = 2.0,
                paymentMethod = "airtime",
                outcome = RunOutcome.CONFIRMED,
                stopReason = null,
                rawFinalText = "You have successfully bought 4.02GB (#2)",
            )
        )
        repo.finishRun(
            runId = r1,
            finishedAtMillis = 2_600L,
            confirmedCount = 2,
            outcome = RunOutcome.CONFIRMED,
            stopReason = null,
            rawFinalText = "You have successfully bought 4.02GB (#2)",
        )

        // 2. Failed run
        val r2 = repo.startRun(
            RunEntity(
                startedAtMillis = 3_000L,
                finishedAtMillis = 3_100L,
                networkId = "telecel",
                flowId = "night_king",
                flowTitle = "Night data",
                bundleLabel = "10.03GB (GHS 3)",
                unitPrice = 3.0,
                totalPrice = 3.0,
                paymentMethod = "airtime",
                dryRun = false,
                targetCount = 1,
                confirmedCount = 0,
                outcome = RunOutcome.FAILED,
                stopReason = "INSUFFICIENT_BALANCE",
                rawFinalText = "Not enough airtime",
            )
        )
        repo.recordPurchase(
            PurchaseEntity(
                runId = r2,
                index = 1,
                timestampMillis = 3_100L,
                bundleLabel = "10.03GB (GHS 3)",
                price = 3.0,
                paymentMethod = "airtime",
                outcome = RunOutcome.FAILED,
                stopReason = "INSUFFICIENT_BALANCE",
                rawFinalText = "Not enough airtime",
            )
        )

        // 3. Unconfirmed run
        val r3 = repo.startRun(
            RunEntity(
                startedAtMillis = 5_000L,
                finishedAtMillis = 5_900L,
                networkId = "mtn",
                flowId = "data_momo",
                flowTitle = "Data bundle",
                bundleLabel = "GHS 3 (GHS 3)",
                unitPrice = 3.0,
                totalPrice = 3.0,
                paymentMethod = "momo",
                dryRun = false,
                targetCount = 1,
                confirmedCount = 0,
                outcome = RunOutcome.UNCONFIRMED,
                stopReason = "UNCONFIRMED",
                rawFinalText = "Y'ello! Bundle purchased.",
            )
        )
        repo.recordPurchase(
            PurchaseEntity(
                runId = r3,
                index = 1,
                timestampMillis = 5_900L,
                bundleLabel = "GHS 3 (GHS 3)",
                price = 3.0,
                paymentMethod = "momo",
                outcome = RunOutcome.UNCONFIRMED,
                stopReason = "UNCONFIRMED",
                rawFinalText = "Y'ello! Bundle purchased.",
            )
        )

        // Verify ALL order (newest first: r3, r2, r1)
        val all = repo.observeRuns(HistoryFilter.ALL).first()
        assertEquals(listOf(r3, r2, r1), all.map { it.run.id })
        assertEquals(2, all.last().purchases.size)
        assertEquals("You have successfully bought 4.02GB (#1)", all.last().purchases[0].rawFinalText)

        // Verify filters (Confirmed, Failed, Unconfirmed)
        val confirmedOnly = repo.observeRuns(HistoryFilter.CONFIRMED).first()
        assertEquals(listOf(r1), confirmedOnly.map { it.run.id })

        val failedOnly = repo.observeRuns(HistoryFilter.FAILED).first()
        assertEquals(listOf(r2), failedOnly.map { it.run.id })

        val unconfirmedOnly = repo.observeRuns(HistoryFilter.UNCONFIRMED).first()
        assertEquals(listOf(r3), unconfirmedOnly.map { it.run.id })

        // Verify recent runs limit & delete cascade
        assertEquals(2, repo.observeRecentRuns(limit = 2).first().size)
        repo.deleteRun(r1)
        assertEquals(2, repo.observeRuns(HistoryFilter.ALL).first().size)
        assertEquals(2, dao.currentPurchases.size)
    }
}
