package ru.bereza.chekovod.receipt

import android.content.Context
import ru.bereza.chekovod.data.db.ProductMemoryDao
import ru.bereza.chekovod.data.db.ProductMemoryEntity
import ru.bereza.chekovod.data.db.StoreCategoryRuleDao
import ru.bereza.chekovod.data.db.StoreCategoryRuleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Авто-категоризация товаров без нейросетей. Три уровня, как в задании:
 * память пользователя → словарь корней слов → правило магазина (ИНН/название).
 *
 * Всё считается на устройстве: названия товаров никуда не отправляются.
 */
class ReceiptCategorizer(private val context: Context) {

    /** Корни слов: пара «корень → категория», длинные впереди. */
    private var roots: List<Pair<String, String>> = emptyList()

    private val memory = LinkedHashMap<String, String>()
    private val storeRules = LinkedHashMap<String, String>()

    private val measureTail = Regex(
        """\b\d+(?:[.,]\d+)?\s*(?:л|мл|кг|г|гр|шт|уп|м|см|мм|пач|пак|таб|капс|доз|рул|м2)\b"""
    )
    private val nonWord = Regex("""[^\p{L}\p{N}]+""")
    private val spaces = Regex("""\s{2,}""")

    suspend fun load(memoryDao: ProductMemoryDao, ruleDao: StoreCategoryRuleDao) {
        withContext(Dispatchers.IO) {
            if (roots.isEmpty()) roots = loadDictionary()
            memory.clear()
            memoryDao.all().forEach { memory[it.key] = it.categoryId }
            storeRules.clear()
            ruleDao.all().forEach { storeRules[it.key] = it.categoryId }
        }
    }

    private fun loadDictionary(): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        runCatching {
            context.assets.open("receipts/roots.tsv").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.isBlank() || line.startsWith("#")) return@forEach
                    val parts = line.split('\t')
                    if (parts.size < 2) return@forEach
                    val category = parts[0].trim()
                    parts[1].split('|').forEach { root ->
                        val clean = root.trim().lowercase().replace('ё', 'е')
                        if (clean.length >= 3) result += clean to category
                    }
                }
            }
        }
        return result.sortedByDescending { it.first.length }
    }

    /**
     * Приводит название к сравнимому виду: нижний регистр, «ё» → «е»,
     * без единиц измерения и лишних знаков. «Молоко 3,2% 1 л» → «молоко 3 2».
     */
    fun normalize(raw: String): String {
        var value = raw.lowercase().replace('ё', 'е')
        value = value.replace(measureTail, " ")
        value = nonWord.replace(value, " ")
        value = spaces.replace(value, " ")
        return value.trim().take(80)
    }

    /** Категория по словарю. null — если ни один корень не подошёл. */
    fun dictionary(rawName: String): String? {
        if (roots.isEmpty()) return null
        val normalized = normalize(rawName)
        if (normalized.isEmpty()) return null
        roots.firstOrNull { normalized.contains(it.first) }?.let { return it.second }
        return null
    }

    /** Категория по памяти пользователя. */
    fun remembered(rawName: String): String? = memory[normalize(rawName)]

    /** Категория по правилу магазина: сначала ИНН, затем название. */
    fun storeDefault(inn: String?, storeName: String): String? {
        inn?.let { value ->
            storeRules["inn:$value"]?.let { return it }
        }
        val name = normalize(storeName)
        return storeRules["name:$name"]
    }

    fun key(rawName: String): String = normalize(rawName)

    /** Итог: категория и её источник. */
    fun resolve(rawName: String, inn: String?, storeName: String): Pair<String, String> {
        remembered(rawName)?.let { return it to "MEMORY" }
        dictionary(rawName)?.let { return it to "DICT" }
        storeDefault(inn, storeName)?.let { return it to "INN" }
        return "other" to "NONE"
    }

    /** Пользователь поправил категорию — запоминаем и больше не спрашиваем. */
    suspend fun learn(rawName: String, categoryId: String, memoryDao: ProductMemoryDao) {
        val key = normalize(rawName)
        if (key.isEmpty()) return
        memory[key] = categoryId
        withContext(Dispatchers.IO) {
            val previous = runCatching { memoryDao.find(key) }.getOrNull()
            memoryDao.upsert(
                ProductMemoryEntity(
                    key = key,
                    categoryId = categoryId,
                    hits = (previous?.hits ?: 0) + 1,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /** Правило магазина: «всё неопознанное из этой аптеки — здоровье». */
    suspend fun learnStore(
        inn: String?,
        storeName: String,
        categoryId: String,
        ruleDao: StoreCategoryRuleDao
    ) {
        val key = when {
            !inn.isNullOrBlank() -> "inn:$inn"
            storeName.isNotBlank() -> "name:${normalize(storeName)}"
            else -> return
        }
        storeRules[key] = categoryId
        withContext(Dispatchers.IO) {
            ruleDao.upsert(
                StoreCategoryRuleEntity(
                    key = key,
                    categoryId = categoryId,
                    storeLabel = storeName,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun knownRules(): Map<String, String> = storeRules.toMap()
}
