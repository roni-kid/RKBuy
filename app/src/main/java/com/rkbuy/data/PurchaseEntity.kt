package com.rkbuy.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * Room entity representing an individual purchase attempt (1..N) inside a [RunEntity],
 * storing the raw final USSD or SMS confirmation/failure text per Section 12 Phase 7.
 */
@Entity(
    tableName = "purchases",
    foreignKeys = [
        ForeignKey(
            entity = RunEntity::class,
            parentColumns = ["id"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["runId"])],
)
data class PurchaseEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val runId: Long,
    val index: Int,
    val timestampMillis: Long,
    val bundleLabel: String,
    val price: Double?,
    val paymentMethod: String,
    val outcome: String,
    val stopReason: String?,
    val rawFinalText: String?,
)

/** One [RunEntity] joined with all its child [PurchaseEntity] rows. */
data class RunWithPurchases(
    @Embedded
    val run: RunEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "runId",
    )
    val purchases: List<PurchaseEntity>,
)
