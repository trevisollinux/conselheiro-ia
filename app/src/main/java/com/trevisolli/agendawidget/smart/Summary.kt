package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Format
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.data.WeatherSource
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A linha de resumo vivo no topo do widget: prioridade real + insights práticos do dia a dia. */
object Summary {
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    private val nowFmt = DateTimeFormatter.ofPattern("EEEE dd/MM HH:mm", Locale("pt", "BR"))

    private fun dateOf(item: AgendaItem, zone: ZoneId) = Instant.ofEpochMilli(item.startMillis).atZone(zone).toLocalDate()

    /** Contas não pagas atrasadas, vencendo em até 3 dias, ou recém-chegadas sem vencimento explícito. */
    internal fun urgentBills(
        bills: List<Bills.Bill>,
        today: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis(),
    ): List<Bills.Bill> = bills.filter { b ->
        if (b.paid) return@filter false
        when {
            b.due != null -> !b.due.isAfter(today.plusDays(3))
            else -> nowMillis - b.addedAt in 0..(3L * 86_400_000L)
        }
    }.sortedWith(compareBy<Bills.Bill>({ it.due ?: today.plusDays(3) }, { -it.addedAt })).take(3)

    fun rules(
        items: List<AgendaItem>,
        urgentBill: Bills.Bill? = null,
        weatherInsight: String? = null,
        birthday: Birthdays.Person? = null,
        freeSlot: String? = null,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val todays = items.filter { !it.overdue && dateOf(it, zone) == today }
        val events = todays.count { it.source == Source.CALENDAR }
        val tasks = todays.count { it.source != Source.CALENDAR }
        val overdue = items.count { it.overdue }

        val parts = mutableListOf<String>()
        if (events > 0) parts += plural(events, "compromisso", "compromissos")
        if (tasks > 0) parts += plural(tasks, "tarefa", "tarefas")
        if (overdue > 0) parts += plural(overdue, "atrasada", "atrasadas")

        val next = items.firstOrNull { !it.dateOnly && it.source == Source.CALENDAR && (it.endMillis ?: it.startMillis) > nowMillis }
        val nextText = next?.let {
            val start = Instant.ofEpochMilli(it.startMillis).atZone(zone)
            val whenText = if (start.toLocalDate() == today) start.format(hhmm) else Format.subtitle(it)
            "Próximo: ${it.title} · $whenText"
        }

        val base = when {
            parts.isEmpty() && nextText == null -> "Dia livre hoje ✨"
            parts.isEmpty() -> "Nada hoje. $nextText"
            nextText == null -> "Hoje: ${parts.joinToString(" · ")}."
            else -> "Hoje: ${parts.joinToString(" · ")}. $nextText."
        }
        val extra = when {
            urgentBill != null && (urgentBill.due == null || !urgentBill.due.isAfter(today)) -> {
                val pixHint = if (Bills.hasPix(urgentBill)) " (Pix pronto)" else ""
                val valText = urgentBill.value?.let { " $it" } ?: ""
                "💸 ${Bills.displayName(urgentBill)}$valText ${Bills.dueStatus(urgentBill.due, today)}$pixHint."
            }
            weatherInsight != null -> weatherInsight
            birthday != null -> "🎂 Aniversário de ${birthday.name} hoje."
            freeSlot != null -> "🍃 ${freeSlot.replaceFirstChar { it.uppercase() }}."
            else -> null
        }
        return if (extra == null) base else "$base $extra"
    }

    internal fun buildPrompt(
        now: LocalDateTime,
        relevant: List<AgendaItem>,
        weather: WeatherSource.Weather?,
        weatherInsights: List<String>,
        bills: List<Bills.Bill>,
        suggestions: List<Suggestion>,
        birthdays: List<Birthdays.Person>,
        parcels: List<Parcels.Parcel>,
        freeSlot: String?,
        memories: List<Memory.Fact>,
    ): String = buildString {
        val today = now.toLocalDate()
        append("Agora: ${now.format(nowFmt)}\n")
        append("Itens (atrasadas, hoje e amanhã):\n")
        if (relevant.isEmpty()) {
            append("(nada agendado para hoje e amanhã)\n")
        } else {
            relevant.forEach { append("- ${it.title} (${Format.subtitle(it)})\n") }
        }
        freeSlot?.let { append("Ritmo do dia: $it.\n") }
        if (weather != null) {
            append(WeatherSource.forecastLine(weather, now)).append("\n")
            if (weatherInsights.isNotEmpty()) {
                append("Insights de tempo: ${weatherInsights.joinToString(" | ")}\n")
            }
        }
        if (bills.isNotEmpty()) {
            append("Contas urgentes / vencendo logo:\n")
            bills.forEach { b ->
                val valText = b.value?.let { " ($it)" } ?: ""
                val pixTag = if (Bills.hasPix(b)) " · Pix pronto para copiar" else ""
                append("- ${Bills.displayName(b)}$valText · ${Bills.dueStatus(b.due, today)}$pixTag\n")
            }
        }
        if (suggestions.isNotEmpty()) {
            append("Sugestões pendentes (WhatsApp/E-mail):\n")
            suggestions.take(3).forEach { s ->
                append("- ${s.title} (de ${s.origin})\n")
            }
        }
        if (birthdays.isNotEmpty()) {
            append("Aniversários hoje: ${birthdays.joinToString(", ") { b -> b.name + (b.age?.let { " ($it anos)" } ?: "") }}\n")
        }
        if (parcels.isNotEmpty()) {
            append("Encomendas ativas: ${parcels.take(2).joinToString(", ") { "${it.code} (${it.origin})" }}\n")
        }
        if (memories.isNotEmpty()) {
            append("Memória pessoal relevante:\n")
            memories.forEach { append("- ${it.text}\n") }
        }
    }

    private const val SUMMARY_SYSTEM =
        "Você é o Consigliere, um conselheiro pessoal atento, calmo e direto. " +
            "Escreva 1 ou 2 frases curtas em português do Brasil (no máximo 160 caracteres no total) " +
            "com o que priorizar agora + 1 insight prático que ajude o dia a dia do usuário " +
            "(como conta vencendo com Pix pronto, virada de tempo/janela seca/casaco à noite, aniversário hoje, " +
            "sugestão de e-mail/WhatsApp, janela livre para resolver pendências ou rotina da memória). " +
            "Fale como um parceiro de confiança — sem saudação, sem clichê motivacional, sem markdown, no máximo 1 emoji."

    /** Resumo por IA, com cache: atualiza quando agenda, contas, sugestões ou virada do tempo mudam. */
    fun build(context: Context, items: List<AgendaItem>, errors: MutableList<String>): String {
        val settings = Settings(context)
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val today = now.toLocalDate()
        val weather = WeatherSource.load(context)
        val weatherInsights = weather?.let { WeatherSource.insights(it, items, now, zone) }.orEmpty()
        val bills = urgentBills(Bills.all(context), today)
        val suggestions = SuggestionStore.all(context)
        val birthdays = runCatching { Birthdays.on(context, today) }.getOrDefault(emptyList())
        val parcels = Parcels.all(context)
        val freeSlot = Slots.todayHighlight(items, zone, now)
        val memories = Memory.all(context).takeLast(12)

        val ruleText = rules(
            items = items,
            urgentBill = bills.firstOrNull(),
            weatherInsight = weatherInsights.firstOrNull(),
            birthday = birthdays.firstOrNull(),
            freeSlot = freeSlot,
            today = today,
            zone = zone,
        )
        LightModel.refresh(settings)
        if (!settings.aiLightReady) return ruleText

        val relevant = items.filter { it.overdue || !dateOf(it, zone).isAfter(today.plusDays(1)) }.take(25)
        // A IA só refaz o resumo quando agenda/contas/sugestões mudam; tempo/janela nova, no máximo 1x por hora.
        val provider = settings.aiProvider
        val contextHash = (
            relevant.joinToString("|") { it.title + it.startMillis + it.overdue } +
                "||" + bills.joinToString("|") { it.id + it.due + it.pixCode.isNotBlank() } +
                "||" + suggestions.take(3).joinToString("|") { it.id } +
                "||" + birthdays.joinToString("|") { it.name }
            ).hashCode()
        val itemsKey = "v3" + provider.name + today + contextHash
        val key = itemsKey + "#" + weatherInsights.joinToString("|") + "|" + weather?.mood + "|" + (freeSlot ?: "")
        val cached = settings.summaryCacheText.isNotBlank()
        val sameItems = settings.summaryCacheKey.substringBefore("#") == itemsKey
        val fresh = System.currentTimeMillis() - settings.summaryCacheAt < 60 * 60_000L
        if (cached && (key == settings.summaryCacheKey || sameItems && fresh)) return settings.summaryCacheText

        val prompt = buildPrompt(
            now = now,
            relevant = relevant,
            weather = weather,
            weatherInsights = weatherInsights,
            bills = bills,
            suggestions = suggestions,
            birthdays = birthdays,
            parcels = parcels,
            freeSlot = freeSlot,
            memories = memories,
        )
        return try {
            val text = AiClient.complete(provider, settings.keyFor(provider), settings.effectiveLightModelFor(provider), SUMMARY_SYSTEM, prompt)
                .lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString(" ").take(220)
            if (text.isBlank()) return ruleText
            settings.summaryCacheKey = key
            settings.summaryCacheText = text
            settings.summaryCacheAt = System.currentTimeMillis()
            text
        } catch (e: AiClient.RateLimited) {
            // Pausa avisada só em Configurações → Inteligência.
            ruleText
        } catch (e: Exception) {
            FailLog.add(context, "Resumo do dia (IA)", AiClient.friendly(e))
            errors += "IA: ${AiClient.friendly(e)}"
            ruleText
        }
    }

    private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
}
