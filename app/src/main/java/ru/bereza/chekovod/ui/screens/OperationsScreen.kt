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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.data.db.OperationEntity
import ru.bereza.chekovod.data.db.OperationSummary
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ui.components.CategoryBadge
import ru.bereza.chekovod.ui.components.EmptyState
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

/**
 * Операции, распознанные из уведомлений банков. Здесь видно, сколько ушло
 * по карте за месяц, и любую операцию можно превратить в чек.
 */
@Composable
fun OperationsScreen(
    operations: List<OperationEntity>,
    summary: OperationSummary,
    listenerEnabled: Boolean,
    monthKey: String,
    contentPadding: PaddingValues,
    onEnableListener: () -> Unit,
    onCreateReceipt: (OperationEntity) -> Unit,
    onHide: (OperationEntity) -> Unit,
    onHideAll: () -> Unit,
    onOpenReceipt: (String) -> Unit
) {
    var confirmHideAll by remember { mutableStateOf(false) }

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
            Column {
                Text("Операции", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Покупки и переводы, которые приложение прочитало из уведомлений банков",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = ChekovodShapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "По уведомлениям · ${Format.monthLabelFromKey(monthKey).lowercase()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Text(
                            Money.rub(summary.total),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        "${summary.count} ${Format.plural(summary.count, "операция", "операции", "операций")}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        if (!listenerEnabled) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ChekovodShapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Доступ к уведомлениям выключен",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Без разрешения системных настроек приложение не видит покупки. " +
                                "Разрешение только читает уведомления банков; сами уведомления " +
                                "остаются в шторке, и ничего не уходит в интернет.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onEnableListener) { Text("Включить в настройках") }
                    }
                }
            }
        }

        if (operations.isEmpty()) {
            item {
                EmptyState(
                    title = "Пока нет операций",
                    message = if (listenerEnabled) {
                        "Уведомления о покупках и переводах появятся здесь сами, как только " +
                            "банк пришлёт их на телефон."
                    } else {
                        "Включите доступ к уведомлениям — покупки по карте и переводы начнут " +
                            "появляться здесь автоматически."
                    }
                )
            }
        }

        items(operations, key = { it.id }) { operation ->
            OperationRow(
                operation = operation,
                onOpenReceipt = onOpenReceipt,
                onCreateReceipt = { onCreateReceipt(operation) },
                onHide = { onHide(operation) }
            )
        }

        if (operations.isNotEmpty()) {
            item {
                TextButton(
                    onClick = { confirmHideAll = true },
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Text("Скрыть все операции", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmHideAll) {
        AlertDialog(
            onDismissRequest = { confirmHideAll = false },
            title = { Text("Скрыть все операции?") },
            text = {
                Text(
                    "Список операций очистится. Чеки, заведённые из операций, останутся в истории."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmHideAll = false; onHideAll() }) { Text("Скрыть") }
            },
            dismissButton = {
                TextButton(onClick = { confirmHideAll = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun OperationRow(
    operation: OperationEntity,
    onOpenReceipt: (String) -> Unit,
    onCreateReceipt: () -> Unit,
    onHide: () -> Unit
) {
    val transfer = operation.kind == "TRANSFER"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(
                    emoji = if (transfer) "↔️" else "💳",
                    container = if (transfer) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    size = 40
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = operation.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(operation.bank)
                            append(" · ")
                            append(if (transfer) "перевод" else "покупка")
                            append(" · ")
                            append(Format.dateTime(operation.purchasedAt))
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = Money.rub(operation.amountKopecks),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (operation.linkedReceiptId != null) {
                    OutlinedButton(
                        onClick = { operation.linkedReceiptId?.let(onOpenReceipt) },
                        shape = ChekovodShapes.medium
                    ) {
                        Icon(Icons.Rounded.CreditCard, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Открыть чек")
                    }
                } else {
                    Button(onClick = onCreateReceipt, shape = ChekovodShapes.medium) {
                        Text("Завести чек")
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onHide)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Скрыть",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** Иконка для операций — используется и на других экранах. */
val operationIcons = listOf(Icons.Rounded.CreditCard, Icons.Rounded.SwapHoriz)
