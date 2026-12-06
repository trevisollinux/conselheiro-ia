package com.trevisolli.agendawidget.data

import android.util.AtomicFile
import java.io.File

/**
 * Leitura e gravação atômica de arquivos JSON: se o Android encerrar o processo no meio da escrita,
 * o arquivo anterior continua íntegro em vez de ficar truncado.
 * Em testes de JVM (onde AtomicFile devolve null), cai automaticamente para File normal.
 */
internal object AtomicJson {
    fun readText(file: File): String? {
        val atomic = AtomicFile(file)
        val bytes = try {
            atomic.readFully()
        } catch (_: java.io.FileNotFoundException) {
            return null
        } catch (_: Exception) {
            null
        }
        if (bytes != null) return String(bytes, Charsets.UTF_8)
        return if (file.exists()) file.readText(Charsets.UTF_8) else null
    }

    fun writeText(file: File, content: String) {
        file.parentFile?.mkdirs()
        val data = content.toByteArray(Charsets.UTF_8)
        val atomic = AtomicFile(file)
        val stream = runCatching { atomic.startWrite() }.getOrNull()
        if (stream == null) {
            file.writeBytes(data)
            return
        }
        try {
            stream.write(data)
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }
}
