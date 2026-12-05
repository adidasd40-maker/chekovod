package ru.bereza.chekovod.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * Электронный чек: покупка целиком.
 *
 * Фискальные признаки (ФН + ФД + ФП) — уникальный ключ чека. По ним отсекаются
 * дубликаты: бумажный чек, отсканированный на кассе, и его электронная копия
 * из банка дают одну и ту же тройку чисел.
 */
@Entity(
    tableName = "receipts",
    indices = [
        Index(value = ["fiscalKey"], unique = true),
        Index("purchasedAt"),
        Index("storeName"),
        Index("deleted")
    ]
)
data class ReceiptEntity(
    @PrimaryKey val id: String,
    val storeName: String,
    val storeInn: String? = null,
    /** Итог чека в копейках: деньги никогда не хранятся как Double. */
    val totalKopecks: Long = 0L,
    /** Дата и время покупки, миллисекунды. */
    val purchasedAt: Long = 0L,
    /** Откуда пришёл чек: PDF, LINK, IMAGE, MANUAL. */
    val source: String = "MANUAL",
    /** Путь к сохранённому PDF/картинке или исходная ссылка. */
    val sourceRef: String? = null,
    /** Номер фискального накопителя. */
    val fiscalDrive: String? = null,
    /** Номер фискального документа. */
    val fiscalDoc: String? = null,
    /** Фискальный признак документа. */
    val fiscalSign: String? = null,
    /** «ФН:ФД:ФП» — ключ дедупликации. */
    val fiscalKey: String? = null,
    /**
     * Категория покупки целиком: продукты, транспорт, развлечения и т.д.
     * Нужна в том числе для покупок без позиций — из истории банка и уведомлений.
     */
    val purchaseCategoryId: String = "other",
    /** Откуда взялась категория покупки: STORE — по магазину, MEMORY, MANUAL. */
    val purchaseCategorySource: String = "MANUAL",
    val note: String = "",
    /** Распознанный текст — чтобы можно было переспарсить позиции после обновления словаря. */
    val rawText: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

/** Позиция чека. */
@Entity(
    tableName = "receipt_items",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("receiptId"), Index("categoryId"), Index("name")]
)
data class ReceiptItemEntity(
    @PrimaryKey val id: String,
    val receiptId: String,
    /** Название после чистки: без служебного кода и лишних пробелов. */
    val name: String,
    /** Название как в чеке — нужно для обучения категоризации. */
    val rawName: String,
    /** Количество как текст: в чеках бывает «0,435» кг. */
    val quantityText: String = "1",
    val quantity: Double = 1.0,
    val priceKopecks: Long = 0L,
    val sumKopecks: Long = 0L,
    val categoryId: String = "other",
    /** DICT — словарь, MEMORY — память пользователя, INN — правило магазина, MANUAL — выбор. */
    val categorySource: String = "DICT",
    val position: Int = 0
)

/** Категория товаров — своя, не пересекается с категориями карт. */
@Entity(tableName = "product_categories")
data class ProductCategoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val emoji: String,
    val position: Int = 0,
    val builtin: Boolean = true
)

/** Память категоризации: «такой товар пользователь отнёс в эту категорию». */
@Entity(tableName = "product_memory", indices = [Index("categoryId")])
data class ProductMemoryEntity(
    @PrimaryKey val key: String,
    val categoryId: String,
    val hits: Int = 1,
    val updatedAt: Long = System.currentTimeMillis()
)

/** Правило магазина: неопознанные позиции чека из этой точки идут в категорию. */
@Entity(tableName = "store_category_rules", indices = [Index("categoryId")])
data class StoreCategoryRuleEntity(
    /** Ключ правила: «inn:7701234567» или «name:магнит». */
    @PrimaryKey val key: String,
    val categoryId: String,
    val storeLabel: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/** Категории товаров по умолчанию. */
val defaultProductCategories: List<ProductCategoryEntity> = listOf(
    ProductCategoryEntity("dairy", "Молочные продукты", "🥛", 1),
    ProductCategoryEntity("bakery", "Хлеб и выпечка", "🍞", 2),
    ProductCategoryEntity("meat", "Мясо и рыба", "🍗", 3),
    ProductCategoryEntity("produce", "Овощи и фрукты", "🥕", 4),
    ProductCategoryEntity("grocery", "Бакалея и крупы", "🌾", 5),
    ProductCategoryEntity("drinks", "Напитки", "🥤", 6),
    ProductCategoryEntity("alcohol", "Алкоголь", "🍷", 7),
    ProductCategoryEntity("sweets", "Сладости и снеки", "🍫", 8),
    ProductCategoryEntity("frozen", "Заморозка и полуфабрикаты", "🧊", 9),
    ProductCategoryEntity("household", "Бытовая химия", "🧴", 10),
    ProductCategoryEntity("hygiene", "Гигиена и косметика", "🧼", 11),
    ProductCategoryEntity("health", "Здоровье и аптека", "💊", 12),
    ProductCategoryEntity("home", "Дом и ремонт", "🏠", 13),
    ProductCategoryEntity("electronics", "Электроника", "💻", 14),
    ProductCategoryEntity("clothes", "Одежда и обувь", "👕", 15),
    ProductCategoryEntity("kids", "Детские товары", "🧸", 16),
    ProductCategoryEntity("pets", "Зоотовары", "🐾", 17),
    ProductCategoryEntity("auto", "Авто и топливо", "⛽", 18),
    ProductCategoryEntity("stationery", "Канцелярия и книги", "📚", 19),
    ProductCategoryEntity("other", "Разное", "🏷️", 99)
)

fun productCategoryTitle(id: String): String =
    defaultProductCategories.firstOrNull { it.id == id }?.title ?: "Разное"

fun productCategoryEmoji(id: String): String =
    defaultProductCategories.firstOrNull { it.id == id }?.emoji ?: "🏷️"

/**
 * Категории покупки целиком — их видит пользователь в «Аналитике»:
 * продукты столько, транспорт столько, развлечения столько.
 *
 * Товарные категории выше нужны внутри чека (молоко, хлеб, бытовая химия);
 * при разбивке по покупкам они сворачиваются в эти крупные.
 */
data class PurchaseCategory(
    val id: String,
    val title: String,
    val emoji: String,
    /** Корни названий магазинов и товаров, по которым узнаём категорию. */
    val roots: List<String>
)

val purchaseCategories: List<PurchaseCategory> = listOf(
    PurchaseCategory(
        "groceries", "Продукты", "🛒",
        listOf(
            "пятероч", "перекрест", "магнит", "лента", "дикси", "вкусвилл", "ашан",
            "окей", "метро", "самокат", "лавка", "доброхлеб", "продукт", "супермар",
            "универсам", "минимаркет", "гастроном", "ярмарк", "рынок", "купер", "сбермаркет",
            "красное", "белое"
        )
    ),
    PurchaseCategory(
        "cafe", "Кафе и рестораны", "🍔",
        listOf(
            "кафе", "ресторан", "кофе", "coffee", "kfc", "вкусно", "макдоналд", "burger",
            "пицц", "суши", "ролл", "шаурм", "столов", "бар ", "паб ", "пекарн", "чайхон",
            "subway", "dodo", "якиториа", "яндекс еда", "delivery", "кухня"
        )
    ),
    PurchaseCategory(
        "transport", "Транспорт", "🚌",
        listOf(
            "transport", "транспорт", "такси", "taxi", "yandex go", "яндекс go", "метро",
            "автобус", "троллейбус", "трамвай", "маршрутк", "ржд", "аэроэкспресс", "билет",
            "поезд", "самолет", "авиа", "каршеринг", "делимобиль", "whoosh", "прокат самокат",
            "transit", "bus", "tram"
        )
    ),
    PurchaseCategory(
        "fuel", "АЗС и топливо", "⛽",
        listOf("азс", "бензин", "заправк", "лукойл", "газпромнефт", "роснефт", "татнефт", "нефтемаг", "fuel")
    ),
    PurchaseCategory(
        "home", "Дом и ремонт", "🏠",
        listOf(
            "леруа", "leroy", "петрович", "оби", "максидом", "хозтовар", "стройматериал",
            "ремонт", "мебель", "икеа", "ikea", "хофф", "dom", "дом "
        )
    ),
    PurchaseCategory(
        "household", "Бытовая химия", "🧴",
        listOf("fix price", "фикс прайс", "бытов", "химия", "чист", "порошок", "мыло")
    ),
    PurchaseCategory(
        "health", "Здоровье и аптека", "💊",
        listOf("аптек", "aptek", "pharmac", "ригла", "горздрав", "вита", "здоровь", "клиник", "медицин")
    ),
    PurchaseCategory(
        "entertainment", "Развлечения", "🎟️",
        listOf(
            "кино", "cinema", "театр", "концерт", "музей", "зоопарк", "аквапарк", "боулинг",
            "квест", "развлечен", "игро", "парк", "аттракцион", "клуб", "футбол", "билеты",

            // Игры и цифровые площадки: покупки в этих магазинах — развлечение.
            "steam", "steampowered", "steamcommunity",
            "epic games", "epicgames", "unreal",
            "gog", "gog com",
            "ubisoft", "uplay",
            "microsoft store", "xbox", "microsoft",
            "playstation", "sony",
            "nintendo", "eshop",
            "ea app", "origin", "electronic arts",
            "battle.net", "blizzard",

            // Магазины ключей и маркетплейсы
            "ggsel", "ggsale", "player rock", "playerrock",
            "vk play", "vkplay", "mail ru play",
            "playerok", "plati market", "plati",
            "kupikod", "funpay",
            "humble bundle", "humblebundle", "humble",
            "green man gaming", "greenmangaming",
            "instant gaming", "instantgaming",
            "kinguin", "gamivo", "cdkeys", "eneba", "g2a"
        )
    ),
    PurchaseCategory(
        "clothes", "Одежда и обувь", "👕",
        listOf(
            "одежд", "обув", "zara", "h&m", "uniqlo", "адидас", "adidas", "nike", "спортмастер",
            "декатлон", "wildberries", "ozon", "мега", "трикотаж", "джинс", "мода"
        )
    ),
    PurchaseCategory(
        "electronics", "Электроника", "💻",
        listOf("мвидео", "м.видео", "эльдорадо", "dns", "ситилинк", "электрон", "техник", "re-store", "apple")
    ),
    PurchaseCategory(
        "kids", "Детские товары", "🧸",
        listOf("детск", "детский мир", "игрушк", "малыш", "ясли", "сад", "школ")
    ),
    PurchaseCategory(
        "beauty", "Красота", "💅",
        listOf("салон", "барбер", "парикмахер", "маникюр", "косметик", "летуаль", "золотое яблоко", "spa")
    ),
    PurchaseCategory(
        "pets", "Зоотовары", "🐾",
        listOf("зоо", "корм", "ветеринар", "petshop", "четыре лапы", "питом")
    ),
    PurchaseCategory(
        "communication", "Связь и интернет", "📱",
        listOf("мтс", "билайн", "мегафон", "tele2", "теле2", "связь", "интернет", "мобильн", "тариф")
    ),
    PurchaseCategory(
        "utilities", "ЖКХ и услуги", "🏢",
        listOf("жкх", "коммунал", "энергосбыт", "водоканал", "газпром межрегион", "квартплат", "услуги")
    ),
    PurchaseCategory(
        "transfer", "Переводы", "↔️",
        listOf("перевод", "перевели", "перевёл", "перевел", "зачисление", "пополнение")
    ),
    PurchaseCategory("other", "Разное", "🏷️", emptyList())
)

fun purchaseCategory(id: String): PurchaseCategory =
    purchaseCategories.firstOrNull { it.id == id } ?: purchaseCategories.last()

fun purchaseCategoryTitle(id: String): String = purchaseCategory(id).title

fun purchaseCategoryEmoji(id: String): String = purchaseCategory(id).emoji

/**
 * Товарная категория → категория покупки. Используется, когда у чека есть
 * позиции: деньги распределяются по самой дорогой товарной группе.
 */
val productToPurchaseCategory: Map<String, String> = mapOf(
    "dairy" to "groceries",
    "bakery" to "groceries",
    "meat" to "groceries",
    "produce" to "groceries",
    "grocery" to "groceries",
    "drinks" to "groceries",
    "alcohol" to "groceries",
    "sweets" to "groceries",
    "frozen" to "groceries",
    "household" to "household",
    "hygiene" to "beauty",
    "health" to "health",
    "home" to "home",
    "electronics" to "electronics",
    "clothes" to "clothes",
    "kids" to "kids",
    "pets" to "pets",
    "auto" to "fuel",
    "stationery" to "other",
    "other" to "other"
)
