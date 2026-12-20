package com.trevisolli.agendawidget.smart

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Avisos/lembretes do Bullet Journal via WorkManager (disparam mesmo com o app fechado). */
object BulletAlarm {
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

    private fun workName(id: String) = "bullet-rem-$id"

    fun schedule(context: Context, entry: BulletJournal.Entry) {
        val date = entry.date ?: return
        val time = entry.reminderTime ?: return
        if (entry.isClosed) {
            cancel(context, entry.id)
            return
        }
        val now = LocalDateTime.now()
        val target = LocalDateTime.of(date, time)
        val delayMs = Duration.between(now, target).toMillis()
        if (delayMs < -120_000L) return
        val safeDelay = delayMs.coerceAtLeast(1_000L)
        val req = OneTimeWorkRequestBuilder<BulletReminderWorker>()
            .setInitialDelay(safeDelay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("id" to entry.id))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(entry.id), ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
    }

    fun rescheduleAll(context: Context) {
        val now = LocalDateTime.now()
        BulletJournal.all(context).forEach { entry ->
            val d = entry.date
            val t = entry.reminderTime
            if (!entry.isClosed && d != null && t != null && LocalDateTime.of(d, t).isAfter(now.minusMinutes(2))) {
                schedule(context, entry)
            }
        }
    }

    internal fun notificationId(entryId: String): Int = ("bullet:$entryId").hashCode()

    internal fun formatTitle(entry: BulletJournal.Entry): String =
        if (entry.priority) "⏰ * ${entry.text.take(60)}" else "⏰ ${entry.text.take(60)}"

    internal fun formatBody(entry: BulletJournal.Entry): String {
        val timeStr = entry.reminderTime?.format(HHMM)?.let { " · $it" }.orEmpty()
        return "Aviso do Caderno (${entry.symbol.label})$timeStr"
    }
}

class BulletReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.failure()
        val ctx = applicationContext
        val entry = BulletJournal.all(ctx).firstOrNull { it.id == id } ?: return Result.success()
        if (entry.isClosed) return Result.success()
        val actions = listOf(
            QuickAction(QuickAction.BULLET_DONE, "× Feito", entry.id),
            QuickAction(QuickAction.BULLET_SNOOZE, "⏰ +1h", entry.id),
        )
        Notify.post(
            ctx,
            "bullet_reminders",
            "Avisos do Caderno",
            BulletAlarm.notificationId(entry.id),
            BulletAlarm.formatTitle(entry),
            BulletAlarm.formatBody(entry),
            actions,
        )
        return Result.success()
    }
}
