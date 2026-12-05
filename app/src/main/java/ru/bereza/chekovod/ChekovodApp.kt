package ru.bereza.chekovod

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.bereza.chekovod.data.OperationRepository
import ru.bereza.chekovod.data.ReceiptRepository
import ru.bereza.chekovod.data.SettingsRepository
import ru.bereza.chekovod.data.db.ChekovodDatabase
import ru.bereza.chekovod.receipt.ReceiptCategorizer

class ChekovodApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Рекламная сеть Яндекса. Пока рекламный блок не настроен, SDK
        // молчит и в сеть не ходит.
        runCatching { ru.bereza.chekovod.ads.YandexAdsInitializer.init(this) }
        container.scope.launch {
            container.receipts.ensureSeeded()
            // Категории покупок для старых записей: после обновления схемы
            // у чеков и операций может стоять «Разное» — раскладываем повторно.
            runCatching { container.receipts.backfillPurchaseCategories() }
            runCatching { container.operations.backfillCategories() }
        }
    }
}

/** Ручная сборка зависимостей: приложение небольшое, DI-фреймворк не нужен. */
class AppContainer(val context: Context) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: ChekovodDatabase = ChekovodDatabase.get(context)
    /** Резервные копии: выгрузка всей коллекции в JSON и восстановление. */
    val backup = ru.bereza.chekovod.backup.BackupService(database)
    /** Вход в Яндекс для доступа к Диску: токен возвращается в приложение сам. */
    val auth = ru.bereza.chekovod.backup.YandexAuth()
    val settings = SettingsRepository(context)
    val categorizer = ReceiptCategorizer(context)
    val receipts = ReceiptRepository(context, database, categorizer)
    val operations = OperationRepository(context, database.operationDao(), receipts)
}
