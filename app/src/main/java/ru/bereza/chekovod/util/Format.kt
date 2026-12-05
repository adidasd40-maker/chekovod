package ru.bereza.chekovod.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Даты и подписи в одном месте, чтобы формат не разъезжался по экранам. */
object Format {

    private val dateTime = SimpleDateFormat("d MMMM, HH:mm", Locale("ru"))
    private val longDateTime = SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru"))
    private val dateOnly = SimpleDateFormat("d MMMM yyyy", Locale("ru"))
    private val shortDate = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))
    private val monthYear = SimpleDateFormat("LLLL yyyy", Locale("ru"))

    private val monthsShort = listOf(
        "янв", "фев", "мар", "апр", "май", "июн",
        "июл", "авг", "сен", "окт", "ноя", "дек"
    )

    fun dateTime(timestamp: Long): String =
        if (timestamp <= 0L) "—" else dateTime.format(Date(timestamp))

    /** «16 ноября 2026, 13:38» — явная дата, когда время и дата реально разные. */
    fun dateTimeLong(timestamp: Long): String =
        if (timestamp <= 0L) "—" else longDateTime.format(Date(timestamp))

    fun date(timestamp: Long): String =
        if (timestamp <= 0L) "—" else dateOnly.format(Date(timestamp))

    fun short(timestamp: Long): String =
        if (timestamp <= 0L) "—" else shortDate.format(Date(timestamp))

    /** «ноябрь 2026» — с заглавной буквы, как в заголовках. */
    fun monthTitle(year: Int, monthIndex: Int): String {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthIndex)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val raw = monthYear.format(calendar.time)
        return raw.replaceFirstChar { it.titlecase(Locale("ru")) }
    }

    fun monthShort(monthIndex: Int): String = monthsShort.getOrElse(monthIndex) { "" }

    /** Ключ месяца «2026-11» — по нему фильтруем и группируем. */
    fun monthKey(timestamp: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
        return "%04d-%02d".format(
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1
        )
    }

    fun currentMonthKey(): String = monthKey(System.currentTimeMillis())

    fun previousMonthKey(key: String): String {
        val parts = key.split('-')
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return key
        val month = parts.getOrNull(1)?.toIntOrNull() ?: return key
        return if (month <= 1) "%04d-12".format(year - 1) else "%04d-%02d".format(year, month - 1)
    }

    fun monthLabelFromKey(key: String): String {
        val parts = key.split('-')
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return key
        val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        return monthTitle(year, month)
    }

    fun plural(count: Int, one: String, few: String, many: String): String {
        val mod100 = count % 100
        val mod10 = count % 10
        return when {
            mod100 in 11..14 -> many
            mod10 == 1 -> one
            mod10 in 2..4 -> few
            else -> many
        }
    }

    /** «+5,4 %» или «−2,1 %» — для сравнения с прошлым месяцем. */
    fun percent(delta: Double): String {
        val sign = if (delta > 0) "+" else if (delta < 0) "−" else ""
        return "%s%.1f %%".format(sign, kotlin.math.abs(delta)).replace('.', ',')
    }

    fun dayTitle(timestamp: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = timestamp }
        val today = Calendar.getInstance()
        val sameYear = calendar.get(Calendar.YEAR) == today.get(Calendar.YEAR)
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }
        return when {
            isSameDay(calendar, today) -> "Сегодня"
            isSameDay(calendar, yesterday) -> "Вчера"
            sameYear -> SimpleDateFormat("d MMMM", Locale("ru")).format(Date(timestamp))
            else -> dateOnly.format(Date(timestamp))
        }
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
