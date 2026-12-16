package com.trevisolli.agendawidget.data

import android.util.AtomicFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Leitura e gravação atômica e thread-safe de arquivos JSON: se o Android encerrar o processo no meio da escrita,
 * o arquivo anterior continua íntegro em vez de ficar truncado.
 * Em testes de JVM (onde AtomicFile devolve null), cai automaticamente para File normal.
 */
internal object AtomicJson {
    private val locks = ConcurrentHashMap<String, Any>()

    private fun lockFor(file: File): Any {
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return locks.computeIfAbsent(key) { Any() }
    }

    fun readText(file: File): String? = synchronized(lockFor(file)) {
        val atomic = AtomicFile(file)
        val bytes = try {
            atomic.readFully()
        } catch (_: java.io.FileNotFoundException) {
            return@synchronized null
        } catch (_: Exception) {
            null
        }
        if (bytes != null) return@synchronized String(bytes, Charsets.UTF_8)
        if (file.exists()) file.readText(Charsets.UTF_8) else null
    }

    fun writeText(file: File, content: String) = synchronized(lockFor(file)) {
        file.parentFile?.mkdirs()
        val data = content.toByteArray(Charsets.UTF_8)
        val atomic = AtomicFile(file)
        // Em testes de JVM (isReturnDefaultValues = true), startWrite() retorna null sem lançar exceção.
        // Em produção, IOException real NÃO deve cair em escrita não-atômica para não truncar o arquivo bom.
        val stream = atomic.startWrite()
        if (stream == null) {
            file.writeBytes(data)
            return@synchronized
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
