package ru.bereza.chekovod.receipt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Диагностический журнал разбора для отладки: сохраняет распознанный текст
 * рядом с исходным файлом, чтобы можно было поправить парсер на реальных чеках.
 * В релизной сборке ничего не пишет.
 */
object ReceiptTrace {

    private val debug: Boolean
        get() = ru.bereza.chekovod.BuildConfig.DEBUG

    suspend fun write(tag: String, file: File, text: String, result: Any?) {
        if (!debug) return
        withContext(Dispatchers.IO) {
            runCatching {
                val target = File(file.absoluteFile.parentFile, file.nameWithoutExtension + "." + tag + ".txt")
                target.writeText(
                    buildString {
                        appendLine("FILE: " + file.absolutePath)
                        appendLine("RESULT: " + result)
                        appendLine("----------------------------------------")
                        appendLine(text)
                    }
                )
            }
        }
    }

    suspend fun write(tag: String, file: File, text: String) {
        write(tag, file, text, null)
    }
}
