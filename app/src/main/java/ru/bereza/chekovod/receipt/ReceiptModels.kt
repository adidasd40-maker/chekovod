package ru.bereza.chekovod.receipt

/** Откуда пришёл чек. */
enum class ReceiptSource {
    PDF, LINK, IMAGE, TEXT, MANUAL
}

/**
 * Позиция, извлечённая из чека. Деньги — в копейках, количество — отдельным
 * числом, чтобы «0,435 кг» не превращалось в 435 граммов при округлении.
 */
data class ParsedItem(
    val name: String,
    val rawName: String,
    val quantity: Double = 1.0,
    val quantityText: String = "1",
    val priceKopecks: Long = 0L,
    val sumKopecks: Long = 0L
) {
    val isValid: Boolean get() = name.isNotBlank() && sumKopecks > 0L
}

/** Результат разбора чека: то, что показываем в предпросмотре перед сохранением. */
data class ParsedReceipt(
    val storeName: String = "",
    val storeInn: String? = null,
    val totalKopecks: Long = 0L,
    val purchasedAt: Long = 0L,
    val fiscalDrive: String? = null,
    val fiscalDoc: String? = null,
    val fiscalSign: String? = null,
    val items: List<ParsedItem> = emptyList(),
    val rawText: String = "",
    val warnings: List<String> = emptyList()
) {
    /** «ФН:ФД:ФП» — уникальный ключ чека по стандарту ФНС. */
    val fiscalKey: String?
        get() = FiscalData(fiscalDrive, fiscalDoc, fiscalSign, null, null).key

    val itemsTotalKopecks: Long get() = items.sumOf { it.sumKopecks }

    val effectiveTotalKopecks: Long get() = if (totalKopecks > 0L) totalKopecks else itemsTotalKopecks

    val hasItems: Boolean get() = items.isNotEmpty()
}

/** Ошибка разбора с человеческим объяснением, что делать дальше. */
class ReceiptParseException(message: String, val hint: String? = null) : Exception(message)
