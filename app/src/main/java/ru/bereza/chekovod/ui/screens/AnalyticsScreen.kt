package ru.bereza.chekovod.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.ads.YandexInlineBanner
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.data.db.productCategoryEmoji
import ru.bereza.chekovod.data.db.productCategoryTitle
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ui.Stats
import ru.bereza.chekovod.ui.components.CategoryBadge
import ru.bereza.chekovod.ui.components.EmptyState
import ru.bereza.chekovod.ui.components.SectionTitle
import ru.bereza.chekovod.ui.components.StatRow
import ru.bereza.chekovod.ui.components.categoryContainer
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

/** Аналитика: категории, магазины, динамика по месяцам и частые товары. */
@Composable
fun AnalyticsScreen(
    receipts: List<ReceiptWithItems>,
    monthKey: String,
    contentPadding: PaddingValues,
    onMonthChange: (String) -> Unit,
    onExport: () -> Unit,
    /** Реклама в аналитике: баннер рекламной сети под разбивкой категорий. */
    showAds: Boolean = false
) {
    val stats = Stats.forMonth(receipts, monthKey)
    val categories = Stats.categories(receipts, monthKey)
    val purchaseTotals = Stats.purchaseCategories(receipts, monthKey)
    val stores = Stats.stores(receipts, monthKey, 5)
    val months = Stats.monthsAscending(receipts, 6)
    val products = Stats.products(receipts, monthKey, 8)
    val monthOptions = Stats.months(receipts, 6)

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Аналитика", style = MaterialTheme.typography.headlineMedium)
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // «Весь год» — первый чип: пустой ключ означает все чеки.
                item(key = "all-year") {
                    FilterChip(
                        selected = monthKey.isBlank(),
                        onClick = { onMonthChange("") },
                        label = { Text("Весь год") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }
                items(monthOptions, key = { it.key }) { point ->
                    FilterChip(
                        selected = point.key == monthKey,
                        onClick = { onMonthChange(point.key) },
                        label = { Text(Format.monthLabelFromKey(point.key)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = ChekovodShapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            ) {
                Row(modifier = Modifier.padding(18.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Потрачено",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            Money.rub(stats.total),
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "${stats.count} ${Format.plural(stats.count, "чек", "чека", "чеков")}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "средний ${Money.rub(stats.average)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        stats.deltaPercent?.let { delta ->
                            Text(
                                text = "${Format.percent(delta)} к прошлому",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (delta > 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                }
                            )
                        }
                    }
                }
            }
        }

        // Заглушка только когда за месяц действительно нет покупок: у чеков
        // без позиций категории покупки всё равно есть.
        if (purchaseTotals.isEmpty() && categories.isEmpty()) {
            item {
                EmptyState(
                    title = "Нет данных за месяц",
                    message = "Добавьте чеки — и здесь появится разбивка по категориям и магазинам."
                )
            }
        }

        if (purchaseTotals.isNotEmpty()) {
            item { SectionTitle("Куда ушли деньги") }
            // Продукты — столько, транспорт — столько, развлечения — столько.
            items(purchaseTotals, key = { "purchase-" + it.id }) { category ->
                PurchaseCategoryRow(
                    emoji = category.emoji,
                    title = category.title,
                    total = category.total,
                    count = category.count,
                    share = if (stats.total > 0) category.total.toFloat() / stats.total else 0f
                )
            }
        }

        // Реклама встроена в саму аналитику: между «куда ушли деньги»
        // и товарами по полкам, чтобы не разрывать разбивку по категориям.
        if (showAds) {
            item(key = "ad-analytics") {
                YandexInlineBanner()
            }
        }

        if (categories.isNotEmpty()) {
            item { SectionTitle("Товары по полкам") }
            items(categories, key = { it.id }) { category ->
                CategoryShareRow(
                    categoryId = category.id,
                    total = category.total,
                    share = if (stats.total > 0) category.total.toFloat() / stats.total else 0f
                )
            }
        }

        if (stores.isNotEmpty()) {
            item { SectionTitle("Магазины") }
            items(stores, key = { it.name }) { store ->
                StatRow(
                    title = store.name,
                    subtitle = "${store.count} ${Format.plural(store.count, "чек", "чека", "чеков")} · " +
                        if (stats.total > 0) {
                            "%.0f %%".format(store.total * 100.0 / stats.total)
                        } else {
                            ""
                        },
                    value = Money.rub(store.total),
                    emoji = "🏬",
                    categoryId = "other"
                )
            }
        }

        item { SectionTitle("Динамика по месяцам") }
        item { MonthBars(months) }

        if (products.isNotEmpty()) {
            item { SectionTitle("Чаще всего покупаете") }
            items(products, key = { it.name }) { product ->
                StatRow(
                    title = product.name,
                    subtitle = "${product.times} раз · ${productCategoryTitle(product.categoryId)}",
                    value = Money.rub(product.total),
                    emoji = productCategoryEmoji(product.categoryId),
                    categoryId = product.categoryId
                )
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onExport,
                modifier = Modifier.fillMaxWidth(),
                shape = ChekovodShapes.medium
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Выгрузить все чеки в CSV")
            }
        }
    }
}

@Composable
private fun PurchaseCategoryRow(
    emoji: String,
    title: String,
    total: Long,
    count: Int,
    share: Float
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(emoji = emoji, size = 40)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$count ${Format.plural(count, "покупка", "покупки", "покупок")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "%.0f %%".format(share * 100),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(10.dp))
            Text(Money.rub(total), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(share.coerceIn(0.02f, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
private fun CategoryShareRow(categoryId: String, total: Long, share: Float) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(
                emoji = productCategoryEmoji(categoryId),
                container = categoryContainer(categoryId),
                size = 40
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = productCategoryTitle(categoryId),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "%.0f %%".format(share * 100),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(10.dp))
            Text(Money.rub(total), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(share.coerceIn(0.02f, 1f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
private fun MonthBars(points: List<ru.bereza.chekovod.ui.MonthPoint>) {
    val max = points.maxOfOrNull { it.total }?.coerceAtLeast(1L) ?: 1L
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        points.forEach { point ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                Text(
                    text = if (point.total > 0) Money.rub(point.total, withSymbol = false) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((96f * point.total / max).dp.coerceAtLeast(4.dp))
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = Format.monthShort(point.key.substringAfter('-').toIntOrNull()?.minus(1) ?: 0),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
