package ru.bereza.chekovod.receipt

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Фискальные признаки чека: ФН + ФД + ФП и то, что из них можно достать. */
data class FiscalData(
    val drive: String? = null,
    val doc: String? = null,
    val sign: String? = null,
    val totalKopecks: Long? = null,
    val purchasedAt: Long? = null
) {
    /** Уникальный ключ чека. Если хотя бы одного признака нет — ключа тоже нет. */
    val key: String?
        get() {
            val fn = drive?.trim().orEmpty()
            val fd = doc?.trim().orEmpty()
            val fp = sign?.trim().orEmpty()
            return if (fn.isNotEmpty() && fd.isNotEmpty() && fp.isNotEmpty()) "$fn:$fd:$fp" else null
        }
}

/** Разбор QR-кода чека и ссылок ОФД. */
object Fiscal {

    private val patterns = listOf(
        "yyyyMMdd'T'HHmm",
        "yyyyMMdd'T'HHmmss",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd'T'HH:mm",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm"
    )

    private fun formatter(pattern: String) = SimpleDateFormat(pattern, Locale.US).apply {
        timeZone = TimeZone.getDefault()
        isLenient = false
    }

    /** Пары «ключ=значение» из строки QR-кода или адреса страницы ОФД. */
    fun query(raw: String): Map<String, String> {
        val start = raw.indexOf('?')
        val body = when {
            raw.contains('=') && start < 0 -> raw
            start >= 0 -> raw.substring(start + 1)
            else -> return emptyMap()
        }
        val map = LinkedHashMap<String, String>()
        body.split('&', ';', '\n').forEach { pair ->
            val index = pair.indexOf('=')
            if (index <= 0) return@forEach
            val key = pair.substring(0, index).trim().lowercase()
            val value = decode(pair.substring(index + 1).trim())
            if (key.isNotEmpty() && value.isNotEmpty()) map[key] = value
        }
        return map
    }

    private fun decode(value: String): String = runCatching {
        java.net.URLDecoder.decode(value, "UTF-8")
    }.getOrDefault(value)

    /**
     * QR-код чека: `t=20240115T1832&s=599.00&fn=9960440301812345&i=12345&fp=1234567890&n=1`.
     * Возвращает null, если в строке нет фискальных признаков — значит, это не чек.
     */
    fun fromQr(raw: String): FiscalData? {
        if (raw.isBlank()) return null
        val q = query(raw)
        val drive = q["fn"] ?: q["fns"] ?: q["fiscaldrive"]
        val doc = q["i"] ?: q["fd"] ?: q["fiscaldoc"]
        val sign = q["fp"] ?: q["fpd"] ?: q["fiscalsign"]
        if (drive == null && doc == null && sign == null) return null
        return FiscalData(
            drive = drive?.let(::digitsOrNull),
            doc = doc?.let(::digitsOrNull),
            sign = sign?.let(::digitsOrNull),
            totalKopecks = q["s"]?.let(Money::parseToKopecks),
            purchasedAt = q["t"]?.let(::parseTimestamp)
        )
    }

    /** Ссылка на страницу чека у ОФД: те же признаки лежат в параметрах адреса. */
    fun fromUrl(url: String): FiscalData? = fromQr(url)

    /** Признаки, выписанные в тексте чека построчно. */
    fun fromText(rawText: String): FiscalData {
        val text = rawText.replace('\u00A0', ' ')
        return FiscalData(
            drive = match(text, Regex("""(?:^|\s)ФН\s*[:№]?\s*(\d{12,16})""")),
            doc = match(text, Regex("""(?:^|\s)ФД\s*[:№]?\s*(\d{1,10})""")),
            sign = match(text, Regex("""(?:^|\s)ФП\s*[:№]?\s*(\d{6,12})"""))
                ?: match(text, Regex("""(?:^|\s)ФПД\s*[:№]?\s*(\d{6,12})"""))
        )
    }

    private fun match(text: String, regex: Regex): String? =
        regex.find(text)?.groupValues?.getOrNull(1)?.let(::digitsOrNull)

    private fun digitsOrNull(value: String): String? =
        value.filter { it.isDigit() }.ifEmpty { null }

    fun parseTimestamp(value: String): Long? {
        val clean = value.trim()
        if (clean.isEmpty()) return null
        patterns.forEach { pattern ->
            val parsed = runCatching { formatter(pattern).parse(clean) }.getOrNull() ?: return@forEach
            return parsed.time
        }
        return null
    }

    /** Начало и конец суток — для проверки «тот же чек, но без фискальных признаков». */
    fun dayBounds(timestamp: Long): Pair<Long, Long> {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = if (timestamp > 0L) timestamp else System.currentTimeMillis()
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        val start = calendar.timeInMillis
        calendar.add(Calendar.DAY_OF_MONTH, 1)
        return start to (calendar.timeInMillis - 1)
    }
}

/** Деньги: только целые копейки, никаких Double в базе. */
object Money {

    private val thousands = Regex("""\d{1,3}(?=(?:\d{3})+(?!\d))""")

    /** «1 234,56», «1234.5», «-19,00», «89,90 ₽» → копейки. */
    fun parseToKopecks(raw: String): Long? {
        var value = raw.trim().replace('\u00A0', ' ').replace(" ", "")
        if (value.isEmpty()) return null
        var sign = 1L
        if (value.startsWith("-")) {
            sign = -1L
            value = value.substring(1)
        } else if (value.startsWith("+")) {
            value = value.substring(1)
        }
        value = value.replace("₽", "")
            .replace("руб.", "", ignoreCase = true)
            .replace("руб", "", ignoreCase = true)
        value = value.replace(',', '.')
        if (value.isEmpty() || value.count { it == '.' } > 1) return null
        val parts = value.split('.')
        val whole = parts[0].toLongOrNull() ?: return null
        val fractionRaw = parts.getOrNull(1).orEmpty()
        val fraction = when {
            fractionRaw.isEmpty() -> 0L
            fractionRaw.length == 1 -> fractionRaw.toLongOrNull()?.times(10) ?: return null
            else -> fractionRaw.take(2).toLongOrNull() ?: return null
        }
        return sign * (whole * 100L + fraction)
    }

    /** 123456 → «1 234,56 ₽». */
    fun rub(kopecks: Long, withSymbol: Boolean = true): String {
        val negative = kopecks < 0
        val absolute = kotlin.math.abs(kopecks)
        val whole = absolute / 100
        val cents = absolute % 100
        val grouped = whole.toString().replace(thousands) { it.value + " " }.trim()
        val body = if (cents == 0L) grouped else "%s,%02d".format(grouped, cents)
        val sign = if (negative) "−" else ""
        return if (withSymbol) "$sign$body ₽" else "$sign$body"
    }

    /** 123456 → «1234.56» — для выгрузки в CSV. */
    fun plain(kopecks: Long): String {
        val sign = if (kopecks < 0) "-" else ""
        val absolute = kotlin.math.abs(kopecks)
        return "%s%d.%02d".format(sign, absolute / 100, absolute % 100)
    }
}
