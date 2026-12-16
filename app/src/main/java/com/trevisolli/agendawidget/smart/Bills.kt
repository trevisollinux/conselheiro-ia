package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.AtomicJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

/** Contas a pagar: boleto (44/47/48 dígitos), PIX copia e cola / QR Code Pix (BolePix) e cobranças diretas. */
object Bills {
    data class Bill(
        val id: String = UUID.randomUUID().toString(),
        val payee: String,
        val value: String?,
        val due: LocalDate?,
        val code: String,
        val kind: String, // "boleto", "pix", "pix_key" ou "payment"
        val addedAt: Long = System.currentTimeMillis(),
        val title: String? = null,
        val sourceId: String? = null,
        val paid: Boolean = false,
        /** Em boletos híbridos (BolePix), guarda o Pix Copia e Cola extraído do QR Code junto com o boleto. */
        val pixCode: String = "",
        /** Nome oficial do recebedor (tag 59 do QR Pix ou Cedente/Beneficiário lido no PDF/texto). */
        val beneficiary: String? = null,
        /** Banco emissor ou segmento FEBRABAN (ex.: "Itaú", "Bradesco", "Energia / Gás"). */
        val institution: String? = null,
        /** Referência / descrição extra (assunto do e-mail, serviço, origem PDF). */
        val note: String? = null,
    )

    /** Preserva espaços do beneficiário e tolera quebra de linha em e-mails/OCR (validado por CRC16 em parsePixEmv). */
    private val PIX = Regex("000201[\\s\\S]{40,650}?6304[0-9A-Fa-f]{4}")
    private val VALUE = Regex("R\\$\\s*(\\d+(?:\\.\\d{3})*(?:,\\d{2})?)(?![\\d,])")
    private val DUE = Regex("(venc\\w*|pagar at[eé]|pag[aá]vel at[eé]|vence em)\\D{0,20}(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?", RegexOption.IGNORE_CASE)
    private val RELATIVE_DUE = Regex("(?:vence|vencimento|pagar at[eé]|at[eé])\\s+(?:em\\s+)?(hoje|amanh[aã]|segunda|ter[cç]a|quarta|quinta|sexta|s[aá]bado|domingo)", RegexOption.IGNORE_CASE)
    private val PAYMENT_REQUEST = Regex(
        "^(?:assunto:\\s*)?pagar\\s+|\\b(?:cobran[cç]a|valor (?:a pagar|em aberto)|pix pendente|pagamento pendente)\\b|" +
            "\\b(?:consegue|pode|precisa|favor|lembre de|tem que)\\s+(?:me\\s+)?(?:pagar|fazer (?:o |um )?pix)\\b|" +
            "\\b(?:pagar at[eé]|vence em|vencimento)\\b",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
    )
    private val PAID = Regex(
        "\\b(?:comprovante|recibo|(?:pix|pagamento|transfer[eê]ncia)\\s+(?:j[aá]\\s+)?(?:recebid[oa]|realizad[oa]|efetuad[oa]|confirmad[oa]|conclu[ií]d[oa])|" +
            "(?:j[aá]\\s+)?(?:foi pago|j[aá] paguei|j[aá] mandei o pix)|cobran[cç]a (?:foi )?cancelada)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val KEY = Regex(
        "(?:chave(?:\\s+(?:do\\s+)?pix)?|pix)\\s*[:=]\\s*" +
            "([a-z0-9._%+\\-]+@[a-z0-9.\\-]+\\.[a-z]{2,}|[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}|" +
            "\\+?\\d[\\d .()\\-]{8,20}\\d)(?=\\s|[.,;]|$)",
        RegexOption.IGNORE_CASE,
    )
    private val TITLE = Regex("^pagar[ \\t]+[^\\n:;.,]{2,60}", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val QUOTED_HEADER = Regex("(?i)^(?:em|on) .{4,220} (?:escreveu|wrote):$")
    private val PRECISION = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val SHORT_DUE = DateTimeFormatter.ofPattern("dd/MM")

    internal fun hasPaymentRequest(text: String) =
        !BillDetails.isIncomingSaleOrCredit(text) && PAYMENT_REQUEST.containsMatchIn(text.trim())
    internal fun hasPaymentDetails(text: String) = VALUE.containsMatchIn(text) || KEY.containsMatchIn(text)

    fun find(
        text: String, payee: String, today: LocalDate = LocalDate.now(),
        allowTextRequest: Boolean = true,
    ): List<Bill> {
        val cleaned = BillDetails.cleanSpaces(text)
        // Vendas feitas pelo usuário, repasses e Pix recebido nunca viram conta a pagar.
        if (BillDetails.isSellerOrIncomingOnly(cleaned)) return emptyList()

        // O histórico citado numa resposta ("Certo, já paguei.\n> Pagar...") não é cobrança nova.
        val freshText = cleaned.lineSequence()
            .takeWhile { line ->
                !line.trimStart().startsWith('>') && !line.startsWith("-----Original Message") &&
                    !line.trim().matches(QUOTED_HEADER)
            }
            .joinToString("\n").trim()

        val ban = PAID.find(freshText)
        if (ban != null && (ban.value.lowercase(Locale.ROOT) !in setOf("comprovante", "recibo") ||
                ban.range.first == 0 || !PAYMENT_REQUEST.containsMatchIn(freshText))) return emptyList()

        // Se o topo não diz que já foi pago e alguém encaminhou um boleto/Pix abaixo, aproveita os códigos do encaminhamento.
        // Só aproveita códigos do trecho encaminhado se nem o topo nem a citação disserem que já foi pago.
        val codeSearchText = if (freshText.length < cleaned.length && PAID.find(freshText) == null &&
            PAID.find(cleaned) == null &&
            BillDetails.findBoletos(freshText, today).isEmpty() && !PIX.containsMatchIn(freshText)
        ) cleaned else freshText

        val textValue = VALUE.find(codeSearchText)?.groupValues?.get(1)?.let { "R$ $it" }
        val textDue = DUE.find(codeSearchText)?.let { m ->
            val d = m.groupValues[2].toInt()
            val mo = m.groupValues[3].toInt()
            val explicitYear = m.groupValues[4].takeIf { it.isNotBlank() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            if (explicitYear != null) {
                runCatching { LocalDate.of(explicitYear, mo, d) }.getOrNull()
            } else {
                // "Vencimento 05/01" recebido em dezembro vira janeiro do ano seguinte.
                runCatching {
                    val candidate = LocalDate.of(today.year, mo, d)
                    if (candidate.isBefore(today.minusDays(60))) candidate.plusYears(1) else candidate
                }.getOrNull()
            }
        } ?: RELATIVE_DUE.find(codeSearchText)?.let { RuleParser.parse(it.groupValues[1], today).date }

        val title = TITLE.find(freshText)?.value?.substringBefore("R$")?.trim()?.takeUnless {
            it.startsWith("pagar até", ignoreCase = true) || it.startsWith("pagar ate", ignoreCase = true)
        }?.replaceFirstChar { it.uppercase() }

        val docBeneficiary = BillDetails.extractBeneficiary(codeSearchText)
        val docReference = BillDetails.extractReference(codeSearchText)
            ?: codeSearchText.lineSequence().firstOrNull()?.trim()
                ?.takeIf { it.length in 5..72 && !it.contains("000201") && it.count(Char::isDigit) < 15 && !it.equals(payee, ignoreCase = true) }

        val pixList = PIX.findAll(codeSearchText).mapNotNull { match ->
            BillDetails.parsePixEmv(match.value)
        }.distinctBy { it.payload }.toList()

        val boletos = BillDetails.findBoletos(codeSearchText, today)

        // Caso especial "BolePix" (boleto híbrido com QR Code Pix + linha digitável na mesma cobrança):
        // une os dois num único card rico, com botão de Pix em destaque + botão de copiar boleto!
        // Prioriza valor/vencimento codificados no EMV/FEBRABAN (evita pegar "Multa R$ 2,00" do texto).
        if (boletos.size == 1 && pixList.size == 1) {
            val bol = boletos.single()
            val pix = pixList.single()
            return listOf(
                Bill(
                    payee = payee,
                    value = pix.value ?: bol.value ?: textValue,
                    due = bol.due ?: textDue,
                    code = bol.code,
                    kind = "boleto",
                    title = title,
                    pixCode = pix.payload,
                    beneficiary = pix.beneficiary ?: docBeneficiary,
                    institution = bol.institution,
                    note = pix.description ?: docReference,
                ),
            )
        }

        val coded = pixList.map { pix ->
            Bill(
                payee = payee,
                value = pix.value ?: textValue,
                due = textDue,
                code = pix.payload,
                kind = "pix",
                title = title,
                beneficiary = pix.beneficiary ?: docBeneficiary,
                note = pix.description ?: docReference,
            )
        } + boletos.map { bol ->
            Bill(
                payee = payee,
                value = bol.value ?: textValue,
                due = bol.due ?: textDue,
                code = bol.code,
                kind = "boleto",
                title = title,
                beneficiary = docBeneficiary,
                institution = bol.institution,
                note = docReference,
            )
        }
        if (coded.isNotEmpty()) return coded.distinctBy { it.code }

        // Sem código de boleto/Pix validado, estornos/reembolsos/cashback não viram conta a pagar.
        if (BillDetails.isIncomingSaleOrCredit(cleaned)) return emptyList()

        if (!allowTextRequest || !PAYMENT_REQUEST.containsMatchIn(freshText)) return emptyList()
        val key = KEY.find(freshText)?.groupValues?.get(1)?.takeIf {
            '@' in it || it.length == 36 || it.count(Char::isDigit) in setOf(11, 14) ||
                (it.startsWith('+') && it.count(Char::isDigit) in 10..15)
        }
        if (key == null && textValue == null) return emptyList()
        return listOf(
            Bill(
                payee = payee,
                value = textValue,
                due = textDue,
                code = key.orEmpty(),
                kind = if (key == null) "payment" else "pix_key",
                title = title,
                beneficiary = docBeneficiary,
                note = docReference,
            ),
        )
    }

    private fun file(context: Context) = File(context.filesDir, "bills.json")

    private fun stored(context: Context): List<Bill> {
        val raw = AtomicJson.readText(file(context)) ?: return emptyList()
        val entries = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until entries.length()).mapNotNull { idx ->
            runCatching {
                val it = entries.getJSONObject(idx)
                Bill(
                    id = it.getString("id"),
                    payee = it.getString("payee"),
                    value = it.optString("value").ifBlank { null },
                    due = it.optString("due").ifBlank { null }?.let { d -> runCatching { LocalDate.parse(d) }.getOrNull() },
                    code = it.optString("code"),
                    kind = it.optString("kind"),
                    addedAt = it.optLong("addedAt"),
                    title = it.optString("title").ifBlank { null },
                    sourceId = it.optString("sourceId").ifBlank { null },
                    paid = it.optBoolean("paid"),
                    pixCode = it.optString("pixCode"),
                    beneficiary = it.optString("beneficiary").ifBlank { null },
                    institution = it.optString("institution").ifBlank { null },
                    note = it.optString("note").ifBlank { null },
                )
            }.getOrNull()
        }
    }

    @Synchronized
    fun all(context: Context): List<Bill> = runCatching { stored(context).filterNot { it.paid } }.getOrDefault(emptyList())

    private fun sameBill(existing: Bill, candidate: Bill): Boolean {
        val candidateUnique = if (candidate.kind == "boleto" || candidate.kind == "pix") candidate.code else ""
        val existingUnique = if (existing.kind == "boleto" || existing.kind == "pix") existing.code else ""
        if (candidateUnique.isNotBlank() && (existingUnique == candidateUnique || existing.pixCode == candidateUnique)) return true
        if (candidate.pixCode.isNotBlank() && (existing.pixCode == candidate.pixCode || existingUnique == candidate.pixCode)) return true
        // Chegou aqui com os dois códigos preenchidos: são boletos/Pix diferentes, ainda que do mesmo e-mail.
        if (candidateUnique.isNotBlank() && existingUnique.isNotBlank()) return false
        if (existing.kind != candidate.kind) return false
        if (candidate.sourceId != null && candidate.sourceId == existing.sourceId) return true
        return !existing.paid && existing.payee.equals(candidate.payee, ignoreCase = true) &&
            existing.title == candidate.title && existing.value == candidate.value && existing.due == candidate.due &&
            existing.code == candidate.code && candidate.addedAt - existing.addedAt in 0..86_400_000L
    }

    data class Scan(val matched: Boolean, val fresh: List<Bill>)

    /** Conta já paga permanece identificável para que reprocessar a mensagem não a reabra. */
    @Synchronized
    fun scan(
        context: Context, text: String, payee: String, receivedAt: Long, sourceId: String?, allowTextRequest: Boolean,
    ): Scan {
        val today = java.time.Instant.ofEpochMilli(receivedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val current = stored(context)
        val detected = find(text, payee, today, allowTextRequest).map { it.copy(addedAt = receivedAt, sourceId = sourceId) }
        val fresh = detected.filter { bill -> current.none { sameBill(it, bill) } }
        if (fresh.isNotEmpty()) save(context, current + fresh)
        return Scan(detected.isNotEmpty(), fresh)
    }

    @Synchronized
    fun add(context: Context, bill: Bill) {
        val current = stored(context)
        val prior = current.firstOrNull { sameBill(it, bill) }
        if (prior?.paid == true) return
        val merged = if (prior != null) {
            bill.copy(
                id = prior.id,
                sourceId = prior.sourceId ?: bill.sourceId,
                pixCode = bill.pixCode.ifBlank { prior.pixCode },
                beneficiary = bill.beneficiary ?: prior.beneficiary,
                institution = bill.institution ?: prior.institution,
                note = bill.note ?: prior.note,
            )
        } else bill
        save(context, current.filterNot { it.id == prior?.id } + merged)
    }

    @Synchronized
    fun remove(context: Context, id: String) = save(context, stored(context).map { if (it.id == id) it.copy(paid = true) else it })

    fun isPix(bill: Bill): Boolean = bill.kind == "pix" || bill.kind == "pix_key"
    fun hasPix(bill: Bill): Boolean = isPix(bill) || bill.pixCode.isNotBlank()
    fun hasBoleto(bill: Bill): Boolean = bill.kind == "boleto" && bill.code.isNotBlank()
    fun isHybridBolePix(bill: Bill): Boolean = hasBoleto(bill) && bill.pixCode.isNotBlank()

    /** Código Pix pronto para copiar (em BolePix vem de [Bill.pixCode]; em Pix puro, de [Bill.code]). */
    fun pixPayload(bill: Bill): String = bill.pixCode.ifBlank { if (isPix(bill)) bill.code else "" }

    /** Nome principal exibido: prioriza título ("Pagar creche"), depois beneficiário oficial do QR/PDF, depois remetente. */
    fun displayName(b: Bill): String =
        b.title ?: b.beneficiary ?: b.payee.take(48)

    /** Etiqueta curta do tipo + banco (ex.: "⚡ Boleto com Pix · Itaú", "📋 Boleto · Bradesco", "⚡ Pix"). */
    fun badge(b: Bill): String = when {
        isHybridBolePix(b) -> "⚡ Boleto com Pix" + (b.institution?.let { " · $it" } ?: "")
        b.kind == "boleto" -> "📋 Boleto" + (b.institution?.let { " · $it" } ?: "")
        b.kind == "pix" -> "⚡ Pix Copia e Cola"
        b.kind == "pix_key" -> "🔑 Chave Pix"
        else -> "💸 Pagamento"
    }

    /** Status amigável do vencimento ("Vence hoje", "Vence amanhã", "Em 4 dias · 09/12", "Vencida há 2 dias"). */
    fun dueStatus(due: LocalDate?, today: LocalDate = LocalDate.now()): String {
        if (due == null) return "sem vencimento informado"
        val diff = ChronoUnit.DAYS.between(today, due)
        return when {
            diff < -1L -> "vencida há ${-diff} dias (${due.format(SHORT_DUE)})"
            diff == -1L -> "vencida ontem (${due.format(SHORT_DUE)})"
            diff == 0L -> "vence hoje (${due.format(SHORT_DUE)})"
            diff == 1L -> "vence amanhã (${due.format(SHORT_DUE)})"
            diff in 2..14 -> "em $diff dias · ${due.format(SHORT_DUE)}"
            else -> "vence ${due.format(PRECISION)}"
        }
    }

    /** Linha secundária de contexto (remetente, referência/assunto, chave). */
    fun subtitle(b: Bill): String? {
        val shown = displayName(b).lowercase(Locale.ROOT)
        val parts = mutableListOf<String>()
        b.note?.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) != shown }?.let { parts += it.take(55) }
        b.payee.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) !in shown && !shown.contains(it.lowercase(Locale.ROOT)) }
            ?.let { parts += "de ${it.take(32)}" }
        return parts.distinct().joinToString(" · ").ifBlank { null }
    }

    fun label(b: Bill): String = listOfNotNull(
        displayName(b),
        b.institution?.takeIf { it.lowercase(Locale.ROOT) !in displayName(b).lowercase(Locale.ROOT) },
        b.value,
        dueStatus(b.due),
    ).joinToString(" · ")

    /** Botões de cópia rápida (em BolePix mostra tanto o Pix quanto o boleto!). */
    fun copyActions(b: Bill): List<QuickAction> = buildList {
        val pix = pixPayload(b)
        if (pix.isNotBlank()) add(QuickAction(QuickAction.COPY, "⚡ Copiar Pix", pix))
        if (hasBoleto(b)) add(QuickAction(QuickAction.COPY, if (pix.isNotBlank()) "📋 Boleto" else "📋 Copiar boleto", b.code))
        else if (b.code.isNotBlank() && pix.isBlank()) add(QuickAction(QuickAction.COPY, "📋 Copiar código", b.code))
    }

    fun notify(context: Context, b: Bill) {
        val heading = when {
            isHybridBolePix(b) -> "⚡ Boleto com Pix" + (b.institution?.let { " · $it" } ?: "")
            b.kind == "boleto" -> "💸 Boleto" + (b.institution?.let { " · $it" } ?: "")
            else -> "💸 Conta a pagar"
        }
        val body = buildString {
            append(displayName(b))
            b.value?.let { append(" · ").append(it) }
            append("\n").append(dueStatus(b.due).replaceFirstChar { it.uppercase() })
            subtitle(b)?.let { append("\n").append(it) }
        }
        Notify.post(context, "bills", "Contas a pagar", b.id.hashCode(), heading, body, copyActions(b))
    }

    private fun save(context: Context, list: List<Bill>) {
        // Mantém contas pagas por 90 dias para evitar reabrir o mesmo boleto sem crescer o arquivo indefinidamente.
        val paidCutoff = System.currentTimeMillis() - 90L * 86_400_000L
        val pruned = list.filter { !it.paid || it.addedAt >= paidCutoff }
        val data = JSONArray().apply {
            pruned.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("payee", it.payee)
                        .put("value", it.value ?: "")
                        .put("due", it.due?.toString() ?: "")
                        .put("code", it.code)
                        .put("kind", it.kind)
                        .put("addedAt", it.addedAt)
                        .put("title", it.title ?: "")
                        .put("sourceId", it.sourceId ?: "")
                        .put("paid", it.paid)
                        .put("pixCode", it.pixCode)
                        .put("beneficiary", it.beneficiary ?: "")
                        .put("institution", it.institution ?: "")
                        .put("note", it.note ?: ""),
                )
            }
        }.toString()
        AtomicJson.writeText(file(context), data)
    }
}
