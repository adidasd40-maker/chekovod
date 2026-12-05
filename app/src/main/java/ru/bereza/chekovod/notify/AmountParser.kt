package ru.bereza.chekovod.notify

/**
 * Сумма уведомления банка: «1 234,56 ₽», «1 234.56 руб.», «1,234.56 RUB», «5 000 ₽».
 *
 * Как это работает:
 * 1. Каждая строка режется на «числовые группы» — цифры, пробелы, запятые и точки.
 * 2. Группа принимается только вместе со знаком валюты («₽», «руб», «Р», «P», «RUB»).
 * 3. В группе ищется конец: с копейками (две цифры после разделителя) или целой суммой.
 * 4. Перед концом остаток числа делится на тройки: так «1 234,56» и «1,234.56»
 *    читаются одинаково.
 *
 * Строки про остаток («Доступно», «Баланс», «Остаток») пропускаются — это не трата.
 */
object AmountParser {

    /**
     * Знак валюты: «₽», «руб», «RUB», «Р», «P».
     * ПСБ пишет его слитно после числа: «336,05р», «200р» — такой хвост
     * тоже считаем валютой, иначе сумма не находится.
     */
    /**
     * Знак валюты. Два варианта написания:
     *  - отдельно: «1 234,56 ₽», «5 000 руб.», «200 P»;
     *  - слитно после числа: «336,05р», «200р» — так пишет ПСБ.
     * Для слитного варианта предыдущий символ — цифра, поэтому левая
     * граница у него своя.
     */
    private val currency = Regex(
        """(?:(?<=\d)[р₽P](?![а-яa-z0-9]))|(?:(?<![а-яa-z0-9])(₽|руб\.?|RUB|Р|P)(?![а-яa-z0-9]))""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Подписи остатка. «Доступно» и «Баланс» часто стоят в одной строке с суммой
     * покупки, поэтому такие строки не режем целиком, а вырезаем участок подписи.
     */
    private val balanceLabels = Regex(
        """(?:доступн\w*|баланс\w*|остат\w*|осталось|доход\s+за)[\s:—-]*\d[\d \u00A0,]*(?:[.,]\d{2})?""",
        RegexOption.IGNORE_CASE
    )

    fun find(body: String): Long? {
        var fallback: Long? = null
        body.lines().forEach { line ->
            val value = fromLine(line)
            if (value == null) return@forEach
            val lower = line.lowercase()
            if (lower.contains("покупк") || lower.contains("оплат") || lower.contains("перевод")) return value
            if (fallback == null) fallback = value
        }
        return fallback
    }

    /**
     * Сумма из строки: берём число перед знаком валюты. «Куплено на 1 234,56 ₽»
     * и «Магнит 1 234,56 ₽» читаются одинаково; посторонние цифры левее
     * (артикулы, коды) отбрасываются.
     */
    fun fromLine(line: String): Long? {
        // Номер счёта и маски карт — служебные цифры, не сумма.
        var cleaned = Regex("""[•*]{1,3}\s*\d+|[—–-]\s*\d{4}\s+[•*]{1,3}""").replace(line, " ")
        // Артикулы и коды точек: «PSB-RETAIL 0088889» — это не деньги.
        cleaned = Regex("""(?<![\d,.])\d{5,}(?![\d,.])""").replace(cleaned, " ")

        // 1. Отделяем знак валюты от цифр: «336,05р» → «336,05 р».
        //    Иначе сумма перед знаком обрезается на последней цифре.
        val spaced = currency.replace(cleaned) { match -> " ${match.value} " }

        // 2. Вырезаем остаток: «Доступно 9 374,78 р» — это не трата.
        val withoutBalance = balanceLabels.replace(spaced, " ")

        val currencyMatch = currency.find(withoutBalance) ?: return null
        val upTo = withoutBalance.substring(0, currencyMatch.range.first).trim()
        if (upTo.isEmpty()) return null

        // Копейки: две последние цифры после точки/запятой.
        val centsMatch = Regex("""(\d{1,3}(?:[ \u00A0,]\d{3})*|\d+)[.,](\d{2})$""").find(upTo)
        if (centsMatch != null) {
            val whole = wholeNumber(centsMatch.groupValues[1]) ?: return null
            val cents = centsMatch.groupValues[2].toLongOrNull() ?: return null
            return whole * 100L + cents
        }
        // Без копеек — целая сумма перед знаком валюты.
        val integerMatch = Regex("""(\d{1,3}(?:[ \u00A0,]\d{3})*|\d{1,9})$""").find(upTo)
            ?: return null
        val whole = wholeNumber(integerMatch.groupValues[1]) ?: return null
        return whole * 100L
    }

    /**
     * Целая часть: цифры делятся на тройки, первая группа — от 1 до 3 цифр.
     * «1 234» → 1234, «5000» → 5000. Разделитель троек — пробел, запятая или
     * неразрывный пробел, но запятая в конце (до копеек) сюда не попадает.
     */
    private fun wholeNumber(raw: String): Long? {
        val tokens = raw.replace('\u00A0', ' ')
            .split(Regex("""[\s,]+"""))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        if (tokens[0].length !in 1..3) return null
        if (tokens.drop(1).any { it.length != 3 }) return null
        val digits = tokens.joinToString("")
        if (digits.length > 10 || !digits.all(Char::isDigit)) return null
        return digits.toLongOrNull()
    }
}
