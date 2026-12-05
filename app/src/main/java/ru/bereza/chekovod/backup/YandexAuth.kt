package ru.bereza.chekovod.backup

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.resume

/**
 * Вход в Яндекс для доступа к Диску.
 *
 * В кабинете Яндекс OAuth зарегистрирован адрес возврата `chekovod://oauth`,
 * поэтому вход идёт без копирования токена:
 *
 * 1. Открываем браузер на `oauth.yandex.ru/authorize` с `response_type=token`.
 * 2. Пользователь разрешает доступ к Диску.
 * 3. Яндекс сам возвращает управление приложению по `chekovod://oauth`
 *    вместе с токеном во фрагменте ссылки.
 * 4. Токен достаём из ссылки и сразу проверяем у Диска.
 */
class YandexAuth {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(40, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    /** Ожидающий возврат из браузера. */
    private var pending: ((Uri) -> Unit)? = null

    val isConfigured: Boolean
        get() = YandexAuthConfig.CLIENT_ID.isNotBlank()

    /** Ссылка на страницу входа. Возврат — по схеме приложения. */
    fun authorizationUrl(): String = Uri.parse("https://oauth.yandex.ru/authorize").buildUpon()
        .appendQueryParameter("response_type", "token")
        .appendQueryParameter("client_id", YandexAuthConfig.CLIENT_ID)
        .appendQueryParameter("redirect_uri", YandexAuthConfig.REDIRECT_URI)
        .appendQueryParameter("scope", YandexAuthConfig.SCOPE)
        .build()
        .toString()

    /** Приложение поймало возврат — отдаём ссылку ожидающему входу. */
    fun deliver(uri: Uri): Boolean {
        val handler = pending ?: return false
        pending = null
        handler(uri)
        return true
    }

    /** Ждёт возврат из браузера и достаёт токен из ссылки. */
    suspend fun awaitToken(timeoutMillis: Long = 3 * 60_000L): String? {
        val uri = withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine<Uri> { continuation ->
                pending = { result -> continuation.resume(result) }
                continuation.invokeOnCancellation { pending = null }
            }
        } ?: return null
        return tokenFrom(uri)
    }

    /**
     * Токен из ссылки возврата. По спецификации OAuth он во фрагменте
     * (`#access_token=…`), но встречается и в параметрах (`?access_token=…`),
     * поэтому смотрим оба места.
     */
    fun tokenFrom(uri: Uri): String? {
        val raw = accessTokenRaw(uri) ?: return null
        Log.i(TAG, "token from link: length=${raw.length}, head=${raw.take(8)}")
        return if (looksLikeToken(raw)) raw else null
    }

    /** Что пришло в ссылке вместо токена — для понятного сообщения. */
    fun errorFrom(uri: Uri): String? {
        val params = uri.fragment.orEmpty()
            .split('&')
            .map { it.split('=', limit = 2) }
            .filter { it.size == 2 }
            .associate { it[0] to it[1] }
        val error = uri.getQueryParameter("error") ?: params["error"]
        val description = uri.getQueryParameter("error_description") ?: params["error_description"]
        if (error == null) return null
        return if (description.isNullOrBlank()) error else "$error: $description"
    }

    private fun accessTokenRaw(uri: Uri): String? {
        uri.getQueryParameter("access_token")?.takeIf { it.isNotBlank() }?.let { return it }
        return uri.fragment.orEmpty()
            .split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it.size == 2 && it[0] == "access_token" }
            ?.get(1)
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * Настоящий токен Яндекса начинается на `y0__`, `y1__` или `y2__`.
     *
     * Длина бывает разной: короткие токены (около 60 символов) встречаются
     * и они рабочие. Поэтому проверяем префикс, а не длину — иначе
     * нормальный токен отсекается как «отсутствующий».
     */
    private fun looksLikeToken(value: String): Boolean =
        value.length >= 40 && TOKEN_PREFIXES.any { value.startsWith(it) }

    /** Проверяет токен у Диска. */
    suspend fun checkToken(token: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://cloud-api.yandex.net/v1/disk?fields=user.login")
                .header("Authorization", "OAuth $token")
                .header("Accept", "application/json")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) Log.w(TAG, "token check failed: ${response.code}")
                response.isSuccessful
            }
        }.getOrDefault(false)
    }

    /**
     * Адрес ящика по токену. Нужен для входа в почту: пользователь
     * не должен вручную вводить, какой у него логин.
     */
    suspend fun loginFromToken(token: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://login.yandex.ru/info?format=json")
                .header("Authorization", "OAuth $token")
                .header("Accept", "application/json")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "login info failed: ${response.code}")
                    return@use ""
                }
                val body = response.body?.string().orEmpty()
                // Ответ содержит поле "default_email" — это адрес основного ящика.
                Regex("\"default_email\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1).orEmpty()
            }
        }.getOrDefault("")
    }

    private companion object {
        const val TAG = "ChekovodAuth"
        val TOKEN_PREFIXES = listOf("y0__", "y1__", "y2__")
    }
}
