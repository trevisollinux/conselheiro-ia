package com.trevisolli.agendawidget.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.pm.PackageManager
import com.trevisolli.agendawidget.VoiceActivity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.data.AgendaRepository
import com.trevisolli.agendawidget.data.Settings
import androidx.core.content.ContextCompat
import com.trevisolli.agendawidget.smart.AiProvider
import com.trevisolli.agendawidget.smart.VoiceRecorder
import kotlinx.coroutines.delay
import com.trevisolli.agendawidget.smart.Assistant
import com.trevisolli.agendawidget.smart.ChatMessage
import com.trevisolli.agendawidget.smart.ChatStore
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val EXAMPLES = listOf(
    "O que tenho hoje?",
    "O que tenho amanhã?",
    "Dentista quinta às 15h na agenda",
    "Lembrar de pagar conta amanhã",
)

/** Conversa com o Consigliere, por texto ou voz. Usada na aba Conversa e na janela aberta pelo widget. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatPanel(modifier: Modifier = Modifier, autoVoice: Boolean = false, onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf(ChatStore.all(context)) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var inlineRecorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    var recordedSeconds by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || busy || inlineRecorder != null) return
        input = ""
        busy = true
        messages = messages + ChatMessage(fromUser = true, text = t)
        scope.launch {
            try {
                Assistant.handle(context, t)
            } catch (e: Exception) {
                com.trevisolli.agendawidget.smart.FailLog.add(context, "Conversa", e)
                Toast.makeText(context, "Erro ao processar: ${e.message?.take(80)}", Toast.LENGTH_SHORT).show()
            } finally {
                messages = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatStore.all(context) }
                busy = false
                onChanged()
            }
        }
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
    }

    // Gravador (transcreve no aparelho ou manda o áudio para a IA); ao voltar, recarrega a conversa.
    val recorderScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        messages = ChatStore.all(context)
        onChanged()
    }
    // O gravador roda em outra tarefa: o resultado pode chegar antes; recarrega também ao voltar.
    fun cancelRecording() {
        inlineRecorder?.cancel()
        inlineRecorder = null
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                resumeTick++
                if (!busy) messages = ChatStore.all(context)
            }
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) cancelRecording()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            cancelRecording()
        }
    }

    fun systemListen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale com o Consigliere")
        try {
            voice.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                context,
                "Este aparelho não tem reconhecimento de voz. Ative \"Minha IA\" com Gemini nas Configurações para mandar áudio.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    var photoMenu by remember { mutableStateOf(false) }

    /** Manda a foto para o Consigliere: decodifica QR Pix (se houver), lê texto e manda para a IA/regras. */
    fun sendPhoto(load: suspend () -> android.graphics.Bitmap?) {
        if (busy || inlineRecorder != null) return
        val caption = input.trim()
        input = ""
        busy = true
        messages = messages + ChatMessage(fromUser = true, text = "📷 …")
        scope.launch {
            var bitmap: android.graphics.Bitmap? = null
            try {
                bitmap = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { load() } }.getOrNull()
                if (bitmap == null) {
                    Toast.makeText(context, "Não consegui abrir a imagem", Toast.LENGTH_SHORT).show()
                } else {
                    val bmp = bitmap
                    val (jpeg, extracted) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val qrs = com.trevisolli.agendawidget.smart.PdfBillReader.decodePixQrCodes(bmp)
                        val ocr = runCatching { com.trevisolli.agendawidget.smart.ImageReader.ocr(bmp) }.getOrDefault("")
                        val bytes = com.trevisolli.agendawidget.smart.ImageReader.toJpeg(bmp)
                        bytes to com.trevisolli.agendawidget.smart.PdfBillReader.Extracted(ocr, qrs)
                    }
                    Assistant.handleImage(context, jpeg, extracted.text, caption, extracted.pixPayloads)
                }
            } catch (e: Exception) {
                com.trevisolli.agendawidget.smart.FailLog.add(context, "Foto na conversa", e)
                Toast.makeText(context, "Erro ao ler imagem: ${e.message?.take(80)}", Toast.LENGTH_SHORT).show()
            } finally {
                bitmap?.let { if (!it.isRecycled) it.recycle() }
                messages = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatStore.all(context) }
                busy = false
                onChanged()
            }
        }
    }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val shareIntent = Intent(context, com.trevisolli.agendawidget.ConfirmActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(shareIntent)
        }
    }

    // Foto em resolução cheia (a miniatura do TakePicturePreview é pequena demais para ler letra de mão).
    val photoFile = remember {
        java.io.File(java.io.File(context.cacheDir, "photos").apply { mkdirs() }, "foto.jpg")
    }
    val photoUri = remember {
        androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", photoFile)
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) {
            sendPhoto {
                try {
                    com.trevisolli.agendawidget.smart.ImageReader.loadBitmap(context, photoUri)
                } finally {
                    photoFile.delete()
                }
            }
        } else {
            photoFile.delete()
        }
    }
    fun launchCamera() {
        runCatching { takePicture.launch(photoUri) }.onFailure {
            Toast.makeText(context, "Não consegui abrir a câmera.", Toast.LENGTH_SHORT).show()
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera()
        else Toast.makeText(context, "Permita a câmera para tirar fotos na conversa.", Toast.LENGTH_SHORT).show()
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) sendPhoto { com.trevisolli.agendawidget.smart.ImageReader.loadBitmap(context, uri) }
    }

    fun listen() {
        if (busy) return
        if (VoiceActivity.available(context)) {
            recorderScreen.launch(Intent(context, VoiceActivity::class.java))
        } else {
            systemListen()
        }
    }

    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val prompt = if (granted) "Segure o microfone novamente para gravar." else "Permita o microfone para gravar áudio."
        Toast.makeText(context, prompt, Toast.LENGTH_SHORT).show()
    }

    fun beginRecording() {
        if (busy || inlineRecorder != null) return
        if (!Assistant.canHear(context)) {
            systemListen()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphone.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val audio = VoiceRecorder(context, Settings(context).aiProvider == AiProvider.OPENAI)
        try {
            audio.start()
            recordedSeconds = 0
            inlineRecorder = audio
        } catch (_: Exception) {
            audio.cancel()
            Toast.makeText(context, "Não consegui iniciar a gravação.", Toast.LENGTH_SHORT).show()
        }
    }

    fun sendRecording() {
        val recorder = inlineRecorder ?: return
        inlineRecorder = null
        val audio = recorder.stop()
        if (audio == null) {
            Toast.makeText(context, "Áudio muito curto. Segure enquanto fala.", Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        messages = messages + ChatMessage(fromUser = true, text = "🎤 Transcrevendo…")
        scope.launch {
            try {
                Assistant.handleAudio(context, audio, recorder.mime)
            } finally {
                messages = ChatStore.all(context)
                busy = false
                onChanged()
            }
        }
    }

    LaunchedEffect(inlineRecorder) {
        if (inlineRecorder == null) return@LaunchedEffect
        while (recordedSeconds < 60) {
            delay(1000)
            recordedSeconds++
        }
        sendRecording()
    }

    LaunchedEffect(Unit) { if (autoVoice) listen() }
    LaunchedEffect(messages.size, busy) {
        val count = messages.size + if (busy) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Bubble(
                            ChatMessage(
                                fromUser = false,
                                text = "Oi! Me diga o que anotar e eu coloco na agenda ou no Todoist. Pode escrever, segurar o 🎤 " +
                                    "ou usar uma das dicas aqui embaixo.",
                            ),
                            onUndo = null,
                        )
                    }
                }
            }
            items(messages, key = { it.id }) { m ->
                Bubble(
                    m,
                    onUndo = if (!m.fromUser && m.undo.isNotEmpty() && !m.undone) {
                        {
                            scope.launch {
                                Assistant.undo(context, m)
                                messages = ChatStore.all(context)
                                onChanged()
                            }
                        }
                    } else {
                        null
                    },
                    onAction = { a ->
                        if (a.kind == com.trevisolli.agendawidget.smart.QuickAction.DELETE) {
                            // Apaga aqui mesmo: some o botão e aparece a mensagem com "Desfazer".
                            scope.launch {
                                val err = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    com.trevisolli.agendawidget.smart.QuickActions.deleteNow(context, a)
                                        .also { if (it == null) ChatStore.dropAction(context, m.id, a) }
                                }
                                if (err != null) android.widget.Toast.makeText(context, "Não consegui apagar: $err", android.widget.Toast.LENGTH_LONG).show()
                                messages = ChatStore.all(context)
                                onChanged()
                            }
                        } else {
                            com.trevisolli.agendawidget.smart.QuickActions.launch(context, a)
                        }
                    },
                )
            }
            if (busy) item { Bubble(ChatMessage(fromUser = false, text = "…"), onUndo = null) }
        }

        // Dicas sempre à mão. Para a área de transferência, checa só primaryClipDescription (não dispara o aviso
        // "Consigliere colou da sua área de transferência" no Android 12+; só lê o texto se a pessoa tocar no botão!).
        val sysClipboard = remember { context.getSystemService(ClipboardManager::class.java) }
        // Guarda QUAL texto foi usado (pela hora da cópia), não um "já dispensei": com um booleano
        // fixo o atalho sumia para sempre depois do primeiro uso.
        var usedClipAt by remember { mutableStateOf(0L) }
        val hasClipboardText = remember(messages.size, resumeTick, usedClipAt) {
            runCatching {
                val desc = sysClipboard?.primaryClipDescription
                desc != null &&
                    (desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) &&
                    (desc.timestamp == 0L || desc.timestamp != usedClipAt)
            }.getOrDefault(false)
        }
        val tips = remember(messages.size) {
            val items = AgendaRepository.load(context).items
            val zone = ZoneId.systemDefault()
            val today = java.time.LocalDate.now(zone)
            val firstTask = items.firstOrNull {
                it.taskId != null && (it.overdue || Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() == today)
            }
            listOfNotNull(firstTask?.let { "Terminei ${it.title}" }) + EXAMPLES
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            if (hasClipboardText) {
                item {
                    Text(
                        "📋 Usar texto copiado",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(enabled = !busy) {
                                val pasted = runCatching {
                                    sysClipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                }.getOrNull()
                                usedClipAt = runCatching { sysClipboard?.primaryClipDescription?.timestamp }.getOrNull() ?: 0L
                                if (pasted.isNullOrBlank()) {
                                    Toast.makeText(context, "Não há texto na área de transferência", Toast.LENGTH_SHORT).show()
                                } else {
                                    send(pasted.take(2_500))
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            items(tips) { tip ->
                Text(
                    tip,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable(enabled = !busy) { send(tip) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        if (inlineRecorder != null) {
            Text(
                "Gravando %d:%02d · ↑ Conversar · ← Cancelar".format(recordedSeconds / 60, recordedSeconds % 60),
                modifier = Modifier.padding(start = 12.dp, top = 6.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            // 📷 Foto: lista escrita à mão, print, convite… (o texto digitado vira a legenda).
            Box {
                IconButton(onClick = { photoMenu = true }, enabled = !busy && inlineRecorder == null) { Text("➕", style = MaterialTheme.typography.titleLarge) }
                androidx.compose.material3.DropdownMenu(expanded = photoMenu, onDismissRequest = { photoMenu = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("📷 Tirar foto") }, onClick = {
                        photoMenu = false
                        // ZXing declara CAMERA no manifesto final: sem pedir antes, ACTION_IMAGE_CAPTURE lança SecurityException.
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            launchCamera()
                        } else {
                            cameraPermission.launch(Manifest.permission.CAMERA)
                        }
                    })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("🎙️ Gravar conversa ou reunião") }, onClick = {
                        photoMenu = false
                        context.startActivity(Intent(context, com.trevisolli.agendawidget.MeetingActivity::class.java))
                    })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("🧹 Limpar conversa") }, onClick = {
                        photoMenu = false
                        ChatStore.clear(context)
                        messages = emptyList()
                    })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("🖼️ Escolher da galeria") }, onClick = {
                        photoMenu = false
                        runCatching {
                            pickPhoto.launch(
                                androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        }.onFailure { Toast.makeText(context, "Não consegui abrir a galeria.", Toast.LENGTH_SHORT).show() }
                    })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("📄 Ler boleto ou PDF") }, onClick = {
                        photoMenu = false
                        runCatching { pickPdf.launch(arrayOf("application/pdf")) }
                            .onFailure { Toast.makeText(context, "Não consegui abrir o seletor de arquivos.", Toast.LENGTH_SHORT).show() }
                    })
                }
            }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                readOnly = inlineRecorder != null,
                placeholder = { Text("Fale com o Consigliere…") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send(input) }),
            )
            Spacer(Modifier.width(6.dp))
            if (input.isBlank()) {
                ChatMicrophone(
                    enabled = !busy, recording = inlineRecorder != null,
                    onStart = ::beginRecording, onRelease = ::sendRecording,
                    onCancel = ::cancelRecording, onTap = ::listen,
                    onConversation = {
                        if (!busy) recorderScreen.launch(VoiceActivity.conversationIntent(context))
                    },
                )
            } else {
                IconButton(onClick = { send(input) }, enabled = !busy) {
                    Icon(Icons.Filled.Send, contentDescription = "Enviar", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, onUndo: (() -> Unit)?, onAction: ((com.trevisolli.agendawidget.smart.QuickAction) -> Unit)? = null) {
    val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!m.fromUser) {
            // O mascote "fala" as respostas.
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(com.trevisolli.agendawidget.R.drawable.mascot),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Column(horizontalAlignment = if (m.fromUser) Alignment.End else Alignment.Start) {
            Box(
                Modifier
                    .widthIn(max = 290.dp)
                    .clip(
                        if (m.fromUser) {
                            RoundedCornerShape(22.dp, 6.dp, 22.dp, 22.dp)
                        } else {
                            RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp)
                        },
                    )
                    .background(if (m.fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    m.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (m.fromUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (m.actions.isNotEmpty()) {
                val ctx = LocalContext.current
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.actions.forEach { a ->
                        androidx.compose.material3.FilledTonalButton(onClick = { onAction?.invoke(a) ?: com.trevisolli.agendawidget.smart.QuickActions.launch(ctx, a) }) {
                            Text(a.label)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Instant.ofEpochMilli(m.time).atZone(ZoneId.systemDefault()).format(hhmm) + if (m.undone) " · desfeito" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onUndo != null) TextButton(onClick = onUndo) { Text("Desfazer") }
                if (!m.fromUser) {
                    val ctx = LocalContext.current
                    TextButton(onClick = { com.trevisolli.agendawidget.Support.report(ctx, m.text) }) {
                        Text("⚑", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
