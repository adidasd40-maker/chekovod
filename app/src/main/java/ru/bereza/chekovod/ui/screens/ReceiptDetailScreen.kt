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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.data.db.ReceiptItemEntity
import ru.bereza.chekovod.data.db.ReceiptWithItems
import ru.bereza.chekovod.data.db.defaultProductCategories
import ru.bereza.chekovod.data.db.purchaseCategories
import ru.bereza.chekovod.data.db.purchaseCategoryEmoji
import ru.bereza.chekovod.data.db.purchaseCategoryTitle
import ru.bereza.chekovod.data.db.productCategoryEmoji
import ru.bereza.chekovod.data.db.productCategoryTitle
import ru.bereza.chekovod.receipt.Money
import ru.bereza.chekovod.ui.components.CategoryBadge
import ru.bereza.chekovod.ui.components.CategoryChip
import ru.bereza.chekovod.ui.components.SourceLabel
import ru.bereza.chekovod.ui.components.categoryContainer
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

/** Карточка покупки: магазин, сумма, позиции с категориями, фискальные данные, заметка. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptDetailScreen(
    receipt: ReceiptWithItems?,
    onBack: () -> Unit,
    onSetCategory: (ReceiptItemEntity, String) -> Unit,
    onSetStoreRule: (String) -> Unit,
    onSetPurchaseCategory: (String) -> Unit,
    onUpdateTotal: (Long) -> Unit,
    onSetStore: (String, String?) -> Unit,
    onSetNote: (String) -> Unit,
    onDelete: () -> Unit,
    onReparse: () -> Unit,
    onOpenSource: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var pickerItem by remember { mutableStateOf<ReceiptItemEntity?>(null) }
    var storeRulePicker by remember { mutableStateOf(false) }
    var categoryPicker by remember { mutableStateOf(false) }
    // Сумма чека: правка вручную. В справке банка суммы иной раз нет,
    // а в чеке с фото OCR ошибается в центах.
    var totalDialog by remember { mutableStateOf(false) }
    var totalDraft by remember { mutableStateOf("") }
    var storeDialog by remember { mutableStateOf(false) }
    var storeDraft by remember { mutableStateOf("") }
    var innDraft by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var noteDialog by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Чек", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Меню")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (receipt?.receipt?.sourceRef != null) {
                                DropdownMenuItem(
                                    text = { Text("Открыть файл чека") },
                                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
                                    onClick = { menuOpen = false; onOpenSource() }
                                )
                            }
                            if (!receipt?.receipt?.rawText.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Пересобрать позиции") },
                                    onClick = { menuOpen = false; onReparse() }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Заметка") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                onClick = {
                                    menuOpen = false
                                    noteDraft = receipt?.receipt?.note.orEmpty()
                                    noteDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Магазин и ИНН") },
                                leadingIcon = { Icon(Icons.Rounded.Storefront, null) },
                                onClick = {
                                    menuOpen = false
                                    storeDraft = receipt?.receipt?.storeName.orEmpty()
                                    innDraft = receipt?.receipt?.storeInn.orEmpty()
                                    storeDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Категория для магазина") },
                                leadingIcon = { Icon(Icons.Rounded.Storefront, null) },
                                onClick = { menuOpen = false; storeRulePicker = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Изменить сумму") },
                                onClick = {
                                    menuOpen = false
                                    totalDraft = ""
                                    totalDialog = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Удалить чек") },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = { menuOpen = false; confirmDelete = true }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        val data = receipt
        if (data == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(padding), contentAlignment = Alignment.Center) {
                Text("Чек не найден", style = MaterialTheme.typography.bodyLarge)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        text = data.receipt.storeName,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = Format.dateTimeLong(data.receipt.purchasedAt),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (data.receipt.storeName == "Магазин") {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Магазин не распознан — его можно указать вручную (меню чека → «Магазин и ИНН»).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = Money.rub(data.totalKopecks),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Категория покупки: продукты, транспорт, развлечения…
                        // Нажатие — выбор другой категории.
                        AssistChip(
                            onClick = { categoryPicker = true },
                            label = {
                                Text(
                                    purchaseCategoryEmoji(data.receipt.purchaseCategoryId) + " " +
                                        purchaseCategoryTitle(data.receipt.purchaseCategoryId)
                                )
                            }
                        )
                        AssistChip(onClick = {}, label = { SourceLabel(data.receipt.source) })
                        if (data.items.isNotEmpty()) {
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        "${data.items.size} " +
                                            Format.plural(data.items.size, "позиция", "позиции", "позиций")
                                    )
                                }
                            )
                        }
                    }
                    if (data.receipt.purchaseCategorySource == "STORE") {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Категория определена по магазину — нажмите, чтобы сменить",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!data.receipt.fiscalKey.isNullOrBlank() || !data.receipt.fiscalDrive.isNullOrBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ChekovodShapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                "Фискальные признаки",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = listOfNotNull(
                                    data.receipt.fiscalDrive?.let { "ФН $it" },
                                    data.receipt.fiscalDoc?.let { "ФД $it" },
                                    data.receipt.fiscalSign?.let { "ФП $it" }
                                ).joinToString("   ").ifBlank { "—" },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (!data.receipt.fiscalKey.isNullOrBlank()) {
                                    "По этим признакам дубликат чека не попадёт в историю второй раз."
                                } else {
                                    "Распознаны не все признаки: чек сохранён, но дубликат по нему " +
                                        "проверить не получится."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Позиции",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (data.items.isNotEmpty()) {
                        Text(
                            "нажмите, чтобы сменить категорию",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (data.items.isEmpty()) {
                item {
                    Text(
                        "Позиции не распознаны — сохранены только магазин и сумма.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(data.items, key = { it.id }) { item ->
                ItemRow(item = item, onClick = { pickerItem = item })
            }

            if (data.items.isNotEmpty()) {
                item {
                    val itemsTotal = data.items.sumOf { it.sumKopecks }
                    if (itemsTotal != data.totalKopecks && itemsTotal > 0) {
                        Text(
                            text = "Сумма позиций ${Money.rub(itemsTotal)} — " +
                                "итог в чеке ${Money.rub(data.totalKopecks)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            if (data.receipt.note.isNotBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ChekovodShapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                "Заметка",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                data.receipt.note,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            item {
                TextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text("Удалить чек", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    pickerItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { pickerItem = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            CategoryPicker(
                title = item.name,
                current = item.categoryId,
                onPick = { categoryId ->
                    onSetCategory(item, categoryId)
                    pickerItem = null
                },

            )
        }
    }

    if (categoryPicker) {
        ModalBottomSheet(
            onDismissRequest = { categoryPicker = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            PurchaseCategoryPicker(
                current = receipt?.receipt?.purchaseCategoryId.orEmpty(),
                onPick = { categoryId ->
                    onSetPurchaseCategory(categoryId)
                    categoryPicker = false
                }
            )
        }
    }

    if (storeRulePicker) {
        ModalBottomSheet(
            onDismissRequest = { storeRulePicker = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            CategoryPicker(
                title = "Куда относить неопознанные позиции этого магазина",
                current = "",
                onPick = { categoryId ->
                    onSetStoreRule(categoryId)
                    storeRulePicker = false
                },

            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить чек?") },
            text = { Text("Чек и его позиции исчезнут из истории. Отменить это нельзя.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Отмена") }
            }
        )
    }

    if (totalDialog) {
        AlertDialog(
            onDismissRequest = { totalDialog = false },
            title = { Text("Сумма чека") },
            text = {
                Column {
                    OutlinedTextField(
                        value = totalDraft,
                        onValueChange = { value ->
                            // Только цифры и разделители: «1 234,56» или «1234.56».
                            totalDraft = value.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' || ch == ' ' }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Сумма, ₽") },
                        placeholder = { Text("1 234,56") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Введите сумму в рублях, например 1 234,56",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val kopecks = kopecksFrom(totalDraft)
                    if (kopecks != null && kopecks > 0) {
                        totalDialog = false
                        onUpdateTotal(kopecks)
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { totalDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (storeDialog) {
        AlertDialog(
            onDismissRequest = { storeDialog = false },
            title = { Text("Магазин и ИНН") },
            text = {
                Column {
                    OutlinedTextField(
                        value = storeDraft,
                        onValueChange = { storeDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Магазин") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = innDraft,
                        onValueChange = { innDraft = it.filter { ch -> ch.isDigit() }.take(12) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("ИНН (необязательно)") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "ИНН помогает автоматически относить неопознанные позиции этого магазина " +
                            "в выбранную категорию.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        storeDialog = false
                        if (storeDraft.isNotBlank()) onSetStore(storeDraft.trim(), innDraft.takeIf { it.isNotBlank() })
                    },
                    enabled = storeDraft.isNotBlank()
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { storeDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (noteDialog) {        AlertDialog(
            onDismissRequest = { noteDialog = false },
            title = { Text("Заметка к чеку") },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Например: продукты на неделю") },
                    minLines = 3
                )
            },
            confirmButton = {
                TextButton(onClick = { noteDialog = false; onSetNote(noteDraft.trim()) }) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { noteDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun ItemRow(item: ReceiptItemEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ChekovodShapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryBadge(
            emoji = productCategoryEmoji(item.categoryId),
            container = categoryContainer(item.categoryId),
            size = 40
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${item.quantityText} × ${Money.rub(item.priceKopecks)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                CategoryChip(item.categoryId)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = Money.rub(item.sumKopecks),
            style = MaterialTheme.typography.titleSmall
        )
    }
}

@Composable
private fun PurchaseCategoryPicker(current: String, onPick: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("Категория покупки", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(2.dp))
        Text(
            "Продукты, транспорт, развлечения — по ним строится аналитика расходов",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(modifier = Modifier.height(440.dp)) {
            items(purchaseCategories, key = { it.id }) { category ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ChekovodShapes.medium)
                        .clickable { onPick(category.id) }
                        .background(
                            if (category.id == current) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(category.emoji, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        category.title,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    if (category.id == current) {
                        Text(
                            "выбрано",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun CategoryPicker(
    title: String,
    current: String,
    onPick: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            "Категория позиции",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(2.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(modifier = Modifier.height(420.dp)) {
            items(defaultProductCategories, key = { it.id }) { category ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ChekovodShapes.medium)
                        .clickable { onPick(category.id) }
                        .background(
                            if (category.id == current) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(category.emoji, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        category.title,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    if (category.id == current) {
                        Text(
                            "выбрано",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** «1 234,56» -> 123456. null, если сумма не разобралась. */
private fun kopecksFrom(raw: String): Long? {
    val cleaned = raw.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' }
    val normalised = cleaned.replace(',', '.')
    val value = normalised.toDoubleOrNull() ?: return null
    if (value <= 0.0 || value > 100_000_000.0) return null
    return kotlin.math.round(value * 100).toLong()
}
