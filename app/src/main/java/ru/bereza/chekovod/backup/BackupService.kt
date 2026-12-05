package ru.bereza.chekovod.backup

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import ru.bereza.chekovod.data.db.ChekovodDatabase
import ru.bereza.chekovod.data.db.ProductMemoryEntity
import ru.bereza.chekovod.data.db.ReceiptEntity
import ru.bereza.chekovod.data.db.ReceiptItemEntity
import ru.bereza.chekovod.data.db.StoreCategoryRuleEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Резервная копия: вся коллекция одним JSON-файлом.
 *
 * Чеки, позиции, категории покупок, память обучения и правила магазинов.
 * Настройки устройства (доступ к уведомлениям, реклама) не переносятся —
 * на новом телефоне их выдают заново.
 *
 * Формат нарочно простой: если приложение перестанет читать свой бэкап,
 * файл всё равно можно открыть глазами и спасти данные.
 */
class BackupService(private val database: ChekovodDatabase) {

    private val dao = database.receiptDao()
    private val memoryDao = database.productMemoryDao()
    private val ruleDao = database.storeCategoryRuleDao()

    /** Собирает копию: имя файла и JSON. */
    suspend fun export(): BackupPayload {
        val items = dao.getAllOnce()
        val receipts = JSONArray()
        var itemCount = 0
        items.forEach { receiptWithItems ->
            val receipt = receiptWithItems.receipt
            val positions = JSONArray()
            receiptWithItems.items.forEach { item ->
                itemCount++
                positions.put(
                    JSONObject()
                        .put("name", item.name)
                        .put("rawName", item.rawName)
                        .put("quantityText", item.quantityText)
                        .put("quantity", item.quantity)
                        .put("priceKopecks", item.priceKopecks)
                        .put("sumKopecks", item.sumKopecks)
                        .put("categoryId", item.categoryId)
                        .put("categorySource", item.categorySource)
                        .put("position", item.position)
                )
            }
            receipts.put(
                JSONObject()
                    .put("id", receipt.id)
                    .put("storeName", receipt.storeName)
                    .put("storeInn", receipt.storeInn)
                    .put("totalKopecks", receipt.totalKopecks)
                    .put("purchasedAt", receipt.purchasedAt)
                    .put("source", receipt.source)
                    .put("fiscalDrive", receipt.fiscalDrive)
                    .put("fiscalDoc", receipt.fiscalDoc)
                    .put("fiscalSign", receipt.fiscalSign)
                    .put("fiscalKey", receipt.fiscalKey)
                    .put("purchaseCategoryId", receipt.purchaseCategoryId)
                    .put("purchaseCategorySource", receipt.purchaseCategorySource)
                    .put("note", receipt.note)
                    .put("items", positions)
            )
        }

        val memory = JSONArray()
        memoryDao.all().forEach { entry ->
            memory.put(
                JSONObject()
                    .put("key", entry.key)
                    .put("categoryId", entry.categoryId)
                    .put("hits", entry.hits)
            )
        }
        val rules = JSONArray()
        ruleDao.all().forEach { rule ->
            rules.put(
                JSONObject()
                    .put("key", rule.key)
                    .put("categoryId", rule.categoryId)
                    .put("storeLabel", rule.storeLabel)
            )
        }

        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("createdAt", System.currentTimeMillis())
            .put("receipts", receipts)
            .put("memory", memory)
            .put("storeRules", rules)

        val stamp = SimpleDateFormat("yyyy-MM-dd-HH-mm", Locale.US).format(Date())
        return BackupPayload(
            fileName = "чековод-$stamp.json",
            json = root.toString(2),
            receipts = items.size,
            items = itemCount
        )
    }

    /** Восстанавливает копию. Существующие чеки не удаляются и не задваиваются. */
    suspend fun restore(json: String): RestoreResult {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return RestoreResult.Failed("Файл повреждён: это не копия «Чековода»")
        if (root.optString("format") != FORMAT) {
            return RestoreResult.Failed("Файл не от «Чековода»: нет метки формата")
        }

        val existingIds = dao.getAllOnce().map { it.receipt.id }.toSet()
        val existingFiscal = dao.getAllOnce().mapNotNull { it.receipt.fiscalKey }.toSet()
        var added = 0
        var skipped = 0

        val receipts = root.optJSONArray("receipts") ?: JSONArray()
        for (index in 0 until receipts.length()) {
            val json = receipts.optJSONObject(index) ?: continue
            val fiscalKey = json.optString("fiscalKey").takeIf { it.isNotBlank() && it != "null" }
            val id = json.optString("id")
            if (id in existingIds || (fiscalKey != null && fiscalKey in existingFiscal)) {
                skipped++
                continue
            }
            val now = System.currentTimeMillis()
            val receipt = ReceiptEntity(
                id = id.ifBlank { UUID.randomUUID().toString() },
                storeName = json.optString("storeName", "Магазин"),
                storeInn = json.optString("storeInn").takeIf { it.isNotBlank() && it != "null" },
                totalKopecks = json.optLong("totalKopecks"),
                purchasedAt = json.optLong("purchasedAt"),
                source = json.optString("source", "MANUAL"),
                fiscalDrive = json.optString("fiscalDrive").takeIf { it.isNotBlank() && it != "null" },
                fiscalDoc = json.optString("fiscalDoc").takeIf { it.isNotBlank() && it != "null" },
                fiscalSign = json.optString("fiscalSign").takeIf { it.isNotBlank() && it != "null" },
                fiscalKey = fiscalKey,
                purchaseCategoryId = json.optString("purchaseCategoryId", "other"),
                purchaseCategorySource = json.optString("purchaseCategorySource", "STORE"),
                note = json.optString("note"),
                createdAt = now,
                updatedAt = now
            )
            val positions = json.optJSONArray("items") ?: JSONArray()
            val items = buildList {
                for (p in 0 until positions.length()) {
                    val item = positions.optJSONObject(p) ?: continue
                    add(
                        ReceiptItemEntity(
                            id = UUID.randomUUID().toString(),
                            receiptId = receipt.id,
                            name = item.optString("name"),
                            rawName = item.optString("rawName", item.optString("name")),
                            quantityText = item.optString("quantityText", "1"),
                            quantity = item.optDouble("quantity", 1.0),
                            priceKopecks = item.optLong("priceKopecks"),
                            sumKopecks = item.optLong("sumKopecks"),
                            categoryId = item.optString("categoryId", "other"),
                            categorySource = item.optString("categorySource", "DICT"),
                            position = item.optInt("position")
                        )
                    )
                }
            }
            runCatching { dao.insertFull(receipt, items) }
                .onSuccess { added++ }
                .onFailure { Log.w("ChekovodBackup", "restore item failed: ${it.message}") }
        }

        // Память обучения: чужие записи не затираем, только добавляем.
        val memory = root.optJSONArray("memory") ?: JSONArray()
        for (index in 0 until memory.length()) {
            val entry = memory.optJSONObject(index) ?: continue
            val key = entry.optString("key")
            if (key.isBlank()) continue
            runCatching {
                memoryDao.upsert(
                    ProductMemoryEntity(
                        key = key,
                        categoryId = entry.optString("categoryId", "other"),
                        hits = entry.optInt("hits", 1),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        val rules = root.optJSONArray("storeRules") ?: JSONArray()
        for (index in 0 until rules.length()) {
            val rule = rules.optJSONObject(index) ?: continue
            val key = rule.optString("key")
            if (key.isBlank()) continue
            runCatching {
                ruleDao.upsert(
                    StoreCategoryRuleEntity(
                        key = key,
                        categoryId = rule.optString("categoryId", "other"),
                        storeLabel = rule.optString("storeLabel"),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }

        return RestoreResult.Ok(added = added, skipped = skipped)
    }

    companion object {
        const val FORMAT = "chekovod-backup"
    }
}

sealed interface RestoreResult {
    data class Ok(val added: Int, val skipped: Int) : RestoreResult
    data class Failed(val message: String) : RestoreResult
}
