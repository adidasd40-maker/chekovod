package ru.bereza.chekovod.ui.vm

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.bereza.chekovod.AppContainer
import ru.bereza.chekovod.data.ImportOutcome
import ru.bereza.chekovod.data.db.OperationEntity
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.util.Format

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.receipts
    val operations = container.operations

    val receipts: StateFlow<List<ReceiptWithItems>> = repository.receipts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val operationsList: StateFlow<List<OperationEntity>> = operations.operations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val query = MutableStateFlow("")
    val monthKey = MutableStateFlow(Format.currentMonthKey())
    val category = MutableStateFlow("")

    val busy = MutableStateFlow(false)

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    sealed interface Event {
        data class Saved(
            val id: String,
            val items: Int,
            val duplicate: Boolean,
            val warnings: List<String>
        ) : Event

        data class Failed(val message: String, val hint: String?) : Event

        /** Пачка транзакций из банка: добавлено и сколько уже было. */
        data class Batch(val added: Int, val duplicates: Int, val firstId: String?) : Event
    }

    fun importUri(uri: Uri) = submit { repository.importUri(uri) }

    fun importLink(url: String) = submit { repository.importLink(url) }

    fun importText(text: String) = submit { repository.importText(text) }

    fun addManual(store: String, total: Long, purchasedAt: Long) =
        submit { repository.addManual(store, total, purchasedAt) }

    fun setQuery(value: String) {
        query.value = value
    }

    fun setMonth(value: String) {
        monthKey.value = value
    }

    fun setCategory(value: String) {
        category.value = value
    }

    /** Сводка операций из уведомлений за месяц месяца monthKey. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val operationSummary: StateFlow<ru.bereza.chekovod.data.db.OperationSummary> =
        monthKey.flatMapLatest { key ->
            val calendar = java.util.Calendar.getInstance()
            val parts = key.split('-')
            calendar.clear()
            calendar.set(
                parts.getOrNull(0)?.toIntOrNull() ?: 2000,
                (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1,
                1
            )
            val from = calendar.timeInMillis
            calendar.add(java.util.Calendar.MONTH, 1)
            operations.summary(from, calendar.timeInMillis - 1)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ru.bereza.chekovod.data.db.OperationSummary()
        )

    /** Завести чек из операции: магазин и сумма уже известны. */
    fun createReceiptFromOperation(operation: OperationEntity, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val id = operations.createReceipt(operation)
            onDone(id)
        }
    }

    fun hideOperation(operation: OperationEntity) {
        viewModelScope.launch { operations.hide(operation) }
    }

    fun hideAllOperations() {
        viewModelScope.launch { operations.hideAll() }
    }

    fun isNotificationListenerEnabled(): Boolean = operations.isListenerEnabled()

    fun exportCsv(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val csv = runCatching { repository.exportCsv() }.getOrNull()
            if (csv != null) onReady(csv)
        }
    }

    private fun submit(block: suspend () -> ImportOutcome) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            val outcome = runCatching { block() }.getOrElse { error ->
                ImportOutcome.Failed(
                    "Не удалось обработать чек: ${error.message ?: "неизвестная ошибка"}",
                    null
                )
            }
            busy.value = false
            if (ru.bereza.chekovod.BuildConfig.DEBUG) android.util.Log.d("Chekovod", "import outcome=$outcome")
            when (outcome) {
                is ImportOutcome.Saved -> _events.emit(
                    Event.Saved(outcome.id, outcome.items, outcome.duplicate, outcome.warnings)
                )

                is ImportOutcome.Failed -> _events.emit(Event.Failed(outcome.message, outcome.hint))

                is ImportOutcome.Batch -> _events.emit(
                    Event.Batch(outcome.added, outcome.duplicates, outcome.firstId)
                )
            }
        }
    }
}
