package com.trevisolli.agendawidget.smart

import android.content.Context
import com.sun.mail.imap.IMAPFolder
import android.text.Html
import javax.mail.Folder
import javax.mail.FetchProfile
import javax.mail.search.ComparisonTerm
import javax.mail.search.ReceivedDateTerm
import java.util.Date
import java.util.concurrent.locks.ReentrantLock
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import java.util.Properties

/**
 * Caixa de entrada inteira pelo IMAP, com "senha de app" (Gmail: conta Google → Segurança → Senhas de app).
 * Só lê (pasta aberta em modo leitura); cada e-mail novo passa pelo mesmo filtro das notificações.
 */
object MailSource {
    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun address(context: Context) = prefs(context).getString("mail_address", "").orEmpty()
    private fun password(context: Context) = com.trevisolli.agendawidget.data.Secrets.get(prefs(context), "mail_password")
    fun configured(context: Context) = address(context).isNotBlank() && password(context).isNotBlank()

    private val accountLock = Any()
    private val pollLock = ReentrantLock()
    private val repollRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private const val MAX_PART_TEXT_BYTES = 512 * 1024
    private const val MAX_MIME_DEPTH = 8
    private val STRIP_NON_TEXT_HTML = Regex("(?is)<(style|script|head)\\b[^>]*>.*?</\\1>")
    private val HTML_HREF = Regex("href\\s*=\\s*[\"'](https://[^\"'\\s]+)[\"']", RegexOption.IGNORE_CASE)

    private data class PdfAttachments(
        val text: String,
        val firstBytes: ByteArray? = null,
        val firstName: String? = null,
    )

    fun save(context: Context, address: String, password: String) {
        synchronized(accountLock) {
            val state = prefs(context)
            com.trevisolli.agendawidget.data.Secrets.put(state, "mail_password", password.replace(" ", ""))
            state.edit().putString("mail_address", address.trim())
                .putLong("mail_generation", state.getLong("mail_generation", 0) + 1)
                .remove("mail_uid").remove("mail_uid_validity").remove("mail_peeked")
                .remove("mail_ok").remove("mail_error").remove("mail_count").apply()
        }
        MailWorker.schedule(context)
    }

    fun clear(context: Context) = save(context, "", "")

    private fun origin(address: String): String = when (host(address)) {
        "imap.gmail.com" -> "Gmail"
        "outlook.office365.com" -> "Outlook"
        else -> "E-mail"
    }

    fun coversGmailNotification(context: Context, account: String?): Boolean {
        if (!configured(context)) return false
        // Se o IMAP falhou na última tentativa, deixa a notificação do Gmail atuar como reserva.
        if (prefs(context).getString("mail_error", "").orEmpty().isNotBlank()) return false
        val connected = address(context)
        return if (account?.contains('@') == true) account.equals(connected, ignoreCase = true)
        else origin(connected) == "Gmail"
    }

    private fun host(address: String): String {
        val domain = address.substringAfter('@').lowercase()
        return when {
            domain in setOf("gmail.com", "googlemail.com") -> "imap.gmail.com"
            domain in setOf("outlook.com", "hotmail.com", "live.com", "msn.com") -> "outlook.office365.com"
            domain.startsWith("yahoo.") -> "imap.mail.yahoo.com"
            else -> "imap.$domain"
        }
    }

    private fun open(address: String, password: String): Pair<javax.mail.Store, IMAPFolder> {
        val props = Properties().apply {
            put("mail.store.protocol", "imaps")
            put("mail.imaps.ssl.checkserveridentity", "true")
            put("mail.imap.ssl.checkserveridentity", "true")
            put("mail.imaps.connectiontimeout", "15000")
            put("mail.imaps.timeout", "30000")
            put("mail.imaps.writetimeout", "30000")
        }
        val store = Session.getInstance(props).getStore("imaps")
        try {
            store.connect(host(address), 993, address, password)
            val inbox = store.getFolder("INBOX") as IMAPFolder
            inbox.open(Folder.READ_ONLY)
            return store to inbox
        } catch (e: Exception) {
            runCatching { store.close() }
            throw e
        }
    }

    /** Testa o login; devolve null se deu certo, ou a mensagem de erro. */
    fun test(address: String, password: String): String? = runCatching {
        val cleanPass = if (host(address.trim()) == "imap.gmail.com") password.replace(" ", "") else password
        val (store, inbox) = open(address.trim(), cleanPass)
        try {
            null
        } finally {
            runCatching { inbox.close(false) }
            runCatching { store.close() }
        }
    }.getOrElse { e ->
        val m = e.message.orEmpty()
        if ("AUTHENTICATIONFAILED" in m || "Invalid credentials" in m) "e-mail ou senha de app incorretos" else m.take(120)
    }

    data class Found(val from: String, val subject: String, val time: Long, val text: String)

    /**
     * Busca na caixa (até [days] dias): remetente, assunto ou corpo com [query].
     * Para a conversa abrir um e-mail inteiro ou um mais antigo do que a lista recente.
     */
    fun search(context: Context, query: String, days: Int = 45, max: Int = 4): List<Found> {
        if (query.isBlank()) return emptyList()
        val (account, pass) = synchronized(accountLock) { address(context) to password(context) }
        if (account.isBlank() || pass.isBlank()) return emptyList()
        val (store, inbox) = open(account, pass)
        try {
            val since = java.util.Date(System.currentTimeMillis() - days * 86_400_000L)
            val words = query.trim().split(Regex("\\s+")).filter { it.length >= 3 }.take(4).ifEmpty { listOf(query.trim()) }
            // Cada palavra precisa aparecer no remetente, no assunto ou no corpo.
            val terms = words.map { w ->
                javax.mail.search.OrTerm(
                    arrayOf(javax.mail.search.FromStringTerm(w), javax.mail.search.SubjectTerm(w), javax.mail.search.BodyTerm(w)),
                ) as javax.mail.search.SearchTerm
            } + javax.mail.search.ReceivedDateTerm(javax.mail.search.ComparisonTerm.GE, since)
            val found = inbox.search(javax.mail.search.AndTerm(terms.toTypedArray()))
            return found.sortedByDescending { it.receivedDate?.time ?: 0 }.take(max).map { m ->
                Found(
                    from = (m.from?.firstOrNull() as? InternetAddress)?.let { it.personal ?: it.address }.orEmpty(),
                    subject = m.subject.orEmpty(),
                    time = m.receivedDate?.time ?: 0,
                    text = text(m).replace(Regex("\\s+"), " ").trim().take(2500),
                )
            }
        } finally {
            runCatching { inbox.close(false) }
            runCatching { store.close() }
        }
    }

    /** "Última checagem 14:40 ✅ 3 novos" ou "❌ motivo" — para as configurações e para a conversa. */
    fun statusLine(context: Context): String {
        val p = prefs(context)
        val t = p.getLong("mail_ok", 0)
        val err = p.getString("mail_error", "").orEmpty()
        val hhmm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        val count = p.getInt("mail_count", 0)
        val ok = if (t > 0) "última triagem ${hhmm.format(Date(t))} · $count novos" else "aguardando primeira triagem"
        return if (err.isNotBlank()) "❌ $err ($ok)" else "✅ $ok"
    }

    /**
     * Leitura rápida para a conversa: baixa os e-mails novos agora e põe só na lista de mensagens
     * (não avança o marcador, então a leitura completa em segundo plano ainda analisa cada um depois).
     * No máximo 1 vez por minuto.
     */
    fun peek(context: Context) {
        val p = prefs(context)
        val (account, pass, generation) = synchronized(accountLock) {
            if (System.currentTimeMillis() - p.getLong("mail_peeked", 0) < 60_000L) return
            if (!configured(context)) return
            p.edit().putLong("mail_peeked", System.currentTimeMillis()).apply()
            Triple(address(context), password(context), p.getLong("mail_generation", 0))
        }
        runCatching {
            val (store, inbox) = open(account, pass)
            try {
                val since = System.currentTimeMillis() - 24 * 3600_000L
                val count = inbox.messageCount
                if (count == 0) return@runCatching
                inbox.getMessages(maxOf(1, count - 40), count)
                    .filter { (it.receivedDate?.time ?: 0) >= since }
                    .forEach { m ->
                        val from = (m.from?.firstOrNull() as? InternetAddress)?.let { it.personal ?: it.address }.orEmpty()
                        val body = (m.subject.orEmpty() + "\n" + text(m)).trim().take(3000)
                        if (body.length >= 6 && p.getLong("mail_generation", 0) == generation) {
                            InboxStore.add(context, InboxStore.Msg(origin(account), from, body, m.receivedDate?.time ?: System.currentTimeMillis()))
                        }
                    }
            } finally {
                runCatching { inbox.close(false) }
                runCatching { store.close() }
            }
        }.onFailure {
            if (p.getLong("mail_generation", 0) == generation) FailLog.add(context, "Consulta rápida de e-mail", friendly(it))
        }
    }

    private fun friendly(e: Throwable): String {
        val m = e.message.orEmpty()
        return when {
            "AUTHENTICATIONFAILED" in m || "Invalid credentials" in m -> "senha de app recusada — crie outra e reconecte"
            "UnknownHost" in e.toString() || "connect" in m.lowercase() -> "sem conexão com o servidor de e-mail"
            else -> m.take(100).ifBlank { e.javaClass.simpleName }
        }
    }

    /** Retorna null quando outra leitura está em andamento (marcando nova rodada ao terminar). Só confirma o UID após a triagem. */
    fun poll(context: Context): Int? {
        if (!pollLock.tryLock()) {
            repollRequested.set(true)
            return null
        }
        try {
            var total = 0
            do {
                repollRequested.set(false)
                total += pollInbox(context)
            } while (repollRequested.get() && !Thread.currentThread().isInterrupted)
            return total
        } finally {
            pollLock.unlock()
        }
    }

    private fun isTransportFailure(e: Throwable): Boolean =
        e is javax.mail.FolderClosedException ||
            e is javax.mail.StoreClosedException ||
            e is java.net.SocketException ||
            e is java.net.SocketTimeoutException ||
            e is java.net.UnknownHostException ||
            e is javax.net.ssl.SSLException

    private fun pollInbox(context: Context): Int {
        val p = prefs(context)
        val (account, pass, generation) = synchronized(accountLock) {
            Triple(address(context), password(context), p.getLong("mail_generation", 0))
        }
        if (account.isBlank() || pass.isBlank()) return 0
        fun stillConnected() = p.getLong("mail_generation", 0) == generation
        try {
            val (store, inbox) = open(account, pass)
            try {
                val uidValidity = inbox.uidValidity
                val savedValidity = p.getLong("mail_uid_validity", 0)
                var last = p.getLong("mail_uid", 0).takeIf { savedValidity == 0L || savedValidity == uidValidity } ?: 0L
                val since = System.currentTimeMillis() - 24 * 3_600_000L
                val initial = last == 0L
                val initialHighWater = if (initial) {
                    val next = inbox.uidNext
                    when {
                        next > 1L -> next - 1L
                        inbox.messageCount > 0 -> runCatching { inbox.getUID(inbox.getMessage(inbox.messageCount)) }.getOrDefault(0L)
                        else -> 0L
                    }
                } else last
                val pending = if (initial) {
                    inbox.search(ReceivedDateTerm(ComparisonTerm.GE, Date(since)))
                } else {
                    inbox.getMessagesByUID(last + 1, UIDFolder.LASTUID)
                }
                var processed = 0
                val profile = FetchProfile().apply {
                    add(UIDFolder.FetchProfileItem.UID)
                    add(FetchProfile.Item.ENVELOPE)
                    add(IMAPFolder.FetchProfileItem.INTERNALDATE)
                }
                // IMAP retorna a ordem da caixa. Faz lotes pequenos sem pular os primeiros.
                for (batch in pending.filterNotNull().sortedBy { it.messageNumber }.chunked(25)) {
                    if (Thread.currentThread().isInterrupted || !stillConnected()) return processed
                    inbox.fetch(batch.toTypedArray(), profile)
                    for (message in batch) {
                        if (Thread.currentThread().isInterrupted || !stillConnected()) return processed
                        val uid = inbox.getUID(message)
                        if (uid <= last) continue
                        val receivedAt = message.receivedDate?.time ?: System.currentTimeMillis()
                        if (!initial || receivedAt >= since) {
                            try {
                                val firstFrom = message.from?.firstOrNull() as? InternetAddress
                                val senderAddress = firstFrom?.address?.trim()?.takeIf { it.isNotBlank() }
                                val sender = firstFrom?.let {
                                    it.personal?.takeIf { p -> p.isNotBlank() } ?: it.address
                                }.orEmpty()
                                val isBulkHeader = runCatching {
                                    val unsub = !message.getHeader("List-Unsubscribe").isNullOrEmpty() ||
                                        !message.getHeader("List-Unsubscribe-Post").isNullOrEmpty() ||
                                        !message.getHeader("List-Id").isNullOrEmpty()
                                    val prec = message.getHeader("Precedence").orEmpty().any { h ->
                                        val v = h.lowercase()
                                        "bulk" in v || "list" in v || "junk" in v
                                    }
                                    val autoSub = message.getHeader("Auto-Submitted").orEmpty().any { h ->
                                        h.trim().lowercase().let { it.isNotBlank() && it != "no" }
                                    }
                                    unsub || prec || autoSub
                                }.getOrDefault(false)
                                val subject = message.subject.orEmpty().trim()
                                val msgText = text(message).trim()
                                val htmlLinks = extractHtmlLinks(message).joinToString("\n")
                                val sourceUrl = Bills.extractSourceUrl(if (htmlLinks.isBlank()) msgText else "$htmlLinks\n$msgText")
                                val pdfData = readPdfAttachments(context, message, subject, msgText)
                                val pdfText = pdfData.text.trim()
                                // Reserva espaço garantido para o texto/QR do PDF (nunca deixar HTML longo cortar o BolePix).
                                val body = listOf(subject.take(500), pdfText.take(6_000), msgText.take(10_000))
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n")
                                    .trim()
                                val sourceId = "imap:" + java.util.UUID.nameUUIDFromBytes("$account:$uidValidity:$uid".toByteArray())
                                if (!stillConnected()) return processed
                                if (body.isNotBlank()) {
                                    Intake.process(
                                        context, origin(account), sender, body,
                                        isEmail = true, sourceId = sourceId, receivedAt = receivedAt,
                                        senderAddress = senderAddress, isBulkHeader = isBulkHeader,
                                        sourceSubject = subject.take(180).ifBlank { null },
                                        sourceUrl = sourceUrl,
                                        pdfBytes = pdfData.firstBytes,
                                        pdfName = pdfData.firstName,
                                    )
                                } else {
                                    NotifLog.add(context, origin(account), "", "e-mail sem texto legível")
                                }
                            } catch (e: Exception) {
                                if (Thread.currentThread().isInterrupted || isTransportFailure(e)) throw e
                                // Erro de MIME/charset num único e-mail não pode travar mail_uid e congelar os próximos.
                                FailLog.add(context, "E-mail (mensagem)", friendly(e))
                                NotifLog.add(context, origin(account), "", "e-mail ignorado por erro de leitura")
                            }
                            processed++
                        }
                        synchronized(accountLock) {
                            if (!stillConnected()) return processed
                            check(p.edit().putLong("mail_uid", uid).putLong("mail_uid_validity", uidValidity).commit()) {
                                "não consegui salvar o progresso da leitura"
                            }
                        }
                        last = uid
                    }
                }
                synchronized(accountLock) {
                    if (stillConnected()) {
                        p.edit().putInt("mail_count", processed).putLong("mail_ok", System.currentTimeMillis())
                            .remove("mail_error").putLong("mail_uid_validity", uidValidity)
                            .putLong("mail_uid", maxOf(last, initialHighWater)).apply()
                    }
                }
                return processed
            } finally {
                runCatching { inbox.close(false) }
                runCatching { store.close() }
            }
        } catch (e: Exception) {
            synchronized(accountLock) {
                if (stillConnected()) {
                    p.edit().putString("mail_error", friendly(e)).apply()
                    FailLog.add(context, "E-mail", friendly(e))
                }
            }
            throw e
        }
    }

    private fun readPartTextBounded(part: Part): String {
        val charsetName = runCatching {
            val ct = part.contentType.orEmpty()
            Regex("charset\\s*=\\s*\"?([^;\"\\s]+)\"?", RegexOption.IGNORE_CASE)
                .find(ct)?.groupValues?.get(1)
        }.getOrNull()
        val charset = runCatching {
            if (charsetName.isNullOrBlank()) Charsets.UTF_8 else java.nio.charset.Charset.forName(charsetName)
        }.getOrDefault(Charsets.UTF_8)
        return runCatching {
            part.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (total < MAX_PART_TEXT_BYTES) {
                    val n = input.read(buf, 0, minOf(buf.size, MAX_PART_TEXT_BYTES - total))
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                String(out.toByteArray(), charset)
            }
        }.getOrElse { runCatching { part.content as? String }.getOrNull().orEmpty() }
    }

    /** Alternativas MIME representam o mesmo conteúdo; partes mistas podem conter textos diferentes. */
    private fun text(part: Part, depth: Int = 0): String {
        if (depth > MAX_MIME_DEPTH) return ""
        val isAttachment = runCatching {
            part.disposition.equals(Part.ATTACHMENT, ignoreCase = true) || part.fileName != null
        }.getOrDefault(false)
        if (isAttachment) return ""
        return runCatching {
            when {
                part.isMimeType("text/plain") -> readPartTextBounded(part)
                part.isMimeType("text/html") -> {
                    val rawHtml = STRIP_NON_TEXT_HTML.replace(readPartTextBounded(part), " ")
                    val cleanedHtml = rawHtml.replace(Regex("(?is)<blockquote[^>]*>(.*?)</blockquote>")) { m ->
                        val inner = m.groupValues[1]
                        // Preserva encaminhamentos que contenham boleto ou código Pix.
                        if ("000201" in inner || "br.gov.bcb.pix" in inner.lowercase() ||
                            BillDetails.findBoletos(Html.fromHtml(inner, Html.FROM_HTML_MODE_LEGACY).toString()).isNotEmpty()
                        ) inner else ""
                    }
                    Html.fromHtml(cleanedHtml, Html.FROM_HTML_MODE_LEGACY).toString()
                }
                part.isMimeType("message/rfc822") -> (part.content as? Part)?.let { text(it, depth + 1) }.orEmpty()
                part.isMimeType("multipart/*") -> {
                    val multipart = part.content as? Multipart ?: return@runCatching ""
                    val parts = (0 until multipart.count).mapNotNull { runCatching { multipart.getBodyPart(it) }.getOrNull() }
                    if (part.isMimeType("multipart/alternative")) {
                        (parts.filter { runCatching { it.isMimeType("text/plain") }.getOrDefault(false) } +
                            parts.filterNot { runCatching { it.isMimeType("text/plain") }.getOrDefault(false) })
                            .firstNotNullOfOrNull { text(it, depth + 1).takeIf(String::isNotBlank) }.orEmpty()
                    } else {
                        parts.map { text(it, depth + 1) }.filter(String::isNotBlank).joinToString("\n")
                    }
                }
                else -> ""
            }
        }.getOrDefault("")
    }

    private fun extractHtmlLinks(part: Part, depth: Int = 0, out: MutableList<String> = mutableListOf()): List<String> {
        if (depth > MAX_MIME_DEPTH || out.size >= 20) return out
        val isAttachment = runCatching {
            part.disposition.equals(Part.ATTACHMENT, ignoreCase = true) || part.fileName != null
        }.getOrDefault(false)
        if (isAttachment) return out
        runCatching {
            when {
                part.isMimeType("text/html") -> {
                    val raw = STRIP_NON_TEXT_HTML.replace(readPartTextBounded(part), " ")
                    HTML_HREF.findAll(raw).forEach { m ->
                        if (out.size >= 20) return@forEach
                        val url = Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString().trim()
                        if (url.startsWith("https://", ignoreCase = true) && url !in out) out += url
                    }
                }
                part.isMimeType("message/rfc822") -> {
                    (part.content as? Part)?.let { extractHtmlLinks(it, depth + 1, out) }
                }
                part.isMimeType("multipart/*") -> {
                    val mp = part.content as? Multipart ?: return@runCatching
                    for (i in 0 until mp.count) {
                        val child = runCatching { mp.getBodyPart(i) }.getOrNull() ?: continue
                        extractHtmlLinks(child, depth + 1, out)
                        if (out.size >= 20) break
                    }
                }
            }
        }
        return out
    }

    /** Lê até 2 anexos PDF pequenos para extrair boletos e QR Codes Pix (BolePix), preservando o primeiro PDF original. */
    private fun readPdfAttachments(context: Context, part: Part, subject: String, bodyText: String): PdfAttachments {
        if (BillDetails.isSellerOrIncomingOnly("$subject\n$bodyText")) return PdfAttachments("")
        val pdfParts = mutableListOf<Part>()
        collectPdfParts(part, pdfParts)
        if (pdfParts.isEmpty()) return PdfAttachments("")
        var firstBytes: ByteArray? = null
        var firstName: String? = null
        val texts = pdfParts.take(2).mapNotNull { pdf ->
            runCatching {
                if (pdf.size > 11_000_000) return@runCatching null
                val bytes = pdf.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > PdfBillReader.MAX_PDF_BYTES) return@use null
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: return@runCatching null
                val extracted = PdfBillReader.extractFromBytes(context, bytes)?.combinedForScan()?.takeIf { it.isNotBlank() }
                if (extracted != null && firstBytes == null) {
                    firstBytes = bytes
                    firstName = decodedFileName(pdf).ifBlank { "boleto.pdf" }
                }
                extracted
            }.getOrNull()
        }
        return PdfAttachments(texts.joinToString("\n"), firstBytes, firstName)
    }

    private fun decodedFileName(part: Part): String = runCatching {
        val raw = part.fileName ?: return@runCatching ""
        runCatching { javax.mail.internet.MimeUtility.decodeText(raw) }.getOrDefault(raw).lowercase()
    }.getOrDefault("")

    private fun collectPdfParts(part: Part, out: MutableList<Part>, depth: Int = 0) {
        if (out.size >= 2 || depth > MAX_MIME_DEPTH) return
        val name = decodedFileName(part)
        val isPdf = runCatching {
            part.isMimeType("application/pdf") || name.endsWith(".pdf") ||
                (part.isMimeType("application/octet-stream") && name.endsWith(".pdf"))
        }.getOrDefault(false)
        if (isPdf) {
            out += part
            return
        }
        if (runCatching { part.isMimeType("message/rfc822") }.getOrDefault(false)) {
            val nested = runCatching { part.content as? Part }.getOrNull() ?: return
            collectPdfParts(nested, out, depth + 1)
            return
        }
        if (runCatching { part.isMimeType("multipart/*") }.getOrDefault(false)) {
            val mp = runCatching { part.content as? Multipart }.getOrNull() ?: return
            for (i in 0 until mp.count) {
                val child = runCatching { mp.getBodyPart(i) }.getOrNull() ?: continue
                collectPdfParts(child, out, depth + 1)
                if (out.size >= 2) break
            }
        }
    }
}
