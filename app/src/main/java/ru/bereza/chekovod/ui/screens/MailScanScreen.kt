package ru.bereza.chekovod.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.mail.MailScanService
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format
import ru.bereza.chekovod.receipt.Money

/**
 * Экран сканирования почты Яндекса.
 *
 * Здесь же — объяснение, зачем приложению почта и почему ввод пароля
 * приложения безопасен: без этого пользователь видит «введи пароль
 * от почты» и резонно пугается.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailScanScreen(
    login: String,
    connected: Boolean,
    progress: MailScanService.Progress?,
    onBack: () -> Unit,
    onConnect: (String, String) -> Unit,
    onDisconnect: () -> Unit,
    onScan: () -> Unit,
    onImport: (List<MailScanService.FoundReceipt>) -> Unit,
    /** Вход с уже полученным токеном и введённым вручную адресом. */
    onManualLogin: (String) -> Unit = {},
    /** Проверка входа без сканирования — для диагностики. */
    onTest: (String, String) -> Unit = { _, _ -> },
    /** Открыть страницу «Пароли приложений» Яндекса. */
    onOpenAppPasswords: () -> Unit = {},
    /** Добавить только выбранные чеки. */
    onImportSelected: (List<MailScanService.FoundReceipt>) -> Unit = onImport
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Чеки из почты") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        var manualLogin by remember { mutableStateOf(login) }
        var appPassword by remember { mutableStateOf("") }
        // Отметки для проверки: по умолчанию отмечено всё, лишнее снимаем.
        var selected by remember { mutableStateOf<Set<Long>?>(null) }
        var showSnippet by remember { mutableStateOf<Long?>(null) }
        val keyboard = LocalSoftwareKeyboardController.current
        // Новый результат сканирования — сбрасываем прошлый выбор.
        androidx.compose.runtime.LaunchedEffect(progress?.found?.size) {
            selected = null
            showSnippet = null
        }

        LazyColumn(
            // imePadding — поле ввода и кнопки поднимаются над клавиатурой,
            // и весь экран остаётся прокручиваемым.
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- Заголовок и текущее состояние ----------
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ChekovodShapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Email, contentDescription = null,
                                modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (connected) "Почта подключена" else "Чеки из почты",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (connected) {
                                "$login. Приложение просматривает только письма с чеками — " +
                                    "от операторов фискальных данных и магазинов. " +
                                    "Остальную почту оно не читает."
                            } else {
                                "Многие магазины и банки присылают электронный чек письмом. " +
                                    "Чековод найдёт такие письма и добавит покупки в историю — " +
                                    "не придётся заводить их руками."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (connected) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onScan,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null,
                                        modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Проверить", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onDisconnect,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Отключить", maxLines = 1) }
                            }
                        }
                    }
                }
            }

            // ---------- Почему это безопасно ----------
            if (!connected) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ChekovodShapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Lock, contentDescription = null,
                                    modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Это безопасно",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            BulletText(
                                "Пароль приложения — не пароль от аккаунта. Это отдельный " +
                                    "код, который Яндекс выдаёт специально для программы."
                            )
                            BulletText(
                                "Он открывает только почту. Зайти с ним на сайт Яндекса, " +
                                    "в банк или ещё куда-то невозможно."
                            )
                            BulletText(
                                "Приложение только читает. Отвечать, удалять письма или " +
                                    "пересылать их оно не может."
                            )
                            BulletText(
                                "Пароль хранится на этом телефоне. Он не уходит на сервер " +
                                    "Чековода — сервера у приложения нет."
                            )
                            BulletText(
                                "Отозвать доступ можно в любой момент: Яндекс → Безопасность → " +
                                    "Пароли приложений → удалить «Чековод»."
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Если сомневаетесь — не подключайте. Все чеки можно заводить " +
                                    "вручную или сканером.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            // ---------- Подключение ----------
            if (!connected) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ChekovodShapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Подключение", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Две минуты. Нужен только этот телефон.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))

                            StepRow("1", "Нажмите кнопку — откроется Яндекс")
                            Spacer(Modifier.height(6.dp))
                            Button(
                                onClick = onOpenAppPasswords,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Создать пароль приложения") }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "В Яндексе: «Почта» → плюс → название «Чековод» → «Далее». " +
                                    "Появится код из 16 букв — скопируйте его.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(Modifier.height(16.dp))
                            StepRow("2", "Вернитесь и вставьте адрес с паролем")
                            Spacer(Modifier.height(10.dp))

                            OutlinedTextField(
                                value = manualLogin,
                                onValueChange = { manualLogin = it.trim() },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Адрес почты") },
                                placeholder = { Text("name@yandex.ru") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Next
                                )
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = appPassword,
                                onValueChange = { appPassword = it.trim() },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Пароль приложения") },
                                placeholder = { Text("16 букв из Яндекса") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { keyboard?.hide() })
                            )
                            Spacer(Modifier.height(14.dp))

                            val ready = manualLogin.contains("@") && appPassword.isNotBlank()
                            Button(
                                onClick = { keyboard?.hide(); onConnect(manualLogin, appPassword) },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = ready
                            ) { Text("Проверить и подключить") }
                            if (!ready) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Заполните оба поля: адрес ящика и пароль приложения.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ---------- Прогресс ----------
            progress?.let { state ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = ChekovodShapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!state.isFinished && state.error == null) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(
                                    when {
                                        state.error != null -> "Ошибка"
                                        state.phase == MailScanService.Phase.CONNECTING -> "Подключаемся…"
                                        state.phase == MailScanService.Phase.SEARCHING -> "Ищем письма…"
                                        state.phase == MailScanService.Phase.SCANNING -> "Читаем письма"
                                        else -> "Готово"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            state.error?.let { error ->
                                Spacer(Modifier.height(6.dp))
                                Text(error, style = MaterialTheme.typography.bodySmall)
                            }
                            if (state.lettersTotal > 0) {
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = {
                                        state.lettersScanned.toFloat() /
                                            state.lettersTotal.coerceAtLeast(1)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            StatRow("Просмотрено писем", "${state.lettersScanned} из ${state.lettersTotal}")
                            StatRow("Похожи на чек", "${state.candidates}")
                            StatRow("Добавлено", "${state.added}")
                            StatRow("Уже были", "${state.duplicates}")
                            StatRow("Не разобрано", "${state.failed}")
                        }
                    }
                }

                if (state.found.isNotEmpty()) {
                    // По умолчанию отмечены только чеки с суммой: если PDF
                    // или письмо без суммы, это скорее уведомление, чем покупка.
                    val withTotal = state.found.filter { it.totalKopecks > 0 }
                        .map { it.uid }.toSet()
                    val all = state.found.map { it.uid }.toSet()
                    val picked = selected ?: withTotal

                    item {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Найдено: ${state.found.size}",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "Выбрано: ${picked.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { selected = all },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Выбрать все") }
                                OutlinedButton(
                                    onClick = { selected = emptySet() },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Снять все") }
                            }
                            Spacer(Modifier.height(8.dp))

                            // Главная кнопка — сразу под управлением выбором.
                            Button(
                                onClick = {
                                    val chosen = state.found.filter { picked.contains(it.uid) }
                                    onImportSelected(chosen)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                enabled = picked.isNotEmpty()
                            ) {
                                Text(
                                    if (picked.isEmpty()) "Ничего не выбрано"
                                    else "Добавить выбранные (${picked.size})",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Отметьте лишние и снимите галочку — они не попадут в историю. " +
                                    "Нажмите на чек, чтобы увидеть строку с суммой из письма.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    items(state.found) { found ->
                        val checked = picked.contains(found.uid)
                        val expanded = showSnippet == found.uid

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showSnippet = if (expanded) null else found.uid },
                            shape = ChekovodShapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = if (checked) {
                                    MaterialTheme.colorScheme.surfaceContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        selected = if (isChecked) picked + found.uid
                                        else picked - found.uid
                                    }
                                )
                                Spacer(Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            found.storeName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            if (found.totalKopecks > 0) {
                                                Money.rub(found.totalKopecks)
                                            } else {
                                                "без суммы"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (found.totalKopecks > 0) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            color = if (found.totalKopecks > 0) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                    Text(
                                        found.source.ifBlank { "Письмо" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (expanded) 3 else 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        buildString {
                                            append(Format.dayTitle(found.purchasedAt))
                                            if (found.sender.isNotBlank()) {
                                                append(" · ")
                                                append(found.sender.substringAfterLast('<')
                                                    .removeSuffix(">"))
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (expanded && found.snippet.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            found.snippet,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                }

                if (state.added > 0) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = ChekovodShapes.medium,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "Добавлено: ${state.added}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "Уже были в истории: ${state.duplicates}. Дубли не создаются — " +
                                        "при повторном сканировании тот же чек второй раз не появится.",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }

                if (state.isFinished && state.found.isEmpty() && state.error == null) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center) {
                            Text("Чеков в почте не нашлось",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // ---------- Частые вопросы ----------
            if (!connected) {
                item {
                    FaqCard()
                }
            }
        }
    }
}

@Composable
private fun StepRow(number: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            Text(number, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BulletText(text: String) {
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        Text("•  ", style = MaterialTheme.typography.bodySmall)
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

/** Частые вопросы: снимают главные страхи перед подключением почты. */
@Composable
private fun FaqCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Частые вопросы", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(10.dp))
            FaqItem(
                "Что именно читает приложение?",
                "Только письма с чеками: от операторов фискальных данных (ОФД) и магазинов. " +
                    "Личная переписка, банковские выписки и всё остальное остаётся закрытым."
            )
            FaqItem(
                "Куда уходят мои письма?",
                "Никуда. Разбор идёт на телефоне. У Чековода нет сервера, куда можно " +
                    "что-то отправить."
            )
            FaqItem(
                "А если я дам пароль, можно войти в мой аккаунт?",
                "Нет. Пароль приложения годится только для почтовых программ. " +
                    "С ним нельзя зайти на сайт Яндекса и изменить настройки аккаунта."
            )
            FaqItem(
                "Как отключить?",
                "В этом приложении — кнопка «Отключить». В Яндексе — Безопасность → " +
                    "Пароли приложений → удалить созданный пароль."
            )
            FaqItem(
                "Можно пользоваться без почты?",
                "Да. Сканер, ручной ввод, PDF и фото работают без подключения."
            )
        }
    }
}

@Composable
private fun FaqItem(question: String, answer: String) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(question, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium)
        Text(answer, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
