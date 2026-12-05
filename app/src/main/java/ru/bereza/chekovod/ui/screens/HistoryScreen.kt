package ru.bereza.chekovod.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.ads.YandexInlineBanner
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.data.db.productCategoryTitle
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ui.Stats
import ru.bereza.chekovod.ui.components.EmptyState
import ru.bereza.chekovod.ui.components.ReceiptCard
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

/** После какого по счёту чека встаёт реклама в «Истории». */
private const val AD_AFTER = 2

/** История: поиск по магазину и товарам, фильтры по месяцу и категории, лента по дням. */
@Composable
fun HistoryScreen(
    receipts: List<ReceiptWithItems>,
    query: String,
    monthKey: String,
    categoryId: String,
    contentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onMonthChange: (String) -> Unit,
    onCategoryChange: (String) -> Unit,
    onOpenReceipt: (String) -> Unit,
    onAdd: () -> Unit,
    /** Пробная реклама в ленте: карточки-заглушки, выключаются в настройках. */
    showAds: Boolean = false,
    onOpenAnalytics: () -> Unit = {}
) {
    val byMonth = receipts.filter { Format.monthKey(it.receipt.purchasedAt) == monthKey }
    // Фильтр по категории покупки: продукты, транспорт, развлечения.
    // Позиции внутри чека для этого не нужны — у покупок из банка их нет.
    val byCategory = if (categoryId.isBlank()) {
        byMonth
    } else {
        byMonth.filter { receipt -> receipt.receipt.purchaseCategoryId == categoryId }
    }
    val filtered = Stats.search(byCategory, query)
    val groups = filtered.groupBy { Format.dayTitle(it.receipt.purchasedAt) }

    val months = Stats.months(receipts, 6)
    val purchaseTotals = Stats.purchaseCategories(byMonth, monthKey)

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("История", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Магазин или товар") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Очистить")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedBorderColor = MaterialTheme.colorScheme.primary
                )
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(months, key = { it.key }) { point ->
                    FilterChip(
                        selected = point.key == monthKey,
                        onClick = { onMonthChange(point.key) },
                        label = {
                            Text(
                                text = Format.monthLabelFromKey(point.key),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }
            }
        }

        // Чипы категорий покупок за месяц: «Продукты 1 464 ₽», «Транспорт 38 ₽».
        if (purchaseTotals.isNotEmpty() || categoryId.isNotBlank()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = categoryId.isBlank(),
                            onClick = { onCategoryChange("") },
                            label = { Text("Все") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                    items(purchaseTotals, key = { "pc-" + it.id }) { category ->
                        FilterChip(
                            selected = categoryId == category.id,
                            onClick = {
                                onCategoryChange(if (categoryId == category.id) "" else category.id)
                            },
                            label = { Text(category.title) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyState(
                    title = if (query.isBlank()) "За этот месяц чеков нет" else "Ничего не нашлось",
                    message = if (query.isBlank()) {
                        "Выберите другой месяц или добавьте чек."
                    } else {
                        "Попробуйте другое слово или очистите поиск."
                    }
                ) {
                    TextButton(onClick = onAdd) { Text("Добавить чек") }
                }
            }
        }

        // Реклама в «Истории» — отдельная ячейка между вторым и третьим
        // чеком. Считаем её по уже готовому списку дней, а не по счётчику
        // внутри forEach: счётчик обнулялся при каждом пересоздании списка,
        // и баннер то появлялся, то исчезал.
        var adInserted = false
        var shown = 0
        groups.forEach { (day, dayReceipts) ->
            item(key = "day-$day") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = day,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = Money.rub(dayReceipts.sumOf { it.totalKopecks }),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(dayReceipts, key = { it.receipt.id }) { receipt ->
                ReceiptCard(receipt = receipt, onClick = { onOpenReceipt(receipt.receipt.id) })
            }
            shown += dayReceipts.size
            if (showAds && !adInserted && shown >= AD_AFTER) {
                adInserted = true
                item(key = "ad-history") {
                    YandexInlineBanner()
                }
            }
        }

        if (filtered.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${filtered.size} ${Format.plural(filtered.size, "чек", "чека", "чеков")} · " +
                            Money.rub(filtered.sumOf { it.totalKopecks }),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
