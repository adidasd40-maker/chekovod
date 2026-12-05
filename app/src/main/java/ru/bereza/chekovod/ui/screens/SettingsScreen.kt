package ru.bereza.chekovod.ui.screens

import android.os.Build
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.bereza.chekovod.data.AppSettings
import ru.bereza.chekovod.data.ThemeMode
import ru.bereza.chekovod.ui.theme.ChekovodShapes
import ru.bereza.chekovod.util.Format

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    receiptCount: Int,
    versionName: String,
    notificationListenerEnabled: Boolean,
    operationCount: Int,
    onBack: () -> Unit,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColor: (Boolean) -> Unit,
    onExport: () -> Unit,
    onClearAll: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onClearOperations: () -> Unit,
    // Яндекс Диск: ручная авторизация и ручная отправка копии.
    diskToken: String = "",
    diskLastBackupAt: Long = 0L,
    backupBusy: Boolean = false,
    /** Готов ли вход через Яндекс (заполнен client_id). */
    yandexReady: Boolean = false,
    onSignInYandex: () -> Unit = {},
    onConnectDisk: (String) -> Unit = {},
    onDisconnectDisk: () -> Unit = {},
    onBackupToDisk: () -> Unit = {},
    onRestoreFromDisk: () -> Unit = {},
    onOpenTokenPage: () -> Unit = {},
    /** Переход к экрану «Чеки из почты». */
    onOpenMail: () -> Unit = {}
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsCard(title = "Оформление") {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onThemeMode(mode) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeMode(mode) }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(mode.title, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Цвет обоев", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                "Material You: палитра подстраивается под фон рабочего стола"
                            } else {
                                "Доступно на Android 12 и новее — здесь работает своя палитра"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                        onCheckedChange = onDynamicColor,
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    )
                }
            }

            SettingsCard(title = "Чеки из почты") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Яндекс Почта", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (settings.mailToken.isNotBlank()) {
                                "Подключён ящик " + settings.mailLogin +
                                    ". Приложение ищет только письма с чеками."
                            } else {
                                "Найдём электронные чеки в письмах и добавим в историю. " +
                                    "Доступ только на чтение."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = onOpenMail) {
                    Text(if (settings.mailToken.isNotBlank()) "Проверить почту" else "Подключить почту")
                }
            }

            SettingsCard(title = "Операции из уведомлений") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Доступ к уведомлениям", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = if (notificationListenerEnabled) {
                                "Включён: покупки и переводы банков попадают в «Операции»"
                            } else {
                                "Выключен: приложение не видит покупки по карте"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (notificationListenerEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                    Switch(
                        checked = notificationListenerEnabled,
                        onCheckedChange = { onOpenNotificationSettings() }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Читаются только уведомления банков о покупках и переводах. " +
                        "Сами уведомления остаются в шторке, тексты не уходят в интернет.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Записано операций: $operationCount",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onOpenNotificationSettings) {
                    Text(if (notificationListenerEnabled) "Изменить в системных настройках" else "Включить в настройках")
                }
                if (operationCount > 0) {
                    TextButton(onClick = onClearOperations) {
                        Text("Удалить операции из уведомлений", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            // Резервная копия на Яндекс Диск: вручную, одним нажатием.
            SettingsCard(title = "Яндекс Диск") {
                var token by remember { mutableStateOf("") }
                var tokenVisible by remember { mutableStateOf(false) }
                val connected = diskToken.isNotBlank()
                Text(
                    text = if (connected) {
                        "Подключён: копии сохраняются в папку «Приложения → Чековод»"
                    } else {
                        "Не подключён. Войдите в Яндекс, чтобы переносить чеки между телефонами."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (connected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(Modifier.height(8.dp))

                if (connected) {
                    Text(
                        text = if (diskLastBackupAt > 0L) {
                            "Последняя отправка: " + Format.dateTimeLong(diskLastBackupAt)
                        } else {
                            "Копия ещё не отправлялась"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onBackupToDisk,
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (backupBusy) "Отправляем…" else "Отправить на Диск")
                        }
                        OutlinedButton(
                            onClick = onRestoreFromDisk,
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Забрать с Диска")
                        }
                    }
                    TextButton(onClick = onDisconnectDisk) { Text("Отключить Диск") }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Копия содержит чеки, позиции, категории и обучение. " +
                            "Настройки доступа к уведомлениям на другом телефоне выдаются заново.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Button(
                        onClick = onSignInYandex,
                        enabled = !backupBusy && yandexReady,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (backupBusy) "Открываем Яндекс…" else "Войти в Яндекс")
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Откроется страница Яндекса. Войдите, разрешите доступ к Диску " +
                            "и скопируйте токен — вставьте его ниже.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Токен из браузера") },
                        placeholder = { Text("y0_Ag…") },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { onConnectDisk(token.trim()) }) {
                                Text("Войти")
                            }
                        }
                    )
                }
            }

            SettingsCard(title = "Данные") {
                Text(
                    text = "$receiptCount ${Format.plural(receiptCount, "чек", "чека", "чеков")} хранится на этом устройстве",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onExport) { Text("Выгрузить все чеки в CSV") }
                TextButton(onClick = onClearAll) {
                    Text("Удалить все чеки", color = MaterialTheme.colorScheme.error)
                }
            }

            SettingsCard(title = "О приложении") {
                Text("Чековод $versionName", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Приложение читает электронные чеки из банков, ОФД и скриншотов, " +
                        "раскладывает покупки по категориям и показывает, куда уходят деньги. " +
                        "Без рекламы, без регистрации и без отправки чеков на сервер.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Чеки, позиции и категории хранятся только на телефоне. " +
                        "Сеть используется для открытия страницы чека по присланной ссылке.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = ChekovodShapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}
