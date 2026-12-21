package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.Settings
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Decide entre o modo automático (regras) e a IA do usuário. */
object Brain {
    private val locale = Locale("pt", "BR")

    private fun todayContext(today: LocalDate = LocalDate.now()): String {
        val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        return "Hoje é $weekday, ${today.format(DateTimeFormatter.ISO_LOCAL_DATE)}. Fuso: ${ZoneId.systemDefault().id}."
    }

    private const val EXTRACT_SYSTEM =
        "Você extrai compromissos e tarefas de mensagens em português. Responda APENAS com um objeto JSON, sem texto extra, " +
            "no formato {\"found\": bool, \"title\": string, \"date\": \"YYYY-MM-DD\" ou null, " +
            "\"time\": \"HH:MM\" ou null, \"duration_min\": número ou null, \"kind\": \"event\" ou \"task\"}. " +
            "title: curto (até 50 caracteres), no infinitivo ou substantivo, sem a data. " +
            "kind = event quando tem hora marcada ou é algo para comparecer; task quando é algo a fazer. " +
            "Seja MUITO seletivo: found = true só para compromisso do PRÓPRIO usuário (consulta, reunião ou encontro " +
            "marcado com ele, convite direto, prazo que ele precisa cumprir, algo que pediram para ele fazer). " +
            "found = false para: conversa de grupo sobre planos de outras pessoas, divulgação de eventos, avisos de " +
            "serviços e empresas de caráter geral, mudança de termos ou condições, newsletters, propaganda, recibos, códigos, login, " +
            "vendas feitas pelo usuário (ex.: \"você vendeu\", \"nova venda\", \"valor a receber\", repasse, estorno, reembolso ou pagamento que cabe ao comprador/cliente pagar, e não ao usuário), " +
            "e para qualquer data ou hora que já passou. Em vendas, só retorne found = true se houver prazo claro de envio/entrega que o usuário precisa cumprir (nunca crie tarefa de pagar valor de venda). Na dúvida, found = false. " +
            "Inclua \"confidence\": número de 0 a 1 indicando a certeza de que é um compromisso real do usuário. " +
            "Se a mensagem pede confirmação ou resposta (\"confirma terça?\", \"pode ser às 10h?\"), inclua \"reply\": " +
            "uma resposta curta e educada em 1ª pessoa confirmando (ex.: \"Confirmado, terça às 10h estarei aí.\"); senão null."

    fun rules(text: String, origin: String, dateReference: LocalDate = LocalDate.now()): Suggestion {
        val r = RuleParser.parse(text, dateReference)
        return Suggestion(
            title = r.title,
            date = r.date ?: if (r.time != null) dateReference else null,
            time = r.time,
            kind = if (r.time != null) Kind.EVENT else Kind.TASK,
            origin = origin,
            text = text,
        )
    }

    /** Usa a IA; null se ela disser que não há compromisso. Lança exceção em erro de rede/chave. */
    /** [light]: usa o modelo leve (leitura automática de notificações e notas). */
    fun ai(context: Context, text: String, origin: String, light: Boolean = false, receivedOn: LocalDate = LocalDate.now()): Suggestion? {
        val s = Settings(context)
        val provider = s.aiProvider
        val model = if (light) s.effectiveLightModelFor(provider) else s.effectiveModelFor(provider)
        val raw = AiClient.complete(
            provider, s.keyFor(provider), model, EXTRACT_SYSTEM,
            todayContext(receivedOn) + "\n\nMensagem:\n" + text,
            thinking = if (light) AiThinking.NONE else s.thinkingFor(provider),
            jsonResponse = true,
        )
        val json = AiClient.extractJson(raw) ?: throw IllegalStateException("resposta da IA sem JSON")
        // Leitura automática (light) só aceita o que a IA tem bastante certeza.
        return fromJson(json, text, origin, minConfidence = if (light) 0.75 else 0.0)
    }

    /** Print com IA: a imagem vai direto para o modelo (lê texto, conversas, cartazes, convites). */
    fun aiImage(context: Context, jpeg: ByteArray, ocrText: String, origin: String): Suggestion? {
        val s = Settings(context)
        val provider = s.aiProvider
        val raw = AiClient.complete(
            provider, s.keyFor(provider), s.effectiveModelFor(provider), EXTRACT_SYSTEM,
            todayContext() + "\n\nA imagem anexada é um print. Extraia o compromisso ou tarefa principal dela.",
            jpeg, thinking = s.thinkingFor(provider),
            jsonResponse = true,
        )
        val json = AiClient.extractJson(raw) ?: throw IllegalStateException("resposta da IA sem JSON")
        return fromJson(json, ocrText.ifBlank { "Print compartilhado" }, origin)
    }

    private fun fromJson(json: org.json.JSONObject, text: String, origin: String, minConfidence: Double = 0.0): Suggestion? {
        if (!json.optBoolean("found", false)) return null
        if (json.optDouble("confidence", 1.0) < minConfidence) return null
        val date = json.optString("date").takeIf { !json.isNull("date") && it.length == 10 }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val time = json.optString("time").takeIf { !json.isNull("time") && it.length >= 4 }
            ?.let { runCatching { LocalTime.parse(it.padStart(5, '0')) }.getOrNull() }
        // Nada no passado.
        val today = LocalDate.now()
        if (date != null && date.isBefore(today)) return null
        if ((date == null || date == today) && time != null && time.isBefore(LocalTime.now())) return null
        val titleRaw = if (json.isNull("title")) "" else json.optString("title", "")
        val kindRaw = if (json.isNull("kind")) "" else json.optString("kind", "")
        return Suggestion(
            title = titleRaw.ifBlank { "Compromisso" }.take(60),
            date = date,
            time = time,
            durationMin = json.optInt("duration_min", 60).takeIf { it in 5..1440 } ?: 60,
            kind = if (kindRaw == "event" || time != null) Kind.EVENT else Kind.TASK,
            origin = origin,
            text = text,
            reply = json.optString("reply").takeIf { !json.isNull("reply") && it.isNotBlank() }?.take(200),
        )
    }

    /**
     * Mensagem de notificação: as regras filtram primeiro (barato e local);
     * só o que passa no filtro vai para a IA, se ela estiver ligada.
     */
    /** [why] recebe o motivo quando não vira sugestão (para o diagnóstico em Configurações). */
    private val REQUEST = Regex(
        "\\b(?:consegue|poderia|pode|preciso que|por favor|favor|voc[eê] precisa|me lembra de|n[aã]o esquece de)\\s+(?:me\\s+)?" +
            "(?:buscar|levar|enviar|mandar|entregar|confirmar|ligar|responder|agendar|marcar|assinar|passar|ir|vir|aparecer|comprar|renovar)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val INVITE = Regex(
        "\\b(?:bora|vamos|topa|que tal|pode ser|passa aqui|vem pra|aparece aqui|te espero|combinamos|fica combinado|confirmado para|agendado para)\\b",
        RegexOption.IGNORE_CASE,
    )

    internal fun hasDirectRequest(text: String) = REQUEST.containsMatchIn(text)
    internal fun hasInviteSignal(text: String) = INVITE.containsMatchIn(text)

    private val IN_PERSON = Regex("\\b(?:buscar|levar|agendar|marcar)\\b", RegexOption.IGNORE_CASE)
    private val EMAIL_COMMITMENT = Regex(
        "\\b(?:consulta|exame|reuni[aã]o|agendamento|agendad[oa]|marcad[oa]|confirmad[oa]|reserva|check-?in|embarque|voo|entrevista|audi[eê]ncia|prazo|entrega|renovação|renova[cç][aã]o|cancelar assinatura|vence|vencimento)\\b",
        RegexOption.IGNORE_CASE,
    )

    private const val CONFIRM_BILL_SYSTEM =
        "Você classifica se uma mensagem é uma CONTA REAL a pagar agora pelo usuário. " +
            "Responda APENAS com JSON: {\"is_bill\": bool}. " +
            "is_bill = true SOMENTE se for fatura, boleto, cobrança ou pedido direto de pagamento que o usuário realmente deve pagar agora. " +
            "is_bill = false para promoções, ofertas, cursos, descontos, newsletters, notícias, posts de redes sociais, " +
            "avisos de reajuste de preço ou mudança de assinatura, débito automático, recibos, vendas feitas pelo usuário ou conversas genéricas."

    /** Confirma com o modelo leve se uma cobrança só de texto (sem código de boleto/Pix) é mesmo conta a pagar. */
    fun confirmBill(context: Context, sender: String, body: String, candidate: Bills.Bill, isEmail: Boolean): Boolean {
        val s = Settings(context)
        if (!s.aiLightReady) return true
        return try {
            val provider = s.aiProvider
            val kindLabel = if (isEmail) "e-mail" else "mensagem"
            val userPrompt = "Origem: $kindLabel de $sender\n" +
                "Detectado: ${Bills.displayName(candidate)} · ${candidate.value ?: "sem valor"} · ${candidate.due ?: "sem vencimento"}\n\n" +
                "Conteúdo:\n${body.take(1500)}"
            val raw = AiClient.complete(
                provider, s.keyFor(provider), s.effectiveLightModelFor(provider),
                CONFIRM_BILL_SYSTEM, userPrompt,
                thinking = AiThinking.NONE,
                jsonResponse = true,
            )
            val json = AiClient.extractJson(raw) ?: return true
            json.optBoolean("is_bill", true)
        } catch (e: Exception) {
            FailLog.add(context, "Triagem de conta (IA)", AiClient.friendly(e))
            true
        }
    }

    fun fromNotification(
        context: Context, text: String, origin: String, strict: Boolean = false,
        receivedOn: LocalDate = LocalDate.now(), why: (String) -> Unit = {},
    ): Suggestion? {
        if (BillDetails.isIncomingSaleOrCredit(text)) {
            val lower = text.lowercase(Locale.ROOT)
            val hasShippingDuty = Regex("\\b(?:envie|postar|postagem|entregar até|despachar)\\b").containsMatchIn(lower)
            if (!hasShippingDuty) return null.also { why("venda/recebimento (não é conta a pagar)") }
        }
        if (BillDetails.isPromotionalOrNewsletter(text, origin)) {
            return null.also { why("promoção/newsletter (ignorado)") }
        }
        if (BillDetails.isPriceOrAutoDebitNotice(text)) {
            return null.also { why("aviso de preço/termos (ignorado)") }
        }
        val r = RuleParser.parse(text, receivedOn)
        val request = hasDirectRequest(text)
        val invite = !strict && hasInviteSignal(text)
        val hasWhen = r.date != null || r.time != null
        val datedRequest = (request || invite) && hasWhen
        if (request && !datedRequest && !strict && IN_PERSON.containsMatchIn(text)) {
            return null.also { why("pedido aguardando data ou horário") }
        }
        val s = Settings(context)
        // Com IA ligada, mensagens pessoais e e-mails com data/hora futura + sinal de compromisso/convite/pedido
        // passam pelo modelo leve decidir (evita descartar confirmações de consulta/voo/reunião por e-mail antes da IA).
        val emailCandidate = strict && hasWhen && (r.hasKeyword || request || hasInviteSignal(text) || EMAIL_COMMITMENT.containsMatchIn(text))
        val personalCandidate = !strict && hasWhen && (RuleParser.isStrong(r) || request || invite || text.length in 12..320)
        val candidateForAi = s.aiLightReady && (personalCandidate || emailCandidate)
        if (!RuleParser.isStrong(r) && !request && !datedRequest && !candidateForAi) {
            return null.also { why("sem data/hora ou pedido direto") }
        }
        if (strict && !r.hasKeyword && !request && !hasWhen && !emailCandidate) return null.also { why("e-mail sem compromisso ou pedido") }
        val today = LocalDate.now()
        val effectiveDate = r.date ?: receivedOn
        if (hasWhen && effectiveDate.isBefore(today)) {
            return null.also { why("data já passou") }
        }
        if (effectiveDate == today && r.time != null && r.time.isBefore(LocalTime.now())) {
            return null.also { why("horário já passou") }
        }
        val canUseRules = if (strict) {
            EMAIL_COMMITMENT.containsMatchIn(text) && hasWhen
        } else {
            (r.hasKeyword && RuleParser.isStrong(r)) || (request && hasWhen)
        }
        if (!s.aiLightReady) {
            return if (canUseRules) rules(text, origin, receivedOn)
            else null.also { why("sem regra local conclusiva") }
        }
        return try {
            ai(context, text, origin, light = true, receivedOn = receivedOn)
                .also { if (it == null) why("IA: não parece compromisso seu") }
        } catch (e: Exception) {
            FailLog.add(context, "Leitura de mensagens (IA)", AiClient.friendly(e))
            if (canUseRules) rules(text, origin, receivedOn) else null.also { why("IA indisponível: ${AiClient.friendly(e)}") }
        }
    }
}
