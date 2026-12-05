package ru.bereza.chekovod.backup

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Снимок базы для переноса на другой телефон. */
data class BackupPayload(
    val fileName: String,
    val json: String,
    val receipts: Int,
    val items: Int
)

/** Результат работы с Яндекс Диском. */
sealed interface DiskResult {
    data class Ok(val message: String) : DiskResult
    data class Failed(val message: String, val hint: String? = null) : DiskResult
}

/**
 * Яндекс Диск: кладём резервную копию в папку приложения и читаем оттуда же.
 *
 * Работает по REST API Диска. Токен вводит сам пользователь в настройках —
 * так приложению не нужен свой OAuth-клиент и не нужен доступ ко всему
 * диску: только к папке `app:/`.
 */
class YandexDiskClient(private val context: Context) {

    private val api = "https://cloud-api.yandex.net/v1/disk"

    /** Проверка токена и свободного места. */
    suspend fun check(token: String): DiskResult = withContext(Dispatchers.IO) {
        runCatching {
            val connection = open("$api?fields=total_space,used_space,user.login", token)
            val code = connection.responseCode
            if (code == 401 || code == 403) {
                connection.disconnect()
                return@withContext DiskResult.Failed(
                    "Токен не подошёл",
                    "Скопируйте токен заново: он должен быть выдан приложению с доступом к Диску"
                )
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            connection.disconnect()
            val json = JSONObject(text)
            val login = json.optJSONObject("user")?.optString("login").orEmpty()
            val freeGb = (json.optLong("total_space") - json.optLong("used_space")) / 1_073_741_824.0
            DiskResult.Ok(
                if (login.isBlank()) {
                    "Диск доступен, свободно %.1f ГБ".format(freeGb)
                } else {
                    "Диск «$login» доступен, свободно %.1f ГБ".format(freeGb)
                }
            )
        }.getOrElse { error ->
            DiskResult.Failed(networkMessage(error), "Проверьте интернет и повторите")
        }
    }

    /** Кладёт файл копии в `app:/` — папку приложения на Диске. */
    suspend fun upload(token: String, backup: BackupPayload): DiskResult = withContext(Dispatchers.IO) {
        runCatching {
            val path = URLEncoder.encode("app:/${backup.fileName}", "UTF-8")
            ensureAppFolder(token)
            // 1. Ссылка на загрузку.
            val linkConnection = open("$api/resources/upload?path=$path&overwrite=true", token)
            val linkCode = linkConnection.responseCode
            val linkText = (if (linkCode in 200..299) {
                linkConnection.inputStream
            } else {
                linkConnection.errorStream
            })?.bufferedReader()?.use { it.readText() }.orEmpty()
            linkConnection.disconnect()
            if (linkCode !in 200..299) {
                return@withContext DiskResult.Failed(
                    "Диск не принял файл (код $linkCode)",
                    linkErrorMessage(linkText)
                )
            }
            val href = JSONObject(linkText).optString("href")
            if (href.isBlank()) {
                return@withContext DiskResult.Failed("Диск не вернул адрес загрузки", null)
            }

            // 2. Собственно загрузка.
            val put = URL(href).openConnection() as HttpURLConnection
            put.requestMethod = "PUT"
            put.doOutput = true
            put.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            put.connectTimeout = 30_000
            put.readTimeout = 60_000
            put.outputStream.use { out: OutputStream ->
                out.write(backup.json.toByteArray(Charsets.UTF_8))
            }
            val putCode = put.responseCode
            put.disconnect()
            if (putCode !in 200..299) {
                return@withContext DiskResult.Failed("Диск не сохранил файл (код $putCode)", null)
            }
            DiskResult.Ok("Сохранено на Диск: ${backup.fileName}")
        }.getOrElse { error ->
            DiskResult.Failed(networkMessage(error), "Проверьте интернет и повторите")
        }
    }

    /** Последняя копия в папке приложения. */
    suspend fun latest(token: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching {
            ensureAppFolder(token)
            val connection = open(
                "$api/resources/files?path=" + URLEncoder.encode("app:/", "UTF-8") +
                    "&limit=20&fields=_embedded.items.name,_embedded.items.modified",
                token
            )
            val code = connection.responseCode
            if (code !in 200..299) {
                connection.disconnect()
                return@withContext null
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            connection.disconnect()
            val items = JSONObject(text)
                .optJSONObject("_embedded")
                ?.optJSONArray("items") ?: JSONArray()
            var best: Pair<String, String>? = null
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val name = item.optString("name")
                if (!name.endsWith(".json")) continue
                val date = item.optString("modified").take(16)
                if (best == null || date > best.first) best = date to name
            }
            best
        }.getOrNull()
    }

    suspend fun download(token: String, fileName: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val path = URLEncoder.encode("app:/$fileName", "UTF-8")
            val linkConnection = open("$api/resources/download?path=$path", token)
            val code = linkConnection.responseCode
            if (code !in 200..299) {
                linkConnection.disconnect()
                return@withContext null
            }
            val text = linkConnection.inputStream.bufferedReader().use { it.readText() }
            linkConnection.disconnect()
            val href = JSONObject(text).optString("href")
            if (href.isBlank()) return@withContext null
            val file = URL(href).openConnection() as HttpURLConnection
            file.connectTimeout = 30_000
            file.readTimeout = 60_000
            val body = if (file.responseCode in 200..299) {
                file.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            file.disconnect()
            body
        }.getOrNull()
    }

    /** `app:/` создаётся сам при первой записи; ошибка «уже есть» нас не интересует. */
    private fun ensureAppFolder(token: String) {
        runCatching {
            val connection = open(
                "$api/resources?path=" + URLEncoder.encode("app:/", "UTF-8"),
                token,
                method = "PUT"
            )
            connection.responseCode
            connection.disconnect()
        }
    }

    private fun open(url: String, token: String, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Authorization", "OAuth $token")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 20_000
            readTimeout = 40_000
        }

    private fun linkErrorMessage(body: String): String? = runCatching {
        JSONObject(body).optString("description").takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun networkMessage(error: Throwable): String {
        Log.w("ChekovodBackup", "disk error: ${error.message}")
        return "Не удалось связаться с Яндекс Диском: ${error.message ?: "нет сети"}"
    }
}
