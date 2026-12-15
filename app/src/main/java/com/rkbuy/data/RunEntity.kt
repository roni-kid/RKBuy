package com.rkbuy.data

import androidx.room.Entity
import androidx.room.PrimaryKey

object RunOutcome {
    const val CONFIRMED = "CONFIRMED"
    const val FAILED = "FAILED"
    const val UNCONFIRMED = "UNCONFIRMED"
    const val DRY_RUN = "DRY_RUN"
}

/** History screen filter options (Section 14: All, Confirmed, Failed, Unconfirmed). */
enum class HistoryFilter(val label: String, val outcomeValue: String?) {
    ALL("All", null),
    CONFIRMED("Confirmed", RunOutcome.CONFIRMED),
    FAILED("Failed", RunOutcome.FAILED),
    UNCONFIRMED("Unconfirmed", RunOutcome.UNCONFIRMED),
}

/**
 * Room entity representing one purchase run (loop of 1..N single purchases, or a dry run).
 */
@Entity(tableName = "runs")
data class RunEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val startedAtMillis: Long,
    val finishedAtMillis: Long,
    val networkId: String,
    val flowId: String,
    val flowTitle: String,
    val bundleLabel: String,
    val unitPrice: Double?,
    val totalPrice: Double?,
    val paymentMethod: String,
    val dryRun: Boolean,
    val targetCount: Int,
    val confirmedCount: Int,
    val outcome: String,
    val stopReason: String?,
    val rawFinalText: String?,
)
