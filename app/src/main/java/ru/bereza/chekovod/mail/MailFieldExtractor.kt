package ru.bereza.chekovod.mail

import android.util.Log

/**
 * Достаёт сумму и магазин из текста письма.
 *
 * Письма приходят в двух видах:
 * - Чеки ОФД (Яндекс Плюс, ЖКХ, магазины): «ИТОГО 199.00 ₽»,
 *   «Итого: 788.7 RUB», «Сумма платежа 788,70 ₽».
 * - Подтверждения заказа (Steam, GGSel, Pally): «Total $9.99»,
 *   «Order total 788.7 RUB».
 *
 * Порядок поиска: сначала самые надёжные метки («итого», «total»),
 * затем прочие («сумма платежа», «к оплате»).
 */
object MailFieldExtractor {

    private const val TAG = "ChekovodMailFields"

    /** Итог: название магазина, сумма в копейках и строка с ней. */
    data class Fields(
        val storeName: String?,
        val totalKopecks: Long?,
        /** Строка письма с итогом — показывается в списке найденного. */
        val amountLine: String = ""
    )

    /** Метки итоговой суммы — по убыванию надёжности. */
    private val TOTAL_LABELS = listOf(
        "итого", "итог", "total", "grand total", "order total",
        "сумма платежа", "сумма заказа", "к оплате", "к оплате:",
        "amount paid", "total amount", "сумма"
    )

    /** Метки, которые точно НЕ итог: скидки, доставка, НДС. */
    private val SKIP_LABELS = listOf(
        "ндс", "vat", "tax", "скидка", "discount", "доставка", "delivery",
        "подытог", "subtotal", "предоплата", "аванс"
    )

    private val CURRENCY = """(?:₽|руб\.?|rub|р\.|\\$|usd|€|eur|грн|kzt|тенге)"""

    /**
     * Число с валютой: «199.00 ₽», «788.7 RUB», «1 490,51 ₽».
     * Дробная часть — от одной до двух цифр: «788.7 RUB» встречается
     * у игровых магазинов.
     */
    private val AMOUNT_AFTER = Regex(
        // Сначала «сплошное» число (1490.51), потом — с разрядами (1 490,51).
        // Порядок важен: иначе движок возьмёт 149 и бросит остаток.
        """(\d{1,3}(?:[\s\u00A0]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?)\s*$CURRENCY""",
        RegexOption.IGNORE_CASE
    )

    /** Число после метки: «Итого 199.00», «Total: $9.99», «Итого: 1490.51». */
    private val AMOUNT_NEAR = Regex(
        """$CURRENCY?\s*(\d{1,3}(?:[\s\u00A0]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Магазин из текста: строки «Магазин ... Global Games»,
     * «Продавец: ...», а также известные имена из справочника.
     */
    private val STORE_LINE = Regex(
        """(?:магазин|продавец|seller|store)\s*[:\-]?\s*([\w \u0400-\u04FF&.,-]{2,40})""",
        RegexOption.IGNORE_CASE
    )

    fun extract(text: String): Fields {
        if (text.isBlank()) return Fields(null, null)

        val normalised = text.replace('\u00A0', ' ')
        val total = totalFrom(normalised)
        return Fields(
            storeName = storeFrom(normalised),
            totalKopecks = total,
            amountLine = total?.let { lineWithTotal(normalised) } ?: ""
        )
    }

    /**
     * Итоговая сумма.
     *
     * Идём по приоритету меток и внутри каждой — по последнему вхождению:
     * в чеках ОФД интернет-магазина итог стоит ниже позиций.
     */
    private fun totalFrom(text: String): Long? {
        val lower = text.lowercase()

        for (label in TOTAL_LABELS) {
            var index = lower.lastIndexOf(label)
            var guard = 0
            while (index >= 0 && guard < 8) {
                guard++
                // Проверяем, что рядом нет слова-исключения на том же отрезке.
                val lineStart = text.lastIndexOf('\n', index).let { if (it < 0) 0 else it + 1 }
                val lineEnd = text.indexOf('\n', index).let { if (it < 0) text.length else it }
                val line = text.substring(lineStart, lineEnd).lowercase()

                if (SKIP_LABELS.none { line.contains(it) }) {
                    val afterLabel = text.substring(index + label.length, minOf(lineEnd + 120, text.length))
                    amountFrom(afterLabel)?.let { return it }
                }

                index = lower.lastIndexOf(label, index - 1)
            }
        }

        // Запасной путь: последнее число с валютой в тексте.
        return AMOUNT_AFTER.findAll(text)
            .mapNotNull { toKopecks(it.groupValues[1]) }
            .lastOrNull()
            ?.takeIf { it > 0 }
    }

    /** Число рядом с меткой, а если его нет — просто сумма в рублях. */
    private fun amountFrom(chunk: String): Long? {
        val near = AMOUNT_NEAR.find(chunk)?.groupValues?.get(1)
        return near?.let(::toKopecks)
    }

    /** «1 490,51» → 149051. Понимает точку и запятую, пробелы в разрядах. */
    private fun toKopecks(raw: String): Long? {
        val cleaned = raw
            .replace(" ", "")
            .replace('\u00A0'.toString(), "")
            .replace(',', '.')
        // Оставляем только первую точку: «1.234.56» не бывает, но защищаемся.
        val firstDot = cleaned.indexOf('.')
        val fixed = if (firstDot >= 0) {
            cleaned.substring(0, firstDot + 1) + cleaned.substring(firstDot + 1).replace(".", "")
        } else {
            cleaned
        }
        val value = fixed.toDoubleOrNull() ?: return null
        if (value <= 0.0 || value > 100_000_000.0) return null
        return Math.round(value * 100)
    }

    /** Строка письма, где нашёлся итог — максимум 80 символов. */
    private fun lineWithTotal(text: String): String {
        val lower = text.lowercase()
        for (label in TOTAL_LABELS) {
            val index = lower.lastIndexOf(label)
            if (index < 0) continue
            val start = text.lastIndexOf('\n', index).let { if (it < 0) 0 else it + 1 }
            val end = text.indexOf('\n', index).let { if (it < 0) text.length else it }
            val line = text.substring(start, end).trim()
            if (line.isNotBlank() && line.length <= 80) return line
        }
        return ""
    }

    private fun storeFrom(text: String): String? {
        STORE_LINE.find(text)?.groupValues?.get(1)
            ?.trim()
            ?.takeIf { it.length in 2..40 && it.any { ch -> ch.isLetter() } }
            ?.let { return it }
        return null
    }
}
