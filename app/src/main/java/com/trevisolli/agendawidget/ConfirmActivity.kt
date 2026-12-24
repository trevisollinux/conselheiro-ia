package com.trevisolli.agendawidget

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.TodoistSource
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.Brain
import com.trevisolli.agendawidget.smart.ImageReader
import com.trevisolli.agendawidget.smart.Kind
import com.trevisolli.agendawidget.smart.PdfBillReader
import com.trevisolli.agendawidget.smart.QuickActions
import com.trevisolli.agendawidget.smart.Suggestion
import com.trevisolli.agendawidget.smart.SuggestionStore
import com.trevisolli.agendawidget.ui.ConsigliereTheme
import com.trevisolli.agendawidget.ui.isDarkTheme
import com.trevisolli.agendawidget.widget.RefreshWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Revisa uma sugestão antes de criar: vem do "Compartilhar" de qualquer app (texto, print, PDF, áudio, conversa .zip)
 * ou de uma notificação detectada.
 */
class ConfirmActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SUGGESTION_ID = "suggestion_id"
        const val EXTRA_BILL_ID = "bill_reminder_id"
        private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        private val TIME = DateTimeFormatter.ofPattern("HH:mm")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = isDarkTheme(
            Settings(this).appTheme,
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES,
        )
        enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        val isSend = intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_PROCESS_TEXT
        val storedId = if (!isSend) intent.getStringExtra(EXTRA_SUGGESTION_ID) else null
        val bill = if (!isSend) {
            intent.getStringExtra(EXTRA_BILL_ID)?.let { id -> Bills.all(this).firstOrNull { it.id == id } }
        } else null
        val stored = storedId?.let { SuggestionStore.get(this, it) } ?: bill?.let {
            Suggestion(
                title = "Pagar " + Bills.displayName(it),
                date = it.due?.takeUnless { day -> day.isBefore(LocalDate.now()) },
                time = null,
                kind = Kind.TASK,
                origin = "Contas a pagar",
                text = Bills.label(it),
            )
        }
        val streamUri: Uri? = if (isSend) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf(::isSafeExternalUri)
        } else null

        val mime = intent.type.orEmpty()
        val image: Uri? = streamUri?.takeIf { mime.startsWith("image/") }
        val pdf: Uri? = streamUri?.takeIf {
            mime == "application/pdf" || streamUri.toString().lowercase().endsWith(".pdf")
        }

        // Arquivo de texto ou .zip (ex.: "Exportar conversa" do WhatsApp): lê fora da UI thread e extrai combinados.
        val doc: Uri? = if (isSend && image == null && pdf == null) streamUri else null
        if (doc != null && stored == null) {
            val app = applicationContext
            val name = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "Conversa compartilhada"
            Toast.makeText(this, "Lendo \"$name\"… aviso quando terminar", Toast.LENGTH_LONG).show()
            // Lê o arquivo antes de fechar a tela: o acesso ao arquivo compartilhado acaba com a activity.
            lifecycleScope.launch {
                val content = try {
                    withContext(Dispatchers.IO) { readDocumentBounded(app, doc, mime) }
                } catch (e: Exception) {
                    com.trevisolli.agendawidget.smart.FailLog.add(app, "Documento compartilhado", e)
                    com.trevisolli.agendawidget.smart.Notify.post(
                        app, "documents", "Conversas lidas", 95,
                        "⚠️ Erro ao ler arquivo", e.message?.take(120) ?: "erro", emptyList(),
                    )
                    finish()
                    return@launch
                }
                finish()
                com.trevisolli.agendawidget.smart.Background.scope.launch {
                    val (title, text, actions) = try {
                        if (content.isBlank()) {
                            Triple("⚠️ Arquivo vazio", "Não consegui ler texto em \"$name\".", emptyList())
                        } else {
                            val answer = com.trevisolli.agendawidget.smart.Assistant.handleDocument(app, name, content)
                            Triple("📄 $name", answer.text, answer.actions)
                        }
                    } catch (e: Exception) {
                        com.trevisolli.agendawidget.smart.FailLog.add(app, "Documento compartilhado", e)
                        Triple("⚠️ Erro ao entender o arquivo", e.message?.take(120) ?: "erro", emptyList())
                    }
                    com.trevisolli.agendawidget.smart.Notify.post(app, "documents", "Conversas lidas", 95, title, text, actions)
                }
            }
            return
        }

        val shared = if (isSend && image == null && pdf == null) {
            listOfNotNull(
                intent.getStringExtra(Intent.EXTRA_SUBJECT),
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString(),
            ).joinToString("\n").trim()
        } else {
            ""
        }
        if (stored == null && shared.isBlank() && image == null && pdf == null) {
            Toast.makeText(this, "Sugestão não encontrada", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent {
            ConsigliereTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Screen(stored, shared, image, pdf, bill)
                }
            }
        }
    }

    /** Só aceita content:// de provedores externos (bloqueia file:// e o próprio FileProvider privado do Consigliere). */
    private fun isSafeExternalUri(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "content") return false
        val authority = uri.authority?.lowercase().orEmpty()
        if (authority.isBlank() || authority == packageName.lowercase() || authority.startsWith(packageName.lowercase() + ".")) {
            return false
        }
        return true
    }

    /** Lê até 400 mil caracteres de um arquivo ou do primeiro .txt dentro de um .zip, sem carregar gigabytes na memória. */
    private fun readDocumentBounded(app: android.content.Context, uri: Uri, mimeHint: String): String {
        val type = app.contentResolver.getType(uri).orEmpty().ifBlank { mimeHint }.lowercase()
        val isZip = type.contains("zip") || uri.toString().lowercase().endsWith(".zip")
        app.contentResolver.openInputStream(uri)?.use { input ->
            if (isZip) {
                java.util.zip.ZipInputStream(input.buffered()).use { zip ->
                    var entries = 0
                    while (entries++ < 64) {
                        val e = zip.nextEntry ?: break
                        if (!e.isDirectory && e.name.lowercase().endsWith(".txt")) {
                            return readCharsBounded(zip.bufferedReader(), 400_000)
                        }
                    }
                }
                return ""
            }
            return readCharsBounded(input.bufferedReader(), 400_000)
        }
        return ""
    }

    private fun readCharsBounded(reader: java.io.Reader, maxChars: Int): String {
        val sb = StringBuilder(minOf(maxChars, 16_384))
        val buf = CharArray(8_192)
        while (sb.length < maxChars) {
            val n = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length))
            if (n < 0) break
            sb.append(buf, 0, n)
        }
        return sb.toString()
    }

    private fun autoCopyBillCode(bill: Bills.Bill) {
        val pix = Bills.pixPayload(bill)
        val toCopy = pix.ifBlank { bill.code }
        if (toCopy.isBlank()) return
        getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Consigliere", toCopy))
        val msg = when {
            Bills.isHybridBolePix(bill) -> "⚡ Pix do boleto copiado automaticamente! (${Bills.displayName(bill)})"
            pix.isNotBlank() -> "⚡ Código Pix copiado! (${Bills.displayName(bill)})"
            else -> "📋 Linha digitável do boleto copiada! (${Bills.displayName(bill)})"
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Screen(
        stored: Suggestion?,
        shared: String,
        image: Uri?,
        pdf: Uri?,
        existingBill: Bills.Bill?,
    ) {
        val settings = remember { Settings(this) }
        val scope = rememberCoroutineScope()
        val origin = when {
            pdf != null -> "PDF compartilhado"
            image != null -> "Print"
            else -> "Compartilhado"
        }
        val initial = remember { stored ?: Brain.rules(shared.ifBlank { "Compromisso" }, origin) }

        var detectedBill by remember { mutableStateOf(existingBill) }
        var sourceText by remember { mutableStateOf(stored?.text ?: shared) }
        var kind by remember { mutableStateOf(initial.kind) }
        var title by remember { mutableStateOf(initial.title) }
        var date by remember { mutableStateOf(initial.date?.format(DATE).orEmpty()) }
        var time by remember { mutableStateOf(initial.time?.format(TIME).orEmpty()) }
        var duration by remember { mutableStateOf(initial.durationMin.toString()) }
        var status by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }

        fun apply(s: Suggestion) {
            kind = s.kind
            title = s.title
            date = s.date?.format(DATE).orEmpty()
            time = s.time?.format(TIME).orEmpty()
            duration = s.durationMin.toString()
        }

        fun applyBill(b: Bills.Bill) {
            detectedBill = b
            kind = Kind.TASK
            title = "Pagar ${Bills.displayName(b)}" + (b.value?.let { " ($it)" } ?: "")
            b.due?.let { date = it.format(DATE) }
            time = ""
        }

        // A busca por boleto e a análise da IA rodam em paralelo; sem esperar aqui, a IA via
        // detectedBill ainda nulo e sobrescrevia o título e a data da conta já reconhecida.
        val billScanDone = remember { kotlinx.coroutines.CompletableDeferred<Unit>() }

        LaunchedEffect(shared) {
            try {
                if (shared.isBlank()) return@LaunchedEffect
                com.trevisolli.agendawidget.smart.Parcels.scan(this@ConfirmActivity, shared, origin).firstOrNull()?.let {
                    Toast.makeText(this@ConfirmActivity, "📦 Rastreio $it guardado em Encomendas", Toast.LENGTH_LONG).show()
                }
                val scan = withContext(Dispatchers.IO) {
                    Bills.scan(
                        this@ConfirmActivity, shared, origin, System.currentTimeMillis(), null, allowTextRequest = true,
                        meta = Bills.OriginMeta(
                            origin = origin,
                            sourceSnippet = Bills.cleanSnippet(shared),
                            sourceUrl = Bills.extractSourceUrl(shared),
                        ),
                    )
                }
                val found = scan.fresh.firstOrNull() ?: Bills.find(shared, origin).firstOrNull()
                if (found != null) {
                    applyBill(found)
                    autoCopyBillCode(found)
                }
            } finally {
                billScanDone.complete(Unit)
            }
        }

        LaunchedEffect(Unit) {
            if (pdf != null) {
                busy = true
                status = "Lendo PDF e procurando QR Code Pix / boleto…"
                try {
                    val (pdfBytes, extracted) = withContext(Dispatchers.IO) {
                        val bytes = contentResolver.openInputStream(pdf)?.use { input ->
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
                        }
                        val ext = if (bytes != null) PdfBillReader.extractFromBytes(this@ConfirmActivity, bytes)
                        else PdfBillReader.extractFromUri(this@ConfirmActivity, pdf)
                        bytes to ext
                    }
                    if (extracted == null || extracted.combinedForScan().isBlank()) {
                        status = "Não consegui ler texto ou QR Code nesse PDF."
                    } else {
                        val combined = extracted.combinedForScan()
                        sourceText = extracted.text.ifBlank { "(QR Code Pix lido do PDF)" }
                        com.trevisolli.agendawidget.smart.Parcels.scan(this@ConfirmActivity, combined, origin).firstOrNull()?.let {
                            Toast.makeText(this@ConfirmActivity, "📦 Rastreio $it guardado em Encomendas", Toast.LENGTH_LONG).show()
                        }
                        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() } ?: origin
                        val scan = withContext(Dispatchers.IO) {
                            Bills.scan(
                                this@ConfirmActivity, combined, subject, System.currentTimeMillis(), null, allowTextRequest = true,
                                meta = Bills.OriginMeta(
                                    origin = origin,
                                    sourceSubject = subject.take(180),
                                    sourceSnippet = Bills.cleanSnippet(extracted.text),
                                    sourceUrl = Bills.extractSourceUrl(extracted.text),
                                    pdfBytes = pdfBytes,
                                    pdfName = if (subject.endsWith(".pdf", ignoreCase = true)) subject else "$subject.pdf",
                                ),
                            )
                        }
                        val found = scan.fresh.firstOrNull() ?: Bills.find(combined, subject).firstOrNull()
                        if (found != null) {
                            applyBill(found)
                            autoCopyBillCode(found)
                            status = if (Bills.isHybridBolePix(found)) {
                                "✅ Boleto com QR Code Pix reconhecido! O Pix já foi copiado e a conta ficou salva."
                            } else {
                                "✅ Conta reconhecida e salva em Contas a pagar."
                            }
                            RefreshWorker.runNow(this@ConfirmActivity)
                        } else if (settings.aiReady && extracted.text.isNotBlank()) {
                            status = "Analisando o PDF com ${settings.aiProvider.label}…"
                            val ai = withContext(Dispatchers.IO) { Brain.ai(this@ConfirmActivity, extracted.text.take(6_000), origin) }
                            if (ai != null) {
                                apply(ai)
                                status = "Sugestão da ${settings.aiProvider.label}. Confira antes de salvar."
                            } else {
                                apply(Brain.rules(extracted.text, origin))
                                status = "PDF lido. Confira os dados abaixo se quiser agendar."
                            }
                        } else if (extracted.text.isNotBlank()) {
                            apply(Brain.rules(extracted.text, origin))
                            status = "PDF lido no modo automático."
                        }
                    }
                } catch (e: Exception) {
                    status = "Erro ao ler o PDF: ${e.message?.take(100)}"
                } finally {
                    busy = false
                }
            } else if (image != null) {
                busy = true
                status = "Lendo o print e procurando QR Code Pix / boleto…"
                var loadedBitmap: android.graphics.Bitmap? = null
                try {
                    val (bitmap, extracted) = withContext(Dispatchers.IO) {
                        val bmp = ImageReader.loadBitmap(this@ConfirmActivity, image)
                        bmp to PdfBillReader.extractFromBitmap(bmp)
                    }
                    loadedBitmap = bitmap
                    val combined = extracted.combinedForScan()
                    val ocr = extracted.text
                    sourceText = ocr.ifBlank { if (extracted.pixPayloads.isNotEmpty()) "(QR Code Pix lido na imagem)" else "(sem texto legível no print)" }
                    com.trevisolli.agendawidget.smart.Parcels.scan(this@ConfirmActivity, combined, origin).firstOrNull()?.let {
                        Toast.makeText(this@ConfirmActivity, "📦 Rastreio $it guardado em Encomendas", Toast.LENGTH_LONG).show()
                    }
                    val scan = withContext(Dispatchers.IO) {
                        Bills.scan(
                            this@ConfirmActivity, combined, origin, System.currentTimeMillis(), null, allowTextRequest = true,
                            meta = Bills.OriginMeta(
                                origin = origin,
                                sourceSnippet = Bills.cleanSnippet(ocr),
                                sourceUrl = Bills.extractSourceUrl(ocr),
                            ),
                        )
                    }
                    val foundBill = scan.fresh.firstOrNull() ?: Bills.find(combined, origin).firstOrNull()
                    if (foundBill != null) {
                        applyBill(foundBill)
                        autoCopyBillCode(foundBill)
                        RefreshWorker.runNow(this@ConfirmActivity)
                        status = if (Bills.isHybridBolePix(foundBill)) {
                            "✅ Boleto + QR Code Pix detectados! Pix já copiado."
                        } else {
                            "✅ Conta detectada e salva em Contas a pagar."
                        }
                    } else if (settings.aiReady) {
                        status = "Analisando o print com ${settings.aiProvider.label}…"
                        val jpeg = withContext(Dispatchers.IO) { ImageReader.toJpeg(bitmap) }
                        val ai = withContext(Dispatchers.IO) { Brain.aiImage(this@ConfirmActivity, jpeg, ocr, origin) }
                        if (ai != null) {
                            apply(ai)
                            status = "Sugestão da ${settings.aiProvider.label}. Confira antes de salvar."
                        } else {
                            status = "A IA não achou compromisso no print. Preencha à mão se quiser."
                        }
                    } else {
                        if (ocr.isNotBlank()) {
                            apply(Brain.rules(ocr, origin))
                            status = "Lido no modo automático. Confira antes de salvar."
                        } else {
                            status = "Não achei texto nem QR Code no print."
                        }
                    }
                } catch (e: Exception) {
                    status = "Erro ao ler o print: ${e.message?.take(100)}"
                } finally {
                    loadedBitmap?.let { if (!it.isRecycled) it.recycle() }
                    busy = false
                }
            } else if (stored == null && settings.aiReady && billScanDone.await().let { detectedBill == null }) {
                status = "Analisando com ${settings.aiProvider.label}…"
                try {
                    val ai = withContext(Dispatchers.IO) { Brain.ai(this@ConfirmActivity, shared, origin) }
                    if (ai != null) {
                        apply(ai)
                        status = "Sugestão da ${settings.aiProvider.label}. Confira antes de salvar."
                    } else {
                        status = "A IA não achou compromisso aqui. Preencha à mão se quiser."
                    }
                } catch (e: Exception) {
                    status = "IA indisponível (${e.message?.take(80)}). Usando o modo automático."
                }
            }
        }

        fun parsedDate(): LocalDate? = runCatching { LocalDate.parse(date.trim(), DATE) }.getOrNull()
        fun parsedTime(): LocalTime? = runCatching { LocalTime.parse(time.trim().padStart(5, '0'), TIME) }.getOrNull()

        fun done(message: String) {
            stored?.let { SuggestionStore.remove(this, it.id) }
            RefreshWorker.runNow(this)
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            finish()
        }

        fun addToCalendar() {
            val specified = parsedDate()
            if (existingBill != null && specified == null) {
                status = "Escolha uma data para o lembrete na agenda."
                return
            }
            val d = specified ?: LocalDate.now()
            val t = parsedTime()
            val zone = ZoneId.systemDefault()
            val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.Events.DESCRIPTION, sourceText.take(2000))
            if (t != null) {
                val start = d.atTime(t).atZone(zone)
                val minutes = duration.toLongOrNull()?.coerceIn(5, 1440) ?: 60
                intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.plusMinutes(minutes).toInstant().toEpochMilli())
            } else {
                intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, d.atStartOfDay(zone).toInstant().toEpochMilli())
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            }
            val launched = runCatching { startActivity(intent); true }.getOrDefault(false)
            if (launched) {
                done("Confirme no app de agenda")
            } else {
                status = "Nenhum aplicativo de agenda encontrado neste aparelho."
            }
        }

        fun addToTodoist() {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        TodoistSource.create(settings.todoistToken, title, parsedDate(), parsedTime(), sourceText)
                    }
                    done("Tarefa criada no Todoist")
                } catch (e: Exception) {
                    status = "Erro no Todoist: ${e.message?.take(120)}"
                    busy = false
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (detectedBill != null) "Detalhes da conta" else "Nova sugestão",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                "De: ${stored?.origin ?: origin}" + if (settings.aiReady) " · IA" else " · automático",
                style = MaterialTheme.typography.bodySmall,
            )

            // Ficha rica quando um boleto / QR Code Pix é detectado!
            detectedBill?.let { b ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            Bills.badge(b) + " · " + Bills.dueStatus(b.due).replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(Bills.displayName(b), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Bills.subtitle(b)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        b.value?.let {
                            Text(it, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Bills.copyActions(b).forEachIndexed { index, action ->
                                if (index == 0) {
                                    Button(onClick = { QuickActions.launch(this@ConfirmActivity, action) }) { Text(action.label) }
                                } else {
                                    OutlinedButton(onClick = { QuickActions.launch(this@ConfirmActivity, action) }) { Text(action.label) }
                                }
                            }
                            TextButton(onClick = {
                                Bills.markPaid(this@ConfirmActivity, b.id)
                                RefreshWorker.runNow(this@ConfirmActivity)
                                Toast.makeText(
                                    this@ConfirmActivity,
                                    "✓ Salvo na memória de gastos: ${Bills.displayName(b)}" + (b.value?.let { " ($it)" } ?: ""),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                finish()
                            }) { Text("✓ Marcar como paga", color = MaterialTheme.colorScheme.primary) }
                            TextButton(onClick = {
                                Bills.dismiss(this@ConfirmActivity, b.id)
                                RefreshWorker.runNow(this@ConfirmActivity)
                                Toast.makeText(this@ConfirmActivity, "Conta ignorada", Toast.LENGTH_SHORT).show()
                                finish()
                            }) { Text("✕ Ignorar (não é conta)", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Text(
                    sourceText.ifBlank { "…" }.take(600),
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (image != null) {
                FilledTonalButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        status = "Lendo a imagem…"
                        scope.launch {
                            val reply = runCatching {
                                val bmp = withContext(Dispatchers.IO) { ImageReader.loadBitmap(this@ConfirmActivity, image) }
                                val ocr = runCatching { ImageReader.ocr(bmp) }.getOrDefault("")
                                val jpeg = withContext(Dispatchers.IO) { ImageReader.toJpeg(bmp).also { bmp.recycle() } }
                                com.trevisolli.agendawidget.smart.Assistant.handleImage(this@ConfirmActivity, jpeg, ocr).text
                            }.getOrElse { "Não consegui: ${it.message?.take(80)}" }
                            Toast.makeText(this@ConfirmActivity, reply.take(300), Toast.LENGTH_LONG).show()
                            finish()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("✨ Pedir ao Consigliere (listas, várias tarefas)") }
            }

            OutlinedTextField(title, { title = it }, label = { Text("Título do lembrete") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    date, { date = it },
                    label = { Text("Data (dd/mm/aaaa)") },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f),
                )
                OutlinedTextField(
                    time, { time = it },
                    label = { Text("Hora") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                duration, { duration = it.filter(Char::isDigit) },
                label = { Text("Duração (min), se for evento") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            val prefersTask = kind == Kind.TASK && settings.todoistToken.isNotBlank()
            if (prefersTask) {
                Button(onClick = { addToTodoist() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Criar tarefa no Todoist")
                }
                OutlinedButton(onClick = { addToCalendar() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Adicionar à agenda")
                }
            } else {
                Button(onClick = { addToCalendar() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Adicionar à agenda")
                }
                if (settings.todoistToken.isNotBlank()) {
                    OutlinedButton(onClick = { addToTodoist() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Criar tarefa no Todoist")
                    }
                }
            }
            TextButton(onClick = {
                stored?.let { SuggestionStore.remove(this@ConfirmActivity, it.id) }
                RefreshWorker.runNow(this@ConfirmActivity)
                finish()
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (detectedBill != null) "Fechar (já salvo em Contas a pagar)" else "Descartar")
            }
        }
    }
}
