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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ads.YandexInlineBanner
import ru.bereza.chekovod.ui.theme.ChekovodShapes

/** Сканер: все способы добавить чек в одном месте. */
@Composable
fun AddReceiptScreen(
    contentPadding: PaddingValues,
    busy: Boolean,
    onCamera: () -> Unit,
    onPickPdf: () -> Unit,
    onPickImage: () -> Unit,
    onLink: (String) -> Unit,
    onManual: (store: String, totalKopecks: Long, purchasedAt: Long) -> Unit,
    /** Реклама на экране сканера: баннер под вариантами приёма чека. */
    showAds: Boolean = false
) {
    var linkDialog by remember { mutableStateOf(false) }
    var manualDialog by remember { mutableStateOf(false) }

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
            Column {
                Text("Сканер", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Чек можно сфотографировать, выбрать файлом или прислать ссылкой",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy, onClick = onCamera),
                shape = ChekovodShapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 3.dp
                            )
                        } else {
                            Icon(
                                Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(
                            if (busy) "Разбираем чек…" else "Сфотографировать чек",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "Бумажный чек с QR-кодом распознаётся за пару секунд",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionCard(
                    title = "PDF",
                    subtitle = "из банка",
                    icon = Icons.Rounded.PictureAsPdf,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    onClick = onPickPdf
                )
                OptionCard(
                    title = "Фото",
                    subtitle = "скриншот",
                    icon = Icons.Rounded.Image,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    onClick = onPickImage
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OptionCard(
                    title = "Ссылка",
                    subtitle = "чек ОФД",
                    icon = Icons.Rounded.Link,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    onClick = { linkDialog = true }
                )
                OptionCard(
                    title = "Вручную",
                    subtitle = "без файла",
                    icon = Icons.Rounded.Edit,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                    onClick = { manualDialog = true }
                )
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
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Самый быстрый способ", style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Откройте чек в СберБанк Онлайн, Т-Банке или в письме от ОФД, " +
                            "нажмите «Поделиться» и выберите «Чековод». Файл разберётся сам, " +
                            "без ручной распаковки и переименования.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Реклама встроена под вариантами приёма чека, а не поперёк экрана.
        if (showAds) {
            item(key = "ad-scanner") {
                YandexInlineBanner()
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = ChekovodShapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                )
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "Всё считается на телефоне",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Текст чека, позиции и категории не покидают устройство. " +
                            "Сеть нужна только для страницы чека по присланной ссылке.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    }

    if (linkDialog) {
        LinkDialog(
            onDismiss = { linkDialog = false },
            onConfirm = { url ->
                linkDialog = false
                onLink(url)
            }
        )
    }

    if (manualDialog) {
        ManualDialog(
            onDismiss = { manualDialog = false },
            onConfirm = { store, total ->
                manualDialog = false
                onManual(store, total, System.currentTimeMillis())
            }
        )
    }
}

@Composable
private fun OptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LinkDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ссылка на чек") },
        text = {
            Column {
                Text(
                    "Вставьте ссылку из СМС или письма ОФД — например, check.ofd.ru/...",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("https://") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
                enabled = value.isNotBlank()
            ) { Text("Разобрать") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun ManualDialog(onDismiss: () -> Unit, onConfirm: (String, Long) -> Unit) {
    var store by remember { mutableStateOf("") }
    var sum by remember { mutableStateOf("") }
    val kopecks = Money.parseToKopecks(sum)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый чек вручную") },
        text = {
            Column {
                OutlinedTextField(
                    value = store,
                    onValueChange = { store = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Магазин") },
                    singleLine = true
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = sum,
                    onValueChange = { sum = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Сумма, ₽") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (kopecks != null && kopecks > 0) onConfirm(store.trim(), kopecks) },
                enabled = store.isNotBlank() && kopecks != null && kopecks > 0
            ) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}
