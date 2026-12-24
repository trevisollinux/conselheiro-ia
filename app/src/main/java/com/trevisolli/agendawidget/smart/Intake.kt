package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.widget.RefreshWorker
import java.time.Instant
import java.time.ZoneId

/** A mesma triagem para e-mail e notificações. */
object Intake {
    fun process(
        context: Context, origin: String, sender: String, body: String, isEmail: Boolean,
        isGroup: Boolean = false, replyTo: String? = null, sourceId: String? = null,
        receivedAt: Long = System.currentTimeMillis(), conversationContext: String? = null,
        paymentContext: String? = null,
        senderAddress: String? = null, isBulkHeader: Boolean = false,
        sourceSubject: String? = null, sourceUrl: String? = null,
        pdfBytes: ByteArray? = null, pdfName: String? = null,
    ) {
        val label = if (sender.isBlank()) origin else "$origin · $sender"
        val groupIgnored = isGroup && !Settings(context).notifGroups
        val date = Instant.ofEpochMilli(receivedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        val parcels = Parcels.scan(context, body, label)
        parcels.forEach { NotificationWatcher.notifyParcel(context, it, label) }

        val paymentText = paymentContext.takeUnless { groupIgnored } ?: body
        val detectedBills = Bills.find(
            paymentText, sender.ifBlank { origin }, date,
            allowTextRequest = !groupIgnored,
            isEmail = isEmail,
            isBulk = isBulkHeader,
            senderAddress = senderAddress,
        )
        var rejectedByAi = false
        val approvedBills = if (detectedBills.any { it.kind == "payment" } && Settings(context).aiLightReady) {
            detectedBills.filter { candidate ->
                if (candidate.kind != "payment") true
                else Brain.confirmBill(context, sender.ifBlank { origin }, paymentText, candidate, isEmail).also { ok ->
                    if (!ok) rejectedByAi = true
                }
            }
        } else detectedBills
        val meta = Bills.OriginMeta(
            origin = origin,
            senderAddress = senderAddress,
            sourceSubject = sourceSubject,
            sourceSnippet = Bills.cleanSnippet(paymentText),
            sourceUrl = sourceUrl ?: Bills.extractSourceUrl(paymentText),
            pdfBytes = pdfBytes,
            pdfName = pdfName,
        )
        val bills = Bills.recordDetected(context, approvedBills, receivedAt, sourceId, meta)
        bills.fresh.forEach { Bills.notify(context, it) }

        val automatedEmail = isEmail && (
            isBulkHeader ||
                BillDetails.isSocialOrNewsletterSender(sender, senderAddress) ||
                NotificationWatcher.AUTOMATED.containsMatchIn("${sender.lowercase()} ${senderAddress.orEmpty().lowercase()} ${body.take(2000).lowercase()}") ||
                BillDetails.isPromotionalOrNewsletter(body, sender, senderAddress)
            )
        val personalAppointmentTop = isEmail &&
            !BillDetails.isSocialOrNewsletterSender(sender, senderAddress) &&
            !BillDetails.isPromotionalOrNewsletter(body.lineSequence().take(3).joinToString("\n"), sender, senderAddress) &&
            PERSONAL_APPOINTMENT.containsMatchIn(BillDetails.norm(body.take(400)))

        // Evita poluir a memória recente da IA com newsletters/promoções que não geraram conta nem rastreio.
        if (!automatedEmail || bills.matched || parcels.isNotEmpty() || personalAppointmentTop) {
            InboxStore.add(context, InboxStore.Msg(origin, sender, body, receivedAt))
        }

        // Se também houver horário/evento explícito (ex.: consulta marcada + valor), segue para sugerir o compromisso.
        val textForEvent = conversationContext ?: body
        val parsedForEvent = RuleParser.parse(textForEvent, date)
        val alsoHasAppointment = parsedForEvent.time != null && EVENT_HINT.containsMatchIn(textForEvent)
        val reason = when {
            (bills.fresh.isNotEmpty() || bills.matched) && !alsoHasAppointment ->
                if (bills.fresh.isNotEmpty()) "💸 conta guardada" else "conta já registrada, paga ou ignorada"
            rejectedByAi && !alsoHasAppointment -> "IA: não é conta a pagar (promoção/aviso)"
            groupIgnored -> "grupo (ignorado para sugestões)"
            automatedEmail && !personalAppointmentTop -> "e-mail automático/newsletter (ignorado)"
            else -> null
        }
        if (reason != null) {
            NotifLog.add(context, label, body, reason)
            return
        }
        var why = "sem compromisso"
        val suggestion = Brain.fromNotification(context, conversationContext ?: body, label, strict = isEmail, receivedOn = date) { why = it }
            ?.let { if (replyTo != null) it.copy(replyTo = replyTo) else it }
        when {
            suggestion == null -> {
                val result = if (parcels.isEmpty()) why else "📦 rastreio guardado · $why"
                NotifLog.add(context, label, body, result)
            }
            SuggestionStore.add(context, suggestion) -> {
                NotifLog.add(context, label, body, "📌 sugestão: ${suggestion.title}")
                NotificationWatcher.notifySuggestion(context, suggestion)
                RefreshWorker.runNow(context)
            }
            else -> NotifLog.add(context, label, body, "já sugerido")
        }
    }

    private val PERSONAL_APPOINTMENT = Regex(
        "\\b(?:consulta|exame|reuniao|voo|embarque|reserva|check-?in|entrevista)\\b",
    )

    private val EVENT_HINT = Regex(
        "\\b(?:consulta|reuni[aã]o|exame|dentista|m[eé]dic[oa]|aula|voo|entrevista|sess[aã]o|terapia|agendad[oa]|marcad[oa])\\b",
        RegexOption.IGNORE_CASE,
    )
}
