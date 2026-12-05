package ru.bereza.chekovod.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Что именно прислал пользователь. */
enum class ReceiptKind { PDF, IMAGE, LINK, TEXT }

/**
 * Единая точка разбора чека: PDF, картинка, ссылка на страницу ОФД или текст.
 * Источники комбинируются — текст из PDF, QR-код со страницы и OCR скриншота
 * дополняют друг друга, а фискальные признаки всегда в приоритете.
 */
class ReceiptParser(
    private val context: Context,
    private val ocr: OcrEngine
) {

    private val pdfReader = PdfReceiptReader(context)
    private val ofdReader = OfdReceiptReader()

    suspend fun parsePdf(file: File, storeNames: List<String>): ParsedReceipt {
        val rawText = pdfReader.text(file)
        var parsed = textReceipt(rawText)
        var fiscal = Fiscal.fromText(rawText)
        val needsMore = !parsed.hasItems || parsed.effectiveTotalKopecks == 0L || fiscal?.key == null
        if (needsMore) {
            val pages = pdfReader.render(file, maxPages = 2)
            try {
                pages.forEach { page ->
                    if (fiscal?.key == null) {
                        BarcodeSupport.fiscal(page)?.let { fiscal = mergeFiscal(fiscal, it) }
                    }
                }
                if (!parsed.hasItems) {
                    val recognized = pages.mapNotNull { page ->
                        runCatching { ocr.recognize(page) }.getOrNull()?.takeIf { it.isNotBlank() }
                    }.joinToString("\n")
                    if (recognized.length > rawText.length || !parsed.hasStore) {
                        val fromOcr = textReceipt(recognized)
                        if (fromOcr.betterThan(parsed)) parsed = fromOcr
                    }
                }
            } finally {
                pages.forEach { it.recycle() }
            }
        }

        parsed = parsed.copy(rawText = rawText.ifBlank { parsed.rawText })
        ReceiptTrace.write("pdf", file, rawText, parsed)
        return finish(parsed, fiscal, storeNames)
    }

    suspend fun parseImage(file: File, storeNames: List<String>): ParsedReceipt {
        val bitmap = decode(file) ?: throw ReceiptParseException(
            "Не удалось открыть изображение",
            "Попробуйте другой файл или пришлите чек в PDF."
        )
        return try {
            var fiscal = BarcodeSupport.fiscal(bitmap)
            val text = ocr.recognize(bitmap)
            var parsed = textReceipt(text)
            Fiscal.fromText(text).let { fromText ->
                if (fiscal?.key == null) fiscal = mergeFiscal(fiscal, fromText)
            }
            if (fiscal?.key == null) {
                BarcodeSupport.qrText(bitmap)?.let { qr ->
                    Fiscal.fromQr(qr)?.let { fiscal = mergeFiscal(fiscal, it) }
                }
            }
            parsed = parsed.copy(rawText = text.ifBlank { parsed.rawText })
            ReceiptTrace.write("ocr", file, text, parsed)
            finish(parsed, fiscal, storeNames)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun parseLink(url: String, storeNames: List<String>): ParsedReceipt {
        val fiscal = Fiscal.fromUrl(url)
        val text = try {
            ofdReader.fetch(url)
        } catch (error: ReceiptParseException) {
            // Сеть недоступна: если в ссылке есть фискальные признаки, чек всё
            // равно сохраняем — магазин и сумму пользователь поправит вручную.
            android.util.Log.d("Chekovod", "parseLink: " + error.message + " / " + error.cause?.message)
            if (fiscal?.key == null) throw error
            ""
        }
        var parsed = textReceipt(text)
        if (text.isBlank()) {
            parsed = parsed.copy(
                warnings = parsed.warnings + "Страница чека недоступна: сохранены данные из ссылки."
            )
        }
        return finish(parsed, mergeFiscal(fiscal, Fiscal.fromText(text)), storeNames)
    }

    suspend fun parseText(text: String, storeNames: List<String>): ParsedReceipt {
        val trimmed = text.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            return parseLink(trimmed.lineSequence().first().trim(), storeNames)
        }
        val fiscal = Fiscal.fromQr(trimmed).takeIf { it?.key != null }
            ?: Fiscal.fromText(trimmed)
        return finish(textReceipt(trimmed), fiscal, storeNames)
    }

    /** Распознанный текст картинки — тот же, что при обычном разборе. */
    suspend fun recognize(file: File): String {
        val bitmap = decode(file) ?: return ""
        return try {
            ocr.recognize(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Список транзакций из банковского приложения (Мир Pay, история платежей):
     * возвращает несколько покупок сразу. Пустой список — текст не похож на список.
     */
    suspend fun parseTransactions(file: File, text: String): List<ParsedReceipt> {
        val transactions = TransactionListParser.parseTransactions(text)
        if (transactions.size < 3) return emptyList()
        return transactions
            // Отклонённые банком операции в расходы не попадают.
            .filterNot { it.rejected }
            .map { transaction ->
                ParsedReceipt(
                    storeName = transaction.title,
                    totalKopecks = transaction.amountKopecks,
                    purchasedAt = transaction.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    rawText = transaction.sourceName,
                    warnings = emptyList()
                )
            }
    }

    /**
     * Выбирает разбор по содержимому: справка банка (нет позиций, есть магазин,
     * сумма и дата) или обычный фискальный чек. Банковская справка без позиций
     * раньше упиралась в «в чеке не нашлось ни позиций, ни суммы».
     */
    private fun textReceipt(text: String): ParsedReceipt {
        if (text.isBlank()) return ParsedReceipt()
        val byReceipt = ReceiptTextParser.parse(text)
        val store = BankStatementParser.storeName(text)
        val amount = BankStatementParser.amount(text)
        val bankLike = BankStatementParser.looksLikeBankStatement(text) ||
            (!byReceipt.hasItems && store != null && amount != null)

        // Обычный фискальный чек с позициями — он точнее любого банковского разбора.
        if (!bankLike && byReceipt.hasItems) return byReceipt
        if (!bankLike && store == null) return byReceipt

        val statement = runCatching { BankStatementParser.parse(text) }.getOrNull()
        val purchasedAt = BankStatementParser.date(text)

        // Банковская операция: магазин и дата из справки, позиции — если нашлись.
        if (statement != null) {
            return statement.copy(
                items = byReceipt.items,
                totalKopecks = statement.totalKopecks.takeIf { it > 0L } ?: byReceipt.totalKopecks,
                purchasedAt = statement.purchasedAt.takeIf { it > 0L } ?: purchasedAt ?: 0L
            )
        }

        // Справка без отдельных подписей: магазин и сумма из карточки операции.
        return byReceipt.copy(
            storeName = byReceipt.storeName.ifBlank { store.orEmpty() },
            totalKopecks = byReceipt.totalKopecks.takeIf { it > 0L } ?: amount ?: 0L,
            purchasedAt = byReceipt.purchasedAt.takeIf { it > 0L } ?: purchasedAt ?: 0L
        )
    }

    private val ParsedReceipt.hasStore: Boolean get() = storeName.isNotBlank()

    /** Результат OCR годится, если у него больше полезных данных. */
    private fun ParsedReceipt.betterThan(other: ParsedReceipt): Boolean = when {
        other.hasItems && !hasItems -> false
        !other.hasItems && hasItems -> true
        other.hasStore && !hasStore -> true
        !other.hasStore && hasStore -> false
        else -> effectiveTotalKopecks > other.effectiveTotalKopecks
    }

    /** Приводит результат к пригодному виду и подставляет известный магазин. */
    private fun finish(parsed: ParsedReceipt, fiscal: FiscalData?, storeNames: List<String>): ParsedReceipt {
        val merged = parsed.copy(
            fiscalDrive = parsed.fiscalDrive ?: fiscal?.drive,
            fiscalDoc = parsed.fiscalDoc ?: fiscal?.doc,
            fiscalSign = parsed.fiscalSign ?: fiscal?.sign,
            totalKopecks = if (parsed.totalKopecks > 0L) {
                parsed.totalKopecks
            } else {
                fiscal?.totalKopecks ?: 0L
            },
            purchasedAt = if (parsed.purchasedAt > 0L) {
                parsed.purchasedAt
            } else {
                fiscal?.purchasedAt ?: System.currentTimeMillis()
            },
            items = sanitize(parsed.items)
        )
        val withStore = applyStoreHint(merged, storeNames)
        if (!withStore.hasItems && withStore.effectiveTotalKopecks == 0L) {
            val lower = withStore.rawText.lowercase()
            val emptyStore = withStore.storeName.isBlank() ||
                withStore.storeName in setOf("Магазин", "")
            val bankHint = if (emptyStore && (lower.contains("кассовый чек") || lower.contains("итого"))) {
                "В чеке не нашлось ни позиций, ни суммы. Пришлите PDF целиком, скриншот с видимой " +
                    "строкой «Итого» — или карточку/справку операции из банка: там магазин, дата и сумма " +
                    "распознаются без позиций."
            } else {
                "В чеке не нашлось ни позиций, ни суммы. Пришлите PDF целиком или скриншот с видимой " +
                    "строкой «Итого»."
            }
            throw ReceiptParseException(
                if (emptyStore) "Не удалось распознать чек" else "В чеке не нашлось ни позиций, ни суммы",
                bankHint
            )
        }
        return withStore
    }


    private fun isGenericStoreName(name: String): Boolean {
        val current = name.trim()
        if (current.isBlank()) return true
        val legal = current.startsWith("ооо", true) || current.startsWith("ао ", true) ||
            current.startsWith("пао", true) || current.startsWith("ип ", true) ||
            current.startsWith("зао", true)
        val short = current.split(" ").size == 1 && current.length in 3..14
        return legal || short
    }

    private fun mergeFiscal(current: FiscalData?, fresh: FiscalData): FiscalData {
        val base = current ?: FiscalData()
        return FiscalData(
            drive = base.drive ?: fresh.drive,
            doc = base.doc ?: fresh.doc,
            sign = base.sign ?: fresh.sign,
            totalKopecks = base.totalKopecks ?: fresh.totalKopecks,
            purchasedAt = base.purchasedAt ?: fresh.purchasedAt
        )
    }

    private fun sanitize(items: List<ParsedItem>): List<ParsedItem> {
        val junk = listOf("итого", "всего", "сумма", "к оплате", "ндс", "скидка", "сдача", "оплата")
        return items.filterNot { item ->
            val name = item.name.lowercase().trim()
            junk.any { name == it || name.startsWith("$it ") }
        }
    }

    /**
     * Банки пишут в шапке юридическое имя вместо вывески. Если в тексте есть
     * известная сеть, а название — юридическая форма, пустота или мусор,
     * показываем привычное имя: «Агроторг» → «Пятёрочка».
     */
    private fun applyStoreHint(parsed: ParsedReceipt, storeNames: List<String>): ParsedReceipt {
        if (storeNames.isEmpty()) return parsed
        val haystack = parsed.rawText.lowercase().replace('ё', 'е')
        val canonical = storeNames
            .asSequence()
            .filter { it.length >= 4 }
            .map { it to it.lowercase().replace('ё', 'е') }
            .filter { (_, needle) ->
                // Только целое слово: «Магнит» не должен находиться в «Магнитной».
                Regex("(?<![а-яa-z0-9])" + Regex.escape(needle) + "(?![а-яa-z0-9])")
                    .containsMatchIn(haystack)
            }
            .maxByOrNull { it.second.length }
            ?.first
            ?: return parsed
        val current = parsed.storeName.trim()
        if (current.equals(canonical, ignoreCase = true)) return parsed
        if (isGenericStoreName(current)) {
            return parsed.copy(storeName = canonical)
        }
        // Торговое имя уже есть — не подменяем его другим известным брендом.
        return parsed
    }

    private suspend fun decode(file: File): Bitmap? = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return@withContext null
        var sample = 1
        while (bounds.outWidth / sample > 2200 || bounds.outHeight / sample > 2200) sample *= 2
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    /** Тип присланного файла по MIME и расширению. */
    fun kindOf(uri: Uri, mime: String?, displayName: String?): ReceiptKind {
        val name = displayName?.lowercase().orEmpty()
        return when {
            mime == "application/pdf" || name.endsWith(".pdf") -> ReceiptKind.PDF
            mime?.startsWith("image/") == true -> ReceiptKind.IMAGE
            name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") ||
                name.endsWith(".webp") || name.endsWith(".heic") -> ReceiptKind.IMAGE
            else -> ReceiptKind.TEXT
        }
    }
}
