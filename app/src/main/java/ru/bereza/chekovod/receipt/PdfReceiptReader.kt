package ru.bereza.chekovod.receipt

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Чтение PDF-чека: сначала текстовый слой (он есть в 9 из 10 банковских PDF),
 * при плохом результате — рендер страницы в картинку для QR-кода и OCR.
 */
class PdfReceiptReader(private val context: Context) {

    init {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    }

    open fun open(file: File): PDDocument = PDDocument.load(
        file,
        MemoryUsageSetting.setupTempFileOnly()
    )

    /** Текст первых страниц. Пустая строка — если PDF состоит из картинок. */
    suspend fun text(file: File, maxPages: Int = 3): String = withContext(Dispatchers.IO) {
        runCatching {
            open(file).use { document ->
                val stripper = PDFTextStripper().apply {
                    startPage = 1
                    endPage = minOf(maxPages, document.numberOfPages.coerceAtLeast(1))
                    sortByPosition = true
                }
                stripper.getText(document)
            }
        }.getOrDefault("")
    }

    /** Страницы в виде изображений: для QR-кода и OCR. */
    suspend fun render(file: File, maxPages: Int = 2, dpi: Float = 200f): List<Bitmap> =
        withContext(Dispatchers.IO) {
            runCatching {
                open(file).use { document ->
                    val renderer = PDFRenderer(document)
                    val pages = minOf(maxPages, document.numberOfPages)
                    (0 until pages).mapNotNull { index ->
                        runCatching { renderer.renderImageWithDPI(index, dpi) }.getOrNull()
                    }
                }
            }.getOrDefault(emptyList())
        }
}
