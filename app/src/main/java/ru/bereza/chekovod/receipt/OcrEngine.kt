package ru.bereza.chekovod.receipt

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Распознавание текста на устройстве (Tesseract, русский + английский).
 * Тот же движок, что и в импорте скриншотов, — модели уже лежат в assets.
 */
class OcrEngine(private val context: Context) {

    private var api: TessBaseAPI? = null

    suspend fun recognize(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val engine = ensure() ?: return@withContext ""
        synchronized(this@OcrEngine) {
            runCatching {
                engine.setImage(bitmap)
                // Разреженный текст чека читается лучше цельным блоком.
                engine.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
                engine.utF8Text.orEmpty()
            }.getOrDefault("")
        }
    }

    @Synchronized
    private fun ensure(): TessBaseAPI? {
        api?.let { return it }
        val created = runCatching {
            val dataDir = File(context.filesDir, "tessdata").apply { mkdirs() }
            copyTrainedData(dataDir)
            val engine = TessBaseAPI()
            engine.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            if (!engine.init(context.filesDir.absolutePath, "rus+eng")) {
                engine.recycle()
                null
            } else {
                engine
            }
        }.getOrNull()
        api = created
        return created
    }

    private fun copyTrainedData(target: File) {
        val assets = context.assets
        assets.list("tessdata").orEmpty().forEach { name ->
            val out = File(target, name)
            if (out.exists() && out.length() > 0) return@forEach
            runCatching {
                assets.open("tessdata/$name").use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
            }
        }
    }

    @Synchronized
    fun close() {
        runCatching { api?.recycle() }
        api = null
    }
}
