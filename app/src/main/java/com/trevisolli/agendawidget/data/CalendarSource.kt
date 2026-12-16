package com.trevisolli.agendawidget.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Lê os eventos sincronizados no aparelho (Google, vivo etc.). Não precisa de login. */
object CalendarSource {
    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun fetch(context: Context, days: Int): List<AgendaItem> {
        if (!hasPermission(context)) return emptyList()
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        // Começa ontem para pegar eventos de dia inteiro (gravados em UTC) e eventos em andamento.
        val begin = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(days.toLong() + 1).atStartOfDay(zone).toInstant().toEpochMilli()

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.RRULE,
            CalendarContract.Instances.ORIGINAL_ID,
            CalendarContract.Instances.ORGANIZER,
            CalendarContract.Instances.OWNER_ACCOUNT,
            CalendarContract.Instances.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Instances.DESCRIPTION,
        )
        val items = mutableListOf<AgendaItem>()
        val selection = "${CalendarContract.Instances.VISIBLE} = 1" +
            " AND (${CalendarContract.Instances.STATUS} IS NULL OR ${CalendarContract.Instances.STATUS} != ${CalendarContract.Events.STATUS_CANCELED})" +
            " AND (${CalendarContract.Instances.SELF_ATTENDEE_STATUS} IS NULL OR ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED})"
        context.contentResolver.query(
            uri,
            projection,
            selection,
            null,
            "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val eventId = c.getLong(0)
                val title = c.getString(1)?.takeIf { it.isNotBlank() } ?: "(sem título)"
                val evBegin = c.getLong(2)
                val evEnd = c.getLong(3)
                val allDay = c.getInt(4) == 1
                val color = c.getInt(5)
                val openUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId).toString()
                // Só move evento simples, de agenda editável e criado por você (convite de outra pessoa não).
                val recurring = !c.getString(6).isNullOrBlank() || !c.isNull(7)
                val organizer = c.getString(8).orEmpty()
                val mine = organizer.isBlank() || organizer.equals(c.getString(9).orEmpty(), ignoreCase = true)
                val editable = c.getInt(10) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                val moveKey = if (!recurring && mine && editable) "E:$eventId" else null
                val description = c.getString(11)
                    ?.replace(HTML_TAG, " ")
                    ?.replace(WS, " ")
                    ?.trim()
                    ?.take(160)
                    ?.ifBlank { null }

                if (allDay) {
                    // Eventos de dia inteiro vêm em meia-noite UTC; o fim é exclusivo.
                    val startDate = Instant.ofEpochMilli(evBegin).atZone(ZoneOffset.UTC).toLocalDate()
                    val endDate = Instant.ofEpochMilli(evEnd).atZone(ZoneOffset.UTC).toLocalDate()
                    if (!endDate.isAfter(today) || startDate.isAfter(today.plusDays(days.toLong()))) continue
                    // Evento de vários dias que começou antes de hoje continua aparecendo em Hoje/Semana/Mês.
                    val effectiveStart = if (startDate.isBefore(today)) today else startDate
                    val multiDayEnd = if (endDate.isAfter(effectiveStart.plusDays(1))) {
                        endDate.atStartOfDay(zone).toInstant().toEpochMilli()
                    } else null
                    items += AgendaItem(
                        title = title,
                        source = Source.CALENDAR,
                        startMillis = effectiveStart.atStartOfDay(zone).toInstant().toEpochMilli(),
                        endMillis = multiDayEnd,
                        dateOnly = true,
                        overdue = false,
                        color = color,
                        openUri = openUri,
                        moveKey = moveKey,
                        description = description,
                    )
                } else {
                    if (evEnd <= now) continue
                    items += AgendaItem(
                        title = title,
                        source = Source.CALENDAR,
                        startMillis = evBegin,
                        endMillis = evEnd,
                        dateOnly = false,
                        overdue = false,
                        color = color,
                        openUri = openUri,
                        moveKey = moveKey,
                        description = description,
                    )
                }
            }
        }
        // O mesmo evento pode vir de duas agendas (ex.: vivo + Google): mantém um só.
        return items.distinctBy { Triple(it.title.trim().lowercase(), it.startMillis, it.endMillis) }
    }

    private val HTML_TAG = Regex("<[^>]+>")
    private val WS = Regex("\\s+")
}
