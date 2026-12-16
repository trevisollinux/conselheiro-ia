package com.trevisolli.agendawidget.smart

import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Source
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Horários livres na agenda (8h–20h), para "quando tenho uma tarde livre?" e "marca no primeiro horário livre". */
object Slots {
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    private val dayFmt = DateTimeFormatter.ofPattern("dd/MM")

    /** Intervalos livres (>= 30 min) dentro da janela [startLimit, endLimit] de um dia, tratando eventos multidia e meia-noite. */
    fun freeRangesForDay(
        items: List<AgendaItem>,
        day: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        startLimit: LocalTime = LocalTime.of(8, 0),
        endLimit: LocalTime = LocalTime.of(20, 0),
    ): List<Pair<LocalTime, LocalTime>> {
        if (!endLimit.isAfter(startLimit)) return emptyList()
        val winStart = day.atTime(startLimit).atZone(zone).toInstant()
        val winEnd = day.atTime(endLimit).atZone(zone).toInstant()
        if (!winEnd.isAfter(winStart)) return emptyList()

        val busy = items.asSequence()
            .filter { it.source == Source.CALENDAR && !it.dateOnly }
            .mapNotNull { e ->
                val eStart = Instant.ofEpochMilli(e.startMillis)
                val rawEnd = e.endMillis ?: (e.startMillis + 3_600_000L)
                val eEnd = Instant.ofEpochMilli(rawEnd.coerceAtLeast(e.startMillis))
                if (!eEnd.isAfter(winStart) || !eStart.isBefore(winEnd)) return@mapNotNull null
                val clampedStart = if (eStart.isBefore(winStart)) winStart else eStart
                val clampedEnd = if (eEnd.isAfter(winEnd)) winEnd else eEnd
                clampedStart to clampedEnd
            }
            .sortedBy { it.first }
            .toList()

        val free = mutableListOf<Pair<LocalTime, LocalTime>>()
        var cursor = winStart
        for ((s, e) in busy) {
            if (s.isAfter(cursor) && Duration.between(cursor, s).toMinutes() >= 30) {
                free += cursor.atZone(zone).toLocalTime() to s.atZone(zone).toLocalTime()
            }
            if (e.isAfter(cursor)) cursor = e
        }
        if (winEnd.isAfter(cursor) && Duration.between(cursor, winEnd).toMinutes() >= 30) {
            free += cursor.atZone(zone).toLocalTime() to winEnd.atZone(zone).toLocalTime()
        }
        return free
    }

    fun freeBlock(
        items: List<AgendaItem>,
        days: Int = 7,
        zone: ZoneId = ZoneId.systemDefault(),
        now: LocalDateTime = LocalDateTime.now(zone),
    ): String {
        val today = now.toLocalDate()
        val nowTime = now.toLocalTime().withSecond(0).withNano(0)
        val lines = (0 until days).map { offset ->
            val day = today.plusDays(offset.toLong())
            val start = if (offset == 0) maxOf(LocalTime.of(8, 0), nowTime) else LocalTime.of(8, 0)
            val free = freeRangesForDay(items, day, zone, startLimit = start, endLimit = LocalTime.of(20, 0))
                .map { (s, e) -> "${s.format(hhmm)}-${e.format(hhmm)}" }
            val name = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale("pt", "BR")).removeSuffix(".") + " " + day.format(dayFmt)
            "- $name: " + if (free.isEmpty()) "sem horário livre" else free.joinToString(", ")
        }
        return "Horários livres na agenda (8h–20h):\n" + lines.joinToString("\n") + "\n"
    }

    /** Resumo curto da melhor janela livre de hoje (para insights práticos no resumo e no briefing). */
    fun todayHighlight(
        items: List<AgendaItem>,
        zone: ZoneId = ZoneId.systemDefault(),
        now: LocalDateTime = LocalDateTime.now(zone),
    ): String? {
        if (now.hour >= 19) return null
        val today = now.toLocalDate()
        val start = maxOf(LocalTime.of(8, 0), now.toLocalTime().withSecond(0).withNano(0))
        val end = LocalTime.of(20, 0)
        val ranges = freeRangesForDay(items, today, zone, startLimit = start, endLimit = end)
        val hasTimedToday = items.any { e ->
            if (e.source != Source.CALENDAR || e.dateOnly) return@any false
            val eStart = Instant.ofEpochMilli(e.startMillis)
            val eEnd = Instant.ofEpochMilli((e.endMillis ?: (e.startMillis + 3_600_000L)).coerceAtLeast(e.startMillis))
            val winStart = today.atTime(start).atZone(zone).toInstant()
            val winEnd = today.atTime(end).atZone(zone).toInstant()
            eEnd.isAfter(winStart) && eStart.isBefore(winEnd)
        }
        if (!hasTimedToday) return null
        if (ranges.isEmpty()) return "agenda cheia até 20:00"
        val best = ranges.maxByOrNull { (s, e) -> Duration.between(s, e).toMinutes() } ?: return null
        val mins = Duration.between(best.first, best.second).toMinutes()
        if (mins < 90) return null
        val label = when {
            best.first.hour >= 12 && mins >= 210 -> "tarde livre"
            best.first.hour < 12 && best.second.hour <= 13 && mins >= 150 -> "manhã livre"
            else -> "janela livre"
        }
        return "$label ${best.first.format(hhmm)}–${best.second.format(hhmm)}"
    }
}
