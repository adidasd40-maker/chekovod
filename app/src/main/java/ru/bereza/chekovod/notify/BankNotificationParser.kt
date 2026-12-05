package ru.bereza.chekovod.notify

/**
 * Разбор текста уведомления банка. Уведомления приходят в свободной форме,
 * но у крупных банков набор фраз устойчивый:
 *
 * «Пятёрочка 1 234,56 ₽. Покупка. Доступно 8 000 ₽»
 * «Покупка на 1 234,56 ₽ в ПЯТЁРОЧКА МОСКВА»
 * «Вы перевели 5 000 ₽ на карту АЛЕКСЕЙ Н.» / «Перевод 5 000 ₽ от ИВАНОВ И.И.»
 *
 * Суммы и названия принимаются как с «₽»/«руб», так и с «Р»/«P»/«rub»
 * (так OCR и тестовые уведомления передают знак рубля). Всё офлайн.
 */
data class NotificationOperation(
    val title: String,
    val amountKopecks: Long,
    /** PURCHASE — покупка, TRANSFER — перевод. */
    val kind: String,
    /** Название источника: банк или «Уведомление». */
    val bank: String
)

object BankNotificationParser {

    /** Пакеты банков, чьи уведомления умеем читать. */
    private val banks = mapOf(
        "ru.sberbankmobile" to "СберБанк",
        "ru.sberbank.online" to "СберБанк",
        "com.idamob.tinkoff.android" to "Т-Банк",
        "com.tinkoff.android" to "Т-Банк",
        "ru.tcsbank.mb" to "Т-Банк",
        "ru.alfabank.mobile.android" to "Альфа-Банк",
        "ru.alfabank.mobile" to "Альфа-Банк",
        "ru.vtb24.mobilebanking.android" to "ВТБ",
        "ru.vtb.internet.bank" to "ВТБ",
        "ru.psbank" to "ПСБ",
        // ПСБ под этим пакетом публикует push-уведомления
        "logo.com.mbanking" to "ПСБ",
        "ru.pochtabank" to "Почта Банк",
        "ru.letobank" to "Лето Банк",
        "ru.open.foreign.mobile" to "Открытие",
        "ru.sovcomcard" to "Совкомбанк",
        "com.sovcombank" to "Совкомбанк",
        "ru.mtsbank.android" to "МТС Банк",
        "ru.raiffeisenbank.mobile" to "Райффайзен",
        "ru.homecredit.android" to "Хоум Кредит",
        "ru.rosbank.android" to "Росбанк",
        "ru.gpb" to "Газпромбанк",
        "com.gpb.android" to "Газпромбанк",
        "ru.yandex.android.mobile.bank" to "Яндекс Банк",
        "com.yandex.bank" to "Яндекс Банк",
        "ru.ozon.android" to "Озон Банк",
        "ru.rtmis.bank" to "РТ МиС"
    )

    /** Часть имени пакета, по которой узнаём «банковость» незнакомого пакета. */
    private val packageHints = listOf(
        "bank", "sber", "tinkoff", "tcsbank", "alfabank", "vtb", "psbank", "mbanking",
        "sovcombank", "raiffeisen", "gazprombank", "rosbank", "pochtabank"
    )

    private val purchaseWords = listOf(
        "покупка", "оплата", "оплачено", "списание", "оплата товаров", "оплата услуг",
        "payment", "purchase"
    )

    private val transferWords = listOf(
        "перевод", "перевели", "переведено", "перевёл", "перевел", "поступление",
        "зачисление", "пополнение", "transfer", "входящий", "исходящий"
    )

    /** Не траты: коды, вход в приложение, реклама и кэшбэк. */
    private val noise = listOf(
        "код подтверждения", "код для", "пароль", "войти", "вход", "выполнен вход",
        "заявка", "кредит одобрен", "акция", "скидка", "кэшбэк", "cashback"
    )

    fun bankName(packageName: String?): String? {
        if (packageName == null) return null
        banks[packageName]?.let { return it }
        val lower = packageName.lowercase()
        if (packageHints.none { lower.contains(it) }) return null
        return banks.entries.firstOrNull { lower.contains(it.key) }?.value ?: "Банк"
    }

    fun isKnownBank(packageName: String?): Boolean = bankName(packageName) != null

    /**
     * Чьи уведомления вообще смотрим: банковские пакеты, `com.android.shell`
     * (тестовые уведомления из adb) и пакеты, в имени которых есть «bank».
     */
    fun isHandled(packageName: String?): Boolean {
        if (packageName == null) return false
        if (packageName == "com.android.shell") return true
        return isKnownBank(packageName)
    }

    /** Можно ли разобрать уведомление неизвестного пакета по одному тексту. */
    fun isTextRecognizable(title: String?, text: String?): Boolean {
        val body = listOfNotNull(title, text).joinToString("\n")
        if (body.isBlank()) return false
        val lower = body.lowercase()
        if (noise.any { lower.contains(it) }) return false
        if (amount(body) == null) return false
        return purchaseWords.any { lower.contains(it) } || transferWords.any { lower.contains(it) }
    }

    /**
     * Все операции из одного уведомления.
     *
     * Некоторые банки (ПСБ) складывают в одно уведомление сразу покупку
     * и перевод: «*6502 Покупка 336,05р … *6502 Успешное списание 200р …».
     * Разбираем такие строки по отдельности, иначе в список попадает только
     * первая, а вторая теряется.
     */
    fun parseMany(packageName: String?, title: String?, text: String?): List<NotificationOperation> {
        val body = listOfNotNull(title, text).joinToString("\n").trim()
        if (body.isBlank()) return emptyList()
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        // Строки, начинающиеся со слова об операции, — начало новой записи.
        val starts = lines.indices.filter { index ->
            val lower = lines[index].lowercase()
            val hasAmount = AmountParser.fromLine(lines[index]) != null
            hasAmount && (purchaseWords.any { lower.contains(it) } || transferWords.any { lower.contains(it) })
        }
        if (starts.size < 2) return listOfNotNull(parse(packageName, title, text))

        val result = mutableListOf<NotificationOperation>()
        starts.forEachIndexed { position, start ->
            val end = starts.getOrNull(position + 1) ?: lines.size
            val chunk = lines.subList(start, end).joinToString("\n")
            parse(packageName, title, chunk)?.let { result += it }
        }
        return result.ifEmpty { listOfNotNull(parse(packageName, title, text)) }
    }

    /**
     * Разбирает уведомление. Возвращает null, если это не покупка и не перевод
     * (или сумма не найдена).
     */
    fun parse(packageName: String?, title: String?, text: String?): NotificationOperation? {
        val bank = bankName(packageName) ?: if (packageName == "com.android.shell") "Тестовое" else return null
        val body = listOfNotNull(title, text).joinToString("\n").trim()
        if (body.isBlank() || body.length > 600) return null
        val lower = body.lowercase()
        if (noise.any { lower.contains(it) }) return null

        val amount = amount(body)
        if (amount == null || amount <= 0L) return null

        // «Списание 200р … в Сбербанк» — перевод на счёт другого банка.
        val bankToBank = Regex("""\sв\s+(?:сбер|тинькоф|альфа|втб|псб|райффайзен|газпром)""", RegexOption.IGNORE_CASE)
            .containsMatchIn(body)
        val isTransfer = transferWords.any { lower.contains(it) } || bankToBank
        val isPurchase = purchaseWords.any { lower.contains(it) }
        if (!isTransfer && !isPurchase) return null

        val kind = if (isTransfer) "TRANSFER" else "PURCHASE"
        // Заголовок «ПСБ», «СберБанк» — имя банка, а не магазин.
        val titleIsBank = title?.trim()?.let { candidate ->
            bank.contains(candidate, ignoreCase = true) || candidate.contains(bank, ignoreCase = true)
        } ?: false
        val name = counterparty(body, isTransfer)
            ?: title?.trim()?.takeIf { it.length in 2..60 && !titleIsBank }
            ?: if (isTransfer) "Перевод" else "Магазин"
        return NotificationOperation(
            title = name.take(60),
            amountKopecks = amount,
            kind = kind,
            bank = bank
        )
    }

    /** Сумма операции: строки «Доступно» и «Баланс» — это остаток, не трата. */
    private fun amount(body: String): Long? = AmountParser.find(body)

    /**
     * Название магазина или контрагента: шаблон перевода, шаблон «Покупка в …»,
     * первая денежная строка с названием перед суммой, первая строка без цифр.
     */
    private fun counterparty(body: String, isTransfer: Boolean): String? {
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }

        transferPatterns.forEach { pattern ->
            pattern.find(body)?.groupValues?.getOrNull(1)?.let { cleanName(it) }?.let { return it }
        }

        val amountLine = lines.firstOrNull { line -> AmountParser.fromLine(line) != null }
        if (amountLine != null) {
            // Знак валюты бывает и слитно с числом («336,05р»), поэтому границы
            // ищем так же, как парсер суммы: сначала отделяем знак пробелом.
            val spaced = Regex("""(?:(?<=\d)[р₽P](?![а-яa-z0-9]))|(?:(?<![а-яa-z0-9])(₽|руб\.?|RUB|Р|P)(?![а-яa-z0-9]))""", RegexOption.IGNORE_CASE)
                .replace(amountLine) { match -> " ${match.value} " }
            val currencyStart = Regex("""(?<![а-яa-z0-9])(₽|руб\.?|RUB|Р|P|р)(?![а-яa-z0-9])""", RegexOption.IGNORE_CASE)
                .find(spaced)?.range?.first
            val amountLineForName = spaced
            val amountStart = amountLineForName.indexOfFirst { it.isDigit() }
            if (currencyStart != null && amountStart >= 0 && currencyStart < amountLineForName.length) {
                // «Покупка на 1 234,56 ₽ в ПЯТЁРОЧКА» — название после суммы.
                val after = amountLineForName.substring(currencyStart + 1).trim()
                    .trimStart('.', ',', ';', ':', '-', '—', ' ')
                if (after.startsWith("в ", ignoreCase = true) || after.startsWith("на ", ignoreCase = true)) {
                    cleanName(after.drop(2))?.let { return it }
                }
                val before = amountLineForName.substring(0, amountStart).trim(' ', ':', '-', '—', '«', '»')
                purchasePatterns.forEach { pattern ->
                    pattern.find(before)?.groupValues?.getOrNull(1)
                        ?.let { cleanName(it) }
                        ?.takeIf { it.isNotBlank() }
                        ?.let { return it }
                }
                cleanName(before).takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        if (!isTransfer) {
            merchantFromCode(body)?.let { return it }
            lines.firstOrNull { line -> line.none { it.isDigit() } && line.length in 3..40 }
                ?.let { cleanName(it) }
                ?.let { return it }
        }
        return null
    }

    private val transferPatterns = listOf(
        Regex("""(?:перевёл|перевел|перевели|перевод)\s+.*?\s+(?:на|получателю|карту)\s+(.+)""", RegexOption.IGNORE_CASE),
        Regex("""(?:перевод)\s+(?:от|из)\s+(.+)""", RegexOption.IGNORE_CASE),
        Regex("""(?:перевод)\s+(?:для)\s+(.+)""", RegexOption.IGNORE_CASE)
    )

    private val purchasePatterns = listOf(
        Regex("""(?:покупка|оплата)\s*[:\-–—]?\s*(?:в|у)\s+(.+)""", RegexOption.IGNORE_CASE)
    )

    /**
     * Название магазина из служебной строки банка: ПСБ пишет
     * «Покупка 336,05р PSB-RETAIL 0088889». Берём латинскую аббревиатуру
     * точки обслуживания и расшифровываем частые.
     */
    private fun merchantFromCode(body: String): String? {
        val match = Regex("""\b([A-Z][A-Z0-9&*.-]{2,}(?:[ ][A-Z0-9&*.-]{2,})?)\b""")
            .find(body) ?: return null
        var code = match.groupValues[1].trim().trimEnd('.', '-')
        // «PSB-RETAIL 0088889» → PSB-RETAIL: номер точки не часть названия.
        code = code.replace(Regex("""\s+\d{4,}$"""), "").trim()
        if (code.length < 3 || code.all { it.isDigit() }) return null
        return merchantTitles[code] ?: code.replace('-', ' ')
    }

    /** Известные коды точек обслуживания. */
    private val merchantTitles = mapOf(
        "PSB-RETAIL" to "ПСБ Ретейл",
        "PSB RETAIL" to "ПСБ Ретейл"
    )

    private fun cleanName(raw: String): String {
        // «*6502 Покупка …» — маска карты, а не название магазина.
        var value = raw.replace(Regex("""^[•*·]+\s*\d*\s*"""), " ")
            // Служебные коды магазина: «PSB-RETAIL 0088889», «MAGNIT 0012».
            .replace(Regex("""\b\d{5,}\b"""), " ")
            // Хвост с маской карты «. Карта *6502».
            .replace(Regex("""\.?\s*(?:карта|card)\s*[*•·]?\s*\d{2,4}""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', ',', '.', '-', '—', ':', ';')
        // Название из служебных знаков — не название.
        if (value.count { it.isLetter() } < 2) return ""
        return value
    }

    /** Отпечаток уведомления: одно и то же не задвоится. */
    fun fingerprint(packageName: String?, title: String?, text: String?, postedAt: Long): String {
        val body = listOfNotNull(title, text).joinToString("|")
        return "$packageName|$body|${postedAt / 60_000}"
    }
}
