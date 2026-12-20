package com.trevisolli.agendawidget.smart

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Inteligência local para boletos bancários/concessionárias (FEBRABAN), QR Code Pix (EMV BR Code)
 * e filtragem de vendas/recebimentos (para não transformar vendas do usuário em contas a pagar).
 */
internal object BillDetails {
    private val ptBr = Locale("pt", "BR")
    private val moneyFormat = ThreadLocal.withInitial { DecimalFormat("#,##0.00", DecimalFormatSymbols(ptBr)) }
    private fun formatMoney(value: BigDecimal): String = "R$ " + moneyFormat.get()!!.format(value)

    data class PixInfo(
        val payload: String,
        val key: String? = null,
        val beneficiary: String? = null,
        val city: String? = null,
        val value: String? = null,
        val description: String? = null,
        val isDynamic: Boolean = false,
    )

    data class BoletoInfo(
        val code: String,
        val institution: String? = null,
        val value: String? = null,
        val due: LocalDate? = null,
    )

    /** Vendas do usuário, repasses e Pix recebido — nunca devem virar conta a pagar mesmo que contenham código. */
    private val SELLER_OR_INCOMING_ONLY = Regex(
        "\\b(?:" +
            "voc[eê] vendeu|nova venda|venda realizada|venda aprovada|venda confirmada|sua venda|detalhes da venda|resumo da venda|" +
            "comprou seu produto|comprou de voc[eê]|pagamento do comprador|aguardando pagamento do comprador|comprador escolheu|" +
            "dados do comprador|envie o produto|etiqueta de envio|prepare o pacote|" +
            "valor a receber|voc[eê] vai receber|voc[eê] receber[aá]|saldo a liberar|saldo liberado|saldo dispon[ií]vel para saque|" +
            "repasse agendado|repasse realizado|saque realizado|saque solicitado|" +
            "pix recebido|voc[eê] recebeu um pix|transfer[eê]ncia recebida|pagamento que voc[eê] recebeu" +
            ")\\b",
        RegexOption.IGNORE_CASE,
    )

    private val REFUND_OR_CREDIT = Regex(
        "\\b(?:reembolso aprovado|reembolso realizado|valor reembolsado|estorno realizado|valor estornado|cr[eé]dito na fatura|cashback recebido)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Detecta mensagens de venda/repasse/Pix recebido (onde quem paga é o comprador ou terceiros). */
    fun isSellerOrIncomingOnly(text: String): Boolean = SELLER_OR_INCOMING_ONLY.containsMatchIn(text)

    /** Detecta e-mails/mensagens onde o usuário está RECEBENDO dinheiro (venda, repasse, estorno, Pix recebido). */
    fun isIncomingSaleOrCredit(text: String): Boolean =
        SELLER_OR_INCOMING_ONLY.containsMatchIn(text) || REFUND_OR_CREDIT.containsMatchIn(text)

    private val SOCIAL_OR_NEWSLETTER_SENDER = Regex(
        "\\b(?:via\\s+linkedin|linkedin\\.com|instagram\\.com|facebook(?:mail)?\\.com|tiktok\\.com|" +
            "twitter\\.com|x\\.com|youtube\\.com|reddit\\.com|substack\\.com|beehiiv\\.com|" +
            "mailchimp\\.com|rdstation\\.com\\.br|hubspot(?:email)?\\.net|activecampaign|" +
            "brevo\\.com|sendinblue\\.com|klaviyo\\.com|mailerlite\\.com|" +
            "news|newsletter|boletim)\\b",
    )

    private val BULK_EMAIL_PREFIX = Regex(
        "^(?:news|newsletter|marketing|mkt|promo|promocao|promocoes|ofertas?|boletim|digest|editorial|novidades|campanha|comunicacao)@",
    )

    private val PROMO_OR_MARKETING = Regex(
        "\\b(?:" +
            "ultima\\s+chance|acaba\\s+hoje|so\\s+hoje|somente\\s+hoje|por\\s+tempo\\s+limitado|" +
            "oferta\\s+exclusiva|oferta\\s+imperdivel|oferta\\s+relampago|aproveite|nao\\s+perca|" +
            "garanta\\s+ja|garanta\\s+sua|garanta\\s+o\\s+seu|compre\\s+agora|" +
            "assine\\s+ja|assine\\s+agora|assinar\\s+agora|experimente\\s+gratis|teste\\s+gratis|" +
            "black\\s+friday|cyber\\s+monday|cyber\\s+sprint|cyber\\s+week|liquidacao|saldao|" +
            "cupom|%\\s*de\\s+desconto|desconto\\s+de|frete\\s+gratis|promocao|imperdivel|" +
            "a\\s+partir\\s+de\\s+r\\$|por\\s+apenas\\s+r\\$|em\\s+ate\\s+\\d+x|parcele\\s+em|sem\\s+juros|" +
            "cashback\\s+de|ganhe\\s+r\\$|receba\\s+em\\s+casa|plano\\s+anual\\s+com|" +
            "faca\\s+upgrade|renove\\s+com\\s+desconto|confira\\s+as\\s+ofertas" +
            ")|\\d+\\s*%\\s*off\\b",
    )

    private val NEWSLETTER_OR_EDITORIAL = Regex(
        "\\b(?:" +
            "cancelar\\s+inscricao|descadastrar|descadastre-?se|nao\\s+deseja\\s+mais\\s+receber|" +
            "remover\\s+da\\s+lista|gerenciar\\s+preferencias|unsubscribe|opt-?out|" +
            "ver\\s+no\\s+navegador|abrir\\s+no\\s+navegador|visualizar\\s+no\\s+navegador|" +
            "voce\\s+esta\\s+recebendo\\s+este\\s+e-?mail|" +
            "leia\\s+mais|ler\\s+a\\s+materia|leia\\s+na\\s+integra|leia\\s+a\\s+reportagem|continuar\\s+lendo|" +
            "saiba\\s+quando|saiba\\s+como|entenda\\s+como|entenda\\s+por\\s+que|" +
            "noticias\\s+do\\s+dia|resumo\\s+do\\s+dia|edicao\\s+de\\s+hoje|newsletter|boletim\\s+informativo" +
            ")\\b",
    )

    private val PRICE_OR_AUTO_DEBIT_NOTICE = Regex(
        "\\b(?:" +
            "aviso\\s+importante\\s+sobre\\s+o\\s+preco|alteracao\\s+de\\s+preco|reajuste\\s+de\\s+preco|" +
            "mudanca\\s+no\\s+preco|mudanca\\s+de\\s+preco|atualizacao\\s+de\\s+preco|aumento\\s+de\\s+preco|" +
            "novo\\s+preco\\s+da\\s+sua\\s+assinatura|preco\\s+da\\s+sua\\s+assinatura|" +
            "alteracao\\s+nos\\s+termos|atualizacao\\s+dos\\s+termos|politica\\s+de\\s+privacidade|termos\\s+de\\s+uso|" +
            "debito\\s+automatico|cobranca\\s+automatica|sera\\s+debitad[oa]\\s+automaticamente|" +
            "sem\\s+cobranca\\s+adicional|isencao\\s+de\\s+cobranca" +
            ")\\b",
    )

    private val EXPLICIT_BILLING_HEADER = Regex(
        "\\b(?:" +
            "pague\\s+seu\\s+cartao|pague\\s+sua\\s+fatura|pague\\s+sua\\s+conta|pague\\s+seu\\s+boleto|pague\\s+o\\s+boleto|" +
            "sua\\s+fatura|fatura\\s+do\\s+cartao|fatura\\s+fechada|fatura\\s+disponivel|fatura\\s+vence|fatura\\s+vencida|" +
            "seu\\s+boleto|boleto\\s+disponivel|segunda\\s+via|aviso\\s+de\\s+vencimento|lembrete\\s+de\\s+vencimento|" +
            "lembrete\\s+de\\s+pagamento|conta\\s+de\\s+(?:luz|energia|agua|gas|internet|telefone|celular)|" +
            "valor\\s+total\\s+da\\s+fatura|valor\\s+a\\s+pagar|cobranca\\s+em\\s+aberto|pagamento\\s+pendente|pix\\s+pendente" +
            ")\\b",
    )

    /** Detecta remetentes de redes sociais, newsletters ou disparo em massa de marketing. */
    fun isSocialOrNewsletterSender(sender: String, senderAddress: String? = null): Boolean {
        val normSender = norm(sender)
        val addr = senderAddress.orEmpty().trim().lowercase(Locale.ROOT)
        if (normSender.isNotBlank() && SOCIAL_OR_NEWSLETTER_SENDER.containsMatchIn(normSender)) return true
        if (addr.isNotBlank() && (SOCIAL_OR_NEWSLETTER_SENDER.containsMatchIn(addr) || BULK_EMAIL_PREFIX.containsMatchIn(addr))) return true
        return false
    }

    /** Detecta promoções, ofertas, marketing, newsletters ou chamadas jornalísticas (vale para e-mail e WhatsApp). */
    fun isPromotionalOrNewsletter(text: String, sender: String = "", senderAddress: String? = null): Boolean {
        if (isSocialOrNewsletterSender(sender, senderAddress)) return true
        val normalized = norm(text)
        return PROMO_OR_MARKETING.containsMatchIn(normalized) || NEWSLETTER_OR_EDITORIAL.containsMatchIn(normalized)
    }

    /** Detecta avisos informativos de mudança de preço, termos ou débito automático (não são cobranças para pagar agora). */
    fun isPriceOrAutoDebitNotice(text: String): Boolean =
        PRICE_OR_AUTO_DEBIT_NOTICE.containsMatchIn(norm(text))

    /** Detecta cabeçalho/topo inequívoco de fatura ou cobrança direta destinada ao usuário. */
    fun hasExplicitBillingHeader(text: String): Boolean =
        EXPLICIT_BILLING_HEADER.containsMatchIn(norm(text.take(1200)))

    /** Detecta se o assunto ou as primeiras 2 linhas são claramente promocionais, informativas ou de newsletter. */
    fun hasPromotionalTop(text: String): Boolean {
        val top = norm(text.lineSequence().take(2).joinToString("\n"))
        return PROMO_OR_MARKETING.containsMatchIn(top) ||
            PRICE_OR_AUTO_DEBIT_NOTICE.containsMatchIn(top) ||
            Regex("\\b(?:leia\\s+mais|ler\\s+a\\s+materia|leia\\s+na\\s+integra|saiba\\s+quando|saiba\\s+como|noticias\\s+do\\s+dia|resumo\\s+do\\s+dia|edicao\\s+de\\s+hoje|newsletter|boletim\\s+informativo)\\b")
                .containsMatchIn(top)
    }

    /** Normaliza espaços especiais de HTML (&nbsp;) e hífens unicode antes de procurar linhas digitáveis. */
    fun cleanSpaces(text: String): String = text
        .replace('\u00A0', ' ')
        .replace('\u2007', ' ')
        .replace('\u202F', ' ')
        .replace('\u2010', '-')
        .replace('\u2011', '-')
        .replace('\u2013', '-')

    // Candidatos a linha digitável (47/48) ou código de barras (44), aceitando pontos, espaços, hífens e quebra de linha.
    private val BOLETO_CANDIDATE = Regex("(?<!\\d)(\\d[\\d .\\-\\t\\r\\n]{42,76}\\d)(?!\\d)")

    private val BOLETO_CONTEXT = Regex(
        "\\b(?:boleto|fatura|linha digit[aá]vel|c[oó]digo de barras|vencimento|vence|cedente|benefici[aá]rio|nosso n[uú]mero|documento|darf|das|iptu|ipva|conta)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val BANKS = mapOf(
        "001" to "Banco do Brasil",
        "033" to "Santander",
        "041" to "Banrisul",
        "070" to "BRB",
        "077" to "Inter",
        "085" to "Ailos",
        "104" to "Caixa",
        "136" to "Unicred",
        "197" to "Stone",
        "208" to "BTG Pactual",
        "212" to "Original",
        "237" to "Bradesco",
        "260" to "Nubank",
        "290" to "PagBank",
        "318" to "BMG",
        "323" to "Mercado Pago",
        "336" to "C6 Bank",
        "341" to "Itaú",
        "380" to "PicPay",
        "403" to "Cora",
        "422" to "Safra",
        "461" to "Asaas",
        "748" to "Sicredi",
        "756" to "Sicoob",
    )

    private val SEGMENTS = mapOf(
        '1' to "Prefeitura / IPTU",
        '2' to "Saneamento (Água)",
        '3' to "Energia / Gás",
        '4' to "Telecom / Internet",
        '5' to "Órgão Governamental / DAS",
        '6' to "Carnê / Assemelhado",
        '7' to "Taxa / Multa de Trânsito",
        '9' to "Banco (Arrecadação)",
    )

    private val NFE_MARKER = Regex(
        "\\b(?:chave\\s+de\\s+acesso|nf-?e|nfc-?e|ct-?e|danfe|nota\\s+fiscal|protocolo\\s+de\\s+autoriza[cç][aã]o)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun findBoletos(rawText: String, today: LocalDate = LocalDate.now()): List<BoletoInfo> {
        val cleaned = cleanSpaces(rawText)
        val results = LinkedHashMap<String, BoletoInfo>()

        for (match in BOLETO_CANDIDATE.findAll(cleaned)) {
            val raw = match.groupValues[1]
            // Evita colar duas linhas de números independentes separadas por linha em branco.
            if (raw.contains("\n\n") || raw.contains("\r\n\r\n") || raw.count { it == '\n' } > 3) continue
            val digits = raw.filter { it.isDigit() }
            when (digits.length) {
                47 -> {
                    // Exige sempre os DVs FEBRABAN (3 campos mod-10 + DV geral mod-11) para não aceitar números aleatórios.
                    if (!validBankLinha47(digits)) continue
                    val info = parseBankLinha47(digits, today)
                    results.putIfAbsent(info.code, info)
                }
                48 -> {
                    if (!validConcessionaria48(digits)) continue
                    val info = parseConcessionaria48(digits)
                    results.putIfAbsent(info.code, info)
                }
                44 -> {
                    val around = cleaned.substring(
                        maxOf(0, match.range.first - 160),
                        minOf(cleaned.length, match.range.last + 61),
                    )
                    if (NFE_MARKER.containsMatchIn(around)) continue
                    if (!validBarcode44(digits)) continue
                    val info = parseBarcode44(digits, today)
                    results.putIfAbsent(info.code, info)
                }
            }
        }
        return results.values.toList()
    }

    private fun parseBankLinha47(digits: String, today: LocalDate): BoletoInfo {
        val bank = BANKS[digits.substring(0, 3)]
        val factor = digits.substring(33, 37).toIntOrNull() ?: 0
        val cents = digits.substring(37, 47).toLongOrNull() ?: 0L
        val due = decodeFebrabanFactor(factor, today)
        val value = formatCents(cents)
        return BoletoInfo(code = digits, institution = bank, value = value, due = due)
    }

    private fun parseConcessionaria48(digits: String): BoletoInfo {
        val segment = if (digits[0] == '8') SEGMENTS[digits[1]] else null
        // Remove os 4 dígitos verificadores de cada bloco de 11+1 para ler o valor real (quando 3º dígito é 6 ou 8).
        val bar44 = digits.substring(0, 11) + digits.substring(12, 23) + digits.substring(24, 35) + digits.substring(36, 47)
        val value = if (bar44[0] == '8' && (bar44[2] == '6' || bar44[2] == '8')) {
            formatCents(bar44.substring(4, 15).toLongOrNull() ?: 0L)
        } else null
        return BoletoInfo(code = digits, institution = segment, value = value, due = null)
    }

    private fun parseBarcode44(digits: String, today: LocalDate): BoletoInfo {
        if (digits[0] == '8') {
            val b1 = digits.substring(0, 11)
            val b2 = digits.substring(11, 22)
            val b3 = digits.substring(22, 33)
            val b4 = digits.substring(33, 44)
            val useMod10 = digits[2] == '6' || digits[2] == '7'
            val dv = { s: String -> if (useMod10) mod10(s) else mod11Arrecadacao(s) }
            val linha48 = "$b1${dv(b1)}$b2${dv(b2)}$b3${dv(b3)}$b4${dv(b4)}"
            return parseConcessionaria48(linha48)
        }
        // Converte código de barras bancário (44) para linha digitável (47), aceita por todos os bancos.
        val bankAndCurrency = digits.substring(0, 4)
        val generalDv = digits.substring(4, 5)
        val factorAndValue = digits.substring(5, 19)
        val free = digits.substring(19, 44)
        val c1 = bankAndCurrency + free.substring(0, 5)
        val c2 = free.substring(5, 15)
        val c3 = free.substring(15, 25)
        val linha47 = "$c1${mod10(c1)}$c2${mod10(c2)}$c3${mod10(c3)}$generalDv$factorAndValue"
        return parseBankLinha47(linha47, today)
    }

    internal fun validBankLinha47(d: String): Boolean {
        if (d.length != 47 || d[3] != '9') return false
        if (mod10(d.substring(0, 9)) != d[9].digitToInt()) return false
        if (mod10(d.substring(10, 20)) != d[20].digitToInt()) return false
        if (mod10(d.substring(21, 31)) != d[31].digitToInt()) return false
        // Reconstrói o código de barras sem DV geral (pos. 4) e valida o DV geral (pos. 32 da linha digitável).
        val barWithoutDv = d.substring(0, 4) + d.substring(33, 47) + d.substring(4, 9) + d.substring(10, 20) + d.substring(21, 31)
        return mod11Bank(barWithoutDv) == d[32].digitToInt()
    }

    internal fun validConcessionaria48(d: String): Boolean {
        if (d.length != 48 || d[0] != '8' || d[2] !in setOf('6', '7', '8', '9')) return false
        val useMod10 = d[2] == '6' || d[2] == '7'
        val dv = { s: String -> if (useMod10) mod10(s) else mod11Arrecadacao(s) }
        for (i in 0 until 4) {
            val block = d.substring(i * 12, i * 12 + 11)
            if (dv(block) != d[i * 12 + 11].digitToInt()) return false
        }
        val bar44 = d.substring(0, 11) + d.substring(12, 23) + d.substring(24, 35) + d.substring(36, 47)
        val withoutGeneralDv = bar44.substring(0, 3) + bar44.substring(4, 44)
        return dv(withoutGeneralDv) == bar44[3].digitToInt()
    }

    private fun validBarcode44(d: String): Boolean {
        if (d.length != 44) return false
        if (d[0] == '8') {
            if (d[2] !in setOf('6', '7', '8', '9')) return false
            val withoutDv = d.substring(0, 3) + d.substring(4, 44)
            val expected = if (d[2] == '6' || d[2] == '7') mod10(withoutDv) else mod11Arrecadacao(withoutDv)
            return expected == d[3].digitToInt()
        }
        if (d[3] != '9') return false
        val withoutDv = d.substring(0, 4) + d.substring(5, 44)
        return mod11Bank(withoutDv) == d[4].digitToInt()
    }

    private fun mod10(block: String): Int {
        var mult = 2
        var sum = 0
        for (i in block.lastIndex downTo 0) {
            var prod = block[i].digitToInt() * mult
            if (prod > 9) prod = prod / 10 + prod % 10
            sum += prod
            mult = if (mult == 2) 1 else 2
        }
        val rem = sum % 10
        return if (rem == 0) 0 else 10 - rem
    }

    private fun mod11Bank(block: String): Int {
        var weight = 2
        var sum = 0
        for (i in block.lastIndex downTo 0) {
            sum += block[i].digitToInt() * weight
            weight = if (weight == 9) 2 else weight + 1
        }
        val dv = 11 - (sum % 11)
        return if (dv == 0 || dv == 10 || dv == 11) 1 else dv
    }

    private fun mod11Arrecadacao(block: String): Int {
        var weight = 2
        var sum = 0
        for (i in block.lastIndex downTo 0) {
            sum += block[i].digitToInt() * weight
            weight = if (weight == 9) 2 else weight + 1
        }
        val rem = sum % 11
        return if (rem == 0 || rem == 1) 0 else if (rem == 10) 1 else 11 - rem
    }

    /**
     * Fator FEBRABAN: ciclo 1 começou em 07/10/1997; em 22/02/2025 reiniciou em 1000.
     * Só devolve data quando o fator está ativo (>= 1000) e cai numa janela plausível perto de [today].
     */
    internal fun decodeFebrabanFactor(factor: Int, today: LocalDate = LocalDate.now()): LocalDate? {
        if (factor < 1000) return null
        val cycle2 = LocalDate.of(2025, 2, 22).plusDays((factor - 1000).toLong())
        val cycle1 = LocalDate.of(1997, 10, 7).plusDays(factor.toLong())
        val best = listOf(cycle2, cycle1).minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(today, it)) } ?: return null
        return best.takeIf { ChronoUnit.DAYS.between(today, it) in -180..730 }
    }

    private fun formatCents(cents: Long): String? {
        if (cents <= 0L || cents > 99_999_999_99L) return null
        val bd = BigDecimal.valueOf(cents, 2)
        return formatMoney(bd)
    }

    // ---------- Parser EMV BR Code (Pix Copia e Cola / QR Code Pix) ----------

    /** Valida o CRC16-CCITT (polinômio 0x1021, inicial 0xFFFF) do padrão BR Code do Banco Central. */
    internal fun isValidPixCrc(payload: String): Boolean {
        if (payload.length < 12) return false
        val body = payload.substring(0, payload.length - 4)
        if (!body.endsWith("6304")) return false
        val expected = payload.substring(payload.length - 4).uppercase(Locale.ROOT)
        var crc = 0xFFFF
        for (b in body.toByteArray(Charsets.UTF_8)) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return "%04X".format(Locale.ROOT, crc) == expected
    }

    /** Decodifica um código "000201..." (Pix estático ou dinâmico / BolePix) e extrai recebedor, valor e chave. */
    fun parsePixEmv(rawPayload: String): PixInfo? {
        val payload = rawPayload.replace(Regex("[\\r\\n]+"), "").trim()
        if (!payload.startsWith("000201") || "br.gov.bcb.pix" !in payload.lowercase(Locale.ROOT)) return null
        if (!isValidPixCrc(payload)) return null
        val root = parseTlvStrict(payload) ?: return null
        var foundPixGui = false
        var pixKey: String? = null
        var pixDesc: String? = null
        var dynamicUrl: String? = null
        for ((tag, value) in root) {
            val num = tag.toIntOrNull() ?: continue
            if (num in 26..51) {
                val sub = parseTlvStrict(value) ?: continue
                if (sub["00"]?.equals("br.gov.bcb.pix", ignoreCase = true) == true) {
                    foundPixGui = true
                    pixKey = sub["01"]?.trim()?.takeIf { it.isNotBlank() }
                    pixDesc = sub["02"]?.trim()?.takeIf { it.isNotBlank() }
                    dynamicUrl = sub["25"]?.trim()?.takeIf { it.isNotBlank() }
                    break
                }
            }
        }
        if (!foundPixGui) return null
        val amount = root["54"]?.toBigDecimalOrNull()?.takeIf { it > BigDecimal.ZERO }?.let(::formatMoney)
        val rawName = root["59"]?.trim()?.takeUnless {
            it.isBlank() || it.equals("N", ignoreCase = true) || it.equals("NAO INFORMADO", ignoreCase = true)
        }
        val city = root["60"]?.trim()?.takeUnless { it.isBlank() }?.let(::prettyName)
        return PixInfo(
            payload = payload,
            key = pixKey,
            beneficiary = rawName?.let(::prettyName),
            city = city,
            value = amount,
            description = pixDesc,
            isDynamic = dynamicUrl != null && pixKey == null,
        )
    }

    private fun parseTlvStrict(data: String): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < data.length) {
            if (i + 4 > data.length) return null
            val tag = data.substring(i, i + 2)
            val len = data.substring(i + 2, i + 4).toIntOrNull() ?: return null
            if (len < 0 || i + 4 + len > data.length) return null
            out[tag] = data.substring(i + 4, i + 4 + len)
            i += 4 + len
        }
        return out
    }

    private fun prettyName(raw: String): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.any { it.isLowerCase() }) return clean
        val lowerStop = setOf("de", "da", "do", "das", "dos", "e", "em", "para", "ltda", "sa", "s/a", "me", "epp")
        return clean.lowercase(ptBr).split(" ").mapIndexed { idx, w ->
            when {
                w in setOf("sa", "s/a", "ltda", "me", "epp", "cond", "ed") && idx > 0 -> w.uppercase(ptBr)
                idx > 0 && w in lowerStop -> w
                else -> w.replaceFirstChar { it.titlecase(ptBr) }
            }
        }.joinToString(" ")
    }

    // ---------- Extração de Beneficiário e Descrição em textos de PDF / e-mail ----------

    private val BENEFICIARY_LINE = Regex(
        "(?:benefici[aá]rio|cedente|favorecido|recebedor|empresa|emissor)\\s*(?:\\(a\\))?\\s*[:\\-]\\s*([^\\r\\n|]{3,70})",
        RegexOption.IGNORE_CASE,
    )
    private val REFERENCE_LINE = Regex(
        "(?:referente a|refer[eê]ncia|descri[cç][aã]o|hist[oó]rico|servi[cç]o|fatura de)\\s*[:\\-]\\s*([^\\r\\n]{3,80})",
        RegexOption.IGNORE_CASE,
    )
    private val CNPJ_TAIL = Regex("\\s*[-–|]?\\s*(?:CNPJ|CPF)\\b.*$", RegexOption.IGNORE_CASE)

    fun extractBeneficiary(text: String): String? =
        BENEFICIARY_LINE.find(text)?.groupValues?.get(1)
            ?.replace(CNPJ_TAIL, "")
            ?.trim(' ', '-', '.', ':', '/')
            ?.takeIf { it.length >= 3 && !it.all(Char::isDigit) }
            ?.let(::prettyName)

    fun extractReference(text: String): String? =
        REFERENCE_LINE.find(text)?.groupValues?.get(1)
            ?.trim(' ', '-', '.', ':')
            ?.takeIf { it.length >= 3 }
            ?.take(70)

    /** Normaliza texto sem acento para comparações internas. */
    fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "").lowercase(Locale.ROOT).trim()
}
