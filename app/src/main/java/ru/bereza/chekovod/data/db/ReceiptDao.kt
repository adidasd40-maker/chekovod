package ru.bereza.chekovod.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ReceiptDao {

    @Transaction
    @Query("SELECT * FROM receipts WHERE deleted = 0 ORDER BY purchasedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<ReceiptWithItems>>

    @Transaction
    @Query("SELECT * FROM receipts WHERE deleted = 0 AND purchasedAt BETWEEN :from AND :to ORDER BY purchasedAt DESC")
    fun observeRange(from: Long, to: Long): Flow<List<ReceiptWithItems>>

    @Transaction
    @Query("SELECT * FROM receipts WHERE id = :id")
    fun observeById(id: String): Flow<ReceiptWithItems?>

    @Transaction
    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun getById(id: String): ReceiptWithItems?

    @Transaction
    @Query("SELECT * FROM receipts WHERE deleted = 0")
    suspend fun getAllOnce(): List<ReceiptWithItems>

    @Query("SELECT * FROM receipts WHERE fiscalKey = :key LIMIT 1")
    suspend fun findByFiscalKey(key: String): ReceiptEntity?

    @Query(
        "SELECT * FROM receipts WHERE deleted = 0 AND storeName = :store " +
            "AND totalKopecks = :total AND purchasedAt BETWEEN :dayStart AND :dayEnd LIMIT 1"
    )
    suspend fun findSameDay(store: String, total: Long, dayStart: Long, dayEnd: Long): ReceiptEntity?

    /**
     * Тот же магазин, та же сумма и время в пределах минуты — так пачку
     * из списка транзакций можно загружать повторно без дублей.
     */
    @Query(
        "SELECT id FROM receipts WHERE deleted = 0 AND storeName = :store " +
            "AND totalKopecks = :total AND purchasedAt BETWEEN :from AND :to LIMIT 1"
    )
    suspend fun findSameMinute(store: String, total: Long, from: Long, to: Long): String?

    @Upsert
    suspend fun upsertReceipt(receipt: ReceiptEntity)

    @Upsert
    suspend fun upsertItems(items: List<ReceiptItemEntity>)

    @Query("DELETE FROM receipt_items WHERE receiptId = :receiptId")
    suspend fun clearItems(receiptId: String)

    @Transaction
    suspend fun save(receipt: ReceiptEntity, items: List<ReceiptItemEntity>) {
        upsertReceipt(receipt)
        clearItems(receipt.id)
        if (items.isNotEmpty()) upsertItems(items)
    }

    /** Вставка чека из резервной копии: id приходит из файла и не перегенерируется. */
    @Transaction
    suspend fun insertFull(receipt: ReceiptEntity, items: List<ReceiptItemEntity>) {
        upsertReceipt(receipt)
        if (items.isNotEmpty()) upsertItems(items)
    }

    @Query("UPDATE receipt_items SET categoryId = :categoryId, categorySource = :source WHERE id = :itemId")
    suspend fun setItemCategory(itemId: String, categoryId: String, source: String)

    @Query("UPDATE receipts SET note = :note, updatedAt = :now WHERE id = :id")
    suspend fun setNote(id: String, note: String, now: Long)

    @Query("UPDATE receipts SET storeName = :name, storeInn = :inn, updatedAt = :now WHERE id = :id")
    suspend fun setStore(id: String, name: String, inn: String?, now: Long)

    @Query("UPDATE receipts SET totalKopecks = :total, updatedAt = :now WHERE id = :id")
    suspend fun setTotal(id: String, total: Long, now: Long)

    @Query("UPDATE receipts SET deleted = 1, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)

    @Query("DELETE FROM receipts")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM receipts WHERE deleted = 0")
    suspend fun count(): Int
}

@Dao
interface ProductCategoryDao {

    @Query("SELECT * FROM product_categories ORDER BY position ASC")
    fun observeAll(): Flow<List<ProductCategoryEntity>>

    @Query("SELECT * FROM product_categories ORDER BY position ASC")
    suspend fun all(): List<ProductCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(categories: List<ProductCategoryEntity>)

    @Query("SELECT COUNT(*) FROM product_categories")
    suspend fun count(): Int
}

@Dao
interface ProductMemoryDao {

    @Query("SELECT * FROM product_memory WHERE key = :key LIMIT 1")
    suspend fun find(key: String): ProductMemoryEntity?

    @Query("SELECT * FROM product_memory")
    suspend fun all(): List<ProductMemoryEntity>

    @Upsert
    suspend fun upsert(entry: ProductMemoryEntity)

    @Query("DELETE FROM product_memory WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM product_memory")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM product_memory")
    suspend fun count(): Int
}

@Dao
interface StoreCategoryRuleDao {

    @Query("SELECT * FROM store_category_rules WHERE key = :key LIMIT 1")
    suspend fun find(key: String): StoreCategoryRuleEntity?

    @Query("SELECT * FROM store_category_rules")
    suspend fun all(): List<StoreCategoryRuleEntity>

    @Upsert
    suspend fun upsert(rule: StoreCategoryRuleEntity)

    @Query("DELETE FROM store_category_rules")
    suspend fun clear()
}
