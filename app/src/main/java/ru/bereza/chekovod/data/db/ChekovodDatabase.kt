package ru.bereza.chekovod.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ReceiptEntity::class,
        ReceiptItemEntity::class,
        ProductCategoryEntity::class,
        ProductMemoryEntity::class,
        StoreCategoryRuleEntity::class,
        OperationEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class ChekovodDatabase : RoomDatabase() {
    abstract fun receiptDao(): ReceiptDao
    abstract fun productCategoryDao(): ProductCategoryDao
    abstract fun productMemoryDao(): ProductMemoryDao
    abstract fun storeCategoryRuleDao(): StoreCategoryRuleDao
    abstract fun operationDao(): OperationDao

    companion object {
        private const val NAME = "chekovod.db"

        /** Версия 2: операции из уведомлений банков. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `operations` (
                        `id` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `bank` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `amountKopecks` INTEGER NOT NULL,
                        `purchasedAt` INTEGER NOT NULL,
                        `kind` TEXT NOT NULL,
                        `hidden` INTEGER NOT NULL,
                        `linkedReceiptId` TEXT,
                        `fingerprint` TEXT NOT NULL,
                        `rawText` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_operations_purchasedAt` ON `operations` (`purchasedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_operations_linkedReceiptId` ON `operations` (`linkedReceiptId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_operations_hidden` ON `operations` (`hidden`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_operations_fingerprint` ON `operations` (`fingerprint`)")
            }
        }

        /** Версия 3: категория покупки целиком (продукты, транспорт, развлечения…). */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // У чеков категорию подберёт приложение при запуске, поэтому источник
                // по умолчанию — MANUAL. У операций — NONE: их раскладывает backfill.
                db.execSQL("ALTER TABLE receipts ADD COLUMN purchaseCategoryId TEXT NOT NULL DEFAULT 'other'")
                db.execSQL("ALTER TABLE receipts ADD COLUMN purchaseCategorySource TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("ALTER TABLE operations ADD COLUMN purchaseCategoryId TEXT NOT NULL DEFAULT 'other'")
                db.execSQL("ALTER TABLE operations ADD COLUMN purchaseCategorySource TEXT NOT NULL DEFAULT 'NONE'")
            }
        }

        @Volatile
        private var instance: ChekovodDatabase? = null

        fun get(context: Context): ChekovodDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context, ChekovodDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
                .also { instance = it }
        }
    }
}
