package com.trevisolli.agendawidget.smart

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trevisolli.agendawidget.MainActivity
import com.trevisolli.agendawidget.R
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Áudios que a IA não conseguiu ouvir na hora: ficam guardados e são processados quando ela voltar. */
object VoiceQueue {
    private const val CHANNEL = "voice"

    private fun dir(context: Context) = File(context.filesDir, "voice_pending").apply { mkdirs() }

    internal fun extensionFor(mime: String): String = when (mime.lowercase()) {
        "audio/mp4", "audio/m4a" -> "m4a"
        "audio/mp3", "audio/mpeg" -> "mp3"
        "audio/wav", "audio/x-wav" -> "wav"
        "audio/ogg", "audio/opus" -> "ogg"
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/aiff", "audio/x-aiff" -> "aiff"
        else -> "aac"
    }

    internal fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mp3"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "aiff" -> "audio/aiff"
        else -> "audio/aac"
    }

    /** [meeting]: gravação de conversa (vira resumo), não um comando. */
    fun add(context: Context, audio: ByteArray, mime: String, meeting: Boolean = false, now: Boolean = false) {
        val ext = extensionFor(mime)
        File(dir(context), (if (meeting) "m_" else "") + "${System.currentTimeMillis()}.$ext").writeBytes(audio)
        schedule(context, now = now)
    }

    /** Move/copia um arquivo já gravado (ex.: reunião) para a fila durável sem ler tudo na UI thread. */
    fun enqueueFile(context: Context, source: File, mime: String, meeting: Boolean = true, now: Boolean = true) {
        val ext = extensionFor(mime)
        val target = File(dir(context), (if (meeting) "m_" else "") + "${System.currentTimeMillis()}.$ext")
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
        schedule(context, now = now)
    }

    fun pending(context: Context): List<File> = dir(context).listFiles()?.sortedBy { it.name }.orEmpty()

    /** [now]: tenta já (botão "Tentar agora" ou reunião recém-terminada); senão espera 1 min ou o fim da pausa por limite. */
    fun schedule(context: Context, now: Boolean = false) {
        val paused = AiClient.pausedUntil(com.trevisolli.agendawidget.data.Settings(context).effectiveModel) - System.currentTimeMillis()
        val wait = if (now) 0L else maxOf(60_000L, paused)
        // Linear de 2 em 2 min: sobrecarga (503) costuma passar em minutos, não em horas.
        val request = OneTimeWorkRequestBuilder<VoiceQueueWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(wait, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 2, TimeUnit.MINUTES)
            .build()
        // KEEP no agendamento periódico evita cancelar um VoiceQueueWorker que já está processando o arquivo.
        val policy = if (now) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork("voice-queue", policy, request)
    }

    fun notify(context: Context, text: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Áudios anotados", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 7, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("🎤 Áudio anotado")
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(System.currentTimeMillis().toInt(), n) }
    }
}

class VoiceQueueWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private fun isPermanentHttpError(e: IOException): Boolean {
        val m = e.message.orEmpty()
        return m.startsWith("HTTP 400") || m.startsWith("HTTP 404") || m.startsWith("HTTP 413") || m.startsWith("HTTP 415")
    }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        for (file in VoiceQueue.pending(ctx)) {
            val mime = VoiceQueue.mimeFor(file.extension)
            val isMeeting = file.name.startsWith("m_")
            try {
                val answer = if (isMeeting) {
                    Assistant.summarizeMeeting(ctx, file.readBytes(), mime)
                } else {
                    Assistant.hear(ctx, file.readBytes(), mime)
                }
                file.delete()
                if (isMeeting) {
                    Notify.post(ctx, "meeting_done", "Resumos de conversas", 94, "📝 Resumo da conversa", answer.text, answer.actions)
                } else {
                    VoiceQueue.notify(ctx, answer.text)
                }
            } catch (e: IOException) {
                if (isPermanentHttpError(e)) {
                    FailLog.add(ctx, "Áudio guardado", e)
                    file.delete()
                    VoiceQueue.notify(ctx, "Não consegui processar um áudio guardado (${AiClient.friendly(e)}).")
                    continue
                }
                // IA ainda fora: tenta mais tarde (2, 4, 6… min; o refresh de 30 min também reagenda).
                return if (runAttemptCount < 20) Result.retry() else Result.failure()
            } catch (e: Exception) {
                FailLog.add(ctx, "Áudio guardado", e)
                file.delete()
                VoiceQueue.notify(ctx, "Não consegui entender um áudio guardado: ${e.message?.take(80)}")
            }
        }
        return Result.success()
    }
}
