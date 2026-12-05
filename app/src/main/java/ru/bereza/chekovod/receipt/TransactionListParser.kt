package ru.bereza.chekovod.receipt

/**
 * Список транзакций из банковского приложения: строки вида
 *
 * ```
 * VOLGOGRAD TRANSPORT_TP          38 ₽
 * 14.11.2026, 18:20:10
 * VOLGOGRAD
 * ```
 *
 * Название приходит латиницей — переводим по словарю сетей и транслитерации,
 * чтобы видеть «Пятёрочка» и «Доброхлеб», а не «PYATEROCHKA» и «DOBROKHLEB».
 * Возвращает несколько покупок за раз; отклонённые операции отбрасываются.
 *
 * OCR читает знак рубля то как «₽», то как «Р»/«P», иногда приклеивает сумму
 * к названию, поэтому строки разбираются по шаблонам, а не по колонкам.
 */
object TransactionListParser {

    /** Одна транзакция из списка. */
    data class Transaction(
        val sourceName: String,
        val title: String,
        val amountKopecks: Long,
        val timestamp: Long,
        val rejected: Boolean
    )

    private val dateLine = Regex("""^\s*(\d{2})\.(\d{2})\.(\d{4})\s*[,.]?\s*(\d{2}):(\d{2})(?::(\d{2}))?""")
    private val amountAtEnd = Regex(
        """(?:^|[\s.|])(\d{1,3}(?:[ \u00A0]\d{3})+|\d+)(?:[.,](\d{2}))?\s*(?:₽|руб\.?|Р|P|RUB)(?![а-яa-z])[\r\n]*$""",
        RegexOption.IGNORE_CASE
    )
    private val rejectedWords = listOf("отклонено", "отклонён", "отклонен", "declined", "отказ")

    /** Похож ли текст на список транзакций (а не на бумажный чек). */
    fun looksLikeList(text: String): Boolean {
        val lower = text.lowercase()
        if (lower.contains("кассовый чек") || lower.contains("фискальн") || lower.contains("фн ")) {
            return false
        }
        return dateLines(text).size >= 3
    }

    private fun dateLines(text: String): List<Pair<Int, MatchResult>> =
        text.lines().mapIndexedNotNull { index, line ->
            dateLine.find(line)?.let { index to it }
        }

    fun parseTransactions(text: String): List<Transaction> {
        if (!looksLikeList(text)) return emptyList()
        val lines = text.lines().map(::normalize).toMutableList()
        val dates = dateLines(text)
        val result = mutableListOf<Transaction>()

        dates.forEachIndexed { position, (dateIndex, match) ->
            val nextDate = dates.getOrNull(position + 1)?.first ?: lines.size
            // Название с суммой ищутся перед датой; иногда сумма приклеена к дате.
            var header = lines.getOrNull(dateIndex - 1).orEmpty()
            var amount = amountAtEnd.find(header)
            if (amount == null) {
                amount = amountAtEnd.find(lines.getOrNull(dateIndex).orEmpty())
                if (amount != null) header = ""
            }
            if (amount == null) {
                // Сумма отдельной строкой выше названия.
                val above = lines.getOrNull(dateIndex - 2).orEmpty()
                amount = amountAtEnd.find(above)
                if (amount != null) header = lines.getOrNull(dateIndex - 1).orEmpty()
            }
            if (amount == null) return@forEachIndexed

            val kopecks = amountKopecks(amount) ?: return@forEachIndexed
            val name = nameOf(header, amount)
            if (name == null) return@forEachIndexed

            // «ОТКЛОНЕНО» может стоять в строке даты или ниже.
            val block = (dateIndex until nextDate).map { lines.getOrNull(it).orEmpty() }
            val rejected = rejectedWords.any { word -> block.any { it.lowercase().contains(word) } }

            result += Transaction(
                sourceName = name,
                title = friendlify(dropMixedWords(name)),
                amountKopecks = kopecks,
                timestamp = timestampOf(match),
                rejected = rejected
            )
        }
        // OCR иногда ломает одно название на две строки («...TRANSPORT_TP» и
        // «...ТВАМЗРОВТ_ТР») — совпадение по времени и сумме считаем одной покупкой.
        val unique = result
            .filter { it.title.isNotBlank() }
            .distinctBy { it.amountKopecks.toString() + "|" + it.timestamp / 60_000 }
        return unique
    }

    private fun normalize(line: String): String =
        line.replace('\t', ' ').replace('\u00A0', ' ').replace(Regex("""[ ]{2,}"""), " ").trim()

    private fun amountKopecks(match: MatchResult): Long? {
        val whole = match.groupValues[1].replace('\u00A0', ' ').replace(" ", "").toLongOrNull() ?: return null
        val cents = match.groupValues[2].ifBlank { "0" }.toLongOrNull() ?: 0L
        return whole * 100L + cents
    }

    private fun timestampOf(match: MatchResult): Long {
        val day = match.groupValues[1].toIntOrNull() ?: return 0L
        val month = match.groupValues[2].toIntOrNull() ?: return 0L
        val year = match.groupValues[3].toIntOrNull() ?: return 0L
        val hour = match.groupValues[4].toIntOrNull() ?: 12
        val minute = match.groupValues[5].toIntOrNull() ?: 0
        val second = match.groupValues[6].toIntOrNull() ?: 0
        return runCatching {
            java.util.Calendar.getInstance().apply {
                clear()
                set(year, month - 1, day, hour, minute, second)
            }.timeInMillis
        }.getOrDefault(0L)
    }

    /** Название — всё до суммы, с чисткой мусора вроде «.», «:», кавычек. */
    private fun nameOf(header: String, amount: MatchResult): String? {
        val before = header.substring(0, amount.range.first)
            .trim(' ', '.', ',', ':', '-', '—', '«', '»', '|', '#')
            .replace(Regex("""[|_]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        // Строки вида «VOLGOGRAD» (город) без суммы не дают название.
        if (before.count { it.isLetter() } < 3) return null
        // Если вместе с суммой пришло «VOLGOGRAD ТРАНСПОРТ», город в начале — часть имени.
        return before.take(80)
    }

    // ---- перевод названий на русский ----

    /** Частые торговые точки: сначала словарь, затем транслитерация. */
    private val known = linkedMapOf(
        "KRASNOEBELOE" to "Красное&Белое",
        "KRASNOE&BELOE" to "Красное&Белое",
        "KRASNOE BELOE" to "Красное&Белое",
        "PYATEROCHKA" to "Пятёрочка",
        "PYATIROCHKA" to "Пятёрочка",
        "MAGNITKOSMETIK" to "Магнит Косметик",
        "MAGNIT" to "Магнит",
        "LENTA" to "Лента",
        "DIXY" to "Дикси",
        "VKUSVILL" to "ВкусВилл",
        "PEREKRESTOK" to "Перекрёсток",
        "PEREREKRESTOK" to "Перекрёсток",
        "ASHAN" to "Ашан",
        "AUCHAN" to "Ашан",
        "OKEY" to "Окей",
        "METRO" to "Метро",
        "SAMOKAT" to "Самокат",
        "YANDEXLAVKA" to "Яндекс Лавка",
        "YANDEXLAVKA" to "Яндекс Лавка",
        "DOBROKHLEB" to "Доброхлеб",
        "DOBROKHLIB" to "Доброхлеб",
        "VOLGOGRADTRANSPORT" to "Волгоградский транспорт",
        "SBERBANK" to "СберБанк",
        "TINKOFF" to "Т-Банк",
        "ALFABANK" to "Альфа-Банк",
        "FIXPRICE" to "Fix Price",
        "OZON" to "Ozon",
        "WILDBERRIES" to "Wildberries",
        "YANDEXGO" to "Яндекс Go",
        "YANDEXTAXI" to "Яндекс Такси",
        "MEGAFON" to "МегаФон",
        "BEELINE" to "Билайн",
        "RIKOR" to "Рикор",
        "APTEKA" to "Аптека",
        "GORZDRAV" to "Горздрав",
        "RIGLA" to "Ригла",
        "VITA" to "Вита"
    )

    /** Перевод названия на русский: словарь сетей, затем транслитерация. */
    fun friendlify(sourceName: String): String {
        val clean = sourceName
            .replace(Regex("""[_]+"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
        // OCR подменяет латинские буквы похожими кириллическими — перед разбором
        // возвращаем такие буквы в латиницу.
        val normalized = dropMixedWords(clean)
        // Сравниваем без пробелов: «KRASNOE & BELOE» и «KRASNOE&BELOE» — одно и то же.
        val latin = normalized.filter { it in 'A'..'Z' || it in 'a'..'z' || it.isDigit() }
        val mostlyLatin = latin.length >= 3 &&
            normalized.count { it in 'А'..'я' || it in 'А'..'Я' } <= 2
        val key = latin.uppercase()

        known.entries.firstOrNull { key.replace(" ", "") == it.key }?.let { return it.value }
        if (mostlyLatin) {
            known.entries
                .filter { key.replace(" ", "").startsWith(it.key) }
                .maxByOrNull { it.key.length }
                ?.let { entry ->
                    val compact = key.replace(" ", "")
                    if (compact == entry.key) return entry.value
                    // Хвост после названия сети: «VOLGOGRAD TRANSPORT» + «TP».
                    val tail = LatinWords.minus(normalized, LatinWords.of(entry.key)).trim()
                    return if (tail.isEmpty() || tail == "TP" || tail.length <= 2) {
                        entry.value
                    } else {
                        entry.value + " " + translit(tail)
                    }
                }
            return translit(normalized)
        }
        return clean
    }

    /** Работа с латинскими словами названия. */
    private object LatinWords {
        /** Слова ключа словаря: «VOLGOGRADTRANSPORT» → [VOLGOGRAD, TRANSPORT]. */
        fun of(key: String): List<String> = listOf(
            "VOLGOGRAD", "KRASNOE", "BELOE", "PYATEROCHKA", "MAGNIT", "KOSMETIK",
            "YANDEX", "LAVKA", "FIX", "PRICE", "DOBRO", "HLEB", "DOBROKHLEB",
            "SBER", "TINKOFF", "ALFA", "VOLGOGRAD", "TRANSPORT"
        ).filter { key.contains(it) }.distinct()

        /** Убирает из названия слова, из которых состоит ключ словаря. */
        fun minus(text: String, words: List<String>): String {
            var result = text
            words.forEach { word ->
                result = Regex("(?i)\\b" + Regex.escape(word) + "\\b").replace(result, " ")
            }
            return result.replace(Regex("""\s{2,}"""), " ").trim()
        }
    }

    /**
     * OCR подменяет латинские буквы похожими кириллическими («ТВАМЗРОВТ») —
     * в смешанном слове оставляем латиницу: «VOLGOGRAD».
     */
    private fun dropMixedWords(text: String): String {
        val words = text.split(' ')
        val cleaned = words.map { word ->
            val hasLatin = word.any { it in 'A'..'Z' || it in 'a'..'z' }
            val hasCyrillic = word.any { it in 'А'..'я' || it in 'А'..'Я' }
            if (hasLatin && hasCyrillic) {
                word.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' }
            } else {
                word
            }
        }
        return cleaned.joinToString(" ")
    }

    /** Транслитерация для названий, которых нет в словаре. */
    private val translitTable: List<Pair<String, String>> = listOf(
        "SHCH" to "Щ", "SCH" to "Щ", "ZH" to "Ж", "CH" to "Ч", "SH" to "Ш",
        "KH" to "Х", "TS" to "Ц", "YU" to "Ю", "YA" to "Я", "YO" to "Ё", "YE" to "Е",
        "A" to "А", "B" to "Б", "V" to "В", "G" to "Г", "D" to "Д", "E" to "Е",
        "Z" to "З", "I" to "И", "Y" to "Й", "K" to "К", "L" to "Л", "M" to "М",
        "N" to "Н", "O" to "О", "P" to "П", "R" to "Р", "S" to "С", "T" to "Т",
        "U" to "У", "F" to "Ф", "H" to "Х", "W" to "В", "Q" to "К"
    )

    /** Транслитерация с заглавной первой буквы каждого слова. */
    fun translit(text: String): String {
        val upper = text.uppercase()
        val builder = StringBuilder()
        var index = 0
        while (index < upper.length) {
            val char = upper[index]
            if (char.isDigit() || char == ' ' || char == '&' || char == '-' || char == '.' || char == '_') {
                builder.append(char)
                index++
                continue
            }
            val pair = translitTable.firstOrNull { upper.startsWith(it.first, index) }
            if (pair != null) {
                builder.append(pair.second)
                index += pair.first.length
            } else {
                builder.append(char)
                index++
            }
        }
        val words = builder.toString()
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .split(' ')
            .filter { it.isNotEmpty() }
            .map { word -> word[0].toString() + word.substring(1).lowercase() }
        val result = words.joinToString(" ")
        return result.ifEmpty { text }
    }
}

