package ru.bereza.chekovod.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Операция, распознанная из уведомления банка.
 *
 * Храним только то, что нужно для учёта: банк, магазин, сумму, дату и короткий
 * текст уведомления. Полный текст чужого уведомления не копируем.
 */
@Entity(
    tableName = "operations",
    indices = [Index("purchasedAt"), Index("linkedReceiptId"), Index("hidden"), Index("fingerprint")]
)
data class OperationEntity(
    @PrimaryKey val id: String,
    /** Пакет-источник, например ru.sberbankmobile. */
    val packageName: String,
    /** Название банка для показа. */
    val bank: String,
    /** Магазин или получатель перевода. */
    val title: String,
    val amountKopecks: Long,
    val purchasedAt: Long,
    /** PURCHASE — покупка, TRANSFER — перевод. */
    val kind: String = "PURCHASE",
    /** Категория операции: продукты, транспорт, переводы и т.д. */
    val purchaseCategoryId: String = "other",
    val purchaseCategorySource: String = "NONE",
    /** Скрыто пользователем вручную. */
    val hidden: Boolean = false,
    /** Чек, заведённый из этой операции (если уже заведён). */
    val linkedReceiptId: String? = null,
    /** Отпечаток, чтобы одно уведомление не задвоилось. */
    val fingerprint: String,
    /** Первые строки уведомления — только для разбора, не для экспорта. */
    val rawText: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class OperationSummary(
    val total: Long = 0L,
    val count: Int = 0
)

@Dao
interface OperationDao {

    @Query("SELECT * FROM operations WHERE hidden = 0 ORDER BY purchasedAt DESC LIMIT 500")
    fun observeAll(): Flow<List<OperationEntity>>

    @Query("SELECT COUNT(*) FROM operations WHERE hidden = 0 AND linkedReceiptId IS NULL")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT SUM(amountKopecks) AS total, COUNT(*) AS count FROM operations WHERE hidden = 0 AND purchasedAt BETWEEN :from AND :to")
    fun observeSummary(from: Long, to: Long): Flow<OperationSummary?>

    @Query("SELECT * FROM operations WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): OperationEntity?

    @Upsert
    suspend fun upsert(operation: OperationEntity)

    @Query("UPDATE operations SET linkedReceiptId = :receiptId WHERE id = :id")
    suspend fun link(id: String, receiptId: String)

    @Query("UPDATE operations SET hidden = 1 WHERE id = :id")
    suspend fun hide(id: String)

    @Query("UPDATE operations SET purchaseCategoryId = :categoryId, purchaseCategorySource = 'MANUAL' WHERE id = :id")
    suspend fun setCategory(id: String, categoryId: String)

    @Query("SELECT * FROM operations WHERE hidden = 0 AND purchaseCategorySource = 'NONE'")
    suspend fun withoutCategory(): List<OperationEntity>

    @Query("UPDATE operations SET purchaseCategoryId = :categoryId, purchaseCategorySource = :source WHERE id = :id")
    suspend fun setResolvedCategory(id: String, categoryId: String, source: String)

    @Query("UPDATE operations SET hidden = 1")
    suspend fun hideAll()

    @Query("DELETE FROM operations")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM operations WHERE hidden = 0")
    suspend fun count(): Int
}
