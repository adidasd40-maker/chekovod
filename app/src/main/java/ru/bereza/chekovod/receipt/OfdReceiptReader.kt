package ru.bereza.chekovod.receipt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Страница чека у оператора фискальных данных. Вёрстка у Платформы ОФД,
 * Первого ОФД, Такскома и Контура разная, но таблица позиций и подпись
 * «Итого» есть везде, поэтому разбираем не только селекторами, но и
 * построчным текстом — тем же парсером, что и PDF.
 */
class OfdReceiptReader {

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0 Mobile Safari/537.36"

    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val document = runCatching {
            Jsoup.connect(url)
                .userAgent(userAgent)
                .timeout(20_000)
                .followRedirects(true)
                .ignoreContentType(true)
                .maxBodySize(4_000_000)
                .get()
        }.getOrElse { error ->
            throw ReceiptParseException(
                "Не удалось открыть страницу чека: ${error.message ?: "нет соединения"}",
                "Проверьте интернет или пришлите чек файлом — PDF или скриншотом."
            )
        }
        val text = extract(document)
        if (text.isBlank()) {
            throw ReceiptParseException(
                "Страница чека пустая или требует ввода капчи",
                "Откройте ссылку в браузере и сохраните чек как PDF, затем поделитесь им."
            )
        }
        text
    }

    private fun extract(document: Document): String {
        val heading = document.selectFirst("h1, h2")?.text()?.trim().orEmpty()

        // Таблица позиций: ячейки склеиваем пробелом — парсер ждёт строку
        // «название количество цена сумма».
        val rows = document.select("tr").mapNotNull { row ->
            val cells = row.select("td, th").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (cells.size < 2) null else cells.joinToString(" ")
        }.filter { it.any(Char::isDigit) }

        val body = if (rows.size >= 3) {
            rows.joinToString("\n")
        } else {
            // Вёрстка без таблиц: берём только листья DOM, чтобы не повторять
            // родительские блоки целиком.
            document.body()?.let { body ->
                body.allElements
                    .asSequence()
                    .filter { it.children().isEmpty() }
                    .map { it.text().trim() }
                    .filter { it.length in 2..200 }
                    .joinToString("\n")
            }.orEmpty()
        }

        val antiBot = listOf("captcha", "капча", "робот", "доступ ограничен", "проверка браузера")
        if (body.length < 200 && antiBot.any { body.lowercase().contains(it) }) return ""

        val parts = mutableListOf<String>()
        if (heading.isNotBlank()) parts += heading
        if (body.isNotBlank()) parts += body
        return parts.joinToString("\n")
    }
}
