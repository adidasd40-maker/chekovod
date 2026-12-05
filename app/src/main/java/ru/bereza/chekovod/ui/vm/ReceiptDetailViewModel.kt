package ru.bereza.chekovod.ui.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.bereza.chekovod.AppContainer
import ru.bereza.chekovod.data.db.ReceiptItemEntity
import ru.bereza.chekovod.data.db.ReceiptWithItems

class ReceiptDetailViewModel(
    private val container: AppContainer,
    private val receiptId: String
) : ViewModel() {

    private val repository = container.receipts

    val receipt: StateFlow<ReceiptWithItems?> = repository.observe(receiptId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setCategory(item: ReceiptItemEntity, categoryId: String) {
        viewModelScope.launch { repository.setItemCategory(receiptId, item, categoryId) }
    }

    /** Сумма чека: если в чеке ошибка или её не было видно. */
    fun updateTotal(kopecks: Long) {
        viewModelScope.launch { repository.updateTotal(receiptId, kopecks) }
    }

    /** Смена категории покупки целиком: продукты, транспорт, развлечения… */
    fun setPurchaseCategory(categoryId: String) {
        viewModelScope.launch { repository.setPurchaseCategory(receiptId, categoryId) }
    }

    /** Показ списка категорий покупок для выбора. */
    fun purchaseCategories() = ru.bereza.chekovod.data.db.purchaseCategories

    fun setStoreRule(categoryId: String) {
        viewModelScope.launch { repository.setStoreRule(receiptId, categoryId) }
    }

    fun setNote(note: String) {
        viewModelScope.launch { repository.updateNote(receiptId, note) }
    }

    fun setStore(name: String, inn: String?) {
        viewModelScope.launch { repository.updateStore(receiptId, name, inn) }
    }

    fun setTotal(totalKopecks: Long) {
        viewModelScope.launch { repository.updateTotal(receiptId, totalKopecks) }
    }

    fun reparse(onDone: (Int) -> Unit) {
        viewModelScope.launch { onDone(repository.reparse(receiptId)) }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.delete(receiptId)
            onDone()
        }
    }

    fun sourceFile(path: String?) = repository.sourceFile(path)
}
