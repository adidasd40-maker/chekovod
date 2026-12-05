package ru.bereza.chekovod.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ru.bereza.chekovod.data.db.OperationDao
import ru.bereza.chekovod.data.db.OperationEntity
import ru.bereza.chekovod.data.db.OperationSummary
import ru.bereza.chekovod.notify.BankNotificationListener
import ru.bereza.chekovod.receipt.PurchaseCategorizer
import java.util.UUID

/**
 * Операции из уведомлений банков: список, сводка за период, связка с чеком.
 *
 * Уведомления читаются только с явного разрешения пользователя —
 * «Служба доступа к уведомлениям» в системных настройках.
 */
class OperationRepository(
    private val context: Context,
    private val dao: OperationDao,
    private val receipts: ReceiptRepository
) {

    val operations: Flow<List<OperationEntity>> = dao.observeAll()

    val pendingCount: Flow<Int> = dao.observePendingCount()

    fun summary(from: Long, to: Long): Flow<OperationSummary> =
        dao.observeSummary(from, to).map { it ?: OperationSummary() }

    suspend fun count(): Int = withContext(Dispatchers.IO) { dao.count() }

    /** Категория операции: продукты, транспорт, переводы и т.д. */
    suspend fun setCategory(operationId: String, categoryId: String) = withContext(Dispatchers.IO) {
        dao.setCategory(operationId, categoryId)
    }

    /**
     * Проставляет категории операциям без неё (после обновления схемы):
     * переводы — «Переводы», остальные — по названию магазина.
     */
    suspend fun backfillCategories(): Int = withContext(Dispatchers.IO) {
        var updated = 0
        dao.withoutCategory().forEach { operation ->            val resolved = if (operation.kind == "TRANSFER") {
                "transfer" to "STORE"
            } else {
                PurchaseCategorizer.resolve(
                    storeName = operation.title,
                    itemCategories = emptyList()
                )
            }
            if (resolved.second != "NONE") {
                dao.setResolvedCategory(operation.id, resolved.first, resolved.second)
                updated++
            }
        }
        updated
    }

    /** Заводит чек из операции: магазин и сумма уже известны, остаётся позиция «Покупка». */
    suspend fun createReceipt(operation: OperationEntity): String? = withContext(Dispatchers.IO) {
        val outcome = receipts.addManual(
            storeName = operation.title,
            totalKopecks = operation.amountKopecks,
            purchasedAt = operation.purchasedAt,
            purchaseCategoryId = operation.purchaseCategoryId
        )
        when (outcome) {
            is ImportOutcome.Saved -> {
                dao.link(operation.id, outcome.id)
                outcome.id
            }

            is ImportOutcome.Batch -> {
                val id = outcome.firstId
                if (id != null) dao.link(operation.id, id)
                id
            }

            is ImportOutcome.Failed -> null
        }
    }

    suspend fun hide(operation: OperationEntity) = withContext(Dispatchers.IO) {
        dao.hide(operation.id)
    }

    suspend fun hideAll() = withContext(Dispatchers.IO) { dao.hideAll() }

    suspend fun clearAll() = withContext(Dispatchers.IO) { dao.clear() }

    /** Добавляет операцию вручную (для проверки службы и для ручного ввода). */
    suspend fun addManual(title: String, amountKopecks: Long, kind: String = "PURCHASE") =
        withContext(Dispatchers.IO) {
            if (title.isBlank() || amountKopecks <= 0L) return@withContext
            val now = System.currentTimeMillis()
            dao.upsert(
                OperationEntity(
                    id = UUID.randomUUID().toString(),
                    packageName = context.packageName,
                    bank = "Вручную",
                    title = title.trim().take(60),
                    amountKopecks = amountKopecks,
                    purchasedAt = now,
                    kind = kind,
                    fingerprint = "manual|$title|$now|${UUID.randomUUID()}"
                )
            )
        }

    /** Включён ли доступ к уведомлениям для этого приложения. */
    fun isListenerEnabled(): Boolean {
        val expected = ComponentName(context, BankNotificationListener::class.java)
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        return flat.split(':').any { entry ->
            val component = ComponentName.unflattenFromString(entry)
            component != null && component.packageName == expected.packageName &&
                component.className == expected.className
        }
    }

    /** Открывает системный экран выбора приложений со службой доступа к уведомлениям. */
    fun openListenerSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
