package ru.bereza.chekovod.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.ads.YandexInlineBanner
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.data.db.productCategoryEmoji
import ru.bereza.chekovod.data.db.productCategoryTitle
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ui.Stats
import ru.bereza.chekovod.ui.components.CategoryBadge
import ru.bereza.chekovod.ui.components.EmptyState
import ru.bereza.chekovod.ui.components.ReceiptCard
import ru.bereza.chekovod.ui.components.SectionTitle
import ru.bereza.chekovod.ui.components.categoryContainer
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

/**
 * Обзор: сумма за месяц с сравнением, месяцы, последние чеки и категории.
 * Главный экран отвечает на вопрос «сколько я потратил и на что».
 */
@Composable
fun DashboardScreen(
    receipts: List<ReceiptWithItems>,
    monthKey: String,
    contentPadding: PaddingValues,
    onMonthChange: (String) -> Unit,
    onOpenReceipt: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAnalytics: () -> Unit,
    onOpenSettings: () -> Unit,
    onAdd: () -> Unit,
    /** Пробная реклама в ленте: карточки-заглушки, выключаются в настройках. */
    showAds: Boolean = false,
    onOpenOperations: () -> Unit = {}
) {
    val stats = Stats.forMonth(receipts, monthKey)
    val months = Stats.monthsAscending(receipts, 6)
    val categories = Stats.purchaseCategories(receipts, monthKey).take(4)
    // Только выбранный месяц. Раньше здесь стоял `.ifEmpty { receipts }`,
    // и при переключении на пустой месяц показывались чеки из всех месяцев —
    // казалось, что фильтр не работает.
    val recent = receipts
        .filter { Format.monthKey(it.receipt.purchasedAt) == monthKey }
        .take(5)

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Чековод",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Чеки, покупки и расходы",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Настройки")
                }
            }
        }

        item {
            TotalCard(
                total = stats.total,
                count = stats.count,
                average = stats.average,
                deltaPercent = stats.deltaPercent,
                monthLabel = Format.monthLabelFromKey(monthKey).lowercase()
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(months, key = { it.key }) { point ->
                    val selected = point.key == monthKey
                    FilterChip(
                        selected = selected,
                        onClick = { onMonthChange(point.key) },
                        label = {
                            Text(
                                text = monthChipLabel(point.key),
                                style = MaterialTheme.typography.labelLarge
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

        if (recent.isEmpty()) {
            item {
                EmptyState(
                    title = "За этот месяц чеков нет",
                    message = if (receipts.isEmpty()) {
                        "Пришлите чек из банка или доставки через «Поделиться», " +
                            "выберите PDF, или сфотографируйте бумажный чек."
                    } else {
                        "Выберите другой месяц сверху — в остальных месяцах чеки есть."
                    }
                ) {
                    TextButton(onClick = onAdd) { Text("Добавить чек") }
                }
            }
        } else {
            item {
                SectionTitle("Последние чеки") {
                    TextButton(onClick = onOpenHistory) { Text("Все чеки") }
                }
            }
            items(recent, key = { it.receipt.id }) { receipt ->
                ReceiptCard(receipt = receipt, onClick = { onOpenReceipt(receipt.receipt.id) })
            }
            if (showAds) {
                // Реклама Яндексa в ленте: тот же ритм, что у карточки чека.
                item(key = "ad-overview") {
                    YandexInlineBanner()
                }
            }
        }

        if (categories.isNotEmpty()) {
            item {
                SectionTitle("Куда ушли деньги") {
                    TextButton(onClick = onOpenAnalytics) { Text("Аналитика") }
                }
            }
            // Продукты — столько, транспорт — столько, развлечения — столько.
            items(categories, key = { "cc-" + it.id }) { category ->
                PurchaseCategoryBar(
                    emoji = category.emoji,
                    title = category.title,
                    total = category.total,
                    share = if (stats.total > 0) category.total.toFloat() / stats.total else 0f,
                    count = category.count
                )
            }
        }
    }
}

@Composable
private fun TotalCard(
    total: Long,
    count: Int,
    average: Long,
    deltaPercent: Double?,
    monthLabel: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Потрачено · $monthLabel",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = Money.rub(total),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (deltaPercent != null) {
                    DeltaBadge(deltaPercent)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (deltaPercent != null) {
                        "к прошлому месяцу"
                    } else {
                        "первый месяц с чеками"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                )
            }
            Spacer(Modifier.height(14.dp))
            Row {
                MiniStat(
                    title = "$count ${Format.plural(count, "чек", "чека", "чеков")}",
                    subtitle = "в этом месяце"
                )
                Spacer(Modifier.width(24.dp))
                MiniStat(
                    title = Money.rub(average),
                    subtitle = "средний чек"
                )
            }
        }
    }
}

@Composable
private fun MiniStat(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun DeltaBadge(delta: Double) {
    val rising = delta > 0
    val container = if (rising) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val content = if (rising) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = Format.percent(delta),
            style = MaterialTheme.typography.labelMedium,
            color = content
        )
    }
}

@Composable
private fun PurchaseCategoryBar(
    emoji: String,
    title: String,
    total: Long,
    share: Float,
    count: Int
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(emoji = emoji, size = 38)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "$count ${Format.plural(count, "покупка", "покупки", "покупок")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(Money.rub(total), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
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
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
            )
        }
    }
}

@Composable
private fun CategoryBar(categoryId: String, total: Long, share: Float, count: Int) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(
                emoji = productCategoryEmoji(categoryId),
                container = categoryContainer(categoryId),
                size = 38
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    productCategoryTitle(categoryId),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "$count ${Format.plural(count, "позиция", "позиции", "позиций")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(Money.rub(total), style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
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
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
            )
        }
    }
}

private fun monthChipLabel(key: String): String {
    val parts = key.split('-')
    val year = parts.getOrNull(0)?.toIntOrNull() ?: 0
    val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
    val currentYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    return if (year == currentYear) Format.monthShort(month) else "${Format.monthShort(month)} ${year % 100}"
}

/** Кнопка «все чеки» в заголовке раздела — используется и на других экранах. */
@Composable
fun TinyTextButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.size(width = 88.dp, height = 32.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}
