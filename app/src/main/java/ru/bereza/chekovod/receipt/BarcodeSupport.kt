package ru.bereza.chekovod.receipt

import android.graphics.Bitmap
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Поиск QR-кода на изображении: в чеке он содержит ФН, ФД, ФП и сумму —
 * самый надёжный источник данных, даже если текст распознан с ошибками.
 */
object BarcodeSupport {

    private val client by lazy { BarcodeScanning.getClient() }

    suspend fun scan(bitmap: Bitmap): List<Barcode> = suspendCancellableCoroutine { continuation ->
        val image = InputImage.fromBitmap(bitmap, 0)
        client.process(image)
            .addOnSuccessListener { codes -> continuation.resume(codes) }
            .addOnFailureListener { continuation.resume(emptyList()) }
    }

    /** Фискальные признаки из QR-кода чека. */
    suspend fun fiscal(bitmap: Bitmap): FiscalData? {
        val values = scan(bitmap).mapNotNull { it.rawValue }
        values.forEach { raw ->
            Fiscal.fromQr(raw)?.let { return it }
        }
        return null
    }

    /** Любой QR-код как текст (например, ссылка на страницу ОФД). */
    suspend fun qrText(bitmap: Bitmap): String? =
        scan(bitmap).firstOrNull { it.valueType == Barcode.TYPE_URL || it.format == Barcode.FORMAT_QR_CODE }
            ?.rawValue
}
