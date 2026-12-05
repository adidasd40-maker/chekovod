package ru.bereza.chekovod.receipt

import ru.bereza.chekovod.data.db.PurchaseCategory
import ru.bereza.chekovod.data.db.purchaseCategories
import ru.bereza.chekovod.data.db.purchaseCategory
import kotlin.math.max

/**
 * Категория покупки целиком: продукты, транспорт, развлечения и т.д.
 *
 * Нужна для чеков без позиций (история банка, уведомления) и как сводка
 * для чеков с позициями. Порядок:
 * 1. Категория, выбранная пользователем вручную, — она важнее всего.
 * 2. Позиции чека: берём товарную группу с наибольшей суммой.
 * 3. Название магазина по словарю: «TRANSPORT» → транспорт, «Пятёрочка» → продукты.
 *
 * Всё на устройстве, без сети.
 */
object PurchaseCategorizer {

    /** Словарь магазинов: категория → корни в нижнем регистре без «ё». */
    private val storeRoots: List<Pair<String, PurchaseCategory>> =
        purchaseCategories
            .filter { it.id != "other" }
            .flatMap { category -> category.roots.map { normalize(it) to category } }
            .sortedByDescending { it.first.length }

    fun normalize(raw: String): String =
        raw.lowercase()
            .replace('ё', 'е')
            .replace(Regex("""[^\p{L}\p{N}&]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

    /** Категория по названию магазина. */
    fun byStoreName(storeName: String): String? {
        val name = normalize(storeName)
        if (name.isEmpty()) return null
        // Целое слово важнее подстроки: «Магнит» ≠ «Магнитогорск».
        storeRoots.firstOrNull { (root, _) ->
            Regex("(?<![а-яa-z0-9])" + Regex.escape(root) + "(?![а-яa-z0-9])").containsMatchIn(name)
        }?.let { return it.second.id }
        storeRoots.firstOrNull { (root, _) -> name.contains(root) }?.let { return it.second.id }
        // Служебные символы мешают сравнению: «Красное&Белое» → «красное белое».
        val withoutAmp = name.replace("&", " и ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        if (withoutAmp != name) return byStoreName(withoutAmp)
        return null
    }

    /**
     * Категория по позициям чека: товарная группа с самой большой суммой
     * переводится в покупочную как «продукты», «бытовая химия» и т.д.
     */
    fun byItems(items: List<Pair<String, Long>>): String? {
        if (items.isEmpty()) return null
        val grouped = LinkedHashMap<String, Long>()
        items.forEach { (categoryId, sum) ->
            grouped[categoryId] = (grouped[categoryId] ?: 0L) + sum
        }
        val top = grouped.maxByOrNull { it.value }?.key ?: return null
        return ru.bereza.chekovod.data.db.productToPurchaseCategory[top]
    }

    /**
     * Итоговая категория: ручная → позиции → магазин → «Разное».
     * Возвращает и источник, чтобы можно было показать «почему так».
     */
    fun resolve(
        storeName: String,
        itemCategories: List<Pair<String, Long>>,
        manualCategoryId: String? = null
    ): Pair<String, String> {
        manualCategoryId?.takeIf { it.isNotBlank() }?.let { return it to "MANUAL" }
        byItems(itemCategories)?.let { return it to "ITEMS" }
        byStoreName(storeName)?.let { return it to "STORE" }
        return "other" to "NONE"
    }

    /** Человеческое объяснение, откуда взялась категория. */
    fun sourceTitle(source: String): String = when (source) {
        "MANUAL" -> "выбрано вами"
        "ITEMS" -> "по составу чека"
        "STORE" -> "по магазину"
        "MEMORY" -> "по прошлым покупкам"
        "NOTIFICATION" -> "из уведомления"
        else -> "не определено"
    }

    /** Склонение подписи категории для строки «Продукты — столько». */
    fun titleFor(id: String): String = purchaseCategory(id).title

    /** Насколько категория заполнена — для сортировки списка. */
    fun weight(total: Long, count: Int): Long = max(total, 0L) * 1000L + count
}
