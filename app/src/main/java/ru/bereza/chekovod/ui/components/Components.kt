package ru.bereza.chekovod.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.data.db.productCategoryEmoji
import ru.bereza.chekovod.data.db.productCategoryTitle
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

/** Карточка чека в ленте: магазин, дата, сумма и число позиций. */
@Composable
fun ReceiptCard(
    receipt: ReceiptWithItems,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryBadge(emoji = "🧾", container = MaterialTheme.colorScheme.primaryContainer)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = receipt.receipt.storeName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(Format.dateTime(receipt.receipt.purchasedAt))
                        if (receipt.items.isNotEmpty()) {
                            append(" · ")
                            append(receipt.items.size)
                            append(" ")
                            append(Format.plural(receipt.items.size, "позиция", "позиции", "позиций"))
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = Money.rub(receipt.totalKopecks),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                SourceLabel(receipt.receipt.source)
            }
        }
    }
}

/** Иконка источника чека: PDF, ссылка, фото или ручной ввод. */
@Composable
fun SourceLabel(source: String) {
    val (icon, text) = when (source) {
        "PDF" -> Icons.Rounded.PictureAsPdf to "PDF"
        "LINK" -> Icons.Rounded.Link to "Ссылка"
        "IMAGE" -> Icons.Rounded.Image to "Фото"
        else -> Icons.Rounded.EditNote to "Вручную"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun CategoryBadge(
    emoji: String,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    size: Int = 44
) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(container),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = (size * 0.42f).sp)
    }
}

/** Цвет подложки категории: еда — вторичный тон, дом и здоровье — третичный. */
@Composable
fun categoryContainer(categoryId: String): Color = when (categoryId) {
    "dairy", "bakery", "meat", "produce", "grocery", "drinks", "sweets", "frozen", "alcohol" ->
        MaterialTheme.colorScheme.secondaryContainer

    "household", "hygiene", "health", "home" ->
        MaterialTheme.colorScheme.tertiaryContainer

    else -> MaterialTheme.colorScheme.surfaceContainerHighest
}

/** Маленький ярлык категории рядом с названием товара. */
@Composable
fun CategoryChip(categoryId: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(categoryContainer(categoryId))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = productCategoryTitle(categoryId),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        action?.invoke()
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CategoryBadge(emoji = "🧾", container = MaterialTheme.colorScheme.primaryContainer, size = 64)
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            action()
        }
    }
}

/** Строка «иконка — название — сумма» для списков аналитики. */
@Composable
fun StatRow(
    title: String,
    subtitle: String,
    value: String,
    modifier: Modifier = Modifier,
    emoji: String? = null,
    categoryId: String? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (emoji != null) {
            CategoryBadge(
                emoji = emoji,
                container = categoryId?.let { categoryContainer(it) }
                    ?: MaterialTheme.colorScheme.surfaceContainerHighest,
                size = 38
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

fun categoryEmojiOf(categoryId: String): String = productCategoryEmoji(categoryId)

fun sourceIcon(source: String): ImageVector = when (source) {
    "PDF" -> Icons.Rounded.PictureAsPdf
    "LINK" -> Icons.Rounded.Link
    "IMAGE" -> Icons.Rounded.Image
    else -> Icons.Rounded.ReceiptLong
}
