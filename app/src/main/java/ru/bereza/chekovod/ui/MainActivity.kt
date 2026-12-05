package ru.bereza.chekovod.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import ru.bereza.chekovod.AppContainer
import ru.bereza.chekovod.BuildConfig
import ru.bereza.chekovod.ChekovodApp
import ru.bereza.chekovod.backup.DiskResult
import ru.bereza.chekovod.backup.RestoreResult
import ru.bereza.chekovod.backup.YandexDiskClient
import ru.bereza.chekovod.data.AppSettings
import ru.bereza.chekovod.data.ThemeMode
import ru.bereza.chekovod.ui.screens.AddReceiptScreen
import ru.bereza.chekovod.ui.screens.AnalyticsScreen
import ru.bereza.chekovod.ui.screens.DashboardScreen
import ru.bereza.chekovod.ui.screens.HistoryScreen
import ru.bereza.chekovod.ui.screens.OperationsScreen
import ru.bereza.chekovod.ui.screens.ReceiptDetailScreen
import ru.bereza.chekovod.ui.screens.SettingsScreen
import ru.bereza.chekovod.ui.screens.MailScanScreen
import ru.bereza.chekovod.data.ImportOutcome
import ru.bereza.chekovod.mail.MailScanService
import ru.bereza.chekovod.ui.theme.ChekovodTheme
import ru.bereza.chekovod.ui.vm.MainViewModel
import ru.bereza.chekovod.ui.vm.ReceiptDetailViewModel
import java.io.File

/** Присланный извне чек: файл, набор файлов или текст со ссылкой. */
data class Intake(
    val uris: List<Uri> = emptyList(),
    val text: String? = null,
    val id: Long = 0L
)

class MainActivity : ComponentActivity() {

    /** Что прислали через «Поделиться» или «Открыть с помощью». */
    val intake = MutableStateFlow<Intake?>(null)

    private var intakeCounter = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readIntent(intent)
        setContent {
            val container = (application as ChekovodApp).container
            val settings by container.settings.settings.collectAsState(initial = AppSettings())
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            ChekovodTheme(darkTheme = dark, dynamicColor = settings.dynamicColor) {
                ChekovodRoot(container = container, settings = settings)
            }
        }
    }

    /** Браузер вернул управление после входа в Яндекс — забираем токен. */
    private fun handleOAuthReturn(source: Intent? = intent) {
        val uri = source?.data ?: return
        if (uri.scheme == "chekovod" && uri.host == "oauth") {
            (application as ChekovodApp).container.auth.deliver(uri)
        }
    }

    override fun onResume() {
        super.onResume()
        handleOAuthReturn()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }


    private fun readIntent(intent: Intent?) {
        if (intent == null) return
        // Возврат после входа в Яндекс — не чек и не ссылка на ОФД.
        val data = intent.data
        if (intent.action == Intent.ACTION_VIEW && data?.scheme == "chekovod" && data.host == "oauth") {
            handleOAuthReturn(intent)
            return
        }
        if (BuildConfig.DEBUG) {
            android.util.Log.d(
                "Chekovod",
                "intent action=${intent.action} type=${intent.type} extras=${intent.extras?.keySet()}"
            )
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                if (type.startsWith("text/")) {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                    intake.value = Intake(text = text, id = ++intakeCounter)
                } else {
                    val uri = intent.streamUri() ?: return
                    intake.value = Intake(uris = listOf(uri), id = ++intakeCounter)
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = intent.streamUris()
                if (uris.isNotEmpty()) intake.value = Intake(uris = uris, id = ++intakeCounter)
            }

            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                intake.value = Intake(uris = listOf(uri), id = ++intakeCounter)
            }
        }
    }
}

/** Список вложений: Uri или строки — оба варианта встречаются в реальных письмах. */
private fun Intent.streamUris(): List<Uri> =
    when (val raw = extras?.get(Intent.EXTRA_STREAM)) {
        is ArrayList<*> -> raw.mapNotNull { item ->
            when (item) {
                is Uri -> item
                is String -> item.takeIf { it.isNotBlank() }?.let(Uri::parse)
                else -> null
            }
        }

        else -> listOfNotNull(streamUri())
    }

/**
 * Вложение из «Поделиться». Одни приложения кладут Uri, другие — строку,
 * а `am` на отладочных сборках может положить что угодно, поэтому разбираем оба.
 */
private fun Intent.streamUri(): Uri? = when (val raw = extras?.get(Intent.EXTRA_STREAM)) {
    is Uri -> raw
    is String -> raw.takeIf { it.isNotBlank() }?.let(Uri::parse)
    else -> null
}



private fun <T : ViewModel> factoryOf(create: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
    }

private enum class Tab(val route: String, val title: String, val icon: ImageVector) {
    OVERVIEW("overview", "Обзор", Icons.Rounded.Dashboard),
    OPERATIONS("operations", "Операции", Icons.Rounded.CreditCard),
    SCAN("scan", "Сканер", Icons.Rounded.QrCodeScanner),
    HISTORY("history", "История", Icons.Rounded.ReceiptLong),
    ANALYTICS("analytics", "Аналитика", Icons.Rounded.Insights)
}

@Composable
private fun ChekovodRoot(container: AppContainer, settings: AppSettings) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val mainViewModel: MainViewModel = viewModel(factory = remember { factoryOf { MainViewModel(container) } })

    val receipts by mainViewModel.receipts.collectAsState()
    val operations by mainViewModel.operationsList.collectAsState()
    val operationSummary by mainViewModel.operationSummary.collectAsState()
    val query by mainViewModel.query.collectAsState()
    val monthKey by mainViewModel.monthKey.collectAsState()
    val category by mainViewModel.category.collectAsState()
    val busy by mainViewModel.busy.collectAsState()

    val backStack by navController.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val tabRoutes = Tab.entries.map { it.route }
    val showBars = route != null && route in tabRoutes

    // Разрешение «Служба доступа к уведомлениям» пользователь выдаёт в системных
    // настройках, поэтому статус перечитываем при каждом возврате в приложение.
    var listenerEnabled by remember { mutableStateOf(mainViewModel.isNotificationListenerEnabled()) }
    LifecycleResumeEffect(Unit) {
        listenerEnabled = mainViewModel.isNotificationListenerEnabled()
        onPauseOrDispose { }
    }

    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    var csvContent by remember { mutableStateOf<String?>(null) }
    // Резервная копия: «идёт отправка» и клиент Яндекс Диска.
    var backupBusy by remember { mutableStateOf(false) }
    // Почта: подключение и прогресс сканирования.
    var mailProgress by remember { mutableStateOf<MailScanService.Progress?>(null) }
    var mailBusy by remember { mutableStateOf(false) }
    val mailScanner = remember { MailScanService() }
    // Токен, полученный из браузера: нужен, если адрес ящика придётся ввести вручную.
    var pendingMailToken by remember { mutableStateOf("") }
    val diskClient = remember { YandexDiskClient(context.applicationContext) }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) cameraUri?.let { mainViewModel.importUri(it) }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { mainViewModel.importUri(it) } }

    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { mainViewModel.importUri(it) } }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val content = csvContent
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                }
            }
        }
        csvContent = null
    }

    val openCamera: () -> Unit = {
        val file = File(context.cacheDir, "camera").apply { mkdirs() }
            .resolve("receipt_${System.currentTimeMillis()}.jpg")
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    // Присланный чек разбираем сразу и открываем карточку покупки.
    val activity = context as? MainActivity
    val request = activity?.intake?.collectAsState()?.value
    LaunchedEffect(request?.id) {
        val current = request ?: return@LaunchedEffect
        current.text?.let { mainViewModel.importText(it) }
        current.uris.forEach { mainViewModel.importUri(it) }
        activity?.intake?.value = null
    }

    LaunchedEffect(Unit) {
        mainViewModel.events.collect { event ->
            when (event) {
                is MainViewModel.Event.Saved -> {
                    if (event.duplicate) {
                        snackbar.showSnackbar("Этот чек уже учтён")
                    } else {
                        val text = buildString {
                            append("Чек добавлен")
                            if (event.items > 0) append(": ${event.items} поз.")
                            event.warnings.firstOrNull()?.let { append(" · $it") }
                        }
                        snackbar.showSnackbar(text)
                    }
                    navController.navigate("receipt/${event.id}") { launchSingleTop = true }
                }

                is MainViewModel.Event.Failed -> {
                    snackbar.showSnackbar(
                        listOfNotNull(event.message, event.hint).joinToString(" ")
                    )
                }

                is MainViewModel.Event.Batch -> {
                    val text = buildString {
                        append("Добавлено покупок: ").append(event.added)
                        if (event.duplicates > 0) {
                            append(" · уже были: ").append(event.duplicates)
                        }
                    }
                    snackbar.showSnackbar(text)
                    val first = event.firstId
                    if (first != null) {
                        navController.navigate("receipt/$first") { launchSingleTop = true }
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showBars) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { navController.switchTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = tab.title) },
                            label = {
                                Text(tab.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            // На пустой коллекции кнопка закрывала бы подсказку — там есть своя кнопка.
            val showFab = receipts.isNotEmpty() &&
                (route == Tab.OVERVIEW.route || route == Tab.HISTORY.route)
            if (showFab) {
                ExtendedFloatingActionButton(
                    onClick = openCamera,
                    icon = { Icon(Icons.Rounded.PhotoCamera, contentDescription = null) },
                    text = { Text("Сканировать") }
                )
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Tab.OVERVIEW.route,
            modifier = Modifier.fillMaxSize()
        ) {
            composable(Tab.OVERVIEW.route) {
                DashboardScreen(
                    receipts = receipts,
                    monthKey = monthKey,
                    contentPadding = padding,
                    onMonthChange = mainViewModel::setMonth,
                    onOpenReceipt = { id -> navController.navigate("receipt/$id") },
                    onOpenHistory = { navController.switchTab(Tab.HISTORY.route) },
                    onOpenAnalytics = { navController.switchTab(Tab.ANALYTICS.route) },
                    onOpenSettings = { navController.navigate("settings") },
                    onAdd = openCamera,
                    showAds = settings.adsEnabled,
                    onOpenOperations = { navController.switchTab(Tab.OPERATIONS.route) }
                )
            }

            composable(Tab.HISTORY.route) {
                HistoryScreen(
                    receipts = receipts,
                    query = query,
                    monthKey = monthKey,
                    categoryId = category,
                    contentPadding = padding,
                    onQueryChange = mainViewModel::setQuery,
                    onMonthChange = mainViewModel::setMonth,
                    onCategoryChange = mainViewModel::setCategory,
                    onOpenReceipt = { id -> navController.navigate("receipt/$id") },
                    onAdd = openCamera,
                    showAds = settings.adsEnabled,
                    onOpenAnalytics = { navController.switchTab(Tab.ANALYTICS.route) }
                )
            }

            composable(Tab.ANALYTICS.route) {
                AnalyticsScreen(
                    receipts = receipts,
                    monthKey = monthKey,
                    contentPadding = padding,
                    onMonthChange = mainViewModel::setMonth,
                    onExport = {
                        mainViewModel.exportCsv { csv ->
                            csvContent = csv
                            exportLauncher.launch("чеки-${monthKey}.csv")
                        }
                    },
                    showAds = settings.adsEnabled
                )
            }

            composable(Tab.OPERATIONS.route) {
                OperationsScreen(
                    operations = operations,
                    summary = operationSummary,
                    listenerEnabled = listenerEnabled,
                    monthKey = monthKey,
                    contentPadding = padding,
                    onEnableListener = { container.operations.openListenerSettings() },
                    onCreateReceipt = { operation ->
                        mainViewModel.createReceiptFromOperation(operation) { id ->
                            if (id == null) {
                                scope.launch { snackbar.showSnackbar("Не удалось завести чек") }
                            } else {
                                navController.navigate("receipt/$id") { launchSingleTop = true }
                            }
                        }
                    },
                    onHide = mainViewModel::hideOperation,
                    onHideAll = {
                        mainViewModel.hideAllOperations()
                        scope.launch { snackbar.showSnackbar("Список операций очищен") }
                    },
                    onOpenReceipt = { id -> navController.navigate("receipt/$id") }
                )
            }

            composable(Tab.SCAN.route) {
                AddReceiptScreen(
                    contentPadding = padding,
                    busy = busy,
                    onCamera = openCamera,
                    onPickPdf = { runCatching { pdfPicker.launch(arrayOf("application/pdf")) } },
                    onPickImage = {
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onLink = mainViewModel::importLink,
                    onManual = mainViewModel::addManual,
                    showAds = settings.adsEnabled
                )
            }

            composable("receipt/{receiptId}") { entry ->
                val receiptId = entry.arguments?.getString("receiptId").orEmpty()
                val detailViewModel: ReceiptDetailViewModel = viewModel(
                    factory = remember(receiptId) {
                        factoryOf { ReceiptDetailViewModel(container, receiptId) }
                    }
                )
                val receipt by detailViewModel.receipt.collectAsState()
                ReceiptDetailScreen(
                    receipt = receipt,
                    onBack = { navController.popBackStack() },
                    onSetCategory = detailViewModel::setCategory,
                    onSetStoreRule = detailViewModel::setStoreRule,
                    onSetPurchaseCategory = detailViewModel::setPurchaseCategory,
                    onUpdateTotal = detailViewModel::updateTotal,
                    onSetStore = detailViewModel::setStore,
                    onSetNote = detailViewModel::setNote,
                    onDelete = {
                        detailViewModel.delete {
                            scope.launch { navController.popBackStack() }
                        }
                    },
                    onReparse = {
                        detailViewModel.reparse { count ->
                            scope.launch {
                                snackbar.showSnackbar(
                                    if (count > 0) "Позиции собраны заново: $count"
                                    else "Не удалось собрать позиции"
                                )
                            }
                        }
                    },
                    onOpenSource = {
                        val file = detailViewModel.sourceFile(receipt?.receipt?.sourceRef)
                        if (file != null) {
                            runCatching {
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val mime = if (file.extension.equals("pdf", true)) {
                                    "application/pdf"
                                } else {
                                    "image/*"
                                }
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, mime)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                )
                            }
                        }
                    }
                )
            }

            composable("mail") {
                MailScanScreen(
                    login = settings.mailLogin,
                    connected = settings.mailPassword.isNotBlank() || settings.mailToken.isNotBlank(),
                    progress = mailProgress,
                    onBack = { navController.popBackStack() },
                    onConnect = { address, manualPassword ->
                        scope.launch {
                            mailBusy = true
                            mailProgress = MailScanService.Progress(phase = MailScanService.Phase.CONNECTING)

                            val password = when {
                                manualPassword.isNotBlank() -> manualPassword
                                settings.mailPassword.isNotBlank() -> settings.mailPassword
                                else -> pendingMailToken.ifBlank { settings.mailToken }
                            }

                            if (password.isBlank()) {
                                mailProgress = MailScanService.Progress(
                                    phase = MailScanService.Phase.ERROR,
                                    error = "Создайте пароль приложения в Яндексе и вставьте его сюда"
                                )
                                mailBusy = false
                                return@launch
                            }

                            // Пароль приложения проверяется напрямую: OAuth не нужен.
                            val test = mailScanner.testImap(address, password)
                            if (!test.first) {
                                mailProgress = MailScanService.Progress(
                                    phase = MailScanService.Phase.ERROR,
                                    error = test.second
                                )
                                mailBusy = false
                                return@launch
                            }

                            container.settings.setMailLogin(address)
                            container.settings.setMailPassword(password)
                            container.settings.setMailToken("")

                            val scanned = runCatching {
                                mailScanner.connect(address, password)
                                mailScanner.scan(days = 60) { state -> mailProgress = state }
                            }.getOrElse { error ->
                                MailScanService.Progress(
                                    phase = MailScanService.Phase.ERROR,
                                    error = mailErrorText(error)
                                )
                            }
                            mailProgress = scanned
                            container.settings.setMailLastScanAt(System.currentTimeMillis())
                            mailBusy = false
                        }
                    },
                    onScan = {
                        scope.launch {
                            mailBusy = true
                            mailProgress = MailScanService.Progress(phase = MailScanService.Phase.SEARCHING)
                            val password = settings.mailPassword.ifBlank { settings.mailToken }
                            val result = runCatching {
                                mailScanner.connect(settings.mailLogin, password)
                                mailScanner.scan(days = 60) { state -> mailProgress = state }
                            }.getOrElse { error ->
                                MailScanService.Progress(
                                    phase = MailScanService.Phase.ERROR,
                                    error = mailErrorText(error)
                                )
                            }
                            mailProgress = result
                            mailBusy = false
                            container.settings.setMailLastScanAt(System.currentTimeMillis())
                            if (result.isFinished && result.error == null) {
                                snackbar.showSnackbar(
                                    if (result.found.isEmpty()) "Чеков в почте не нашлось"
                                    else "Найдено чеков: ${result.found.size}"
                                )
                            }
                        }
                    },
                    onDisconnect = {
                        scope.launch {
                            runCatching { mailScanner.disconnect() }
                            container.settings.disconnectMail()
                            mailProgress = null
                            snackbar.showSnackbar("Почта отключена")
                        }
                    },
                    onManualLogin = { address ->
                        scope.launch {
                            val token = pendingMailToken
                            if (token.isBlank()) {
                                snackbar.showSnackbar("Сначала войдите в Яндекс")
                                return@launch
                            }
                            mailProgress = MailScanService.Progress(phase = MailScanService.Phase.SEARCHING)
                            val result = runCatching {
                                val count = mailScanner.connect(address, token)
                                container.settings.setMailToken(token)
                                container.settings.setMailLogin(address)
                                mailScanner.scan(days = 60) { state -> mailProgress = state }
                            }.getOrElse { error ->
                                MailScanService.Progress(
                                    phase = MailScanService.Phase.ERROR,
                                    error = mailErrorText(error)
                                )
                            }
                            mailProgress = result
                            container.settings.setMailLastScanAt(System.currentTimeMillis())
                        }
                    },
                    onOpenAppPasswords = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://id.yandex.ru/security/app-passwords")
                                )
                            )
                        }.onFailure {
                            scope.launch { snackbar.showSnackbar("Не нашлось браузера") }
                        }
                    },
                    onTest = { address, manualPassword ->
                        scope.launch {
                            // Пароль приложения важнее токена: он работает там,
                            // где OAuth-токен не принимается.
                            val token = when {
                                manualPassword.isNotBlank() -> manualPassword
                                else -> pendingMailToken.ifBlank { settings.mailToken }
                            }
                            if (token.isBlank()) {
                                snackbar.showSnackbar("Сначала войдите в Яндекс")
                                return@launch
                            }
                            mailProgress = MailScanService.Progress(phase = MailScanService.Phase.CONNECTING)
                            val outcome = mailScanner.testImap(address, token)
                            mailProgress = MailScanService.Progress(
                                phase = if (outcome.first) MailScanService.Phase.SEARCHING
                                        else MailScanService.Phase.ERROR,
                                error = if (outcome.first) null else outcome.second
                            )
                            snackbar.showSnackbar(outcome.second)
                        }
                    },
                    onImportSelected = { chosen ->
                        scope.launch {
                            var added = 0
                            var failed = 0
                            var duplicates = 0
                            chosen.forEach { item ->
                                val outcome = container.receipts.addManual(
                                    storeName = item.storeName,
                                    totalKopecks = item.totalKopecks,
                                    purchasedAt = item.purchasedAt,
                                    allowZeroTotal = true
                                )
                                when (outcome) {
                                    is ImportOutcome.Saved ->
                                        if (outcome.duplicate) duplicates++ else added++
                                    else -> failed++
                                }
                            }
                            container.settings.setMailLastScanAt(System.currentTimeMillis())
                            val parts = mutableListOf("добавлено: $added")
                            if (duplicates > 0) parts += "уже в истории: $duplicates"
                            if (failed > 0) parts += "ошибок: $failed"
                            snackbar.showSnackbar(parts.joinToString(", "))
                            // Список оставляем на экране: пользователь видит,
                            // что было найдено, даже если всё уже добавлено.
                            mailProgress = mailProgress?.copy(
                                phase = MailScanService.Phase.FINISHED
                            )
                        }
                    },
                    onImport = { found ->
                        scope.launch {
                            var added = 0
                            var failed = 0
                            found.forEach { item ->
                                val outcome = container.receipts.addManual(
                                    storeName = item.storeName,
                                    totalKopecks = item.totalKopecks,
                                    purchasedAt = item.purchasedAt,
                                    allowZeroTotal = true
                                )
                                if (outcome is ImportOutcome.Saved) added++ else failed++
                            }
                            mailProgress = null
                            snackbar.showSnackbar("Добавлено: $added, ошибок: $failed")
                        }
                    }
                )
            }

            composable("settings") {
                SettingsScreen(
                    settings = settings,
                    receiptCount = receipts.size,
                    versionName = BuildConfig.VERSION_NAME,
                    notificationListenerEnabled = listenerEnabled,
                    operationCount = operations.size,
                    onOpenMail = { navController.navigate("mail") },
                    onOpenNotificationSettings = { container.operations.openListenerSettings() },
                    onClearOperations = {
                        scope.launch {
                            container.operations.clearAll()
                            snackbar.showSnackbar("Операции из уведомлений удалены")
                        }
                    },
                    diskToken = settings.diskToken,
                    diskLastBackupAt = settings.diskLastBackupAt,
                    backupBusy = backupBusy,
                    yandexReady = container.auth.isConfigured,
                    onSignInYandex = {
                        scope.launch {
                            backupBusy = true
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(freshAuthUrl(container.auth.authorizationUrl())))
                                )
                            }.onFailure {
                                backupBusy = false
                                snackbar.showSnackbar("Не нашлось браузера для входа")
                                return@launch
                            }
                            // Яндекс вернёт управление сам и принесёт токен.
                            // Не ждём бесконечно: если Яндекс не вернулся за 3 минуты — сообщаем.
                            val token = container.auth.awaitToken()
                            if (token == null) {
                                backupBusy = false
                                snackbar.showSnackbar(
                                    "Вход не завершён: войдите заново или вставьте токен вручную"
                                )
                                return@launch
                            }
                            val ok = container.auth.checkToken(token)
                            backupBusy = false
                            if (ok) {
                                container.settings.setDiskToken(token)
                                val info = diskClient.check(token)
                                snackbar.showSnackbar(
                                    if (info is DiskResult.Ok) info.message else "Яндекс Диск подключён"
                                )
                            } else {
                                snackbar.showSnackbar("Токен не подошёл к Диску — попробуйте снова")
                            }
                        }
                    },
                    onConnectDisk = { token ->
                        scope.launch {
                            backupBusy = true
                            val ok = container.auth.checkToken(token)
                            backupBusy = false
                            if (ok) {
                                container.settings.setDiskToken(token)
                                val info = diskClient.check(token)
                                snackbar.showSnackbar(
                                    if (info is DiskResult.Ok) info.message else "Яндекс Диск подключён"
                                )
                            } else {
                                snackbar.showSnackbar(
                                    "Токен не подошёл: скопируйте его заново со страницы Яндекса"
                                )
                            }
                        }
                    },
                    onDisconnectDisk = {
                        scope.launch {
                            container.settings.setDiskToken("")
                            container.settings.setDiskLastBackupAt(0L)
                            snackbar.showSnackbar("Яндекс Диск отключён")
                        }
                    },
                    onBackupToDisk = {
                        scope.launch {
                            backupBusy = true
                            val payload = container.backup.export()
                            val result = diskClient.upload(settings.diskToken, payload)
                            backupBusy = false
                            if (result is DiskResult.Ok) {
                                container.settings.setDiskLastBackupAt(System.currentTimeMillis())
                                snackbar.showSnackbar(
                                    "Отправлено чеков: ${payload.receipts} (${payload.fileName})"
                                )
                            } else if (result is DiskResult.Failed) {
                                snackbar.showSnackbar(
                                    listOfNotNull(result.message, result.hint).joinToString(". ")
                                )
                            }
                        }
                    },
                    onRestoreFromDisk = {
                        scope.launch {
                            backupBusy = true
                            val latest = diskClient.latest(settings.diskToken)
                            if (latest == null) {
                                backupBusy = false
                                snackbar.showSnackbar("На Диске нет ни одной копии")
                                return@launch
                            }
                            val json = diskClient.download(settings.diskToken, latest.second)
                            backupBusy = false
                            if (json == null) {
                                snackbar.showSnackbar("Не удалось скачать ${latest.second}")
                                return@launch
                            }
                            when (val restored = container.backup.restore(json)) {
                                is RestoreResult.Ok -> snackbar.showSnackbar(
                                    "Добавлено чеков: ${restored.added}, уже были: ${restored.skipped}"
                                )

                                is RestoreResult.Failed -> snackbar.showSnackbar(restored.message)
                            }
                        }
                    },
                    onBack = { navController.popBackStack() },
                    onThemeMode = { mode ->
                        scope.launch { container.settings.setThemeMode(mode) }
                    },
                    onDynamicColor = { value ->
                        scope.launch { container.settings.setDynamicColor(value) }
                    },
                    onExport = {
                        mainViewModel.exportCsv { csv ->
                            csvContent = csv
                            exportLauncher.launch("чеки.csv")
                        }
                    },
                    onClearAll = {
                        scope.launch {
                            container.receipts.deleteAll()
                            snackbar.showSnackbar("Все чеки удалены")
                        }
                    }
                )
            }
        }
    }
}

/** Переключение вкладок без накопления стека. */
private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo("overview") { inclusive = false }
        launchSingleTop = true
    }
}

/** Понятный текст ошибки почты: пользователю не нужны классы исключений. */
private fun mailErrorText(error: Throwable): String {
    val raw = error.message.orEmpty()
    return when {
        raw.contains("AUTHENTICATIONFAILED", true) ||
            raw.contains("не принял вход", true) -> "Яндекс не принял вход. Попробуйте подключить заново."
        raw.contains("Socket", true) || raw.contains("timeout", true) ||
            raw.contains("UnknownHost", true) -> "Нет связи с почтой. Проверьте интернет."
        raw.contains("Связь с почтой прервалась", true) -> "Связь с почтой прервалась."
        raw.isNotBlank() -> raw
        else -> "Не удалось прочитать почту"
    }
}

/**
 * Ссылка входа с одноразовым параметром.
 *
 * Без этого Яндекс видит, что доступ уже выдан, и возвращает приложение
 * немедленно — со старым токеном, в котором нет новых прав. Случайный
 * параметр заставляет показать экран разрешения заново.
 */
private fun freshAuthUrl(url: String): String =
    if (url.contains('?')) "$url&nocache=${System.currentTimeMillis()}"
    else "$url?nocache=${System.currentTimeMillis()}"
