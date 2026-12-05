package ru.bereza.chekovod.mail

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Сканирование почты Яндекса: находит письма с чеками, вынимает
 * PDF-вложения и ссылки, переводит их в чеки.
 *
 * Прогресс отдаётся наружу шагами — интерфейс показывает пользователю,
 * что происходит: сколько писем просмотрено, сколько похожи на чек,
 * сколько удалось добавить и сколько пошло прахом.
 */
class MailScanService(
    private val client: ImapClient = ImapClient()
) {

    /** Этап сканирования — для заголовка экрана. */
    enum class Phase { CONNECTING, SEARCHING, SCANNING, FINISHED, ERROR }

    /** Найденный в почте чек — до сохранения в базу. */
    data class FoundReceipt(
        val uid: Long,
        val storeName: String,
        val totalKopecks: Long,
        val purchasedAt: Long,
        /** Заголовок письма — чтобы понять, что это за покупка. */
        val source: String,
        /** Отправитель письма: «GGSel <support@ggsel.net>». */
        val sender: String = "",
        /** PDF-файл или ссылка. */
        val fromAttachment: Boolean = false,
        /** Короткий отрывок из письма: строка с итогом. */
        val snippet: String = ""
    )

    /** Промежуточный прогресс сканирования. */
    data class Progress(
        val phase: Phase = Phase.CONNECTING,
        val lettersScanned: Int = 0,
        val lettersTotal: Int = 0,
        /** Письма, похожие на чек (по отправителю, теме или вложению). */
        val candidates: Int = 0,
        val added: Int = 0,
        val duplicates: Int = 0,
        val failed: Int = 0,
        /** Найдено, но такое уже есть в истории. */
        val alreadyInBase: Int = 0,
        /** Найденные чеки для показа списком. */
        val found: List<FoundReceipt> = emptyList(),
        val error: String? = null
    ) {
        val isFinished: Boolean
            get() = phase == Phase.FINISHED || phase == Phase.ERROR
    }

    /**
     * Подключение к ящику. Возвращает число писем в ящике.
     * Бросает [ImapClient.MailException] с понятным текстом при отказе.
     */
    suspend fun connect(login: String, token: String): Int = withContext(Dispatchers.IO) {
        sessionLogin = login
        sessionPassword = token
        client.connect(login, token)
    }

    suspend fun disconnect() = client.close()

    /**
     * Проверка входа без сканирования. Возвращает пару:
     * успех и текст для экрана.
     *
     * Сначала пробуем OAuth-токен, потом — тот же токен с адресом
     * в качестве пароля (некоторые аккаунты требуют именно так).
     */
    suspend fun testImap(login: String, token: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            try {
                val count = client.connect(login, token)
                client.close()
                return@withContext Pair(true, "Вход выполнен. Писем в ящике: $count")
            } catch (e: Exception) {
                Log.w(TAG, "imap test failed", e)
                return@withContext Pair(false, e.message ?: "Не удалось войти в почту")
            }
        }

    /**
     * Сканирование. [onProgress] вызывается на каждом шаге, чтобы экран
     * мог перерисовать счётчики.
     *
     * Возвращает итоговый прогресс.
     */
    /** Логин и пароль для переподключения при обрыве связи. */
    private var sessionLogin: String = ""
    private var sessionPassword: String = ""

    /**
     * Чтение письма с переподключением.
     *
     * Яндекс закрывает сессию после серии запросов — тогда `fetchFull`
     * падает с обрывом. Переподключаемся и повторяем один раз.
     */
    private suspend fun fetchFullResilient(uid: Long): ImapClient.Body {
        return try {
            client.fetchFull(uid)
        } catch (e: Exception) {
            Log.w(TAG, "reconnect after failure on uid=$uid: ${e.message}")
            client.close()
            client.connect(sessionLogin, sessionPassword)
            client.fetchFull(uid)
        }
    }

    suspend fun scan(
        days: Int = 60,
        onProgress: (Progress) -> Unit
    ): Progress = withContext(Dispatchers.IO) {
        var state = Progress(phase = Phase.SEARCHING)
        onProgress(state)

        val uids = try {
            client.search(days)
        } catch (e: Exception) {
            Log.w(TAG, "search failed", e)
            return@withContext state.copy(
                phase = Phase.ERROR,
                error = e.message ?: "Не удалось прочитать почту"
            )
        }

        state = state.copy(
            phase = Phase.SCANNING,
            lettersTotal = uids.size
        )
        onProgress(state)

        val found = mutableListOf<FoundReceipt>()
        var candidates = 0
        var failed = 0

        // Шаг 1: заголовки пачками — быстро отбираем кандидатов.
        val batchSize = 25
        val headers = mutableMapOf<Long, ImapClient.MailMessage>()
        var scanned = 0

        for (batch in uids.chunked(batchSize)) {
            try {
                client.fetchHeadersBatch(batch).forEach { headers[it.uid] = it }
            } catch (e: Exception) {
                Log.w(TAG, "batch headers failed", e)
            }
            scanned = (scanned + batch.size).coerceAtMost(uids.size)
            state = state.copy(lettersScanned = scanned)
            onProgress(state)
        }

        // Шаг 2: тела только у писем, похожих на покупку.
        uids.forEach { uid ->
            val message = headers[uid]
            if (message == null || !isReceiptLetter(message.subject, message.from)) return@forEach

            candidates++
            try {
                val body = fetchFullResilient(uid)
                val fields = MailFieldExtractor.extract(body.text)
                val storeName = fields.storeName ?: storeFromLetter(message.from, message.subject)
                val total = fields.totalKopecks ?: 0L

                Log.i(TAG, "uid=$uid store=$storeName total=$total")

                for (attachment in body.attachments) {
                    found.add(
                        FoundReceipt(
                            uid = uid,
                            storeName = storeName,
                            totalKopecks = total,
                            purchasedAt = message.date,
                            source = message.subject.ifBlank { attachment.fileName },
                            sender = message.from,
                            fromAttachment = true,
                            snippet = fields.amountLine
                        )
                    )
                }
                for (link in body.links) {
                    found.add(
                        FoundReceipt(
                            uid = uid,
                            storeName = storeName,
                            totalKopecks = total,
                            purchasedAt = message.date,
                            source = message.subject.ifBlank { link },
                            sender = message.from,
                            fromAttachment = false,
                            snippet = fields.amountLine
                        )
                    )
                }
                if (body.attachments.isEmpty() && body.links.isEmpty()) {
                    found.add(
                        FoundReceipt(
                            uid = uid,
                            storeName = storeName,
                            totalKopecks = total,
                            purchasedAt = message.date,
                            source = message.subject.ifBlank { "Письмо" },
                            sender = message.from,
                            fromAttachment = false,
                            snippet = fields.amountLine
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "letter $uid failed", e)
                failed++
            }

            state = state.copy(
                lettersScanned = scanned,
                candidates = candidates,
                failed = failed,
                found = found.toList()
            )
            onProgress(state)
        }

        // Свежие сверху: в списке первыми должны идти последние покупки.
        val ordered = found.sortedByDescending { it.purchasedAt }
        state.copy(phase = Phase.FINISHED, found = ordered)
    }

    /**
     * Похоже ли письмо на покупку.
     *
     * Три источника:
     * 1. Операторы фискальных данных — у них любой чек.
     * 2. Игровые магазины и маркетплейсы ключей — они присылают подтверждение
     *    заказа, хотя чек ОФД в РФ не всегда есть.
     * 3. Тема письма со словами про покупку.
     *
     * Для магазинов из списка достаточно **одного** совпадения в отправителе:
     * письмо «Ваш заказ» от Steam — это покупка, даже если слова «чек» нет.
     */
    private fun isReceiptLetter(subject: String, from: String): Boolean {
        val lowerFrom = from.lowercase()
        val lowerSubject = subject.lowercase()

        // Служебные письма магазинов — не покупки:
        // «Код авторизации», «Новые сообщения в чате», «Сброс пароля».
        if (JUNK_SUBJECTS.any { lowerSubject.contains(it) }) return false

        if (OFD_SENDERS.any { lowerFrom.contains(it) }) return true
        if (STORE_SENDERS.any { lowerFrom.contains(it) }) return true
        if (STORE_SUBJECTS.any { lowerSubject.contains(it) }) return true

        // Общие слова про покупку — но только вместе с признаком заказа,
        // иначе под фильтр попадёт вся личная переписка.
        val hasPurchaseWord = SUBJECT_WORDS.any { lowerSubject.contains(it) }
        val hasOrderWord = ORDER_WORDS.any { lowerSubject.contains(it) }
        return hasPurchaseWord && hasOrderWord
    }

    /**
     * Название магазина для карточки: берём правильное написание из списка,
     * иначе имя отправителя.
     */
    private fun storeFromLetter(from: String, subject: String): String {
        val lowerFrom = from.lowercase()
        // Ищем сначала в домене, потом в локальной части адреса.
        val domain = from.substringAfterLast("<").removeSuffix(">").substringAfter("@").lowercase()
        val local = from.substringAfterLast("<").removeSuffix(">").substringBefore("@").lowercase()

        STORE_NAMES.entries
            .firstOrNull { (pattern, _) -> domain.contains(pattern) || local.contains(pattern) }
            ?.let { return it.value }

        // Домен как название — плохо: «.steampowered.com» невнятно.
        // Берём домен без TLD и зон, с заглавной буквы.
        val base = domain.substringBeforeLast('.').substringAfterLast('.').orEmpty()
        if (base.isNotBlank() && base.length in 3..20) {
            return base.replaceFirstChar { it.uppercase() }
        }
        return subject.take(40)
    }

    private companion object {
        const val TAG = "ChekovodMailScan"

        /** Домены операторов фискальных данных и сервисов чеков. */
        val OFD_SENDERS = listOf(
            "platformaofd.ru", "ofd.ru", "taxcom.ru", "kontur", "1c-ofd",
            "check", "receipt", "чек", "ofd"
        )

        /**
         * Игровые магазины, магазины ключей и маркетплейсы.
         *
         * Ключ — часть адреса или имени отправителя, значение — как
         * магазин будет называться в карточке чека.
         */
        val STORE_NAMES: Map<String, String> = linkedMapOf(
            // Крупные площадки
            "steampowered" to "Steam",
            "steam" to "Steam",
            "epicgames" to "Epic Games Store",
            "gog.com" to "GOG",
            "gog.com/galaxy" to "GOG",
            "ubisoft" to "Ubisoft Store",
            "microsoft" to "Microsoft Store",
            "playstation" to "PlayStation Store",
            "sonyentertainment" to "PlayStation Store",
            "nintendo" to "Nintendo eShop",
            "origin.com" to "EA App",
            "ea.com" to "EA App",

            // Магазины ключей и маркетплейсы
            "ggsel" to "GGSel",
            "ggsale" to "GGSale",
            "playerrock" to "Player Rock",
            "vkplay" to "VK Play",
            "vk.com/play" to "VK Play",
            "mail.ru/play" to "VK Play",
            "playerok" to "Playerok",
            "plati.market" to "Plati.market",
            "plati.ru" to "Plati.market",
            "kupikod" to "Kupikod",
            "funpay" to "FunPay",
            "humblebundle" to "Humble Bundle",
            "humble" to "Humble Bundle",
            "greenmangaming" to "Green Man Gaming",
            "instantgaming" to "Instant Gaming",
            "kinguin" to "Kinguin",
            "gamivo" to "Gamivo",
            "cdkeys" to "CDKeys",
            "eneba" to "Eneba",
            "g2a" to "G2A"
        )

        /** То же для поиска по отправителю — только ключи. */
        val STORE_SENDERS: List<String> = STORE_NAMES.keys.toList()

        /** Названия магазинов в теме письма — на случай пересылки. */
        val STORE_SUBJECTS: List<String> = listOf(
            "epic games", "playstation", "nintendo eshop", "ubisoft",
            "microsoft store", "gog.com", "steam", "vk play",
            "funpay", "playerok", "plati.market", "kupikod",
            "kinguin", "gamivo", "cdkeys", "instant gaming"
        )

        val JUNK_SUBJECTS = listOf(
            "код авторизации", "код подтверждения", "новый код",
            "сообщения в чате", "новое сообщение", "чат с продавцом",
            "сброс пароля", "восстановление пароля", "подтвердите почту",
            "восстановление доступа", "новост", "рассылк",
            "акция", "скидки", "промокод", "верификац", "вход в аккаунт",
            "новый вход", "ваш отзыв", "оцените", "заказ отправлен",
            "заказ в пути", "корзина",
            "authorization code", "verify", "verification", "newsletter",
            "password reset", "new message", "sign-in", "sign in"
        )
        /** Слова, указывающие на покупку. */
        val SUBJECT_WORDS = listOf(
            "чек", "кассовый", "электронный чек", "receipt", "покупка",
            "оплата", "платёж", "платеж"
        )

        /** Слова заказа: подтверждение, счёт, покупка. */
        val ORDER_WORDS = listOf(
            "заказ", "order", "purchase", "confirmation", "invoice",
            "подтверждение", "квитанция", "вы купили", "спасибо за покупку"
        )
    }
}
