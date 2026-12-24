package com.trevisolli.agendawidget.smart

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.trevisolli.agendawidget.data.AtomicJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.net.URLEncoder
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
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
        /** Conta descartada pelo usuário (não era conta real; nunca entra em gastos nem reabre). */
        val dismissed: Boolean = false,
        /** Momento em que o usuário marcou como paga (para a memória de gastos). */
        val paidAt: Long? = null,
        /** Canal de origem (ex.: "Gmail", "WhatsApp", "PDF compartilhado", "Print"). */
        val origin: String? = null,
        /** Endereço de e-mail real do remetente (quando veio por IMAP/e-mail). */
        val senderAddress: String? = null,
        /** Assunto do e-mail ou título do documento original. */
        val sourceSubject: String? = null,
        /** Trecho limpo da mensagem original para validar de onde veio a cobrança. */
        val sourceSnippet: String? = null,
        /** Link direto da fatura/boleto encontrado na mensagem ou HTML do e-mail. */
        val sourceUrl: String? = null,
        /** Nome do arquivo PDF salvo em filesDir/bill_docs/. */
        val attachmentPath: String? = null,
        /** Nome amigável do anexo PDF original. */
        val attachmentName: String? = null,
    )

    /** Metadados de comprovação e PDF original passados durante a captura. */
    data class OriginMeta(
        val origin: String? = null,
        val senderAddress: String? = null,
        val sourceSubject: String? = null,
        val sourceSnippet: String? = null,
        val sourceUrl: String? = null,
        val pdfBytes: ByteArray? = null,
        val pdfName: String? = null,
    )

    private val ptBr = Locale("pt", "BR")
    private val moneyFormat = ThreadLocal.withInitial { DecimalFormat("#,##0.00", DecimalFormatSymbols(ptBr)) }
    private val MONTH_MAP = mapOf(
        "janeiro" to 1, "jan" to 1,
        "fevereiro" to 2, "fev" to 2,
        "marco" to 3, "mar" to 3,
        "abril" to 4, "abr" to 4,
        "maio" to 5, "mai" to 5,
        "junho" to 6, "jun" to 6,
        "julho" to 7, "jul" to 7,
        "agosto" to 8, "ago" to 8,
        "setembro" to 9, "set" to 9,
        "outubro" to 10, "out" to 10,
        "novembro" to 11, "nov" to 11,
        "dezembro" to 12, "dez" to 12,
    )

    /** Preserva espaços do beneficiário e tolera quebra de linha em e-mails/OCR (validado por CRC16 em parsePixEmv). */
    private val PIX = Regex("000201[\\s\\S]{40,650}?6304[0-9A-Fa-f]{4}")
    private val VALUE = Regex("R\\$\\s*(\\d+(?:\\.\\d{3})*(?:,\\d{2})?)(?![\\d,])")
    private val AMOUNT_DIGITS = Regex("(\\d{1,3}(?:\\.\\d{3})*(?:,\\d{2})?|\\d+(?:[.,]\\d{1,2})?)")
    private val DUE = Regex("(venc\\w*|pagar at[eé]|pag[aá]vel at[eé]|vence(?:r[aá])?\\s+(?:em|dia|no dia))\\D{0,20}(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?", RegexOption.IGNORE_CASE)
    private val DUE_TEXT_MONTH = Regex(
        "(venc\\w*|pagar at[eé]|pag[aá]vel at[eé]|vence(?:r[aá])?\\s+(?:em|dia|no dia))\\D{0,20}(\\d{1,2})\\s*(?:de\\s+|/|-)\\s*(janeiro|fevereiro|mar[cç]o|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro|jan|fev|mar|abr|mai|jun|jul|ago|set|out|nov|dez)\\.?(?:\\s*(?:de\\s+|/|-)\\s*(\\d{2,4}))?(?![a-zA-Z])",
        RegexOption.IGNORE_CASE,
    )
    private val RELATIVE_DUE = Regex("(?:vence|vencimento|pagar at[eé]|at[eé])\\s+(?:em\\s+)?(hoje|amanh[aã]|segunda|ter[cç]a|quarta|quinta|sexta|s[aá]bado|domingo)", RegexOption.IGNORE_CASE)
    private val PAYMENT_REQUEST = Regex(
        "^(?:assunto:\\s*)?pagar\\s+|" +
            "(?:consegue|pode|favor|por favor|lembre(?:-se)? de|n[aã]o esque[cç]a de)\\s+(?:me\\s+)?(?:pagar|fazer (?:o |um )?pix)\\b|" +
            "(?:^|\\b(?:voc[eê]|vc)\\s+)(?:precisa|tem que|deve)\\s+(?:me\\s+)?(?:pagar|fazer (?:o |um )?pix)\\b|" +
            "\\b(?:valor (?:a pagar|em aberto|total da fatura|da fatura|do boleto)|pix pendente|pagamento pendente|" +
            "cobran[cç]a (?:em aberto|pendente|vencida)|" +
            "pague (?:seu cart[aã]o|sua fatura|sua conta|o boleto|seu boleto)|" +
            "fatura (?:fechada|dispon[ií]vel|em aberto|vencida|vence))\\b|" +
            "\\b(?:pagar at[eé]|vence(?:r[aá])?\\s+(?:em|dia|no dia|hoje|amanh[aã])|aviso de vencimento|vencimento(?:\\s+em|\\s*:|\\s+\\d))\\b",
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
        !BillDetails.isIncomingSaleOrCredit(text) &&
            !BillDetails.isPromotionalOrNewsletter(text) &&
            !BillDetails.isPriceOrAutoDebitNotice(text) &&
            PAYMENT_REQUEST.containsMatchIn(text.trim())
    internal fun hasPaymentDetails(text: String) = VALUE.containsMatchIn(text) || KEY.containsMatchIn(text)

    fun find(
        text: String, payee: String, today: LocalDate = LocalDate.now(),
        allowTextRequest: Boolean = true,
        isEmail: Boolean = false,
        isBulk: Boolean = false,
        senderAddress: String? = null,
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
            resolveDueDate(d, mo, explicitYear, today)
        } ?: DUE_TEXT_MONTH.find(codeSearchText)?.let { m ->
            val d = m.groupValues[2].toInt()
            val mo = MONTH_MAP[BillDetails.norm(m.groupValues[3])] ?: return@let null
            val explicitYear = m.groupValues[4].takeIf { it.isNotBlank() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            resolveDueDate(d, mo, explicitYear, today)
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

        // Sem código de boleto/Pix validado, estornos, avisos de preço, redes sociais, promoções e newsletters não viram conta a pagar.
        if (BillDetails.isIncomingSaleOrCredit(cleaned)) return emptyList()
        if (BillDetails.isPriceOrAutoDebitNotice(freshText)) return emptyList()
        if (BillDetails.isSocialOrNewsletterSender(payee, senderAddress)) return emptyList()

        val explicitBilling = BillDetails.hasExplicitBillingHeader(freshText)
        if (isBulk && !explicitBilling) return emptyList()
        if (BillDetails.isPromotionalOrNewsletter(freshText, payee, senderAddress)) {
            if (!explicitBilling || BillDetails.hasPromotionalTop(freshText)) return emptyList()
        }

        val key = KEY.find(freshText)?.groupValues?.get(1)?.takeIf {
            '@' in it || it.length == 36 || it.count(Char::isDigit) in setOf(11, 14) ||
                (it.startsWith('+') && it.count(Char::isDigit) in 10..15)
        }
        val requestScope = if (isEmail && key == null) freshText.take(1500) else freshText
        if (!allowTextRequest || !PAYMENT_REQUEST.containsMatchIn(requestScope)) return emptyList()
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

    private fun resolveDueDate(day: Int, month: Int, explicitYear: Int?, today: LocalDate): LocalDate? =
        if (explicitYear != null) {
            runCatching { LocalDate.of(explicitYear, month, day) }.getOrNull()
        } else {
            // "Vencimento 05/01" recebido em dezembro vira janeiro do ano seguinte.
            runCatching {
                val candidate = LocalDate.of(today.year, month, day)
                if (candidate.isBefore(today.minusDays(60))) candidate.plusYears(1) else candidate
            }.getOrNull()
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
                    dismissed = it.optBoolean("dismissed", false),
                    paidAt = it.optLong("paidAt", 0L).takeIf { ts -> ts > 0L },
                    origin = it.optString("origin").ifBlank { null },
                    senderAddress = it.optString("senderAddress").ifBlank { null },
                    sourceSubject = it.optString("sourceSubject").ifBlank { null },
                    sourceSnippet = it.optString("sourceSnippet").ifBlank { null },
                    sourceUrl = it.optString("sourceUrl").ifBlank { null },
                    attachmentPath = it.optString("attachmentPath").ifBlank { null },
                    attachmentName = it.optString("attachmentName").ifBlank { null },
                )
            }.getOrNull()
        }
    }

    @Synchronized
    fun all(context: Context): List<Bill> =
        runCatching { stored(context).filterNot { it.paid || it.dismissed } }.getOrDefault(emptyList())

    /** Contas pagas (mais recentes primeiro), preservadas na memória de gastos por 400 dias. */
    @Synchronized
    fun paidHistory(context: Context): List<Bill> = runCatching {
        stored(context).filter { it.paid && !it.dismissed }.sortedByDescending { it.paidAt ?: it.addedAt }
    }.getOrDefault(emptyList())

    /** Todas as contas abertas e pagas (exclui apenas as ignoradas pelo usuário). */
    @Synchronized
    fun allWithHistory(context: Context): List<Bill> =
        runCatching { stored(context).filterNot { it.dismissed } }.getOrDefault(emptyList())

    private fun sameBill(existing: Bill, candidate: Bill): Boolean {
        val candidateUnique = if (candidate.kind == "boleto" || candidate.kind == "pix") candidate.code else ""
        val existingUnique = if (existing.kind == "boleto" || existing.kind == "pix") existing.code else ""
        if (candidateUnique.isNotBlank() && (existingUnique == candidateUnique || existing.pixCode == candidateUnique)) return true
        if (candidate.pixCode.isNotBlank() && (existing.pixCode == candidate.pixCode || existingUnique == candidate.pixCode)) return true
        // Chegou aqui com os dois códigos preenchidos: são boletos/Pix diferentes, ainda que do mesmo e-mail.
        if (candidateUnique.isNotBlank() && existingUnique.isNotBlank()) return false
        if (existing.kind != candidate.kind) return false
        if (candidate.sourceId != null && candidate.sourceId == existing.sourceId) return true
        return !existing.paid && !existing.dismissed && existing.payee.equals(candidate.payee, ignoreCase = true) &&
            existing.title == candidate.title && existing.value == candidate.value && existing.due == candidate.due &&
            existing.code == candidate.code && candidate.addedAt - existing.addedAt in 0..86_400_000L
    }

    data class Scan(val matched: Boolean, val fresh: List<Bill>)

    private const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
    private val URL_REGEX = Regex("https://[^\\s<>\"'()\\]]+", RegexOption.IGNORE_CASE)
    private val URL_NOISE = Regex(
        "(?:unsubscribe|descadastr|optout|opt-out|tracking|open\\.gif|pixel|facebook\\.com|instagram\\.com|" +
            "twitter\\.com|x\\.com/|linkedin\\.com|youtube\\.com|youtu\\.be|w3\\.org|schemas\\.|" +
            "\\.(?:png|jpg|jpeg|gif|svg|css|ico|woff2?)(?:\\?|$))",
        RegexOption.IGNORE_CASE,
    )
    private val URL_BILL_PRIORITY = Regex(
        "(?:boleto|fatura|pagar|pagamento|pix|cobranca|cobran|invoice|bill|2via|segunda-via|\\.pdf(?:\\?|$))",
        RegexOption.IGNORE_CASE,
    )

    private fun docsDir(context: Context): File = File(context.filesDir, "bill_docs").apply { mkdirs() }

    private fun saveAttachmentBytes(context: Context, billId: String, bytes: ByteArray): String? {
        if (bytes.isEmpty() || bytes.size > MAX_ATTACHMENT_BYTES) return null
        return runCatching {
            val fileName = "${billId.replace(Regex("[^a-zA-Z0-9_-]"), "")}.pdf"
            File(docsDir(context), fileName).writeBytes(bytes)
            fileName
        }.getOrNull()
    }

    private fun deleteUnusedAttachments(context: Context, remaining: List<Bill>) {
        val dir = File(context.filesDir, "bill_docs")
        if (!dir.exists()) return
        val used = remaining.mapNotNull { it.attachmentPath }.toSet()
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in used) runCatching { f.delete() }
        }
    }

    fun attachmentFile(context: Context, b: Bill): File? {
        val name = b.attachmentPath?.takeIf { it.isNotBlank() } ?: return null
        val safeName = File(name).name
        val f = File(File(context.filesDir, "bill_docs"), safeName)
        return f.takeIf { it.exists() && it.isFile }
    }

    fun openAttachment(context: Context, b: Bill): Boolean {
        val file = attachmentFile(context, b) ?: return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    internal fun extractSourceUrl(text: String): String? {
        val candidates = URL_REGEX.findAll(text)
            .map { it.value.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'') }
            .filter { it.length in 12..600 && !URL_NOISE.containsMatchIn(it) }
            .distinct()
            .toList()
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { URL_BILL_PRIORITY.containsMatchIn(it) } ?: candidates.first()
    }

    internal fun cleanSnippet(text: String, maxChars: Int = 550): String? {
        if (text.isBlank()) return null
        val masked = PIX.replace(text, "[código Pix]")
            .replace(Regex("[ \\t\\r]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        if (masked.length < 4) return null
        return if (masked.length <= maxChars) masked else masked.take(maxChars - 1).trimEnd() + "…"
    }

    internal fun gmailSearchUrl(b: Bill): String? {
        val isGmail = b.origin.equals("Gmail", ignoreCase = true) || b.senderAddress != null
        if (!isGmail) return null
        val parts = buildList {
            b.senderAddress?.takeIf { it.isNotBlank() }?.let { add("from:$it") }
            val term = b.sourceSubject?.takeIf { it.isNotBlank() } ?: b.payee.takeIf { it.isNotBlank() }
            if (term != null) {
                val cleaned = term.replace("\"", "").trim().take(60)
                if (cleaned.isNotBlank()) add(if (' ' in cleaned) "\"$cleaned\"" else cleaned)
            }
        }
        if (parts.isEmpty()) return null
        val encoded = URLEncoder.encode(parts.joinToString(" "), "UTF-8")
        return "https://mail.google.com/mail/u/0/#search/$encoded"
    }

    fun originSummary(b: Bill): String? {
        val parts = buildList {
            b.origin?.takeIf { it.isNotBlank() }?.let { add(it) }
            val who = b.senderAddress?.takeIf { it.isNotBlank() }
                ?: b.payee.takeIf { it.isNotBlank() && !it.equals(b.origin, ignoreCase = true) }
            who?.let { add(it.take(40)) }
        }
        return parts.joinToString(" · ").ifBlank { null }
    }

    /** Registra contas já validadas evitando duplicatas e sem reabrir contas pagas ou ignoradas. */
    @Synchronized
    fun recordDetected(
        context: Context,
        detected: List<Bill>,
        receivedAt: Long,
        sourceId: String?,
        meta: OriginMeta? = null,
    ): Scan {
        if (detected.isEmpty()) return Scan(false, emptyList())
        val current = stored(context)
        val stamped = detected.map { b ->
            b.copy(
                addedAt = receivedAt,
                sourceId = sourceId,
                origin = meta?.origin ?: b.origin,
                senderAddress = meta?.senderAddress ?: b.senderAddress,
                sourceSubject = meta?.sourceSubject ?: b.sourceSubject,
                sourceSnippet = meta?.sourceSnippet ?: b.sourceSnippet,
                sourceUrl = meta?.sourceUrl ?: b.sourceUrl,
            )
        }
        val rawFresh = stamped.filter { bill -> current.none { sameBill(it, bill) } }
        val fresh = if (rawFresh.isNotEmpty() && meta?.pdfBytes != null) {
            val savedPath = saveAttachmentBytes(context, rawFresh.first().id, meta.pdfBytes)
            val savedName = meta.pdfName?.takeIf { it.isNotBlank() }?.take(120) ?: "boleto.pdf"
            rawFresh.mapIndexed { idx, b ->
                if (idx == 0 && savedPath != null) b.copy(attachmentPath = savedPath, attachmentName = savedName) else b
            }
        } else rawFresh
        if (fresh.isNotEmpty()) save(context, current + fresh)
        return Scan(true, fresh)
    }

    /** Conta já paga ou ignorada permanece identificável para que reprocessar a mensagem não a reabra. */
    fun scan(
        context: Context, text: String, payee: String, receivedAt: Long, sourceId: String?, allowTextRequest: Boolean,
        isEmail: Boolean = false, isBulk: Boolean = false, senderAddress: String? = null,
        meta: OriginMeta? = null,
    ): Scan {
        val today = Instant.ofEpochMilli(receivedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        val detected = find(text, payee, today, allowTextRequest, isEmail = isEmail, isBulk = isBulk, senderAddress = senderAddress)
        return recordDetected(context, detected, receivedAt, sourceId, meta)
    }

    @Synchronized
    fun add(context: Context, bill: Bill) {
        val current = stored(context)
        val prior = current.firstOrNull { sameBill(it, bill) }
        if (prior?.paid == true || prior?.dismissed == true) return
        val merged = if (prior != null) {
            bill.copy(
                id = prior.id,
                sourceId = prior.sourceId ?: bill.sourceId,
                pixCode = bill.pixCode.ifBlank { prior.pixCode },
                beneficiary = bill.beneficiary ?: prior.beneficiary,
                institution = bill.institution ?: prior.institution,
                note = bill.note ?: prior.note,
                origin = bill.origin ?: prior.origin,
                senderAddress = bill.senderAddress ?: prior.senderAddress,
                sourceSubject = bill.sourceSubject ?: prior.sourceSubject,
                sourceSnippet = bill.sourceSnippet ?: prior.sourceSnippet,
                sourceUrl = bill.sourceUrl ?: prior.sourceUrl,
                attachmentPath = bill.attachmentPath ?: prior.attachmentPath,
                attachmentName = bill.attachmentName ?: prior.attachmentName,
            )
        } else bill
        save(context, current.filterNot { it.id == prior?.id } + merged)
    }

    /** Marca como paga e preserva na memória de gastos (data do pagamento = [paidAt]). */
    @Synchronized
    fun markPaid(context: Context, id: String, paidAt: Long = System.currentTimeMillis()): Bill? {
        val current = stored(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val updated = target.copy(paid = true, dismissed = false, paidAt = paidAt)
        save(context, current.map { if (it.id == id) updated else it })
        return updated
    }

    /** Ignora uma conta/falso positivo: some da lista, nunca entra nos gastos e não reabre no reprocessamento. */
    @Synchronized
    fun dismiss(context: Context, id: String): Bill? {
        val current = stored(context)
        val target = current.firstOrNull { it.id == id } ?: return null
        val updated = target.copy(dismissed = true, paid = false, paidAt = null, attachmentPath = null, attachmentName = null)
        val next = current.map { if (it.id == id) updated else it }
        save(context, next)
        deleteUnusedAttachments(context, next)
        return updated
    }

    /** Registra manualmente um pagamento/gasto via conversa ou voz (ou quita uma conta aberta correspondente). */
    @Synchronized
    fun recordManualPaid(
        context: Context,
        payee: String,
        value: String?,
        paidDate: LocalDate = LocalDate.now(),
        note: String? = null,
    ): Bill {
        val current = stored(context)
        val q = BillDetails.norm(payee)
        val paidMillis = paidDate.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val match = current.firstOrNull { b ->
            !b.paid && !b.dismissed && q.isNotBlank() && (
                BillDetails.norm(displayName(b)).contains(q) ||
                    BillDetails.norm(b.payee).contains(q) ||
                    q.contains(BillDetails.norm(displayName(b)).takeIf { it.length >= 3 } ?: "\u0000")
                )
        }
        if (match != null) {
            val normalizedValue = value?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
                parseAmount(raw)?.let(::formatAmount) ?: raw
            }
            val updated = match.copy(
                paid = true,
                dismissed = false,
                paidAt = paidMillis,
                value = normalizedValue ?: match.value,
                note = note?.trim()?.takeIf { it.isNotBlank() } ?: match.note,
            )
            save(context, current.map { if (it.id == match.id) updated else it })
            return updated
        }
        val formattedValue = value?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            parseAmount(raw)?.let(::formatAmount) ?: raw
        }
        val created = Bill(
            payee = payee.trim().ifBlank { "Gasto" },
            value = formattedValue,
            due = paidDate,
            code = "",
            kind = "payment",
            addedAt = paidMillis,
            title = payee.trim().ifBlank { "Gasto" }.replaceFirstChar { it.uppercase() },
            paid = true,
            dismissed = false,
            paidAt = paidMillis,
            note = note?.trim()?.takeIf { it.isNotBlank() },
        )
        save(context, current + created)
        return created
    }

    /** Remove definitivamente um registro do histórico de gastos (ex.: marcado como pago por engano). */
    @Synchronized
    fun deleteFromHistory(context: Context, id: String) {
        val next = stored(context).filterNot { it.id == id }
        save(context, next)
        deleteUnusedAttachments(context, next)
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        markPaid(context, id)
    }

    // ---------- Memória de gastos ----------

    fun parseAmount(value: String?): BigDecimal? {
        if (value.isNullOrBlank()) return null
        val match = AMOUNT_DIGITS.find(value.replace("R$", "", ignoreCase = true).trim()) ?: return null
        val raw = match.groupValues[1]
        val normalized = when {
            ',' in raw && '.' in raw -> raw.replace(".", "").replace(',', '.')
            ',' in raw -> raw.replace(',', '.')
            '.' in raw && raw.substringAfterLast('.').length == 3 -> raw.replace(".", "")
            else -> raw
        }
        return normalized.toBigDecimalOrNull()?.takeIf { it > BigDecimal.ZERO }
    }

    fun formatAmount(amount: BigDecimal): String = "R$ " + moneyFormat.get()!!.format(amount)

    private fun billPaidDate(b: Bill, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(b.paidAt ?: b.addedAt).atZone(zone).toLocalDate()

    private fun sumAmounts(bills: List<Bill>): BigDecimal =
        bills.mapNotNull { parseAmount(it.value) }.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }

    fun spendingPromptBlock(context: Context, today: LocalDate = LocalDate.now()): String =
        spendingPromptBlock(allWithHistory(context), today)

    internal fun spendingPromptBlock(
        allBills: List<Bill>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val relevant = allBills.filterNot { it.dismissed }
        val paid = relevant.filter { it.paid }.sortedByDescending { it.paidAt ?: it.addedAt }
        val open = relevant.filterNot { it.paid }.sortedBy { it.due ?: LocalDate.MAX }
        if (paid.isEmpty() && open.isEmpty()) return ""

        val thisMonth = YearMonth.from(today)
        val prevMonth = thisMonth.minusMonths(1)
        val paidThisMonth = paid.filter { YearMonth.from(billPaidDate(it, zone)) == thisMonth }
        val paidPrevMonth = paid.filter { YearMonth.from(billPaidDate(it, zone)) == prevMonth }
        val paidLast7 = paid.filter { !billPaidDate(it, zone).isBefore(today.minusDays(6)) && !billPaidDate(it, zone).isAfter(today) }
        val paidThisYear = paid.filter { billPaidDate(it, zone).year == today.year }

        val monthName = thisMonth.month.getDisplayName(TextStyle.FULL, ptBr)
        val prevMonthName = prevMonth.month.getDisplayName(TextStyle.FULL, ptBr)

        return buildString {
            appendLine("Resumo financeiro (contas pagas e a pagar registradas pelo usuário):")
            appendLine("- Total pago em $monthName/${thisMonth.year}: ${formatAmount(sumAmounts(paidThisMonth))} (${paidThisMonth.size} pagamento(s))")
            if (paidPrevMonth.isNotEmpty()) {
                appendLine("- Total pago em $prevMonthName/${prevMonth.year}: ${formatAmount(sumAmounts(paidPrevMonth))} (${paidPrevMonth.size} pagamento(s))")
            }
            if (paidLast7.isNotEmpty()) {
                appendLine("- Total pago nos últimos 7 dias: ${formatAmount(sumAmounts(paidLast7))} (${paidLast7.size} pagamento(s))")
            }
            if (paidThisYear.isNotEmpty()) {
                appendLine("- Total pago em ${today.year}: ${formatAmount(sumAmounts(paidThisYear))} (${paidThisYear.size} pagamento(s))")
            }
            if (paid.isNotEmpty()) {
                appendLine("Pagamentos registrados (mais recentes primeiro):")
                paid.take(30).forEach { b ->
                    val d = billPaidDate(b, zone).format(PRECISION)
                    val v = b.value ?: "valor não informado"
                    val n = b.note?.takeIf { it.isNotBlank() && !it.equals(displayName(b), ignoreCase = true) }?.let { " · ${it.take(40)}" }.orEmpty()
                    appendLine("- $d · ${displayName(b)} · $v$n")
                }
            }
            if (open.isNotEmpty()) {
                appendLine("Contas ainda em aberto: ${open.size} (${formatAmount(sumAmounts(open))} com valor identificado)")
                open.take(15).forEach { b ->
                    appendLine("- ${displayName(b)} · ${b.value ?: "sem valor"} · ${dueStatus(b.due, today)}")
                }
            }
        }
    }

    private val SPENDING_QUESTION = Regex(
        "\\b(?:quanto\\s+(?:eu\\s+|a\\s+gente\\s+)?(?:gastei|gastamos|paguei|pagamos|foi\\s+gasto|foi\\s+pago)|" +
            "total\\s+(?:gasto|pago)|contas\\s+pagas|o\\s+que\\s+(?:eu\\s+|a\\s+gente\\s+)?paguei|" +
            "gastos\\s+(?:do|de|no|na|deste|esse|desse|esta|essa)|meus\\s+gastos|nossos\\s+gastos|" +
            "despesas\\s+(?:do|de|no|deste|esse))\\b",
    )

    private val SPENDING_STOPWORDS = setOf(
        "quanto", "gastei", "gastamos", "gasto", "gastos", "paguei", "pagamos", "pago", "paga", "pagas",
        "total", "contas", "conta", "despesa", "despesas", "esse", "este", "deste", "desse", "mes",
        "anterior", "passado", "passada", "ultimo", "ultima", "ultimos", "semana", "ano", "hoje",
        "ontem", "foi", "que", "com", "para", "pra", "por", "meu", "meus", "nosso", "nossos", "gente",
        "no", "na", "do", "da", "de", "em", "os", "as", "o", "a",
    )

    /** Resposta direta e exata (sem IA) para perguntas como "quanto gastamos esse mês?" ou "quanto paguei de luz?". */
    internal fun spendingAnswerOffline(
        allBills: List<Bill>,
        question: String,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        val q = BillDetails.norm(question)
        if (!SPENDING_QUESTION.containsMatchIn(q)) return null
        val paid = allBills.filter { it.paid && !it.dismissed }.sortedByDescending { it.paidAt ?: it.addedAt }
        if (paid.isEmpty()) return "Ainda não há pagamentos salvos na memória de gastos."

        val mentionedMonth = MONTH_MAP.entries.firstOrNull { (name, _) ->
            name.length >= 4 && Regex("\\b$name\\b").containsMatchIn(q)
        }?.value

        val (periodLabel, byPeriod) = when {
            mentionedMonth != null -> {
                val yr = if (mentionedMonth > today.monthValue) today.year - 1 else today.year
                val ym = YearMonth.of(yr, mentionedMonth)
                val label = "em ${ym.month.getDisplayName(TextStyle.FULL, ptBr)}/${ym.year}"
                label to paid.filter { YearMonth.from(billPaidDate(it, zone)) == ym }
            }
            Regex("\\b(?:mes\\s+passado|mes\\s+anterior|ultimo\\s+mes)\\b").containsMatchIn(q) -> {
                val ym = YearMonth.from(today).minusMonths(1)
                val label = "em ${ym.month.getDisplayName(TextStyle.FULL, ptBr)}/${ym.year}"
                label to paid.filter { YearMonth.from(billPaidDate(it, zone)) == ym }
            }
            Regex("\\b(?:semana|7\\s+dias|ultimos\\s+dias)\\b").containsMatchIn(q) -> {
                "nos últimos 7 dias" to paid.filter {
                    val d = billPaidDate(it, zone)
                    !d.isBefore(today.minusDays(6)) && !d.isAfter(today)
                }
            }
            Regex("\\b(?:esse\\s+ano|este\\s+ano|no\\s+ano|neste\\s+ano)\\b").containsMatchIn(q) -> {
                "em ${today.year}" to paid.filter { billPaidDate(it, zone).year == today.year }
            }
            else -> {
                val ym = YearMonth.from(today)
                val label = "em ${ym.month.getDisplayName(TextStyle.FULL, ptBr)}/${ym.year}"
                label to paid.filter { YearMonth.from(billPaidDate(it, zone)) == ym }
            }
        }

        val keywords = q.split(Regex("[^a-z0-9]+")).filter { w ->
            w.length >= 3 && w !in SPENDING_STOPWORDS && w !in MONTH_MAP.keys
        }
        val filtered = if (keywords.isEmpty()) byPeriod else {
            val base = if (mentionedMonth != null || Regex("\\b(?:mes|semana|ano)\\b").containsMatchIn(q)) byPeriod else paid
            base.filter { b ->
                val hay = BillDetails.norm("${displayName(b)} ${b.payee} ${b.note.orEmpty()}")
                keywords.all { it in hay }
            }
        }

        val scope = if (keywords.isNotEmpty() && mentionedMonth == null && !Regex("\\b(?:mes|semana|ano)\\b").containsMatchIn(q)) {
            "com \"${keywords.joinToString(" ")}\""
        } else if (keywords.isNotEmpty()) {
            "$periodLabel com \"${keywords.joinToString(" ")}\""
        } else {
            periodLabel
        }

        if (filtered.isEmpty()) return "Não encontrei pagamentos registrados $scope."
        val total = sumAmounts(filtered)
        val withoutValue = filtered.count { parseAmount(it.value) == null }
        val extraNote = if (withoutValue > 0) " (+ $withoutValue sem valor informado)" else ""
        return buildString {
            append("💸 Total pago $scope: ${formatAmount(total)}$extraNote (${filtered.size} ")
            append(if (filtered.size == 1) "conta)." else "contas).")
            filtered.take(8).forEach { b ->
                append("\n• ${billPaidDate(b, zone).format(SHORT_DUE)} · ${displayName(b)} · ${b.value ?: "sem valor"}")
            }
            if (filtered.size > 8) append("\n• … e mais ${filtered.size - 8}")
        }
    }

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
        val actions = copyActions(b) + listOf(
            QuickAction(QuickAction.PAY_BILL, "✓ Paga", b.id),
            QuickAction(QuickAction.DISMISS_BILL, "✕ Ignorar", b.id),
        )
        Notify.post(context, "bills", "Contas a pagar", b.id.hashCode(), heading, body, actions)
    }

    private fun save(context: Context, list: List<Bill>) {
        // Mantém contas pagas por 400 dias (memória de gastos) e ignoradas por 90 dias (evita reabrir falsos positivos).
        val now = System.currentTimeMillis()
        val paidCutoff = now - 400L * 86_400_000L
        val dismissedCutoff = now - 90L * 86_400_000L
        val pruned = list.filter {
            when {
                it.dismissed -> it.addedAt >= dismissedCutoff
                it.paid -> (it.paidAt ?: it.addedAt) >= paidCutoff
                else -> true
            }
        }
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
                        .put("note", it.note ?: "")
                        .put("dismissed", it.dismissed)
                        .put("paidAt", it.paidAt ?: 0L)
                        .put("origin", it.origin ?: "")
                        .put("senderAddress", it.senderAddress ?: "")
                        .put("sourceSubject", it.sourceSubject ?: "")
                        .put("sourceSnippet", it.sourceSnippet ?: "")
                        .put("sourceUrl", it.sourceUrl ?: "")
                        .put("attachmentPath", it.attachmentPath ?: "")
                        .put("attachmentName", it.attachmentName ?: ""),
                )
            }
        }.toString()
        AtomicJson.writeText(file(context), data)
        deleteUnusedAttachments(context, pruned)
    }
}
