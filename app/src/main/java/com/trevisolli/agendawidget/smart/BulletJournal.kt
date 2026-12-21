package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.AtomicJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

/**
 * Bullet Journal adaptado ao Consigliere: mesma legenda rápida (• × > < ○ – * !)
 * com captura expressa, migração e avisos/lembretes com notificação.
 */
object BulletJournal {
    enum class BulletSymbol(val glyph: String, val label: String) {
        TASK("•", "Tarefa"),
        DONE("×", "Concluída"),
        MIGRATED(">", "Migrada"),
        SCHEDULED("<", "Agendada"),
        EVENT("○", "Evento"),
        NOTE("–", "Nota"),
        ;

        companion object {
            fun fromName(name: String?): BulletSymbol =
                entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: TASK
        }
    }

    data class Entry(
        val id: String = UUID.randomUUID().toString(),
        val symbol: BulletSymbol = BulletSymbol.TASK,
        val text: String,
        val date: LocalDate? = LocalDate.now(),
        /** "YYYY-MM" para o Registro Futuro quando não há dia específico. */
        val futureMonth: String? = null,
        val reminderTime: LocalTime? = null,
        /** Marcador de prioridade (*). */
        val priority: Boolean = false,
        /** Marcador de inspiração / ideia (!). */
        val inspire: Boolean = false,
        /** Rótulo curto do destino quando migrada (>) ou agendada (<). */
        val migratedTo: String? = null,
        val createdAt: Long = System.currentTimeMillis(),
    ) {
        val isClosed: Boolean get() = symbol == BulletSymbol.DONE || symbol == BulletSymbol.MIGRATED || symbol == BulletSymbol.SCHEDULED

        fun toJson(): JSONObject = JSONObject()
            .put("id", id)
            .put("symbol", symbol.name)
            .put("text", text)
            .put("date", date?.toString() ?: "")
            .put("futureMonth", futureMonth ?: "")
            .put("reminderTime", reminderTime?.toString() ?: "")
            .put("priority", priority)
            .put("inspire", inspire)
            .put("migratedTo", migratedTo ?: "")
            .put("createdAt", createdAt)

        companion object {
            fun fromJson(o: JSONObject): Entry = Entry(
                id = o.getString("id"),
                symbol = BulletSymbol.fromName(o.optString("symbol")),
                text = o.getString("text"),
                date = o.optString("date").takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                futureMonth = o.optString("futureMonth").takeIf { it.isNotBlank() },
                reminderTime = o.optString("reminderTime").takeIf { it.isNotBlank() }?.let { runCatching { LocalTime.parse(it) }.getOrNull() },
                priority = o.optBoolean("priority", false),
                inspire = o.optBoolean("inspire", false),
                migratedTo = o.optString("migratedTo").takeIf { it.isNotBlank() },
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            )
        }
    }

    private val ptBr = Locale("pt", "BR")
    private val SHORT_DAY = DateTimeFormatter.ofPattern("dd/MM")
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")
    private const val MAX_ENTRIES = 600

    private fun file(context: Context) = File(context.filesDir, "bullet_journal.json")

    /** Interpreta atalhos no início do texto (* ! • ○ – - o) e detecta data/hora para criar aviso fácil. */
    fun parseQuickInput(
        raw: String,
        defaultSymbol: BulletSymbol = BulletSymbol.TASK,
        defaultPriority: Boolean = false,
        defaultInspire: Boolean = false,
        defaultDate: LocalDate? = null,
        defaultTime: LocalTime? = null,
        futureMonth: String? = null,
        today: LocalDate = LocalDate.now(),
    ): Entry? {
        var text = raw.trim()
        var symbol = defaultSymbol
        var priority = defaultPriority
        var inspire = defaultInspire

        // Permite combinar prefixos como "*! ligar pro banco" ou "* o consulta 15h"
        var changed = true
        while (changed && text.isNotEmpty()) {
            changed = false
            when {
                text.startsWith("*") -> {
                    priority = true
                    text = text.substring(1).trimStart()
                    changed = true
                }
                text.startsWith("!") -> {
                    inspire = true
                    text = text.substring(1).trimStart()
                    changed = true
                }
                text.startsWith("•") -> {
                    symbol = BulletSymbol.TASK
                    text = text.substring(1).trimStart()
                    changed = true
                }
                text.startsWith("○") -> {
                    symbol = BulletSymbol.EVENT
                    text = text.substring(1).trimStart()
                    changed = true
                }
                text.startsWith("–") -> {
                    symbol = BulletSymbol.NOTE
                    text = text.substring(1).trimStart()
                    changed = true
                }
                text.startsWith("- ") -> {
                    symbol = BulletSymbol.NOTE
                    text = text.substring(2).trimStart()
                    changed = true
                }
                text.startsWith("o ", ignoreCase = true) -> {
                    symbol = BulletSymbol.EVENT
                    text = text.substring(2).trimStart()
                    changed = true
                }
            }
        }
        val clean = text.trim()
        if (clean.isBlank()) return null

        var targetDate = defaultDate ?: today
        var reminderTime = defaultTime
        if (futureMonth == null && defaultTime == null) {
            val parsed = RuleParser.parse(clean, today)
            if (parsed.time != null) {
                reminderTime = parsed.time
                if (targetDate == today && parsed.date != null) targetDate = parsed.date
            } else if (targetDate == today && parsed.date != null) {
                targetDate = parsed.date
            }
        }
        return Entry(
            symbol = symbol,
            text = clean.replaceFirstChar { it.uppercase() },
            date = if (futureMonth != null) null else targetDate,
            futureMonth = futureMonth,
            reminderTime = if (futureMonth != null) null else reminderTime,
            priority = priority,
            inspire = inspire,
        )
    }

    private fun sortEntries(list: List<Entry>): List<Entry> = list.sortedWith(
        compareBy<Entry>(
            { it.isClosed },
            { !it.priority },
            { it.reminderTime ?: LocalTime.MAX },
            { it.createdAt },
        ),
    )

    @Synchronized
    fun all(context: Context): List<Entry> = runCatching {
        val raw = AtomicJson.readText(file(context)) ?: return emptyList()
        val arr = JSONArray(raw)
        List(arr.length()) { Entry.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun forDay(context: Context, day: LocalDate): List<Entry> =
        sortEntries(all(context).filter { it.date == day })

    fun overduePending(context: Context, today: LocalDate = LocalDate.now()): List<Entry> =
        sortEntries(all(context).filter { it.symbol == BulletSymbol.TASK && it.date != null && it.date.isBefore(today) })

    fun futureEntries(context: Context, today: LocalDate = LocalDate.now()): List<Entry> =
        all(context)
            .filter { it.futureMonth != null || (it.date != null && it.date.isAfter(today.plusDays(6))) }
            .sortedWith(compareBy<Entry>({ it.isClosed }, { it.futureMonth ?: YearMonth.from(it.date).toString() }, { it.date ?: LocalDate.MAX }, { !it.priority }))

    fun notesAndIdeas(context: Context): List<Entry> =
        all(context).filter { it.symbol == BulletSymbol.NOTE || it.inspire }
            .sortedByDescending { it.createdAt }

    @Synchronized
    fun add(context: Context, entry: Entry): Entry {
        val list = (all(context) + entry).takeLast(MAX_ENTRIES)
        save(context, list)
        if (!entry.isClosed && entry.date != null && entry.reminderTime != null) {
            BulletAlarm.schedule(context, entry)
        }
        return entry
    }

    @Synchronized
    fun toggleDone(context: Context, id: String): Entry? {
        val current = all(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val updated = if (target.symbol == BulletSymbol.DONE) {
            target.copy(symbol = BulletSymbol.TASK)
        } else {
            target.copy(symbol = BulletSymbol.DONE)
        }
        save(context, current.map { if (it.id == id) updated else it })
        if (updated.symbol == BulletSymbol.DONE) BulletAlarm.cancel(context, id)
        else if (updated.date != null && updated.reminderTime != null) BulletAlarm.schedule(context, updated)
        return updated
    }

    @Synchronized
    fun togglePriority(context: Context, id: String): Entry? {
        val current = all(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val updated = target.copy(priority = !target.priority)
        save(context, current.map { if (it.id == id) updated else it })
        return updated
    }

    @Synchronized
    fun promoteNoteToTask(context: Context, id: String): Entry? {
        val current = all(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val updated = target.copy(symbol = BulletSymbol.TASK, date = target.date ?: LocalDate.now(), futureMonth = null)
        save(context, current.map { if (it.id == id) updated else it })
        return updated
    }

    @Synchronized
    fun setReminder(context: Context, id: String, date: LocalDate, time: LocalTime?): Entry? {
        val current = all(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val updated = target.copy(
            date = date,
            futureMonth = null,
            reminderTime = time,
            symbol = if (target.symbol == BulletSymbol.DONE || target.symbol == BulletSymbol.MIGRATED || target.symbol == BulletSymbol.SCHEDULED) {
                BulletSymbol.TASK
            } else target.symbol,
        )
        save(context, current.map { if (it.id == id) updated else it })
        if (time != null) BulletAlarm.schedule(context, updated) else BulletAlarm.cancel(context, id)
        return updated
    }

    @Synchronized
    fun migrate(context: Context, id: String, targetDate: LocalDate?, targetFutureMonth: String? = null): Entry? {
        val current = all(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val label = when {
            targetFutureMonth != null -> monthLabel(targetFutureMonth)
            targetDate != null -> targetDate.format(SHORT_DAY)
            else -> "Futuro"
        }
        val oldSymbol = if (targetFutureMonth != null) BulletSymbol.SCHEDULED else BulletSymbol.MIGRATED
        val closedOld = target.copy(symbol = oldSymbol, migratedTo = label)
        val newSymbol = if (target.symbol == BulletSymbol.EVENT) BulletSymbol.EVENT else BulletSymbol.TASK
        val moved = Entry(
            symbol = newSymbol,
            text = target.text,
            date = if (targetFutureMonth != null) null else (targetDate ?: LocalDate.now().plusDays(1)),
            futureMonth = targetFutureMonth,
            reminderTime = if (targetFutureMonth != null) null else target.reminderTime,
            priority = target.priority,
            inspire = target.inspire,
        )
        val next = (current.map { if (it.id == id) closedOld else it } + moved).takeLast(MAX_ENTRIES)
        save(context, next)
        BulletAlarm.cancel(context, id)
        if (moved.date != null && moved.reminderTime != null) BulletAlarm.schedule(context, moved)
        return moved
    }

    @Synchronized
    fun snooze(context: Context, id: String, minutes: Long = 60): Entry? {
        val target = LocalDateTime.now().plusMinutes(minutes)
        return setReminder(context, id, target.toLocalDate(), target.toLocalTime().withSecond(0).withNano(0))
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        save(context, all(context).filterNot { it.id == id })
        BulletAlarm.cancel(context, id)
    }

    @Synchronized
    fun update(
        context: Context,
        id: String,
        text: String,
        symbol: BulletSymbol,
        date: LocalDate?,
        futureMonth: String?,
        reminderTime: LocalTime?,
        priority: Boolean,
        inspire: Boolean,
    ): Entry? {
        val current = all(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val cleanText = text.trim().ifBlank { return null }
        val updated = target.copy(
            text = cleanText.replaceFirstChar { it.uppercase() },
            symbol = symbol,
            date = if (futureMonth != null) null else date,
            futureMonth = futureMonth,
            reminderTime = if (futureMonth != null) null else reminderTime,
            priority = priority,
            inspire = inspire,
        )
        save(context, current.map { if (it.id == id) updated else it })
        if (!updated.isClosed && updated.date != null && updated.reminderTime != null) {
            BulletAlarm.schedule(context, updated)
        } else {
            BulletAlarm.cancel(context, id)
        }
        return updated
    }

    @Synchronized
    fun restore(context: Context, entry: Entry) {
        val current = all(context)
        if (current.any { it.id == entry.id }) return
        val next = (current + entry).sortedBy { it.createdAt }.takeLast(MAX_ENTRIES)
        save(context, next)
        if (!entry.isClosed && entry.date != null && entry.reminderTime != null) {
            BulletAlarm.schedule(context, entry)
        }
    }

    @Synchronized
    fun undoMigrate(context: Context, original: Entry, createdId: String) {
        val current = all(context)
        val next = current.filterNot { it.id == createdId }.map {
            if (it.id == original.id) original else it
        }.let { list ->
            if (list.any { it.id == original.id }) list else (list + original).sortedBy { it.createdAt }
        }
        save(context, next.takeLast(MAX_ENTRIES))
        BulletAlarm.cancel(context, createdId)
        if (!original.isClosed && original.date != null && original.reminderTime != null) {
            BulletAlarm.schedule(context, original)
        }
    }

    fun monthLabel(ym: String): String = runCatching {
        val parsed = YearMonth.parse(ym)
        parsed.month.getDisplayName(TextStyle.SHORT, ptBr).removeSuffix(".")
            .replaceFirstChar { it.uppercase() } + "/" + parsed.year
    }.getOrDefault(ym)

    fun formatEntryLine(e: Entry): String = buildString {
        if (e.priority) append("* ")
        if (e.inspire) append("! ")
        append(e.symbol.glyph).append(" ").append(e.text)
        e.reminderTime?.let { append(" · ⏰ ").append(it.format(HHMM)) }
        e.migratedTo?.let { append(" → ").append(it) }
    }

    fun promptBlock(context: Context, today: LocalDate = LocalDate.now()): String =
        promptBlock(all(context), today)

    internal fun promptBlock(entries: List<Entry>, today: LocalDate = LocalDate.now()): String {
        val todayOpen = sortEntries(entries.filter { it.date == today && !it.isClosed })
        val overdue = sortEntries(entries.filter { it.symbol == BulletSymbol.TASK && it.date != null && it.date.isBefore(today) })
        val notes = entries.filter { (it.symbol == BulletSymbol.NOTE || it.inspire) && !it.isClosed }.takeLast(5)
        if (todayOpen.isEmpty() && overdue.isEmpty() && notes.isEmpty()) return ""
        return buildString {
            appendLine("Caderno (Bullet Journal) do usuário:")
            if (todayOpen.isNotEmpty()) {
                appendLine("Hoje (${today.format(SHORT_DAY)}):")
                todayOpen.take(15).forEach { appendLine("- ${formatEntryLine(it)}") }
            }
            if (overdue.isNotEmpty()) {
                appendLine("Pendências de dias anteriores para migrar:")
                overdue.take(10).forEach { appendLine("- ${it.date?.format(SHORT_DAY)} · ${formatEntryLine(it)}") }
            }
            if (notes.isNotEmpty()) {
                appendLine("Notas e ideias recentes:")
                notes.forEach { appendLine("- ${formatEntryLine(it)}") }
            }
        }
    }

    private fun save(context: Context, list: List<Entry>) {
        val data = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        AtomicJson.writeText(file(context), data)
    }
}
