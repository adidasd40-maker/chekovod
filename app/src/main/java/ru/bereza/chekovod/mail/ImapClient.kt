package ru.bereza.chekovod.mail

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.util.Base64
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Минимальный IMAP-клиент для поиска чеков в почте Яндекса.
 *
 * Своя реализация вместо библиотеки: нужен самый узкий набор —
 * логин, выбор папки, поиск письма по отправителю/теме и чтение
 * вложений. Сторонняя библиотека тянет несколько мегабайт ради этого.
 *
 * Сервер `imap.yandex.ru:993`, TLS с первого байта. Пароль — OAuth-токен
 * с правом `mail:imap_ro`.
 */
class ImapClient(
    private val host: String = "imap.yandex.ru",
    private val port: Int = 993
) {

    private var socket: SSLSocket? = null
    private var reader: BufferedReader? = null
    private var writer: OutputStreamWriter? = null
    private var tagCounter = 0

    /** Письмо из ящика: только метаданные и найденные вложения. */
    data class MailMessage(
        val uid: Long,
        val subject: String,
        val from: String,
        val date: Long,
        /** Список PDF-вложений: имя и байты. */
        val attachments: List<Attachment>,
        /** Ссылки на чеки из тела письма (ОФД отдаёт их ссылкой). */
        val links: List<String>
    )

    data class Attachment(val fileName: String, val bytes: ByteArray)

    /** Ошибка почтового сервера: показываем пользователю понятный текст. */
    class MailException(message: String) : Exception(message)

    /**
     * Подключение и вход. Логин — адрес почты, пароль — OAuth-токен.
     * Возвращает количество писем в ящике, чтобы показать «подключено».
     */
    suspend fun connectWith(server: String, login: String, password: String): Int =
        withContext(Dispatchers.IO) {
            val hostPort = if (server.contains(':')) {
                server.substringBefore(':') to server.substringAfter(':').toInt()
            } else {
                server to 993
            }
            open(hostPort.first, hostPort.second)
            try {
                line() // приветствие сервера
                command("LOGIN ${quote(login)} ${quote(password)}", expectTagged = true)
                select("INBOX")
            } catch (e: Exception) {
                close()
                throw e
            }
        }

    private fun open(hostname: String, portNumber: Int) {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket() as SSLSocket
        ssl.connect(InetSocketAddress(hostname, portNumber), 20_000)
        ssl.startHandshake()
        ssl.soTimeout = 40_000
        socket = ssl
        reader = BufferedReader(InputStreamReader(ssl.inputStream, Charsets.ISO_8859_1))
        writer = OutputStreamWriter(ssl.outputStream, Charsets.ISO_8859_1)
    }

    /**
     * Подключение с перебором вариантов, как делают почтовые клиенты:
     *
     * 1. `imap.yandex.ru` + полный адрес
     * 2. `imap.yandex.ru` + логин без домена — Яндекс требует именно так
     *    для личных ящиков вида `login@yandex.ru`
     * 3. `imap.ya.ru` — тот же сервер, другой адрес для подключений извне
     *
     * Возвращает число писем или бросает ошибку с последним ответом сервера.
     */
    suspend fun connect(login: String, token: String): Int = withContext(Dispatchers.IO) {
        val shortLogin = login.substringBefore('@')
        val attempts = listOf(
            "imap.yandex.ru" to login,
            "imap.yandex.ru" to shortLogin,
            "imap.ya.ru" to shortLogin
        )
        var lastError: Exception? = null
        for ((server, user) in attempts) {
            try {
                Log.i(TAG, "imap try: $server as $user")
                return@withContext connectWith(server, user, token)
            } catch (e: Exception) {
                Log.w(TAG, "imap failed on $server as $user: ${e.message}")
                lastError = e
            }
        }
        throw lastError ?: MailException("Не удалось войти в почту")
    }

    /** Выбор папки. Возвращает число писем в ней. */
    private fun select(mailbox: String): Int {
        val response = command("SELECT ${quote(mailbox)}", expectTagged = true)
        val exists = Regex("\\* (\\d+) EXISTS").find(response)?.groupValues?.get(1)?.toIntOrNull()
        return exists ?: 0
    }

    /**
     * Поиск писем за период. Ограничиваемся папкой «Входящие» и команда­ми
     * SINCE/BEFORE, чтобы не тянуть весь ящик.
     */
    suspend fun search(sinceDays: Int = 60): List<Long> = withContext(Dispatchers.IO) {
        val since = java.time.LocalDate.now().minusDays(sinceDays.toLong())
        val before = java.time.LocalDate.now().plusDays(1)
        val dateFormat = java.time.format.DateTimeFormatter.ofPattern("dd-MMM-yyyy", java.util.Locale.ENGLISH)
        val criterion = "SINCE ${since.format(dateFormat)} BEFORE ${before.format(dateFormat)}"

        val response = command("UID SEARCH $criterion", expectTagged = true)
        val line = response.lineSequence().firstOrNull { it.startsWith("* SEARCH") } ?: return@withContext emptyList()
        line.removePrefix("* SEARCH").trim()
            .split(' ')
            .mapNotNull { it.trim().toLongOrNull() }
    }

    /** Заголовки письма: тема, отправитель, дата. */
    suspend fun fetchHeaders(uid: Long): MailMessage = withContext(Dispatchers.IO) {
        val raw = command(
            "UID FETCH $uid (BODY.PEEK[HEADER.FIELDS (SUBJECT FROM DATE)])",
            expectTagged = true
        )
        val subject = headerValue(raw, "Subject").let(::decodeMimeHeader)
        val from = headerValue(raw, "From").let(::decodeMimeHeader)
        val date = headerValue(raw, "Date").let(::parseMailDate)
        MailMessage(uid = uid, subject = subject, from = from, date = date, attachments = emptyList(), links = emptyList())
    }

    /**
     * Полное письмо: вложения PDF и ссылки на чеки.
     *
     * Тянем тело целиком только для писем, прошедших фильтр по отправителю
     * и теме — так приложение не читает остальную почту.
     */
    /** Что удалось вытащить из тела письма. */
    data class Body(
        val attachments: List<Attachment>,
        val links: List<String>,
        /** Текст письма без разметки — для поиска суммы и магазина. */
        val text: String
    )

    suspend fun fetchFull(uid: Long): Body = withContext(Dispatchers.IO) {
        val raw = command("UID FETCH $uid (BODY.PEEK[])", expectTagged = true)

        // Ссылки на чеки: ОФД часто присылает не файл, а ссылку.
        val links = LINK_REGEX.findAll(raw)
            .map { it.value }
            .filter { it.length < 500 }
            .distinct()
            .take(5)
            .toList()

        Body(
            attachments = parsePdfAttachments(raw),
            links = links,
            text = extractText(raw)
        )
    }

    /**
     * Текст письма: снимаем MIME-обёртки, переводим из base64,
     * выкидываем HTML-теги.
     *
     * Переводы строк в письмах бывают и `\r\n`, и одиночные `\n` —
     * поэтому нормализуем сразу, иначе части не находятся.
     */
    private fun extractText(raw: String): String {
        val source = raw.replace("\r\n", "\n")
        val builder = StringBuilder()

        val partRegex = Regex("Content-Type:\\s*text/(?:html|plain)", RegexOption.IGNORE_CASE)
        val encodingRegex = Regex(
            "Content-Transfer-Encoding:\\s*(base64|quoted-printable)",
            RegexOption.IGNORE_CASE
        )

        val starts = partRegex.findAll(source).toList()
        for ((index, match) in starts.withIndex()) {
            val headerEnd = source.indexOf("\n\n", match.range.last)
            if (headerEnd < 0) continue

            val nextPart = starts.getOrNull(index + 1)?.range?.first ?: source.length
            // Граница multipart внутри текущей части.
            val boundary = source.indexOf("\n--", headerEnd + 2)
            val bodyEnd = listOf(boundary, nextPart)
                .filter { it > headerEnd + 2 && it <= source.length }
                .minOrNull() ?: source.length

            if (bodyEnd <= headerEnd + 2) continue
            val headerBlock = source.substring(match.range.last, headerEnd)
            val chunk = source.substring(headerEnd + 2, bodyEnd)
            if (chunk.isBlank()) continue

            val isBase64 = encodingRegex.find(headerBlock)?.groupValues?.get(1)
                ?.equals("base64", ignoreCase = true) == true

            val decoded = if (isBase64) {
                runCatching {
                    String(Base64.getMimeDecoder().decode(chunk.filter { !it.isWhitespace() }))
                }.getOrDefault("")
            } else {
                chunk
            }
            if (decoded.isNotBlank()) builder.append(decoded).append('\n')
        }

        // Запасной вариант: письмо целиком в base64 без явных частей.
        if (builder.isBlank()) {
            val headerEnd = source.indexOf("\n\n")
            if (headerEnd > 0) {
                val body = source.substring(headerEnd + 2)
                val cleaned = body.filter { !it.isWhitespace() }
                if (cleaned.length > 100 && cleaned.matches(Regex("[A-Za-z0-9+/=]+"))) {
                    runCatching {
                        builder.append(String(Base64.getMimeDecoder().decode(cleaned)))
                    }
                } else if (body.contains("%PDF").not()) {
                    builder.append(body)
                }
            }
        }

        return stripHtml(builder.toString())
    }

    /** Снимаем теги и лишние пробелы: в тексте нужны только слова и цифры. */
    private fun stripHtml(html: String): String = html
        .replace(Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("[ \t\u00A0]+"), " ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    /**
     * Заголовки сразу для нескольких писем — одним запросом на пачку.
     *
     * Одним запросом на каждое письмо сканирование 400 писем занимает
     * минуты: сервер отвечает по кругу. Пачка из 20 ускоряет раз в десять.
     */
    suspend fun fetchHeadersBatch(uids: List<Long>): List<MailMessage> =
        withContext(Dispatchers.IO) {
            if (uids.isEmpty()) return@withContext emptyList()

            val set = uids.joinToString(",")
            // Запрашиваем UID в теле ответа — по нему и сопоставляем.
            val raw = command(
                "UID FETCH $set (UID BODY.PEEK[HEADER.FIELDS (SUBJECT FROM DATE)])",
                expectTagged = true
            )

            // Блок ответа начинается со «* <номер> FETCH», но номер в звёздочке —
            // это позиция письма в папке, а НЕ UID. Настоящий UID идёт полем
            // «UID 12345» внутри блока — по нему и группируем.
            val result = mutableListOf<MailMessage>()
            val blockRegex = Regex("^\\*\\s+\\d+\\s+FETCH", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
            val uidRegex = Regex("UID\\s+(\\d+)", RegexOption.IGNORE_CASE)

            val starts = blockRegex.findAll(raw).toList()
            for ((index, match) in starts.withIndex()) {
                val blockEnd = starts.getOrNull(index + 1)?.range?.first ?: raw.length
                val block = raw.substring(match.range.first, blockEnd)

                // Настоящий UID из тела блока.
                val uid = uidRegex.find(block)?.groupValues?.get(1)?.toLongOrNull() ?: continue

                result.add(
                    MailMessage(
                        uid = uid,
                        subject = headerValue(block, "Subject").let(::decodeMimeHeader),
                        from = headerValue(block, "From").let(::decodeMimeHeader),
                        date = parseMailDate(headerValue(block, "Date")),
                        attachments = emptyList(),
                        links = emptyList()
                    )
                )
            }

            Log.i(TAG, "batch: requested=${uids.size}, parsed=${result.size}")
            result
        }

    /** Чтение PDF-вложений: ищем base64-блоки с именем `.pdf`. */
    private fun parsePdfAttachments(raw: String): List<Attachment> {
        val result = mutableListOf<Attachment>()
        // Заголовок вложения с именем файла, затем граница и base64-тело.
        val headerRegex = Regex(
            "Content-Disposition:\\s*attachment[^\\r\\n]*filename=\"?([^\"\\r\\n]+\\.pdf)\"?",
            RegexOption.IGNORE_CASE
        )
        var searchFrom = 0
        while (true) {
            val match = headerRegex.find(raw, searchFrom) ?: break
            val fileName = match.groupValues[1]
            val bodyStart = raw.indexOf("\r\n\r\n", match.range.last)
            if (bodyStart < 0) break
            val bodyEnd = raw.indexOf("\r\n--", bodyStart + 4).let { if (it < 0) raw.length else it }
            val body = raw.substring(bodyStart + 4, bodyEnd)
            val cleaned = body.filter { !it.isWhitespace() }
            if (cleaned.length > 100) {
                runCatching {
                    val bytes = Base64.getMimeDecoder().decode(cleaned)
                    if (bytes.size > 200 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF") {
                        result.add(Attachment(fileName, bytes))
                    }
                }
            }
            searchFrom = bodyEnd
        }
        return result
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        runCatching { command("LOGOUT", expectTagged = true, allowDisconnected = true) }
        runCatching { socket?.close() }
        socket = null
        reader = null
        writer = null
    }

    // ---------- низкий уровень ----------

    private fun line(): String = reader?.readLine() ?: throw MailException("Сервер закрыл соединение")

    private fun command(command: String, expectTagged: Boolean, allowDisconnected: Boolean = false): String {
        val tag = "A${++tagCounter}"
        val out = writer ?: throw MailException("Почта не подключена")
        out.write("$tag $command\r\n")
        out.flush()

        val collected = StringBuilder()
        while (true) {
            val current = try {
                line()
            } catch (e: Exception) {
                if (allowDisconnected) break else throw MailException("Связь с почтой прервалась")
            }
            if (current.startsWith("$tag ")) {
                collected.append(current).append('\n')
                if (current.contains(" OK", ignoreCase = true) || current.startsWith("$tag OK")) {
                    return collected.toString()
                }
                // NO/BAD — серверу не понравилась команда.
                if (current.contains(" NO ", ignoreCase = true) || current.contains(" BAD ", ignoreCase = true)) {
                    Log.w(TAG, "server refused: $current")
                    throw MailException(friendlyError(current))
                }
                if (expectTagged) continue
            }
            collected.append(current).append('\n')
        }
        return collected.toString()
    }

    private fun friendlyError(raw: String): String = when {
        raw.contains("AUTHENTICATIONFAILED", true) && raw.contains("IMAP is disabled", true) ->
            "В Яндекс Почте выключен IMAP. Включите: mail.yandex.ru → Все настройки → " +
                "Почтовые программы → «С сервера imap.yandex.ru по протоколу IMAP»."
        raw.contains("AUTHENTICATIONFAILED", true) ->
            "Почта не приняла токен. Ответ сервера: " + raw.trim().take(160)
        raw.contains("NO [", true) -> "Почтовый сервер отказал: ${raw.take(120)}"
        raw.contains("BAD", true) -> "Почтовый сервер не понял запрос: ${raw.take(120)}"
        else -> "Почтовый сервер ответил ошибкой: ${raw.take(120)}"
    }

    private fun headerValue(raw: String, name: String): String {
        // Заголовок может быть перенесён на следующую строку (продолжение начинается с пробела).
        val regex = Regex("(?im)^$name:\\s*(.*(?:\\r?\\n[ \\t].*)*)")
        return regex.find(raw)?.groupValues?.get(1)?.replace(Regex("\\r?\\n[ \\t]"), " ")?.trim().orEmpty()
    }

    /** MIME-кодировка вида =?UTF-8?B?...?= → обычный текст. */
    private fun decodeMimeHeader(value: String): String {
        if (!value.contains("=?")) return value
        val regex = Regex("=\\?([^?]+)\\?([BbQq])\\?([^?]*)\\?=")
        return regex.replace(value) { match ->
            val charset = match.groupValues[1]
            val encoding = match.groupValues[2].uppercase()
            val data = match.groupValues[3]
            runCatching {
                if (encoding == "B") String(Base64.getDecoder().decode(data), charsetOf(charset))
                else decodeQuotedPrintable(data, charset)
            }.getOrDefault(match.value)
        }
    }

    private fun decodeQuotedPrintable(data: String, charset: String): String {
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < data.length) {
            if (data[i] == '=' && i + 2 < data.length) {
                bytes.write(data.substring(i + 1, i + 3).toInt(16))
                i += 3
            } else {
                bytes.write(data[i].code)
                i++
            }
        }
        return String(bytes.toByteArray(), charsetOf(charset))
    }

    /** Кодировка по имени из MIME-заголовка, с запасным вариантом. */
    private fun charsetOf(name: String): java.nio.charset.Charset = runCatching {
        java.nio.charset.Charset.forName(name)
    }.getOrDefault(Charsets.UTF_8)

    private fun parseMailDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "EEE, d MMM yyyy HH:mm:ss Z",
            "d MMM yyyy HH:mm:ss Z"
        )
        for (pattern in patterns) {
            runCatching {
                val format = java.text.SimpleDateFormat(pattern, java.util.Locale.ENGLISH)
                return format.parse(raw)?.time ?: 0L
            }
        }
        return 0L
    }

    private fun quote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private companion object {
        const val TAG = "ChekovodMail"
        val LINK_REGEX = Regex("https?://[^\\s\"<>]*?(?:check|receipt|ofd|kassa)[^\\s\"<>]*")
    }
}
