package ru.bereza.chekovod.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.bereza.chekovod.BuildConfig
import ru.bereza.chekovod.ChekovodApp
import ru.bereza.chekovod.data.db.OperationEntity
import ru.bereza.chekovod.receipt.PurchaseCategorizer
import java.util.UUID

/**
 * Перехват уведомлений банков: покупки и переводы.
 *
 * Служба включается пользователем в системных настройках («Служба доступа
 * к уведомлениям»). Читаем только уведомления известных банковских пакетов,
 * ничего не скрываем из шторки и ничего не отправляем в сеть: распознанная
 * операция сохраняется локально в таблицу operations.
 */
class BankNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Log.d(TAG, "service created")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (BuildConfig.DEBUG) Log.d(TAG, "listener connected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        if (BuildConfig.DEBUG) Log.d(TAG, "posted from=" + posted.packageName + " tag=" + posted.tag)
        handle(posted, posted.notification ?: return)
    }

    private fun handle(sbn: StatusBarNotification, notification: Notification) {
        val packageName = sbn.packageName ?: return
        // Собственные уведомления игнорируем — на всякий случай.
        if (packageName == applicationContext.packageName) return
        if (!BankNotificationParser.isHandled(packageName)) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()

        // Текст может лежать в EXTRA_TEXT, EXTRA_BIG_TEXT, EXTRA_TEXT_LINES или подтексте.
        val text = buildString {
            val single = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            listOfNotNull(single, big, sub).forEach { part ->
                if (part.isNotBlank() && !contains(part)) append(part).append('\n')
            }
            lines?.forEach { line -> line?.toString()?.let { if (isNotBlank() && !contains(it)) append(it).append('\n') } }
            // Название операции у части банков лежит в заголовке-сводке.
            title?.takeIf { it.isNotBlank() }?.let { if (isBlank()) append(it).append('\n') }
        }.trim()

        if (BuildConfig.DEBUG) {
            Log.d(TAG, "notification from=$packageName title=$title text=${text.replace("\n", " / ")}")
        }

        // Одно уведомление может содержать несколько операций (ПСБ склеивает
        // покупку и перевод), поэтому берём список, а не одну операцию.
        val parsed = BankNotificationParser.parseMany(packageName, title, text)
        if (BuildConfig.DEBUG) Log.d(TAG, "parsed=$parsed")
        if (parsed.isEmpty()) return

        val postedAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val baseFingerprint = BankNotificationParser.fingerprint(packageName, title, text, postedAt)

        scope.launch {
            runCatching {
                val app = applicationContext as ChekovodApp
                val dao = app.container.database.operationDao()
                parsed.forEachIndexed { index, operation ->
                    // Отпечаток у каждой операции свой, иначе вторая затёрла бы первую.
                    val fingerprint = if (parsed.size == 1) {
                        baseFingerprint
                    } else {
                        BankNotificationParser.fingerprint(
                            packageName,
                            operation.title,
                            "${operation.amountKopecks}:${operation.kind}:$index",
                            postedAt
                        )
                    }
                    if (dao.findByFingerprint(fingerprint) != null) return@forEachIndexed
                    dao.upsert(
                        OperationEntity(
                            id = UUID.randomUUID().toString(),
                            packageName = packageName,
                            bank = operation.bank,
                            title = operation.title,
                            amountKopecks = operation.amountKopecks,
                            purchasedAt = postedAt,
                            kind = operation.kind,
                            purchaseCategoryId = if (operation.kind == "TRANSFER") {
                                "transfer"
                            } else {
                                PurchaseCategorizer.byStoreName(operation.title) ?: "other"
                            },
                            purchaseCategorySource = "STORE",
                            fingerprint = fingerprint,
                            rawText = text.take(400)
                        )
                    )
                }
            }.onFailure { error ->
                if (BuildConfig.DEBUG) Log.d(TAG, "save failed: ${error.message}")
            }
        }
    }

    companion object {
        private const val TAG = "ChekovodNotify"
    }
}
