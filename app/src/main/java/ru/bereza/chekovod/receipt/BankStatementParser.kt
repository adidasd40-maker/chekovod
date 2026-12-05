package ru.bereza.chekovod.receipt

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Справка по операции и карточка операции в банковском приложении.
 *
 * Это не фискальный чек: позиций в нём нет, зато есть магазин, дата, сумма
 * и МСС-код. Разбор ведёт по двум колонкам $(описание | сумма, дата, тип)$,
 * поэтому одна функция закрывает и PDF от СберБанка, и скриншоты Сбера, ПСБ
 * и других банков с похожей вёрсткой.
 */
object BankStatementParser {

    private val amountToken = Regex("""-?\d{1,3}(?:[ \u00A0]\d{3})*[.,]\d{2}\s*(?:₽|руб\.?|р\.)?""")
    private val amountLoose = Regex("""(?<!\d)-?\d{1,3}(?:[ \u00A0]\d{3})*[.,]\d{2}(?!\d)""")
    private val mccPattern = Regex("""МСС-?\s*код(?:\s*торговой\s*точки)?\s*[:№]?\s*(\d{4})""", RegexOption.IGNORE_CASE)
    private val accountMask = Regex("""[•*]{1,3}\s*(\d{4})""")
    private val timeToken = Regex("""\b(\d{1,2}:\d{2})\b""")

    /** Дата и время строкой: «14.11.2026 14:47» — для отсечения шапки банка. */
    private val dateTimeToken = Regex("""\d{2}\.\d{2}\.\d{4}\s+\d{1,2}:\d{2}""")

    /** Строки, которые встречаются только в банковских справках и карточках операций. */
    private val markers = listOf(
        "справка по операции", "статус операции", "тип операции", "сумма в валюте",
        "код авторизации", "платёж выполнен", "платеж выполнен", "дата операции",
        "дата выполнения", "категория", "карта списания", "бесконтактная операция"
    )

    /** Подписи полей — чтобы не принять их за название магазина. */
    private val labels = listOf(
        "описание", "статус", "счёт списания", "счет списания", "способ списания",
        "операция совершена", "сумма", "код", "дата", "время", "карта", "баланс",
        "категория", "мсс", "продукты", "бесконтактная", "выполнено", "оплата товаров"
    )

    private val stopWords = listOf(
        "волгоград", "москва", "россия", "россии", "rus", "rusa", "rus)", "russia"
    )

    /** Минимальная сумма, которую считаем «крупной» строкой операции: 10 ₽. */
    private const val MAX_MINOR = 1000L

    /** Кнопки и заголовки приложения, которые OCR вытягивает вместе с чеком. */
    private val uiNoise = listOf(
        "заявить", "мошеннич", "оставить", "отзыв", "справк", "подробност", "выполнено",
        "бесконтактн", "поделиться", "сохранить", "назад", "повторить", "категории"
    )

    private val dateFormats = listOf(
        "dd.MM.yyyy HH:mm",
        "dd.MM.yyyy",
        "d MMMM yyyy 'в' HH:mm",
        "d MMMM yyyy",
        "d MMM yyyy 'в' HH:mm",
        "d MMM yyyy"
    )

    fun looksLikeBankStatement(text: String): Boolean {
        val lower = text.lowercase()
        return markers.count { lower.contains(it) } >= 1
    }

    fun hasStoreName(text: String): Boolean = storeName(text) != null

    fun parse(text: String): ParsedReceipt {
        val store = storeName(text) ?: throw ReceiptParseException(
            "Не удалось понять, где покупка",
            "Пришлите справку из банка целиком или скриншот карточки операции."
        )
        val purchasedAt = date(text) ?: System.currentTimeMillis()
        val total = amount(text) ?: 0L
        val mcc = mccPattern.find(text)?.groupValues?.getOrNull(1)
        val note = buildString {
            append("Импортировано из банковской операции")
            mcc?.let { append(" · МСС $it") }
            if (total > 0L) append(" · позиции можно добавить вручную")
        }
        return ParsedReceipt(
            storeName = store,
            purchasedAt = purchasedAt,
            totalKopecks = total,
            rawText = text,
            items = emptyList(),
            warnings = emptyList()
        )
    }

    /** Магазин: строка под «Описание» или самый крупный вариант написания. */
    fun storeName(text: String): String? {
        val lines = text.lines().map(::normalize).filter { it.isNotEmpty() }

        // 1. Справка Сбера: «Описание» → «Красное&Белое (KRASNOE&BELOE …».
        val index = lines.indexOfFirst { it.lowercase().startsWith("описание") }
        if (index >= 0) {
            val candidate = lines.drop(index + 1).take(3).firstOrNull { isStoreLike(it) }
            if (candidate != null) return format(candidate)
        }

        // 2. Крупная сумма в первой трети экрана: магазин стоит рядом с ней.
        //    Так отсекаются кнопки «Заявить о мошенничестве» и «Оставить отзыв».
        val textLines = text.lines().map(::normalize).filter { it.isNotEmpty() }
        val anchor = amountLineIndex(textLines)
        val head = if (anchor >= 0) {
            textLines.subList(maxOf(0, anchor - 3), minOf(textLines.size, anchor + 3))
        } else {
            textLines.take(12)
        }
        head.filter(::isStoreLike).maxByOrNull { it.length }?.let { return format(it) }

        // 3. Самая крупная строка в верхней части — последний шанс.
        return textLines.take(20).filter(::isStoreLike).maxByOrNull { it.length }?.let(::format)
    }

    /** Номер строки с суммой операции (крупная денежная строка вверху). */
    private fun amountLineIndex(lines: List<String>): Int {
        val limit = minOf(lines.size, 14)
        for (index in 0 until limit) {
            // Строка суммы не должна быть строкой статус-бара со временем и днями.
            if (timeToken.containsMatchIn(lines[index]) && !lines[index].any { it == '₽' || it == 'Р' || it == 'P' }) {
                continue
            }
            // Значок рубля в любом виде: «₽», «Р», «P» — маркер суммы.
            if (!lines[index].any { it == '₽' || it == 'Р' || it == 'P' }) continue
            val match = amountToken.find(lines[index]) ?: continue
            val value = Money.parseToKopecks(match.value) ?: continue
            if (kotlin.math.abs(value) >= MAX_MINOR) return index
        }
        // Запасной поиск — по всей шапке, без обязательного значка рубля.
        return (0 until minOf(lines.size, 14)).firstOrNull { index ->
            val match = amountToken.find(lines[index]) ?: return@firstOrNull false
            val value = Money.parseToKopecks(match.value) ?: return@firstOrNull false
            !timeToken.containsMatchIn(lines[index]) && kotlin.math.abs(value) >= MAX_MINOR
        } ?: -1
    }

    private fun normalize(line: String): String =
        line.replace('\t', ' ')
            .replace('\u00A0', ' ')
            .replace(Regex("""[ ]{2,}"""), " ")
            .trim()

    private fun isStoreLike(line: String): Boolean {
        val value = line.trim()
        if (value.length < 3 || value.length > 60) return false
        if (value.count { it.isLetter() } < 3) return false
        val lower = value.lowercase()
        if (labels.any { lower == it || lower.startsWith("$it ") }) return false
        if (uiNoise.any { lower.contains(it) }) return false
        if (lower.contains("руб", ignoreCase = true) || value.contains('₽')) return false
        // Сумма с минусом — это трата, а не вывеска магазина.
        if (value.startsWith("-") || value.startsWith("−")) return false
        // Номер чека и маски карт: «•• 8870», «123456».
        if (value.replace(Regex("""[\s•*]"""), "").all { it.isDigit() }) return false
        if (dateFormats.any { pattern -> runCatching { SimpleDateFormat(pattern, Locale("ru")).parse(value) }.getOrNull() != null }) return false
        if (timeToken.containsMatchIn(value) && value.count { it.isDigit() } >= 3) return false
        // Значки интерфейса, попавшие в строку: «<», «>», «--», «@».
        if (value.count { it.isLetterOrDigit() } * 2 < value.length) return false
        return true
    }

    /** «Красное&Белое (KRASNOE&BELOE VOLGOGRAD RUS)» → «Красное&Белое». */
    private fun format(raw: String): String {
        val value = raw.substringBefore('(').trim()
            .trimEnd(',', ';', '.', '•')
            .replace(Regex("""\s+"""), " ")
        return value.take(60)
    }

    fun date(text: String): Long? {
        val normalized = text.replace('\u00A0', ' ')
        // 1. «12 ноября 2026 в 12:48» — основной формат справки.
        dateFormats.forEach { pattern ->
            val regex = dateRegex(pattern)
            val match = regex.find(normalized) ?: return@forEach
            val format = SimpleDateFormat(pattern, Locale("ru")).apply { isLenient = false }
            val parsed = runCatching { format.parse(match.value) }.getOrNull() ?: return@forEach
            val hasTime = pattern.contains("HH")
            if (hasTime) return parsed.time
            // Дата без времени — ставим 12:00, чтобы чек не «прыгал» на полночь.
            val noon = java.util.Calendar.getInstance().apply {
                timeInMillis = parsed.time
                set(java.util.Calendar.HOUR_OF_DAY, 12)
            }
            return noon.timeInMillis
        }
        // 2. Карточка операции: «14.11.2026 14:47 (МСК)» — время берём из шапки.
        //    Это точное время операции, а не время снимка экрана.
        val operation = dateTimeToken.find(normalized)
        if (operation != null) {
            runCatching {
                val format = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("ru")).apply { isLenient = false }
                format.parse(operation.value)?.let { return it.time }
            }
        }
        val day = Regex("""\b(\d{2})\.(\d{2})\.(\d{4})\b""").find(normalized) ?: return null
        val time = Regex("""\b(\d{1,2}):(\d{2})\b""").find(normalized)
        return runCatching {
            val calendar = java.util.Calendar.getInstance().apply {
                set(day.groupValues[3].toInt(), day.groupValues[2].toInt() - 1, day.groupValues[1].toInt())
                if (time != null) {
                    set(java.util.Calendar.HOUR_OF_DAY, time.groupValues[1].toInt())
                    set(java.util.Calendar.MINUTE, time.groupValues[2].toInt())
                } else {
                    set(java.util.Calendar.HOUR_OF_DAY, 12)
                }
                set(java.util.Calendar.SECOND, 0)
            }
            calendar.timeInMillis
        }.getOrNull()
    }

    private fun dateRegex(pattern: String): Regex = Regex(
        pattern
            .replace("yyyy", "\\d{4}")
            .replace("MMMM", "[А-Яа-яЁё]+")
            .replace("MMM", "[А-Яа-яЁё]+")
            .replace("dd", "\\d{2}")
            .replace("HH", "\\d{2}")
            .replace("mm", "\\d{2}")
            .replace(".", "\\.")
    )

    /** Сумма: «144,77 ₽» из справки, «-1 286,04 ₽» из карточки операции. */
    fun amount(text: String): Long? {
        // 1. Подписи «Сумма в валюте…» / «Сумма».
        val lines = text.lines().map(::normalize)
        lines.forEachIndexed { index, line ->
            val lower = line.lowercase()
            if (lower.startsWith("сумма") || lower.contains("сумма в валюте")) {
                val tail = line.substringAfter(':').let { if (it == line) "" else it }
                val source = listOf(tail).plus(lines.drop(index + 1).take(2))
                val value = source.firstNotNullOfOrNull { candidate ->
                    amountToken.find(candidate)?.value?.let { Money.parseToKopecks(it) }
                }
                if (value != null && value != 0L) return kotlin.math.abs(value)
            }
        }
        // 2. Самая крупная денежная сумма — это трата; баланс на экране меньше.
        val values = amountLoose.findAll(text)
            .mapNotNull { match -> Money.parseToKopecks(match.value)?.let { kotlin.math.abs(it) } }
            .filter { it > 0L }
            .toList()
        return values.maxOrNull()
    }
}
