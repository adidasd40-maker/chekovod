package ru.bereza.chekovod.ui

import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.util.Format

/** Сводка за месяц. */
data class MonthStats(
    val key: String,
    val total: Long = 0L,
    val count: Int = 0,
    val previousTotal: Long = 0L
) {
    val average: Long get() = if (count > 0) total / count else 0L

    /** Изменение к прошлому месяцу в процентах. null — сравнивать не с чем. */
    val deltaPercent: Double?
        get() = if (previousTotal > 0L) (total - previousTotal) * 100.0 / previousTotal else null
}

data class CategoryTotal(val id: String, val total: Long, val count: Int)

/** Итог по категории покупки: продукты, транспорт, развлечения… */
data class PurchaseCategoryTotal(
    val id: String,
    val title: String,
    val emoji: String,
    val total: Long,
    val count: Int
) {
    val share: Float get() = if (total <= 0L) 0f else 1f
}

data class StoreTotal(val name: String, val total: Long, val count: Int)

data class MonthPoint(val key: String, val total: Long)

data class ProductTotal(
    val name: String,
    val categoryId: String,
    val quantity: Double,
    val total: Long,
    val times: Int
)

/** Вся аналитика считается из локального списка чеков — без сети и без ИИ. */
object Stats {

    fun forMonth(receipts: List<ReceiptWithItems>, monthKey: String): MonthStats {
        // Пустой ключ — «весь год»: считаем всё, что есть.
        if (monthKey.isBlank()) {
            return MonthStats(
                key = "",
                total = receipts.sumOf { it.totalKopecks },
                count = receipts.size,
                previousTotal = 0L
            )
        }
        val month = receipts.filter { Format.monthKey(it.receipt.purchasedAt) == monthKey }
        val previousKey = Format.previousMonthKey(monthKey)
        val previous = receipts.filter { Format.monthKey(it.receipt.purchasedAt) == previousKey }
        return MonthStats(
            key = monthKey,
            total = month.sumOf { it.totalKopecks },
            count = month.size,
            previousTotal = previous.sumOf { it.totalKopecks }
        )
    }

    fun categories(receipts: List<ReceiptWithItems>, monthKey: String): List<CategoryTotal> =
        receipts
            .filter { monthKey.isBlank() || Format.monthKey(it.receipt.purchasedAt) == monthKey }
            .flatMap { it.items }
            .groupBy { it.categoryId }
            .map { (id, items) ->
                CategoryTotal(id = id, total = items.sumOf { it.sumKopecks }, count = items.size)
            }
            .sortedByDescending { it.total }

    /**
     * Категории покупок за месяц: продукты столько, транспорт столько,
     * развлечения столько. Берёт категорию каждой покупки целиком, поэтому
     * в разбивку попадают и чеки без позиций (история банка, уведомления).
     */
    fun purchaseCategories(receipts: List<ReceiptWithItems>, monthKey: String): List<PurchaseCategoryTotal> {
        val month = receipts.filter { monthKey.isBlank() || Format.monthKey(it.receipt.purchasedAt) == monthKey }
        return month
            .groupBy { it.receipt.purchaseCategoryId.ifBlank { "other" } }
            .map { (id, list) ->
                val category = ru.bereza.chekovod.data.db.purchaseCategory(id)
                PurchaseCategoryTotal(
                    id = category.id,
                    title = category.title,
                    emoji = category.emoji,
                    total = list.sumOf { it.totalKopecks },
                    count = list.size
                )
            }
            .sortedByDescending { it.total }
    }

    /** Сумма категории покупок, чтобы показать «Продукты — 2 400 ₽». */
    fun purchaseCategoryTotal(receipts: List<ReceiptWithItems>, monthKey: String, categoryId: String): Long =
        receipts
            .filter { monthKey.isBlank() || Format.monthKey(it.receipt.purchasedAt) == monthKey }
            .filter { it.receipt.purchaseCategoryId == categoryId }
            .sumOf { it.totalKopecks }

    fun stores(receipts: List<ReceiptWithItems>, monthKey: String, limit: Int = 5): List<StoreTotal> =
        receipts
            .filter { monthKey.isBlank() || Format.monthKey(it.receipt.purchasedAt) == monthKey }
            .groupBy { it.receipt.storeName }
            .map { (name, list) -> StoreTotal(name, list.sumOf { it.totalKopecks }, list.size) }
            .sortedByDescending { it.total }
            .take(limit)

    /** Последние месяцы: первый в списке — текущий (так чипы не уезжают вправо). */
    fun months(receipts: List<ReceiptWithItems>, count: Int = 6): List<MonthPoint> {
        var key = Format.currentMonthKey()
        val totals = receipts.groupBy { Format.monthKey(it.receipt.purchasedAt) }
            .mapValues { entry -> entry.value.sumOf { it.totalKopecks } }
        val points = mutableListOf<MonthPoint>()
        repeat(count) {
            points += MonthPoint(key, totals[key] ?: 0L)
            key = Format.previousMonthKey(key)
        }
        return points
    }

    /** Те же месяцы по возрастанию — для столбиков динамики. */
    fun monthsAscending(receipts: List<ReceiptWithItems>, count: Int = 6): List<MonthPoint> =
        months(receipts, count).reversed()

    fun products(
        receipts: List<ReceiptWithItems>,
        monthKey: String,
        limit: Int = 8
    ): List<ProductTotal> = receipts
        .filter { monthKey.isBlank() || Format.monthKey(it.receipt.purchasedAt) == monthKey }
        .flatMap { it.items }
        .groupBy { it.name.lowercase().trim() }
        .map { (_, items) ->
            ProductTotal(
                name = items.first().name,
                categoryId = items.first().categoryId,
                quantity = items.sumOf { it.quantity },
                total = items.sumOf { it.sumKopecks },
                times = items.size
            )
        }
        .sortedByDescending { it.times }
        .take(limit)

    /** Поиск по названию магазина и по товарам внутри чеков. */
    fun search(receipts: List<ReceiptWithItems>, query: String): List<ReceiptWithItems> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return receipts
        return receipts.filter { receipt ->
            receipt.receipt.storeName.lowercase().contains(needle) ||
                receipt.items.any { it.name.lowercase().contains(needle) }
        }
    }
}
