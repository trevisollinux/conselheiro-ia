package com.trevisolli.agendawidget.widget

import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.Kind
import com.trevisolli.agendawidget.smart.Slots
import com.trevisolli.agendawidget.smart.Suggestion
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Ação rápida de 1 toque exibida no cartão do widget Consigliere · Foco. */
sealed class FocusAction {
    abstract val label: String

    data class CopyCode(override val label: String, val code: String) : FocusAction()
    data class ReviewSuggestion(val suggestionId: String, override val label: String) : FocusAction()
    data class ScheduleBill(val billId: String, override val label: String = "📅 Lembrar") : FocusAction()
    data class CompleteTask(val taskId: String, override val label: String = "✓ Concluir") : FocusAction()
}

/** Modelo imutável do cartão único de foco — puro e testável sem Android UI. */
data class FocusModel(
    val eyebrow: String,
    val dotColorArgb: Int,
    val title: String,
    val whenLine: String?,
    val urgentWhen: Boolean = false,
    val contextLine: String? = null,
    val secondaryLine: String? = null,
    val openUri: String? = null,
    val openEventStart: Long? = null,
    val openEventEnd: Long? = null,
    val isCalendarEvent: Boolean = false,
    val primaryAction: FocusAction? = null,
)

/** Seleciona o único cartão mais relevante para o momento (Sugestão → Conta/Pix urgente → Próximo compromisso/tarefa → Dia livre). */
object FocusCard {
    private val ptBr = Locale("pt", "BR")
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    private val ddMM = DateTimeFormatter.ofPattern("dd/MM")
    private val ddMMyyyy = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val ws = Regex("\\s+")

    private const val COLOR_GOLD = 0xFFE8C877.toInt()
    private const val COLOR_CORAL = 0xFFE0665A.toInt()
    private const val COLOR_GREEN = 0xFF66BB6A.toInt()
    private const val COLOR_BLUE = 0xFF4C8DF6.toInt()

    private fun dateOf(item: AgendaItem, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(item.startMillis).atZone(zone).toLocalDate()

    fun pick(
        snapshot: Snapshot,
        bills: List<Bills.Bill>,
        suggestions: List<Suggestion>,
        weather: WeatherSource.Weather?,
        now: LocalDateTime = LocalDateTime.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): FocusModel {
        val today = now.toLocalDate()
        val nowMillis = now.atZone(zone).toInstant().toEpochMilli()

        val urgentBills = bills.filter { b ->
            if (b.paid) return@filter false
            when {
                b.due != null -> !b.due.isAfter(today.plusDays(2))
                else -> nowMillis - b.addedAt in 0..(48L * 3_600_000L)
            }
        }.sortedWith(compareBy<Bills.Bill>({ it.due ?: today.plusDays(2) }, { -it.addedAt }))

        val activeItemsCount = snapshot.items.count {
            it.overdue || dateOf(it, zone) == today && (it.dateOnly || (it.endMillis ?: it.startMillis) > nowMillis)
        }

        // 1. Sugestão pendente de WhatsApp / E-mail: 1 toque para agendar ou criar tarefa.
        suggestions.firstOrNull()?.let { s ->
            val cta = if (s.kind == Kind.EVENT) "📅 Agendar" else "✓ Criar tarefa"
            val snippet = s.text.replace(ws, " ").trim()
                .takeIf { it.isNotBlank() && !it.equals(s.title, ignoreCase = true) }
                ?.take(100)
            return FocusModel(
                eyebrow = "Sugestão · ${s.origin.take(24)}",
                dotColorArgb = COLOR_GOLD,
                title = s.title,
                whenLine = formatSuggestionWhen(s, today),
                contextLine = snippet,
                secondaryLine = queueLine(
                    suggestions = suggestions.size - 1,
                    bills = urgentBills.size,
                    itemsToday = activeItemsCount,
                ),
                primaryAction = FocusAction.ReviewSuggestion(s.id, cta),
            )
        }

        // 2. Conta urgente / BolePix: 1 toque para copiar Pix ou código de barras direto da tela inicial.
        urgentBills.firstOrNull()?.let { b ->
            val overdueOrToday = b.due != null && !b.due.isAfter(today)
            val action = when {
                Bills.hasPix(b) -> FocusAction.CopyCode("⚡ Copiar Pix", Bills.pixPayload(b))
                Bills.hasBoleto(b) -> FocusAction.CopyCode("📋 Copiar boleto", b.code)
                b.code.isNotBlank() -> FocusAction.CopyCode("📋 Copiar código", b.code)
                else -> FocusAction.ScheduleBill(b.id)
            }
            return FocusModel(
                eyebrow = Bills.badge(b),
                dotColorArgb = if (overdueOrToday) COLOR_CORAL else COLOR_GREEN,
                title = listOfNotNull(Bills.displayName(b), b.value).joinToString(" · "),
                whenLine = Bills.dueStatus(b.due, today).replaceFirstChar { it.uppercase() },
                urgentWhen = overdueOrToday,
                contextLine = Bills.subtitle(b),
                secondaryLine = queueLine(
                    suggestions = 0,
                    bills = urgentBills.size - 1,
                    itemsToday = activeItemsCount,
                ),
                primaryAction = action,
            )
        }

        // 3. Próximo compromisso iminente (agora ou nas próximas 4h), tarefa atrasada, item de hoje ou próximo evento futuro.
        val ongoingOrImminent = snapshot.items.firstOrNull {
            !it.dateOnly && it.source == Source.CALENDAR &&
                (it.endMillis ?: it.startMillis) > nowMillis &&
                it.startMillis <= nowMillis + 4L * 3_600_000L
        }
        val topOverdue = snapshot.items.firstOrNull { it.overdue }
        val todayItem = snapshot.items.firstOrNull {
            !it.overdue && dateOf(it, zone) == today &&
                (it.dateOnly || (it.endMillis ?: it.startMillis) > nowMillis)
        }
        val nextFuture = snapshot.items.firstOrNull {
            (it.dateOnly && !dateOf(it, zone).isBefore(today)) ||
                (!it.dateOnly && (it.endMillis ?: it.startMillis) > nowMillis)
        }
        val picked = ongoingOrImminent ?: topOverdue ?: todayItem ?: nextFuture
        if (picked != null) {
            val startDate = dateOf(picked, zone)
            val ongoing = !picked.dateOnly && picked.startMillis <= nowMillis && (picked.endMillis ?: picked.startMillis) > nowMillis
            val eyebrow = when {
                ongoing -> "Consigliere · Agora"
                picked.overdue -> "Consigliere · Atrasada"
                startDate == today -> "Consigliere · Hoje"
                picked.source == Source.CALENDAR -> "Consigliere · Eventos"
                else -> "Consigliere · Tarefas"
            }
            val dot = when {
                picked.color != 0 -> picked.color
                picked.overdue -> COLOR_CORAL
                else -> COLOR_BLUE
            }
            val countedToday = if (picked.overdue || startDate == today) (activeItemsCount - 1).coerceAtLeast(0) else activeItemsCount
            return FocusModel(
                eyebrow = eyebrow,
                dotColorArgb = dot,
                title = picked.title,
                whenLine = formatItemWhen(picked, today, zone),
                urgentWhen = picked.overdue || ongoing,
                contextLine = picked.description?.let { "Comentários: $it" },
                secondaryLine = queueLine(suggestions = 0, bills = 0, itemsToday = countedToday),
                openUri = picked.openUri,
                openEventStart = picked.startMillis,
                openEventEnd = picked.endMillis,
                isCalendarEvent = picked.source == Source.CALENDAR,
                primaryAction = picked.taskId?.let { FocusAction.CompleteTask(it) },
            )
        }

        // 4. Agenda livre: cartão sereno com janela livre ou insight de clima.
        val insight = weather?.let { WeatherSource.insights(it, snapshot.items, now, zone).firstOrNull() }
        val freeSlot = Slots.todayHighlight(snapshot.items, zone, now)?.replaceFirstChar { it.uppercase() }
        return FocusModel(
            eyebrow = "Consigliere · Dia livre",
            dotColorArgb = COLOR_GREEN,
            title = "Agenda livre por agora",
            whenLine = freeSlot,
            contextLine = insight ?: "Fale ou escreva abaixo para anotar na agenda ou no Todoist.",
        )
    }

    private fun formatSuggestionWhen(s: Suggestion, today: LocalDate): String? {
        val dayPart = when (val d = s.date) {
            null -> null
            today -> "Hoje"
            today.plusDays(1) -> "Amanhã"
            else -> "${d.dayOfWeek.getDisplayName(TextStyle.FULL, ptBr)}, ${d.format(ddMM)}"
        }
        val timePart = s.time?.format(hhmm)
        return listOfNotNull(dayPart, timePart).joinToString(" · ").ifBlank { null }
    }

    private fun formatItemWhen(item: AgendaItem, today: LocalDate, zone: ZoneId): String {
        val startZoned = Instant.ofEpochMilli(item.startMillis).atZone(zone)
        val startDate = startZoned.toLocalDate()
        if (item.overdue) {
            return "Atrasada · ${startDate.format(ddMM)}" +
                if (!item.dateOnly) " às ${startZoned.format(hhmm)}" else ""
        }
        val dayPart = when (startDate) {
            today -> "Hoje"
            today.plusDays(1) -> "Amanhã"
            else -> "${startZoned.dayOfWeek.getDisplayName(TextStyle.FULL, ptBr)}, ${startDate.format(ddMMyyyy)}"
        }
        if (item.dateOnly) return "$dayPart · dia inteiro"
        val endZoned = item.endMillis?.takeIf { it > item.startMillis }?.let { Instant.ofEpochMilli(it).atZone(zone) }
        val timePart = if (endZoned != null && endZoned.toLocalDate() == startDate) {
            "${startZoned.format(hhmm)}–${endZoned.format(hhmm)}"
        } else {
            startZoned.format(hhmm)
        }
        return "$dayPart · $timePart"
    }

    private fun queueLine(suggestions: Int, bills: Int, itemsToday: Int): String? {
        val parts = mutableListOf<String>()
        if (suggestions > 0) parts += if (suggestions == 1) "+1 sugestão" else "+$suggestions sugestões"
        if (bills > 0) parts += if (bills == 1) "+1 conta" else "+$bills contas"
        if (itemsToday > 0) parts += if (itemsToday == 1) "+1 hoje" else "+$itemsToday hoje"
        return parts.take(2).joinToString(" · ").ifBlank { null }
    }
}
