package ru.bereza.chekovod.receipt

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Разбор текста чека — общий для PDF, HTML-страниц ОФД и OCR.
 *
 * Логика повторяет бумажный чек: шапка (магазин, ИНН, дата), позиции
 * «название → цена × количество = сумма», подвал с итогом и фискальными
 * признаками. Всё, что не похоже ни на то, ни на другое, пропускается.
 */
object ReceiptTextParser {

    private val tailNumber = Regex("""(?:^|\s)(-?\d{1,3}(?:[ \u00A0]\d{3})*(?:[.,]\d{1,4})?)\s*$""")
    private val numbering = Regex("""^\s*\d{1,3}[.)]?\s+""")
    private val leadingCode = Regex("""^\s*\d{6,}\s+""")
    private val innPattern = Regex("""ИНН\s*[:№]?\s*(\d{10,12})""", RegexOption.IGNORE_CASE)
    private val orgPattern = Regex(
        """^(ООО|ОАО|ЗАО|ПАО|АО|ИП)\s*[«"']?(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val storeLine = Regex(
        """^(?:магазин|наименование(?:\s+организации)?|торговая\s+точка|продавец)\s*[:№]?\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )

    /** Шаблоны даты в порядке точности: сначала со временем. */
    private val dateFormats = listOf(
        "dd.MM.yyyy HH:mm:ss",
        "dd.MM.yyyy HH:mm",
        "dd.MM.yyyy",
        "dd/MM/yyyy HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd"
    )

    /** Служебные строки чека: реквизиты, налоги, касса, оплата. */
    private val serviceWords = listOf(
        "кассовый чек", "приход", "расход", "возврат", "кассир", "смена",
        "ккт", "ккм", "эклз", "фнс", "офд", "сно", "рег.", "регистрац",
        "адрес", "телефон", "тел.", "сайт", "www", "http", "проверить чек",
        "штрихкод", "код товара", "артикул", "номенклатура", "ндс", "налог",
        "система налогооблож", "место расчетов", "фискальн", "оператор",
        "документа", "чека", "заказа", "счет №", "предчек",
        "электронн", "скидк", "подытог", "округлен", "бонус", "оплата",
        "номер автомата", "инн", "кпп", "сдача", "наличн", "безналичн",
        "картой", "qr-код", "подпись", "сервис", "итого", "итог", "всего", "сумма"
    )

    private val totalKeys = listOf(
        "итого к оплате" to 3, "итог к оплате" to 3, "к оплате" to 3,
        "итого" to 2, "итог" to 2, "всего" to 1, "сумма" to 1
    )

    fun parse(rawText: String, now: Long = System.currentTimeMillis()): ParsedReceipt {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val lines = text.lines().map(::normalize).filter { it.isNotEmpty() }

        var storeName = ""
        var inn: String? = null
        var totalKopecks = 0L
        var totalPriority = -1
        var purchasedAt = 0L
        val items = mutableListOf<ParsedItem>()
        var pendingName: String? = null

        lines.forEach { line ->
            if (inn == null) inn = innPattern.find(line)?.groupValues?.getOrNull(1)
            if (purchasedAt == 0L) parseDate(line)?.let { purchasedAt = it }
            if (storeName.isEmpty()) storeName = storeCandidate(line).orEmpty()

            val lower = line.lowercase()

            // Итог ищем до служебных слов: «ИТОГО» — тоже служебная строка.
            if (!lower.contains("ндс") && !lower.contains("скидк") && !lower.contains("без ")) {
                totalFor(lower, line)?.let { (priority, value) ->
                    if (priority >= totalPriority) {
                        totalPriority = priority
                        totalKopecks = value
                    }
                    pendingName = null
                    return@forEach
                }
            }

            if (isServiceLine(lower)) {
                pendingName = null
                return@forEach
            }

            val parsed = trailingAmounts(line)
            if (parsed == null) {
                cleanName(line)?.let { pendingName = it }
                return@forEach
            }

            val (rest, values) = parsed
            val name = cleanName(rest) ?: pendingName
            pendingName = null
            if (name.isNullOrBlank()) return@forEach
            items += buildItem(name, values)
        }

        val cleaned = items.filter { it.isValid }
        val warnings = buildList {
            if (cleaned.isEmpty()) add("Позиции не распознаны: сохраним сумму и магазин.")
            if (storeName.isBlank()) add("Магазин не распознан — его можно указать вручную.")
            if (purchasedAt == 0L) add("Дата покупки не найдена — подставим сегодняшнюю.")
        }
        val fiscal = Fiscal.fromText(text)
        return ParsedReceipt(
            storeName = storeName.trim(),
            storeInn = inn,
            totalKopecks = if (totalKopecks > 0L) totalKopecks else cleaned.sumOf { it.sumKopecks },
            purchasedAt = if (purchasedAt > 0L) purchasedAt else now,
            fiscalDrive = fiscal.drive,
            fiscalDoc = fiscal.doc,
            fiscalSign = fiscal.sign,
            items = cleaned,
            rawText = text,
            warnings = warnings
        )
    }

    private fun normalize(line: String): String =
        line.replace('\t', ' ')
            .replace('\u00A0', ' ')
            .replace(Regex("""[ ]{2,}"""), " ")
            .trim()

    private fun isServiceLine(lower: String): Boolean {
        if (serviceWords.any { lower.contains(it) }) return true
        val short = listOf("фн", "фд", "фп", "фпд")
        return short.any { word ->
            Regex("""(?:^|\s)$word(?:$|\s|[:.№])""").containsMatchIn(lower)
        }
    }

    /** Итоговая строка: «ИТОГО 1 234,56», «К ОПЛАТЕ 1 234,56». */
    private fun totalFor(lower: String, line: String): Pair<Int, Long>? {
        val key = totalKeys.firstOrNull {
            lower.startsWith(it.first) || lower.contains(" ${it.first}")
        } ?: return null
        val last = trailingAmounts(line)?.second?.lastOrNull() ?: return null
        val value = toKopecks(last)
        if (value <= 0L) return null
        return key.second to value
    }

    /**
     * Числа в конце строки: «89,90», «89,90 1,000 89,90», «2 x 89,90», «89,90*1,000».
     * Возвращает остаток строки (название) и числа в исходном порядке.
     */
    private fun trailingAmounts(line: String): Pair<String, List<Double>>? {
        var cursor = line.trimEnd()
        val values = ArrayDeque<Double>()
        var guard = 0
        while (guard++ < 4 && cursor.isNotEmpty()) {
            val match = tailNumber.find(cursor) ?: break
            val raw = match.groupValues[1].replace('\u00A0', ' ').replace(" ", "")
            val hasFraction = raw.contains('.') || raw.contains(',')
            // Самое правое число обязано быть денежным: «Молоко 1» — это не сумма.
            if (values.isEmpty() && !hasFraction) break
            val number = raw.replace(',', '.').toDoubleOrNull() ?: break
            values.addFirst(number)
            cursor = cursor.substring(0, match.range.first).trimEnd()
            cursor = cursor.trimEnd('*', 'x', '×', 'X', '=', '+', '№', 'º').trimEnd()
            if (values.size >= 3) break
        }
        if (values.isEmpty()) return null
        return cursor to values.toList()
    }

    private fun buildItem(name: String, values: List<Double>): ParsedItem {
        val rawName = name.trim()
        val shown = cleanName(rawName) ?: rawName
        val kopecks = values.map(::toKopecks)
        return when (values.size) {
            1 -> ParsedItem(
                name = shown,
                rawName = rawName,
                quantity = 1.0,
                quantityText = "1",
                priceKopecks = kopecks[0],
                sumKopecks = kopecks[0]
            )

            2 -> {
                val a = values[0]
                val b = values[1]
                val aIsQuantity = isQuantityLike(a)
                val quantity = if (aIsQuantity) a else b
                val price = if (aIsQuantity) b else a
                val sum = if (aIsQuantity) {
                    Math.round(price * quantity * 100.0)
                } else {
                    kopecks[1]
                }
                ParsedItem(
                    name = shown,
                    rawName = rawName,
                    quantity = quantity,
                    quantityText = quantityText(quantity),
                    priceKopecks = toKopecks(price),
                    sumKopecks = if (sum > 0L) sum else kopecks[1]
                )
            }

            else -> {
                val sum = kopecks[2]
                val direct = score(values[0], values[1], sum)
                val swapped = score(values[1], values[0], sum)
                val quantity = if (swapped > direct) values[1] else values[0]
                val price = if (swapped > direct) values[0] else values[1]
                ParsedItem(
                    name = shown,
                    rawName = rawName,
                    quantity = quantity,
                    quantityText = quantityText(quantity),
                    priceKopecks = toKopecks(price),
                    sumKopecks = sum
                )
            }
        }
    }

    /** Насколько правдоподобно, что первое число — количество, второе — цена. */
    private fun score(quantity: Double, price: Double, sumKopecks: Long): Int {
        if (quantity <= 0.0 || price <= 0.0) return 0
        var score = 0
        val product = Math.round(quantity * price * 100.0)
        if (Math.abs(product - sumKopecks) <= 2L) score += 100
        if (isQuantityLike(quantity)) score += 10
        if (quantity <= 100.0) score += 5
        if (price >= quantity) score += 2
        return score
    }

    private fun isQuantityLike(value: Double): Boolean =
        value == Math.floor(value) && value in 0.5..999.0

    private fun toKopecks(value: Double): Long = Math.round(value * 100.0)

    private fun quantityText(value: Double): String {
        val rounded = Math.round(value * 1000.0) / 1000.0
        if (rounded == Math.floor(rounded)) return rounded.toLong().toString()
        return String.format(Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
    }

    private fun cleanName(raw: String): String? {
        var value = raw.trim()
        value = numbering.replace(value, "")
        value = leadingCode.replace(value, "")
        value = value.trim().trimEnd('*', '=', '+', ':', '–', '-')
        value = value.replace(Regex("""\s{2,}"""), " ").trim()
        if (value.length < 2) return null
        if (value.count { it.isLetter() } < 2) return null
        if (value.length > 200) value = value.take(200)
        return value
    }

    private fun storeCandidate(line: String): String? {
        storeLine.find(line)?.groupValues?.getOrNull(1)?.let(::cleanStore)?.let { return it }
        val org = orgPattern.find(line) ?: return null
        return cleanStore(org.groupValues[2])
    }

    private fun cleanStore(raw: String): String? {
        var value = raw.trim()
            .trim('«', '»', '"', '\'', '.', ',', ';')
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        // «Пятёрочка №1234» → «Пятёрочка»: номер точки в названии не нужен.
        value = value.substringBefore('№')
            .substringBefore(',')
            .trim()
            .trimEnd('№', '-', '–', '—', ':')
            .trim()
        if (value.length < 2 || value.length > 60) return null
        if (value.count { it.isLetter() } < 2) return null
        val lower = value.lowercase()
        if (serviceWords.any { lower.contains(it) }) return null
        return value
    }

    private fun parseDate(line: String): Long? {
        if (line.none { it.isDigit() }) return null
        val candidate = line.replace('\u00A0', ' ')
        dateFormats.forEach { pattern ->
            val regex = dateRegex(pattern)
            val match = regex.find(candidate) ?: return@forEach
            val format = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
            val parsed = runCatching { format.parse(match.value) }.getOrNull() ?: return@forEach
            val hasTime = pattern.contains("HH")
            return if (hasTime) parsed.time else withNoon(parsed.time)
        }
        return null
    }

    private fun dateRegex(pattern: String): Regex = Regex(
        pattern
            .replace("yyyy", "\\d{4}")
            .replace("dd", "\\d{2}")
            .replace("MM", "\\d{2}")
            .replace("HH", "\\d{2}")
            .replace("mm", "\\d{2}")
            .replace("ss", "\\d{2}")
            .replace(".", "\\.")
            .replace("'T'", "T")
    )

    /** Дата без времени получает 12:00 — так чек не «прыгает» на полночь. */
    private fun withNoon(timestamp: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
        calendar.set(Calendar.HOUR_OF_DAY, 12)
        return calendar.timeInMillis
    }
}
