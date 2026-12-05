package ru.bereza.chekovod.data.db

import androidx.room.Embedded
import androidx.room.Relation

/** Чек вместе с позициями — то, что показывают экраны. */
data class ReceiptWithItems(
    @Embedded val receipt: ReceiptEntity,
    @Relation(parentColumn = "id", entityColumn = "receiptId")
    val items: List<ReceiptItemEntity> = emptyList()
) {
    /** Итог чека: сумма из шапки, а если её нет — сумма позиций. */
    val totalKopecks: Long
        get() = if (receipt.totalKopecks > 0L) receipt.totalKopecks else items.sumOf { it.sumKopecks }
}
