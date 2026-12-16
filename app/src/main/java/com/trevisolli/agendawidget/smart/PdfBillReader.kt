package com.trevisolli.agendawidget.smart

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.File
import java.util.EnumMap
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Lê boletos em PDF ou imagem no próprio aparelho:
 * - PdfRenderer renderiza até 3 páginas em boa nitidez;
 * - ZXing decodifica o QR Code Pix (mesmo quando é pequeno num canto da folha A4, sem chave escrita);
 * - ML Kit OCR lê a linha digitável, beneficiário, valor e vencimento.
 */
internal object PdfBillReader {
    private const val MAX_PAGES = 3
    private const val TARGET_LONG_SIDE = 1900
    private const val MAX_PIXELS = 3_000_000
    const val MAX_PDF_BYTES = 8 * 1024 * 1024L

    data class Extracted(
        val text: String,
        val pixPayloads: List<String>,
    ) {
        /** Texto enriquecido com os códigos Pix lidos dos QR Codes, pronto para passar em [Bills.find]. */
        fun combinedForScan(): String = buildString {
            if (text.isNotBlank()) appendLine(text)
            pixPayloads.forEach { appendLine("Pix copia e cola: $it") }
        }.trim()
    }

    /** Extrai texto + QR Codes Pix de uma imagem (print ou foto de boleto). */
    fun extractFromBitmap(bitmap: Bitmap, preReadOcr: String? = null): Extracted {
        val longest = maxOf(bitmap.width, bitmap.height)
        val work = if (longest > TARGET_LONG_SIDE) {
            val scale = TARGET_LONG_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else bitmap
        return try {
            val qrs = decodePixQrCodes(work)
            val ocr = preReadOcr ?: run {
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    ocrBlocking(recognizer, work).first
                } finally {
                    recognizer.close()
                }
            }
            Extracted(ocr, qrs)
        } finally {
            if (work !== bitmap) work.recycle()
        }
    }

    /** Extrai texto + QR Codes Pix de um PDF aberto via ContentResolver (ex.: WhatsApp → Compartilhar). */
    fun extractFromUri(context: Context, uri: Uri): Extracted? {
        val temp = File(context.cacheDir, "pdf-${UUID.randomUUID()}.pdf")
        return try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out -> copyBounded(input, out, MAX_PDF_BYTES) }
            } ?: return null
            if (!copied || temp.length() < 64) return null
            extractFromFile(temp)
        } finally {
            temp.delete()
        }
    }

    /** Extrai texto + QR Codes Pix de um anexo PDF em memória (ex.: e-mail IMAP). */
    fun extractFromBytes(context: Context, pdfBytes: ByteArray): Extracted? {
        if (pdfBytes.size < 64 || pdfBytes.size > MAX_PDF_BYTES) return null
        val temp = File(context.cacheDir, "mail-pdf-${UUID.randomUUID()}.pdf")
        return try {
            temp.writeBytes(pdfBytes)
            extractFromFile(temp)
        } finally {
            temp.delete()
        }
    }

    private fun extractFromFile(file: File): Extracted? = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val pages = minOf(renderer.pageCount, MAX_PAGES)
                if (pages <= 0) return null
                val texts = ArrayList<String>(pages)
                val qrs = LinkedHashSet<String>()
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                try {
                    for (i in 0 until pages) {
                        renderer.openPage(i).use { page ->
                            val longest = maxOf(page.width, page.height).coerceAtLeast(1)
                            var scale = (TARGET_LONG_SIDE.toFloat() / longest).coerceIn(0.1f, 3.5f)
                            val rawPixels = page.width * scale * page.height * scale
                            if (rawPixels > MAX_PIXELS) {
                                scale *= kotlin.math.sqrt(MAX_PIXELS.toFloat() / rawPixels)
                            }
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            var ocrDone = false
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                qrs += decodePixQrCodes(bitmap)
                                val (pageText, completed) = ocrBlocking(recognizer, bitmap)
                                ocrDone = completed
                                if (pageText.isNotBlank()) texts += pageText
                            } finally {
                                // Se o OCR deu timeout, deixa o GC reciclar para evitar acesso concorrente no ML Kit.
                                if (ocrDone) bitmap.recycle()
                            }
                        }
                    }
                } finally {
                    recognizer.close()
                }
                Extracted(texts.joinToString("\n"), qrs.toList())
            }
        }
    }.getOrNull()

    /**
     * Procura QR Codes Pix na imagem inteira e em recortes sobrepostos (quadrantes, rodapé e cantos),
     * porque em boletos A4 o QR Code costuma ocupar menos de 15% da folha.
     */
    fun decodePixQrCodes(bitmap: Bitmap): List<String> {
        val found = LinkedHashSet<String>()
        fun checkRegion(x: Int, y: Int, w: Int, h: Int) {
            if (w < 64 || h < 64) return
            decodeSingleQr(bitmap, x, y, w, h)?.let { text ->
                val parsed = BillDetails.parsePixEmv(text)
                if (parsed != null) found += parsed.payload
            }
        }

        val bw = bitmap.width
        val bh = bitmap.height
        // 1) Página inteira
        checkRegion(0, 0, bw, bh)
        if (found.isNotEmpty()) return found.toList()

        // 2) Metades superior, central e inferior (muito comum no rodapé do boleto híbrido)
        checkRegion(0, bh / 2, bw, bh - bh / 2)
        checkRegion(0, bh / 3, bw, bh / 2)
        checkRegion(0, 0, bw, bh / 2)
        if (found.isNotEmpty()) return found.toList()

        // 3) Grade 3x3 com sobreposição de 25% para pegar QRs pequenos nos cantos da folha A4
        val cols = 3
        val rows = 3
        val tileW = (bw * 0.48f).toInt().coerceAtMost(bw)
        val tileH = (bh * 0.45f).toInt().coerceAtMost(bh)
        for (r in 0 until rows) {
            val y = ((bh - tileH) * r / (rows - 1)).coerceIn(0, bh - tileH)
            for (c in 0 until cols) {
                val x = ((bw - tileW) * c / (cols - 1)).coerceIn(0, bw - tileW)
                checkRegion(x, y, tileW, tileH)
                if (found.isNotEmpty()) return found.toList()
            }
        }
        return found.toList()
    }

    private fun decodeSingleQr(bitmap: Bitmap, left: Int, top: Int, width: Int, height: Int): String? {
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, left, top, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.TRY_HARDER, true)
            put(DecodeHintType.CHARACTER_SET, "UTF-8")
        }
        val reader = QRCodeReader()
        for (binarizer in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            runCatching { return reader.decode(BinaryBitmap(binarizer), hints).text }
            reader.reset()
        }
        return null
    }

    private fun ocrBlocking(recognizer: com.google.mlkit.vision.text.TextRecognizer, bitmap: Bitmap): Pair<String, Boolean> =
        try {
            Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 18, TimeUnit.SECONDS).text to true
        } catch (_: java.util.concurrent.TimeoutException) {
            "" to false
        } catch (_: Exception) {
            "" to true
        }

    private fun copyBounded(input: java.io.InputStream, output: java.io.OutputStream, maxBytes: Long): Boolean {
        val buf = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return true
            total += n
            if (total > maxBytes) return false
            output.write(buf, 0, n)
        }
    }
}
