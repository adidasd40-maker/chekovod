package ru.bereza.chekovod.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import ru.bereza.chekovod.data.db.ChekovodDatabase
import ru.bereza.chekovod.data.db.ReceiptEntity
import ru.bereza.chekovod.data.db.ReceiptItemEntity
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.data.db.defaultProductCategories
import ru.bereza.chekovod.receipt.Fiscal
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.receipt.OcrEngine
import ru.bereza.chekovod.receipt.ParsedReceipt
import ru.bereza.chekovod.receipt.PurchaseCategorizer
import ru.bereza.chekovod.receipt.ReceiptCategorizer
import ru.bereza.chekovod.receipt.ReceiptKind
import ru.bereza.chekovod.receipt.ReceiptParseException
import ru.bereza.chekovod.receipt.ReceiptParser
import ru.bereza.chekovod.receipt.ReceiptSource
import ru.bereza.chekovod.receipt.ReceiptTextParser
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Итог приёма чека. */
sealed interface ImportOutcome {
    data class Saved(
        val id: String,
        val items: Int,
        val duplicate: Boolean = false,
        val warnings: List<String> = emptyList()
    ) : ImportOutcome

    data class Failed(val message: String, val hint: String? = null) : ImportOutcome

    /** Список транзакций из банка: несколько покупок за один раз. */
    data class Batch(
        val added: Int,
        val duplicates: Int,
        val firstId: String?
    ) : ImportOutcome
}

/**
 * Хранилище чеков. Всё локально: файл чека лежит во внутреннем каталоге,
 * позиции и категории — в Room. В сеть уходит только запрос страницы ОФД,
 * ссылку на которую пользователь прислал сам.
 */
class ReceiptRepository(
    private val context: Context,
    private val database: ChekovodDatabase,
    private val categorizer: ReceiptCategorizer
) {

    private val dao = database.receiptDao()
    private val categoryDao = database.productCategoryDao()
    private val memoryDao = database.productMemoryDao()
    private val ruleDao = database.storeCategoryRuleDao()

    private val ocr by lazy { OcrEngine(context) }
    private val parser by lazy { ReceiptParser(context, ocr) }

    private val storeNames: List<String> by lazy { loadStoreNames() }

    val receipts: Flow<List<ReceiptWithItems>> = dao.observeAll()

    suspend fun ensureSeeded() {
        if (categoryDao.count() == 0) categoryDao.insertAll(defaultProductCategories)
        categorizer.load(memoryDao, ruleDao)
    }

    fun observe(id: String): Flow<ReceiptWithItems?> = dao.observeById(id)

    suspend fun get(id: String): ReceiptWithItems? = dao.getById(id)

    suspend fun count(): Int = dao.count()

    suspend fun importUri(uri: Uri): ImportOutcome {        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val name = displayName(uri)
        var kind = parser.kindOf(uri, mime, name)
        if (ru.bereza.chekovod.BuildConfig.DEBUG) {
            android.util.Log.d("Chekovod", "importUri uri=$uri mime=$mime name=$name kind=$kind")
        }
        // Файл читаем сразу: отправитель может отозвать доступ к URI после возврата.
        val original = try {
            readBytes(uri)
        } catch (error: SecurityException) {
            null
        } ?: return ImportOutcome.Failed(
            "Не удалось прочитать файл",
            "Выберите чек через «Сканер» → «PDF» или «Фото», либо пришлите его через «Поделиться»."
        )
        // Отправители часто не указывают MIME-тип — определяем формат по содержимому.
        if (kind == ReceiptKind.TEXT) kind = sniffBytes(original)
        if (kind == ReceiptKind.TEXT) {
            val text = original.toString(Charsets.UTF_8)
            if (text.isBlank() || text.length > 200_000) {
                return ImportOutcome.Failed(
                    "Файл не похож на чек",
                    "Поддерживаются PDF, картинки и ссылки на страницу чека ОФД."
                )
            }
            return importText(text)
        }
        val id = UUID.randomUUID().toString()
        val stored = runCatching { saveSource(original, id, kind) }.getOrNull()
            ?: return ImportOutcome.Failed(
                "Не удалось сохранить файл",
                "Попробуйте выбрать чек ещё раз или пришлите его в PDF."
            )
        // Скриншот списка транзакций (Мир Pay, история платежей банка):
        // одна картинка — несколько покупок.
        if (kind == ReceiptKind.IMAGE) {
            val recognized = runCatching { parser.recognize(stored.file) }.getOrNull().orEmpty()
            val batch = parser.parseTransactions(stored.file, recognized)
            if (batch.size >= 3) {
                stored.file.delete()
                return persistBatch(batch)
            }
        }
        return try {
            val parsed = when (kind) {
                ReceiptKind.PDF -> parser.parsePdf(stored.file, storeNames)
                ReceiptKind.IMAGE -> parser.parseImage(stored.file, storeNames)
                else -> return ImportOutcome.Failed("Неизвестный формат", null)
            }
            persist(parsed, kind.toSource(), stored.relativePath, id)
        } catch (error: ReceiptParseException) {
            stored.file.delete()
            ImportOutcome.Failed(
                error.message ?: "Не удалось разобрать чек",
                error.hint
            )
        } catch (error: Exception) {
            stored.file.delete()

            android.util.Log.d("Chekovod", "import error: ${error.message}", error)
            ImportOutcome.Failed(
                "Не удалось разобрать чек: ${error.message ?: error.javaClass.simpleName}",
                "Пришлите PDF из банка или скриншот с видимой строкой «Итого»."
            )
        }
    }

    /**
     * Пачка транзакций из банка: сохраняем то, чего ещё нет.
     * Дубль — та же покупка в пределах той же минуты (магазин + сумма + минута),
     * поэтому повторный импорт скриншота ничего не задваивает.
     */
    private suspend fun persistBatch(parsed: List<ParsedReceipt>): ImportOutcome =
        withContext(Dispatchers.IO) {
            var added = 0
            var duplicates = 0
            var firstId: String? = null
            parsed.forEach { receipt ->
                // Дубль — та же покупка в пределах той же минуты.
                val existing = dao.findSameMinute(
                    receipt.storeName,
                    receipt.effectiveTotalKopecks,
                    receipt.purchasedAt - 60_000L,
                    receipt.purchasedAt + 60_000L
                )
                if (existing != null) {
                    duplicates++
                } else {
                    val outcome = persist(receipt, ReceiptSource.IMAGE, null, UUID.randomUUID().toString())
                    if (outcome is ImportOutcome.Saved && !outcome.duplicate) {
                        added++
                        if (firstId == null) firstId = outcome.id
                    } else {
                        duplicates++
                    }
                }
            }
            ImportOutcome.Batch(added = added, duplicates = duplicates, firstId = firstId)
        }

    /** Пользователь выбрал категорию покупки целиком. */
    suspend fun setPurchaseCategory(receiptId: String, categoryId: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(receiptId)?.receipt ?: return@withContext
        dao.upsertReceipt(
            existing.copy(
                purchaseCategoryId = categoryId,
                purchaseCategorySource = "MANUAL",
                updatedAt = System.currentTimeMillis()
            )
        )
        // Та же категория запоминается для магазина: следующий чек из него
        // получит её без ручного выбора.
    }

    /**
     * Проставляет категории покупкам без них (старые чеки после обновления,
     * записи из истории банка) — по названию магазина.
     */
    suspend fun backfillPurchaseCategories(): Int = withContext(Dispatchers.IO) {
        var updated = 0
        dao.getAllOnce().forEach { receipt ->
            // MANUAL у чеков после миграции означает «ещё не выбирали» —
            // раскладываем заново по магазину и составу. Выбор пользователя
            // отличается тем, что категория уже не «Разное».
            val source = receipt.receipt.purchaseCategorySource
            val untouched = source == "NONE" ||
                (source == "MANUAL" && receipt.receipt.purchaseCategoryId == "other")
            if (!untouched) return@forEach
            val (categoryId, resolved) = PurchaseCategorizer.resolve(
                storeName = receipt.receipt.storeName,
                itemCategories = receipt.items.map { it.categoryId to it.sumKopecks }
            )
            if (resolved == "NONE") return@forEach
            dao.upsertReceipt(
                receipt.receipt.copy(
                    purchaseCategoryId = categoryId,
                    purchaseCategorySource = resolved
                )
            )
            updated++
        }
        if (ru.bereza.chekovod.BuildConfig.DEBUG) {
            android.util.Log.d("Chekovod", "backfill purchase categories: $updated")
        }
        updated
    }

    suspend fun importLink(url: String): ImportOutcome = try {
        val parsed = parser.parseLink(url, storeNames)
        persist(parsed, ReceiptSource.LINK, url, UUID.randomUUID().toString())
    } catch (error: ReceiptParseException) {
        android.util.Log.d("Chekovod", "importLink failed: ${error.message}")
        ImportOutcome.Failed(error.message ?: "Не удалось открыть чек", error.hint)
    } catch (error: Exception) {
        android.util.Log.d("Chekovod", "importLink error: ${error.message}", error)
        ImportOutcome.Failed(
            "Не удалось открыть чек: ${error.message ?: "нет соединения"}",
            "Проверьте интернет и попробуйте ещё раз."
        )
    }

    suspend fun importText(text: String): ImportOutcome = try {
        val parsed = parser.parseText(text, storeNames)
        persist(parsed, ReceiptSource.TEXT, null, UUID.randomUUID().toString())
    } catch (error: ReceiptParseException) {
        ImportOutcome.Failed(error.message ?: "Не удалось разобрать текст", error.hint)
    } catch (error: Exception) {
        ImportOutcome.Failed("Не удалось разобрать текст: ${error.message.orEmpty()}", null)
    }

    suspend fun addManual(
        storeName: String,
        totalKopecks: Long,
        purchasedAt: Long,
        purchaseCategoryId: String? = null,
        /** Чек из письма может прийти без суммы — тогда сохраняем с нулём. */
        allowZeroTotal: Boolean = false
    ): ImportOutcome {
        if (storeName.isBlank()) return ImportOutcome.Failed("Укажите магазин")
        if (totalKopecks <= 0L && !allowZeroTotal) {
            return ImportOutcome.Failed("Укажите сумму покупки")
        }
        val parsed = ParsedReceipt(
            storeName = storeName.trim(),
            totalKopecks = totalKopecks,
            purchasedAt = if (purchasedAt > 0L) purchasedAt else System.currentTimeMillis()
        )
        return persist(
            parsed,
            ReceiptSource.MANUAL,
            null,
            UUID.randomUUID().toString(),
            forcedCategoryId = purchaseCategoryId
        )
    }

    private suspend fun persist(
        parsed: ParsedReceipt,
        source: ReceiptSource,
        sourceRef: String?,
        id: String,
        forcedCategoryId: String? = null
    ): ImportOutcome = withContext(Dispatchers.IO) {
        val key = parsed.fiscalKey
        if (key != null) {
            dao.findByFiscalKey(key)?.let { existing ->
                return@withContext ImportOutcome.Saved(
                    id = existing.id,
                    items = dao.getById(existing.id)?.items?.size ?: 0,
                    duplicate = true
                )
            }
        }
        if (key == null && parsed.storeName.isNotBlank()) {
            val (start, end) = Fiscal.dayBounds(parsed.purchasedAt)
            dao.findSameDay(parsed.storeName, parsed.effectiveTotalKopecks, start, end)?.let { existing ->
                return@withContext ImportOutcome.Saved(
                    id = existing.id,
                    items = dao.getById(existing.id)?.items?.size ?: 0,
                    duplicate = true
                )
            }
        }

        val now = System.currentTimeMillis()
        val total = if (parsed.effectiveTotalKopecks > 0L) parsed.effectiveTotalKopecks else parsed.itemsTotalKopecks
        // Позиции сначала — из них считается категория покупки, если у чека есть состав.
        val preparedItems = parsed.items.map { item ->
            val (categoryId, categorySource) = categorizer.resolve(
                item.rawName.ifBlank { item.name },
                parsed.storeInn,
                parsed.storeName.ifBlank { "Магазин" }
            )
            item to (categoryId to categorySource)
        }
        // Категория покупки: состав чека → название магазина → «Разное».
        val resolvedCategory = PurchaseCategorizer.resolve(
            storeName = parsed.storeName.ifBlank { "Магазин" },
            itemCategories = preparedItems.map { (item, category) -> category.first to item.sumKopecks },
            manualCategoryId = forcedCategoryId
        )
        val purchaseCategoryId = resolvedCategory.first
        val purchaseCategorySource = resolvedCategory.second
        if (ru.bereza.chekovod.BuildConfig.DEBUG) {
            android.util.Log.d("Chekovod", "purchase category: ${parsed.storeName} -> $purchaseCategoryId ($purchaseCategorySource)")
        }
        val receipt = ReceiptEntity(
            id = id,
            storeName = parsed.storeName.ifBlank { "Магазин" },
            storeInn = parsed.storeInn?.takeIf { it.isNotBlank() },
            totalKopecks = total,
            purchasedAt = parsed.purchasedAt.takeIf { it > 0L } ?: now,
            source = source.name,
            sourceRef = sourceRef,
            fiscalDrive = parsed.fiscalDrive,
            fiscalDoc = parsed.fiscalDoc,
            fiscalSign = parsed.fiscalSign,
            fiscalKey = key,
            purchaseCategoryId = purchaseCategoryId,
            purchaseCategorySource = purchaseCategorySource,
            rawText = parsed.rawText.takeIf { it.isNotBlank() }?.take(60_000),
            createdAt = now,
            updatedAt = now
        )
        val items = preparedItems.mapIndexed { index, (item, category) ->
            val (categoryId, categorySource) = category
            ReceiptItemEntity(
                id = UUID.randomUUID().toString(),
                receiptId = id,
                name = item.name,
                rawName = item.rawName.ifBlank { item.name },
                quantityText = item.quantityText,
                quantity = item.quantity,
                priceKopecks = item.priceKopecks,
                sumKopecks = item.sumKopecks,
                categoryId = categoryId,
                categorySource = categorySource,
                position = index
            )
        }
        dao.save(receipt, items)
        ImportOutcome.Saved(
            id = id,
            items = items.size,
            duplicate = false,
            warnings = parsed.warnings
        )
    }

    suspend fun setItemCategory(receiptId: String, item: ReceiptItemEntity, categoryId: String) {
        dao.setItemCategory(item.id, categoryId, "MANUAL")
        categorizer.learn(item.rawName.ifBlank { item.name }, categoryId, memoryDao)
        touch(receiptId)
    }

    suspend fun setStoreRule(receiptId: String, categoryId: String) {
        val receipt = dao.getById(receiptId)?.receipt ?: return
        categorizer.learnStore(receipt.storeInn, receipt.storeName, categoryId, ruleDao)
    }

    suspend fun updateNote(receiptId: String, note: String) {
        dao.setNote(receiptId, note, System.currentTimeMillis())
    }

    suspend fun updateStore(receiptId: String, name: String, inn: String?) {
        dao.setStore(receiptId, name.trim(), inn?.takeIf { it.isNotBlank() }, System.currentTimeMillis())
    }

    suspend fun updateTotal(receiptId: String, totalKopecks: Long) {
        dao.setTotal(receiptId, totalKopecks, System.currentTimeMillis())
    }

    suspend fun delete(receiptId: String) {
        val receipt = dao.getById(receiptId)?.receipt
        dao.softDelete(receiptId, System.currentTimeMillis())
        receipt?.sourceRef?.let { path ->
            if (!path.startsWith("http")) File(context.filesDir, path).takeIf { it.exists() }?.delete()
        }
    }

    suspend fun deleteAll() = dao.deleteAll()

    suspend fun reparse(receiptId: String): Int {
        val existing = dao.getById(receiptId) ?: return 0
        val raw = existing.receipt.rawText?.takeIf { it.isNotBlank() } ?: return 0
        val parsed = ReceiptTextParser.parse(raw, existing.receipt.purchasedAt)
        if (parsed.items.isEmpty()) return 0
        val items = parsed.items.mapIndexed { index, item ->
            val (categoryId, source) = categorizer.resolve(
                item.rawName.ifBlank { item.name },
                existing.receipt.storeInn,
                existing.receipt.storeName
            )
            ReceiptItemEntity(
                id = UUID.randomUUID().toString(),
                receiptId = receiptId,
                name = item.name,
                rawName = item.rawName.ifBlank { item.name },
                quantityText = item.quantityText,
                quantity = item.quantity,
                priceKopecks = item.priceKopecks,
                sumKopecks = item.sumKopecks,
                categoryId = categoryId,
                categorySource = source,
                position = index
            )
        }
        dao.save(existing.receipt.copy(updatedAt = System.currentTimeMillis()), items)
        return items.size
    }

    /** Выгрузка «дата;магазин;товар;категория;количество;цена;сумма». */
    suspend fun exportCsv(): String = withContext(Dispatchers.IO) {
        val format = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("ru"))
        val titles = defaultProductCategories.associate { it.id to it.title }
        val builder = StringBuilder()
        builder.append("Дата;Магазин;Товар;Категория;Количество;Цена;Сумма\r\n")
        dao.getAllOnce().forEach { receipt ->
            if (receipt.items.isEmpty()) {
                builder.append(
                    listOf(
                        format.format(Date(receipt.receipt.purchasedAt)),
                        receipt.receipt.storeName,
                        "—",
                        "—",
                        "1",
                        Money.plain(receipt.receipt.totalKopecks),
                        Money.plain(receipt.receipt.totalKopecks)
                    ).joinToString(";") { escape(it) }
                ).append("\r\n")
            } else {
                receipt.items.forEach { item ->
                    builder.append(
                        listOf(
                            format.format(Date(receipt.receipt.purchasedAt)),
                            receipt.receipt.storeName,
                            item.name,
                            titles[item.categoryId] ?: "Разное",
                            item.quantityText,
                            Money.plain(item.priceKopecks),
                            Money.plain(item.sumKopecks)
                        ).joinToString(";") { escape(it) }
                    ).append("\r\n")
                }
            }
        }
        builder.toString()
    }

    fun sourceFile(path: String?): File? {
        if (path.isNullOrBlank() || path.startsWith("http")) return null
        return File(context.filesDir, path).takeIf { it.exists() }
    }

    private fun escape(value: String): String = value.replace(';', ',').replace("\n", " ")

    private suspend fun touch(receiptId: String) {
        val receipt = dao.getById(receiptId)?.receipt ?: return
        dao.upsertReceipt(receipt.copy(updatedAt = System.currentTimeMillis()))
    }

    private fun loadStoreNames(): List<String> = runCatching {
        context.assets.open("receipts/stores.txt").bufferedReader().useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
        }
    }.getOrDefault(emptyList())

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()


    /** Сохраняет файл чека во внутренний каталог приложения. */
    private fun saveSource(bytes: ByteArray, id: String, kind: ReceiptKind): StoredSource? = runCatching {
        val dir = File(context.filesDir, "receipts").apply { mkdirs() }
        val extension = if (kind == ReceiptKind.PDF) "pdf" else "jpg"
        val file = File(dir, "$id.$extension")
        file.outputStream().use { output -> output.write(bytes) }
        if (!file.exists() || file.length() == 0L) return@runCatching null
        StoredSource(file, "receipts/${file.name}")
    }.getOrNull()

    /** Читает присланный файл целиком, пока поставщик не отозвал доступ к URI. */
    private fun readBytes(uri: Uri): ByteArray? {
        val direct = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (direct != null && direct.isNotEmpty()) return direct
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            return runCatching { File(path).takeIf { it.canRead() }?.readBytes() }.getOrNull()
        }
        return null
    }

    /** Формат файла по первым байтам: PDF, картинки или текст. */
    private fun sniffBytes(bytes: ByteArray): ReceiptKind {
        if (bytes.size < 4) return ReceiptKind.TEXT
        fun at(i: Int) = bytes[i].toInt() and 0xFF
        return when {
            // «%PDF»
            at(0) == 0x25 && at(1) == 0x50 && at(2) == 0x44 && at(3) == 0x46 -> ReceiptKind.PDF
            // JPEG
            at(0) == 0xFF && at(1) == 0xD8 -> ReceiptKind.IMAGE
            // PNG
            bytes.size >= 8 && at(0) == 0x89 && at(1) == 0x50 -> ReceiptKind.IMAGE
            // WebP: «RIFF….WEBP»
            bytes.size >= 12 && at(0) == 0x52 && at(8) == 0x57 -> ReceiptKind.IMAGE
            // HEIC/HEIF: «….ftyp»
            bytes.size >= 12 && String(bytes, 4, 4, Charsets.US_ASCII) == "ftyp" -> ReceiptKind.IMAGE
            else -> ReceiptKind.TEXT
        }
    }

    private data class StoredSource(val file: File, val relativePath: String)

    private fun ReceiptKind.toSource(): ReceiptSource = when (this) {
        ReceiptKind.PDF -> ReceiptSource.PDF
        ReceiptKind.IMAGE -> ReceiptSource.IMAGE
        ReceiptKind.LINK -> ReceiptSource.LINK
        ReceiptKind.TEXT -> ReceiptSource.TEXT
    }
}

