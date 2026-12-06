package com.trevisolli.agendawidget.smart

import java.time.LocalDate

/** Une o pedido à data/hora quando chegaram em mensagens separadas da mesma conversa. */
internal object WhatsAppContext {
    fun combinePayment(previous: String, latest: String): String? = when {
        Bills.hasPaymentRequest(previous) && !Bills.hasPaymentDetails(previous) &&
            !Bills.hasPaymentRequest(latest) && Bills.hasPaymentDetails(latest) -> "$previous\n$latest"
        Bills.hasPaymentRequest(latest) && !Bills.hasPaymentDetails(latest) &&
            !Bills.hasPaymentRequest(previous) && Bills.hasPaymentDetails(previous) -> "$latest\n$previous"
        else -> null
    }

    fun combine(previous: String, latest: String, today: LocalDate): String? {
        val first = RuleParser.parse(previous, today)
        val second = RuleParser.parse(latest, today)
        val firstHasTime = first.date != null || first.time != null
        val secondHasTime = second.date != null || second.time != null
        val firstHasAction = first.hasKeyword || Brain.hasDirectRequest(previous) || Brain.hasInviteSignal(previous)
        val secondHasAction = second.hasKeyword || Brain.hasDirectRequest(latest) || Brain.hasInviteSignal(latest)
        return when {
            !firstHasTime && firstHasAction && secondHasTime && !secondHasAction ->
                previous.trimEnd('.', '?', '!') + " " + latest
            firstHasTime && !firstHasAction && !secondHasTime && secondHasAction ->
                latest.trimEnd('.', '?', '!') + " " + previous
            else -> null
        }
    }

    /** Junta até 4 mensagens seguidas da mesma pessoa quando o assunto/data veio picado em vários balões. */
    fun combineWindow(previousNewestFirst: List<String>, latest: String, today: LocalDate): String? {
        previousNewestFirst.firstNotNullOfOrNull { combine(it, latest, today) }?.let { return it }
        if (previousNewestFirst.isEmpty()) return null
        val latestParsed = RuleParser.parse(latest, today)
        val latestContributes = latestParsed.date != null || latestParsed.time != null ||
            latestParsed.hasKeyword || Brain.hasDirectRequest(latest) || Brain.hasInviteSignal(latest)
        if (!latestContributes) return null
        val chronological = previousNewestFirst.take(4).asReversed() + latest
        val joined = chronological.joinToString("\n")
        val parsed = RuleParser.parse(joined, today)
        val hasWhen = parsed.date != null || parsed.time != null
        val hasIntent = parsed.hasKeyword || Brain.hasDirectRequest(joined) || Brain.hasInviteSignal(joined)
        return joined.takeIf { hasWhen && hasIntent }
    }
}
