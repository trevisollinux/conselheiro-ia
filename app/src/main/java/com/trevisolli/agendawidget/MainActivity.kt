package com.trevisolli.agendawidget

import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.res.painterResource
import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import com.trevisolli.agendawidget.ui.isDarkTheme
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import com.trevisolli.agendawidget.data.CalendarWriter
import com.trevisolli.agendawidget.data.Range
import com.trevisolli.agendawidget.data.WidgetTheme
import com.trevisolli.agendawidget.data.AppTheme
import com.trevisolli.agendawidget.data.ArtStyle
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.widget.Backgrounds
import com.trevisolli.agendawidget.widget.LandscapeArt
import com.trevisolli.agendawidget.ui.ConsigliereTheme
import com.trevisolli.agendawidget.ui.AgendaTab
import com.trevisolli.agendawidget.ui.ChatPanel
import com.trevisolli.agendawidget.ui.TodayTab
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.trevisolli.agendawidget.smart.Briefing
import com.trevisolli.agendawidget.widget.LandscapeRenderer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.AgendaRepository
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.data.TodoistSource
import java.time.LocalDate
import com.trevisolli.agendawidget.data.CalendarSource
import com.trevisolli.agendawidget.data.Format
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.smart.AiClient
import com.trevisolli.agendawidget.smart.AiProvider
import com.trevisolli.agendawidget.smart.AiThinking
import com.trevisolli.agendawidget.ui.settings.AiModelPicker
import com.trevisolli.agendawidget.smart.NotificationWatcher
import com.trevisolli.agendawidget.smart.SuggestionStore
import com.trevisolli.agendawidget.widget.AgendaWidget
import com.trevisolli.agendawidget.widget.RefreshWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    /** Incrementa a cada onResume para recarregar estado vindo de fora (sugestões, permissões). */
    private var resumeCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15 desenha atrás da barra de status; o Scaffold cuida dos espaços.
        val dark = isDarkTheme(Settings(this).appTheme, (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
        enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        RefreshWorker.schedule(this)
        Briefing.scheduleAll(this)
        com.trevisolli.agendawidget.smart.Places.register(this)
        setContent {
            ConsigliereTheme {
                Surface(modifier = Modifier.fillMaxSize()) { AppRoot() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // O Android às vezes derruba o leitor de notificações: ao abrir o app, pede para religar.
        com.trevisolli.agendawidget.smart.NotificationWatcher.rebind(this)
        resumeCount++
    }

    @OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
    @Composable
    private fun AppRoot() {
        val settings = remember { Settings(this) }
        var onboarded by remember { mutableStateOf(settings.onboarded) }
        if (!onboarded) {
            com.trevisolli.agendawidget.ui.Onboarding(onDone = {
                settings.onboarded = true
                onboarded = true
                RefreshWorker.runNow(this)
            })
            return
        }
        val scope = rememberCoroutineScope()
        val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
        var snapshot by remember { mutableStateOf(AgendaRepository.load(this)) }
        var busy by remember { mutableStateOf(false) }
        var calendarGranted by remember { mutableStateOf(CalendarSource.hasPermission(this)) }
        var token by remember { mutableStateOf(settings.todoistToken) }

        var useAi by remember { mutableStateOf(settings.useAi) }
        var provider by remember { mutableStateOf(settings.aiProvider) }
        var aiKey by remember { mutableStateOf(settings.aiKey) }
        var aiModel by remember { mutableStateOf(settings.aiModel) }
        var aiLight by remember { mutableStateOf(settings.aiLightModel) }
        var aiThinking by remember { mutableStateOf(settings.aiThinking) }
        var aiModels by remember(provider, aiKey) { mutableStateOf(emptyList<String>()) }
        var aiModelStatus by remember(provider, aiKey) { mutableStateOf<String?>(null) }
        var aiTesting by remember { mutableStateOf(false) }
        var speakWidgetReplies by remember { mutableStateOf(settings.speakWidgetReplies) }

        var notifDisclosure by remember { mutableStateOf(false) }
        var showNotifLog by remember { mutableStateOf(false) }
        var aiTest by remember { mutableStateOf<String?>(null) }
        // Muda quando a IA é salva: as seções de voz releem a chave e o provedor na hora.
        var aiVersion by remember { mutableIntStateOf(0) }

        var detect by remember { mutableStateOf(settings.detectNotifications) }
        var groups by remember { mutableStateOf(settings.notifGroups) }
        var notionToken by remember { mutableStateOf(settings.notionToken) }
        var suggestionsVersion by remember { mutableStateOf(0) }
        val suggestions by produceState(emptyList<com.trevisolli.agendawidget.smart.Suggestion>(), resumeCount, snapshot, suggestionsVersion) {
            value = withContext(Dispatchers.IO) { SuggestionStore.all(this@MainActivity) }
        }
        val parcels by produceState(emptyList<com.trevisolli.agendawidget.smart.Parcels.Parcel>(), resumeCount, snapshot, suggestionsVersion) {
            value = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.Parcels.all(this@MainActivity) }
        }
        val birthdays by produceState(emptyList<com.trevisolli.agendawidget.smart.Birthdays.Person>(), resumeCount) {
            value = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.Birthdays.on(this@MainActivity) }
        }
        val bills by produceState(emptyList<com.trevisolli.agendawidget.smart.Bills.Bill>(), resumeCount, snapshot, suggestionsVersion) {
            value = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.Bills.all(this@MainActivity) }
        }
        val waitingAudio by produceState(0, resumeCount, snapshot) {
            value = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.VoiceQueue.pending(this@MainActivity).size }
        }
        var placesVersion by remember { mutableStateOf(0) }
        val savedPlaces by produceState(emptyList<com.trevisolli.agendawidget.smart.Places.Place>(), resumeCount, placesVersion) {
            value = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.Places.places(this@MainActivity) }
        }
        val placeReminders by produceState(emptyList<com.trevisolli.agendawidget.smart.Places.Reminder>(), resumeCount, placesVersion) {
            value = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.Places.reminders(this@MainActivity) }
        }
        var fineOk by remember(resumeCount) { mutableStateOf(com.trevisolli.agendawidget.smart.Places.hasFine(this)) }
        val bgOk = remember(resumeCount, fineOk) { com.trevisolli.agendawidget.smart.Places.hasBackground(this) }
        var bgDisclosure by remember { mutableStateOf(false) }
        val finePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            fineOk = it
            com.trevisolli.agendawidget.smart.Places.register(this)
        }
        val bgPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            placesVersion++
            com.trevisolli.agendawidget.smart.Places.register(this)
        }
        var contactsOk by remember { mutableStateOf(com.trevisolli.agendawidget.smart.QuickActions.hasContacts(this)) }
        val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOk = it }
        val listenerOn = remember(resumeCount) { NotificationWatcher.isEnabled(this) }


        var theme by remember { mutableStateOf(settings.widgetTheme) }
        var scene by remember { mutableStateOf(settings.sceneChoice) }
        var artStyle by remember { mutableStateOf(settings.artStyle) }
        var rotate by remember { mutableStateOf(settings.rotateMinutes) }
        var cityInput by remember { mutableStateOf(settings.city) }
        var cityStatus by remember { mutableStateOf<String?>(WeatherSource.load(this)?.label) }
        var opacity by remember { mutableStateOf(settings.widgetOpacity) }
        var artSeed by remember { mutableStateOf(System.currentTimeMillis()) }
        var morningOn by remember { mutableStateOf(settings.briefMorningOn) }
        var morningHour by remember { mutableStateOf(settings.briefMorningHour) }
        var eveningOn by remember { mutableStateOf(settings.briefEveningOn) }
        var eveningHour by remember { mutableStateOf(settings.briefEveningHour) }
        var briefings by remember { mutableStateOf(Briefing.history(this)) }
        var briefBusy by remember { mutableStateOf(false) }
        var notifyBrief by remember { mutableStateOf(settings.briefNotify) }
        /** Tarefas concluídas nesta tela: continuam visíveis (riscadas) para poder desmarcar. */
        val doneNow = remember { mutableStateMapOf<String, AgendaItem>() }
        var toggling by remember { mutableStateOf<String?>(null) }

        var showQr by remember { mutableStateOf<Bitmap?>(null) }
        var detail by remember { mutableStateOf<AgendaItem?>(null) }
        var tab by remember { mutableStateOf(0) }
        var inSettings by remember { mutableStateOf(false) }
        var showAdvanced by remember { mutableStateOf(false) }
        BackHandler(enabled = inSettings) { inSettings = false }
        var userName by remember { mutableStateOf(settings.userName) }
        var range by remember { mutableStateOf(settings.widgetRange) }
        var shownRanges by remember { mutableStateOf(settings.visibleRanges) }
        var targetCal by remember { mutableStateOf(settings.targetCalendarId) }
        var canWriteCalendar by remember { mutableStateOf(CalendarWriter.canWrite(this)) }
        var backupMessage by remember { mutableStateOf<String?>(null) }

        var refreshJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

        fun refresh() {
            refreshJob?.cancel()
            busy = true
            refreshJob = scope.launch {
                try {
                    val s = AgendaRepository.refresh(this@MainActivity)
                    AgendaWidget.push(this@MainActivity, s)
                    snapshot = s
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.trevisolli.agendawidget.smart.FailLog.add(this@MainActivity, "Atualização", e)
                } finally {
                    busy = false
                }
            }
        }

        fun reloadFromSettings() {
            token = settings.todoistToken
            useAi = settings.useAi
            provider = settings.aiProvider
            aiKey = settings.aiKey
            aiModel = settings.aiModel
            aiLight = settings.aiLightModel
            aiThinking = settings.aiThinking
            detect = settings.detectNotifications
            groups = settings.notifGroups
            speakWidgetReplies = settings.speakWidgetReplies
            notionToken = settings.notionToken
            userName = settings.userName
            cityInput = settings.city
            aiVersion++
            com.trevisolli.agendawidget.smart.MailWorker.schedule(this@MainActivity)
        }

        val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            calendarGranted = granted
            if (granted) refresh()
        }
        val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            canWriteCalendar = granted
        }

        val scanQr = rememberLauncherForActivityResult(ScanContract()) { result ->
            val contents = result.contents ?: return@rememberLauncherForActivityResult
            if (settings.importPayload(contents)) {
                reloadFromSettings()
                backupMessage = "Configurações importadas."
                refresh()
            } else {
                backupMessage = "Esse QR não é do Consigliere."
            }
        }


        fun saveAiAndTest() {
            if (!useAi) {
                settings.useAi = false
                settings.summaryCacheKey = ""
                aiVersion++
                aiTest = null
                refresh()
                return
            }
            val selectedProvider = provider
            val key = aiKey.trim()
            if (key.isBlank()) {
                aiTest = "Cole a chave da API primeiro."
                return
            }
            val main = aiModel.trim()
            val light = aiLight.trim()
            val thinking = aiThinking
            aiTesting = true
            aiTest = "Testando ${selectedProvider.label}…"
            scope.launch {
                try {
                    val (effective, selectedLight) = withContext(Dispatchers.IO) {
                        val models = aiModels.ifEmpty {
                            runCatching { AiClient.availableModels(selectedProvider, key) }.getOrDefault(emptyList())
                        }
                        val request = main.ifBlank {
                            AiClient.recommendMain(selectedProvider, models) ?: selectedProvider.defaultModel
                        }
                        AiClient.clearPause()
                        AiClient.complete(
                            selectedProvider, key, request, "Responda em português.", "Diga apenas: funcionando",
                            fastTimeoutMs = 45_000, thinking = thinking,
                        )
                        (AiClient.redirects[selectedProvider to request] ?: request) to light.ifBlank {
                            AiClient.recommendLight(selectedProvider, models).orEmpty()
                        }
                    }
                    settings.aiProvider = selectedProvider
                    settings.aiKey = key
                    settings.aiModel = effective
                    settings.aiLightModel = selectedLight
                    settings.aiThinking = thinking
                    settings.useAi = true
                    settings.summaryCacheKey = ""
                    aiVersion++
                    aiTest = "✅ ${selectedProvider.label} respondeu. Principal: $effective · Leve: ${settings.lightModel}"
                    refresh()
                } catch (e: Exception) {
                    aiTest = "❌ ${AiClient.friendly(e).take(200)}"
                } finally {
                    aiTesting = false
                }
            }
        }

        LaunchedEffect(Unit) {
            if (calendarGranted) refresh()
            // Resumos e sugestões chegam como notificação.
            if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        LaunchedEffect(resumeCount) { briefings = Briefing.history(this@MainActivity) }

        fun briefNow(slot: Briefing.Slot) {
            if (briefBusy) return
            briefBusy = true
            scope.launch {
                try {
                    val text = Briefing.build(this@MainActivity, slot)
                    withContext(Dispatchers.IO) {
                        Briefing.save(this@MainActivity, Briefing.Entry(System.currentTimeMillis(), slot, text))
                    }
                    if (settings.briefNotify) Briefing.notify(this@MainActivity, slot, text)
                    briefings = withContext(Dispatchers.IO) { Briefing.history(this@MainActivity) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.trevisolli.agendawidget.smart.FailLog.add(this@MainActivity, "Briefing", e)
                    snackbar.showSnackbar("Não consegui gerar o resumo: ${e.message?.take(80)}")
                } finally {
                    briefBusy = false
                }
            }
        }

        fun toggleTask(item: AgendaItem, done: Boolean) {
            val id = item.taskId ?: return
            toggling = id
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        if (done) TodoistSource.close(settings.todoistToken, id) else TodoistSource.reopen(settings.todoistToken, id)
                    }.isSuccess
                }
                if (ok) {
                    if (done) {
                        doneNow[id] = item
                        settings.logCompletion(item.title)
                    } else {
                        doneNow.remove(id)
                    }
                }
                toggling = null
                refresh()
            }
        }

        fun moveItem(item: AgendaItem, to: java.time.LocalDate, undo: Boolean = false) {
            val from = com.trevisolli.agendawidget.data.Mover.dateOf(item)
            if (from == to) return
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { com.trevisolli.agendawidget.data.Mover.move(this@MainActivity, item, to) }
                }
                if (result.isFailure) {
                    snackbar.showSnackbar("Não deu para mover: ${result.exceptionOrNull()?.message?.take(80)}")
                    return@launch
                }
                val moved = com.trevisolli.agendawidget.data.Mover.shifted(item, to)
                snapshot = snapshot.copy(items = (snapshot.items - item + moved).sortedBy { it.startMillis })
                AgendaWidget.push(this@MainActivity, snapshot)
                refresh()
                if (undo) return@launch
                val label = to.format(java.time.format.DateTimeFormatter.ofPattern("EEE, dd/MM", java.util.Locale("pt", "BR")))
                val r = snackbar.showSnackbar("Movido para $label", actionLabel = "Desfazer", duration = androidx.compose.material3.SnackbarDuration.Long)
                if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    // Volta para o dia original (atrasada volta a ficar atrasada).
                    moveItem(moved, from, undo = true)
                }
            }
        }

        fun saveBriefSchedule() {
            settings.briefMorningOn = morningOn
            settings.briefMorningHour = morningHour
            settings.briefEveningOn = eveningOn
            settings.briefEveningHour = eveningHour
            Briefing.scheduleAll(this@MainActivity)
        }

        Scaffold(
            snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!inSettings) {
                                com.trevisolli.agendawidget.ui.AppLogo(32.dp)
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                if (inSettings) "Configurações" else "Consigliere",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    navigationIcon = {
                        if (inSettings) {
                            IconButton(onClick = { inSettings = false }) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = "Voltar")
                            }
                        }
                    },
                    actions = {
                        if (!inSettings) {
                            IconButton(onClick = {
                                // ↻ também troca a arte do widget.
                                settings.artFetchedAt = 0
                                settings.sceneNonce = settings.sceneNonce + 1
                                refresh()
                            }, enabled = !busy) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Atualizar")
                            }
                            IconButton(onClick = { inSettings = true }) {
                                Icon(Icons.Filled.Settings, contentDescription = "Configurações")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            bottomBar = {
                if (!inSettings) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                        NavigationBarItem(
                            selected = tab == 0, onClick = { tab = 0 },
                            icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Hoje") },
                        )
                        NavigationBarItem(
                            selected = tab == 1, onClick = { tab = 1 },
                            icon = { Icon(Icons.Filled.DateRange, contentDescription = null) }, label = { Text("Agenda") },
                        )
                        NavigationBarItem(
                            selected = tab == 2, onClick = { tab = 2 },
                            icon = { Icon(Icons.Filled.Face, contentDescription = null) }, label = { Text("Conversa") },
                        )
                    }
                }
            },
        ) { inner ->
            Box(Modifier.padding(inner).fillMaxSize()) {
                when {
                    inSettings -> Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
            GroupTitle("Essencial")
            Section("Você") {
                OutlinedTextField(
                    value = userName,
                    onValueChange = { userName = it },
                    label = { Text("Como devo te chamar?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(onClick = {
                    settings.userName = userName
                    refresh()
                }) { Text("Salvar") }
            }
            Section("Agenda do celular") {
                if (calendarGranted) {
                    Text("Conectada (todas as agendas visíveis, inclusive Google).")
                } else {
                    Button(onClick = { calendarPermission.launch(Manifest.permission.READ_CALENDAR) }) {
                        Text("Permitir acesso à agenda")
                    }
                }
                Text("Criar eventos pela conversa", style = MaterialTheme.typography.labelLarge)
                if (!canWriteCalendar) {
                    Text(
                        "Para eu criar eventos direto (\"dentista quinta 15h\"), libere a escrita na agenda.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = { writePermission.launch(Manifest.permission.WRITE_CALENDAR) }) {
                        Text("Permitir criar eventos")
                    }
                } else {
                    val calendars = remember(canWriteCalendar, resumeCount) { CalendarWriter.writableCalendars(this@MainActivity) }
                    val current = calendars.firstOrNull { it.id == targetCal } ?: calendars.firstOrNull()
                    Text("Novos eventos vão para:", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        calendars.forEach { c ->
                            FilterChip(
                                selected = current?.id == c.id,
                                onClick = {
                                    targetCal = c.id
                                    settings.targetCalendarId = c.id
                                },
                                label = { Text(c.name.ifBlank { c.account }, maxLines = 1) },
                            )
                        }
                    }
                }
            }
            Section("Todoist") {
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Token da API") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Pegue em app.todoist.com/app/settings/integrations/developer",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        settings.todoistToken = token
                        refresh()
                    }) { Text("Salvar") }
                    if (settings.todoistToken.isNotBlank()) {
                        OutlinedButton(onClick = {
                            token = ""
                            settings.todoistToken = ""
                            refresh()
                        }) { Text("Remover") }
                    }
                }
            }
            com.trevisolli.agendawidget.ui.settings.MailSettings(onChanged = { refresh() })

            Section("Inteligência") {
                Text(
                    "Usada no resumo do dia e para entender mensagens compartilhadas ou recebidas.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !useAi, onClick = { useAi = false }, label = { Text("Automático (sem IA)") })
                    FilterChip(selected = useAi, onClick = { useAi = true }, label = { Text("Minha IA") })
                }
                if (!useAi) {
                    Text(
                        "Regras no próprio celular: entende \"amanhã às 9h\", \"sexta 14:30\", \"dia 21/10\"… Grátis e privado.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiProvider.entries.forEach { p ->
                            FilterChip(selected = provider == p, enabled = !aiTesting, onClick = {
                                if (provider != p) {
                                    provider = p
                                    aiKey = settings.keyFor(p)
                                    aiModel = settings.modelFor(p)
                                    aiLight = settings.lightModelFor(p)
                                    aiThinking = settings.thinkingFor(p)
                                    aiTest = null
                                }
                            }, label = { Text(p.label) })
                        }
                    }
                    OutlinedTextField(
                        value = aiKey,
                        onValueChange = {
                            aiKey = it
                            aiTest = null
                        },
                        enabled = !aiTesting,
                        label = { Text("Chave da API (${provider.label})") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Onde pegar: ${provider.keyHint}", style = MaterialTheme.typography.bodySmall)
                    LaunchedEffect(provider, aiKey) {
                        val key = aiKey.trim()
                        val selectedProvider = provider
                        if (key.length >= 20) {
                            delay(500)
                            aiModelStatus = "Buscando modelos em ${selectedProvider.label}…"
                            try {
                                aiModels = withContext(Dispatchers.IO) { AiClient.availableModels(selectedProvider, key) }
                                aiModelStatus = if (aiModels.isEmpty()) "Nenhum modelo compatível na lista da chave." else null
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                aiModelStatus = "Não consegui listar os modelos. ${AiClient.friendly(e).take(100)}"
                            }
                        }
                    }
                    aiModelStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    val suggestedMain = AiClient.recommendMain(provider, aiModels)
                    val suggestedLight = AiClient.recommendLight(provider, aiModels)
                    AiModelPicker("Modelo principal (conversa, áudio e fotos)", aiModel, suggestedMain, aiModels) { aiModel = it }
                    AiModelPicker("Modelo leve (comandos, resumo e notificações)", aiLight, suggestedLight, aiModels) { aiLight = it }
                    val selectedModel = aiModel.ifBlank { suggestedMain ?: provider.defaultModel }
                    if (AiClient.supportsThinking(provider, selectedModel)) {
                        Text("Raciocínio do modelo principal", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AiThinking.entries.forEach { level ->
                                FilterChip(selected = aiThinking == level, onClick = { aiThinking = level },
                                    label = { Text(level.label) })
                            }
                        }
                    }
                    Text(
                        "Usa a sua chave; o uso é cobrado na sua conta da ${provider.label}.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    listOf("Principal" to settings.effectiveModel, "Leve" to settings.lightModel).distinctBy { it.second }.forEach { (nome, modelo) ->
                        val paused = AiClient.pausedUntil(modelo)
                        if (paused > 0) {
                            val hora = java.time.Instant.ofEpochMilli(paused).atZone(java.time.ZoneId.systemDefault())
                                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                            Text(
                                "⏸ $nome ($modelo): limite grátis atingido, pausado até $hora; enquanto isso, modo automático.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                Button(onClick = { saveAiAndTest() }, enabled = !aiTesting) { Text(if (useAi) "Salvar e testar" else "Salvar") }
                aiTest?.let { Text(it) }
            }
            GroupTitle("Personalizar")
            Section("Voz") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Falar as respostas do microfone do widget", modifier = Modifier.weight(1f))
                    Switch(checked = speakWidgetReplies, onCheckedChange = {
                        settings.speakWidgetReplies = it
                        speakWidgetReplies = it
                    })
                }
            }
            com.trevisolli.agendawidget.ui.settings.GeminiVoiceSettings(aiVersion + resumeCount)
            com.trevisolli.agendawidget.ui.settings.WakeVoiceSettings(aiVersion + resumeCount)
            Section("Tema do app") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTheme.entries.forEach { t ->
                        FilterChip(
                            selected = settings.appTheme == t,
                            onClick = {
                                settings.appTheme = t
                                // Widget acompanha o tema: redesenha já.
                                RefreshWorker.runNow(this@MainActivity)
                                recreate()
                            },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
            Section("Períodos da lista") {
                Text(
                    "Escolha os botões que aparecem no widget e na aba Agenda.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.trevisolli.agendawidget.data.Range.entries.forEach { r ->
                        FilterChip(
                            selected = r in shownRanges,
                            onClick = {
                                val next = if (r in shownRanges) shownRanges - r else (shownRanges + r).sortedBy { it.ordinal }
                                if (next.isNotEmpty()) {
                                    shownRanges = next
                                    settings.visibleRanges = next
                                    range = settings.widgetRange
                                    refresh()
                                }
                            },
                            label = { Text(r.label) },
                        )
                    }
                }
            }

            Section("Visual do widget") {
                Text("Fundo", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WidgetTheme.entries.forEach { t ->
                        FilterChip(
                            selected = theme == t,
                            onClick = {
                                theme = t
                                settings.widgetTheme = t
                                refresh()
                            },
                            label = { Text(t.label) },
                        )
                    }
                }
                if (theme == WidgetTheme.ART) {
                    Text("Estilo", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ArtStyle.entries.forEach { st ->
                            FilterChip(
                                selected = artStyle == st,
                                onClick = {
                                    artStyle = st
                                    settings.artStyle = st
                                    settings.artFetchedAt = 0
                                    refresh()
                                },
                                label = { Text(st.label) },
                            )
                        }
                    }
                    TextButton(onClick = {
                        settings.artFetchedAt = 0
                        refresh()
                    }) { Text("Trocar obra agora") }
                    Text(
                        "Destaques do Met Museum (Nova York), em domínio público." +
                            settings.artCaption.takeIf { it.isNotBlank() }?.let { "\nAgora: $it" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    settings.artError.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (theme == WidgetTheme.LANDSCAPE || theme == WidgetTheme.ART) {
                    Text("Trocar a cada", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30 to "30 min", 60 to "1 h", 180 to "3 h", 360 to "6 h", 1440 to "1 dia").forEach { (m, label) ->
                            FilterChip(
                                selected = rotate == m,
                                onClick = {
                                    rotate = m
                                    settings.rotateMinutes = m
                                    refresh()
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                if (theme == WidgetTheme.LANDSCAPE) {
                    Text("Cena", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = scene.isEmpty(),
                            onClick = {
                                scene = ""
                                settings.sceneChoice = ""
                                refresh()
                            },
                            label = { Text("Muda sozinha") },
                        )
                        LandscapeArt.Scene.entries.forEach { sc ->
                            FilterChip(
                                selected = scene == sc.name,
                                onClick = {
                                    scene = sc.name
                                    settings.sceneChoice = sc.name
                                    refresh()
                                },
                                label = { Text(sc.label) },
                            )
                        }
                    }
                }
                Text("Opacidade", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 85, 70, 55, 40).forEach { o ->
                        FilterChip(
                            selected = opacity == o,
                            onClick = {
                                opacity = o
                                settings.widgetOpacity = o
                                refresh()
                            },
                            label = { Text("$o%") },
                        )
                    }
                }
                Preview(snapshot, artSeed, theme, scene, opacity)
                if (theme == WidgetTheme.LANDSCAPE && scene.isEmpty()) {
                    TextButton(onClick = { artSeed = System.nanoTime() }) { Text("Ver outra paisagem") }
                }
            }
            Section("Tempo") {
                Text(
                    "A paisagem acompanha o tempo e o resumo avisa de chuva nos seus compromissos.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = cityInput,
                    onValueChange = { cityInput = it },
                    label = { Text("Sua cidade (ou use a localização)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    if (!granted) {
                        cityStatus = "Sem permissão de localização. Digite a cidade."
                        return@rememberLauncherForActivityResult
                    }
                    cityStatus = "Localizando…"
                    scope.launch {
                        cityStatus = try {
                            val place = WeatherSource.useDeviceLocation(this@MainActivity)
                            if (place == null) {
                                "Não consegui a localização agora. Ligue a localização ou digite a cidade."
                            } else {
                                withContext(Dispatchers.IO) { WeatherSource.refresh(this@MainActivity) }
                                cityInput = place
                                "📍 $place · " + (WeatherSource.load(this@MainActivity)?.label ?: "")
                            }
                        } catch (e: Exception) {
                            "Erro: ${e.message?.take(80)}"
                        }
                        refresh()
                    }
                }
                OutlinedButton(onClick = { locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) {
                    Text("📍 Usar minha localização")
                }
                Button(onClick = {
                    cityStatus = "Procurando…"
                    scope.launch {
                        cityStatus = try {
                            val found = withContext(Dispatchers.IO) {
                                WeatherSource.setCity(this@MainActivity, cityInput)?.also { WeatherSource.refresh(this@MainActivity) }
                            }
                            if (found == null) {
                                if (cityInput.isBlank()) "Tempo desligado." else "Cidade não encontrada."
                            } else {
                                cityInput = found
                                "✅ $found · " + (WeatherSource.load(this@MainActivity)?.label ?: "")
                            }
                        } catch (e: Exception) {
                            "Erro: ${e.message?.take(80)}"
                        }
                        refresh()
                    }
                }) { Text("Salvar cidade") }
                cityStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Section("Resumos automáticos") {
                Text(
                    "Plano do dia de manhã e balanço no fim do dia, no topo da aba Hoje.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Também avisar por notificação", modifier = Modifier.weight(1f))
                    Switch(checked = notifyBrief, onCheckedChange = {
                        notifyBrief = it
                        settings.briefNotify = it
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("☀️ Manhã", modifier = Modifier.weight(1f))
                    Switch(checked = morningOn, onCheckedChange = { morningOn = it; saveBriefSchedule() })
                }
                if (morningOn) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(6, 7, 8, 9, 10).forEach { h ->
                            FilterChip(selected = morningHour == h, onClick = { morningHour = h; saveBriefSchedule() }, label = { Text("${h}h") })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🌙 Fim do dia", modifier = Modifier.weight(1f))
                    Switch(checked = eveningOn, onCheckedChange = { eveningOn = it; saveBriefSchedule() })
                }
                if (eveningOn) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(16, 17, 18, 19, 20, 21).forEach { h ->
                            FilterChip(selected = eveningHour == h, onClick = { eveningHour = h; saveBriefSchedule() }, label = { Text("${h}h") })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { briefNow(Briefing.Slot.MORNING) }, enabled = !briefBusy) { Text("Testar manhã") }
                    OutlinedButton(onClick = { briefNow(Briefing.Slot.EVENING) }, enabled = !briefBusy) { Text("Testar fim do dia") }
                }
                if (briefBusy) Text("Escrevendo…")
                if (briefings.isNotEmpty()) {
                    Text("Últimos resumos", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm")
                    briefings.take(3).forEach { b ->
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(
                                "${b.slot.label} · ${Instant.ofEpochMilli(b.time).atZone(ZoneId.systemDefault()).format(fmt)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(b.text, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { showAdvanced = !showAdvanced }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Avançado", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Text(if (showAdvanced) "Ocultar ▲" else "Mostrar ▼", color = MaterialTheme.colorScheme.primary)
            }
            if (showAdvanced) {
            Section("Ler mensagens (WhatsApp, Gmail…)") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Detectar compromissos nas notificações", modifier = Modifier.weight(1f))
                    Switch(checked = detect, onCheckedChange = {
                        // Ligar exige o aviso de uso de dados antes (regra da Play Store).
                        if (it) {
                            notifDisclosure = true
                        } else {
                            detect = false
                            settings.detectNotifications = false
                        }
                    })
                }
                if (notifDisclosure) {
                    AlertDialog(
                        onDismissRequest = { notifDisclosure = false },
                        title = { Text("Ler suas notificações") },
                        text = {
                            Text(
                                "Para sugerir compromissos, o Consigliere lê o texto das notificações que chegam " +
                                    "(WhatsApp, Gmail, SMS…). A leitura acontece no celular. Se \"Minha IA\" estiver ligada, " +
                                    "trechos que parecem um compromisso ou pedido podem ser enviados ao provedor de IA que você " +
                                    "escolheu, com a sua chave. Nada é guardado em servidores nossos. Você pode desligar quando quiser.",
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                notifDisclosure = false
                                detect = true
                                settings.detectNotifications = true
                                if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text("Concordo") }
                        },
                        dismissButton = { TextButton(onClick = { notifDisclosure = false }) { Text("Agora não") } },
                    )
                }
                Text(
                    "Só o que parece compromisso seu vira sugestão 📌 para você confirmar.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (detect) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Incluir grupos do WhatsApp", modifier = Modifier.weight(1f))
                        Switch(checked = groups, onCheckedChange = {
                            groups = it
                            settings.notifGroups = it
                        })
                    }
                }
                if (detect && !listenerOn) {
                    Text("Falta liberar o acesso às notificações:", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = {
                        startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) { Text("Abrir acesso a notificações") }
                } else if (detect) {
                    Text("✅ Acesso liberado.")
                    Text(
                        "Só dá para ler o que vira notificação: conversa aberta na tela, conversa silenciada e mensagens que " +
                            "você mesmo envia não geram aviso. Se o celular economizar bateria demais, libere o app em Bateria.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (detect || com.trevisolli.agendawidget.smart.MailSource.configured(this@MainActivity)) {
                    TextButton(onClick = { showNotifLog = !showNotifLog }) {
                        Text(if (showNotifLog) "Ocultar últimas leituras" else "Ver últimas leituras")
                    }
                    if (showNotifLog) {
                        var log by remember { mutableStateOf(emptyList<com.trevisolli.agendawidget.smart.NotifLog.Entry>()) }
                        LaunchedEffect(Unit) {
                            while (true) {
                                log = withContext(Dispatchers.IO) { com.trevisolli.agendawidget.smart.NotifLog.all(this@MainActivity) }
                                delay(2000)
                            }
                        }
                        if (log.isEmpty()) Text("Nenhuma mensagem lida ainda.", style = MaterialTheme.typography.bodySmall)
                        val fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")
                        log.forEach { e ->
                            Column(Modifier.padding(vertical = 4.dp)) {
                                Text(
                                    java.time.Instant.ofEpochMilli(e.time).atZone(java.time.ZoneId.systemDefault()).format(fmt) + " · " + e.from,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(e.text, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                Text("→ ${e.result}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            Section("Contatos") {
                Text(
                    "Para \"avisa a Helena que…\" abrir direto a conversa dela no WhatsApp e \"liga pro dentista\" já discar. " +
                        "Os contatos são lidos só no celular; nada é enviado.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (contactsOk) {
                    Text("✅ Acesso liberado.")
                } else {
                    OutlinedButton(onClick = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Permitir acesso aos contatos") }
                }
            }

            com.trevisolli.agendawidget.ui.settings.MemorySettings(refreshKey = resumeCount)
            com.trevisolli.agendawidget.ui.settings.WeeklySettings(onReady = { msg -> scope.launch { snackbar.showSnackbar(msg) } })

            Section("Lugares") {
                Text(
                    "Lembretes ao chegar: \"quando eu chegar no mercado, me lembra da lista de compras\". " +
                        "Para ensinar um lugar, esteja nele e diga \"salva aqui como mercado\" (endereços completos funcionam direto).",
                    style = MaterialTheme.typography.bodySmall,
                )
                when {
                    !fineOk -> OutlinedButton(onClick = { finePermission.launch(Manifest.permission.ACCESS_FINE_LOCATION) }) {
                        Text("Permitir localização")
                    }
                    !bgOk -> OutlinedButton(onClick = { bgDisclosure = true }) { Text("Avisar com o app fechado") }
                    else -> Text("✅ Localização liberada, inclusive com o app fechado.")
                }
                savedPlaces.forEach { pl ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📍 ${pl.name}", modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            com.trevisolli.agendawidget.smart.Places.removePlace(this@MainActivity, pl.name)
                            placesVersion++
                        }) { Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                placeReminders.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⏰ ${r.place}: ${r.text}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            com.trevisolli.agendawidget.smart.Places.removeReminder(this@MainActivity, r.id)
                            placesVersion++
                        }) { Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (bgDisclosure) {
                    AlertDialog(
                        onDismissRequest = { bgDisclosure = false },
                        title = { Text("Localização com o app fechado") },
                        text = {
                            Text(
                                "Para avisar quando você chegar a um lugar salvo, o Consigliere usa sua localização mesmo com o app " +
                                    "fechado. Ela é usada só no celular, para checar os lugares dos seus lembretes, e não é enviada a " +
                                    "ninguém. Na próxima tela, escolha \"Permitir o tempo todo\".",
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                bgDisclosure = false
                                if (Build.VERSION.SDK_INT >= 29) bgPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            }) { Text("Continuar") }
                        },
                        dismissButton = { TextButton(onClick = { bgDisclosure = false }) { Text("Agora não") } },
                    )
                }
            }

            Section("Compartilhar com o Consigliere") {
                Text(
                    "Em qualquer app, toque em Compartilhar → Consigliere para virar evento ou tarefa. Vale para texto e print.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Section("Notion") {
                OutlinedTextField(
                    value = notionToken,
                    onValueChange = { notionToken = it },
                    label = { Text("Token da integração") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "1) notion.so/profile/integrations → Nova integração (interna) → copie o \"Internal Integration Secret\".\n" +
                        "2) Em cada página ou banco de notas que ele pode ler: ••• → Conexões → adicione a integração.\n" +
                        "A cada atualização ele olha as páginas editadas e sugere o que tiver data (ex.: \"Dentista 22/10 15h\").",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        settings.notionToken = notionToken
                        settings.notionLastScan = 0
                        refresh()
                    }) { Text("Salvar e ler agora") }
                    if (settings.notionToken.isNotBlank()) {
                        OutlinedButton(onClick = {
                            notionToken = ""
                            settings.notionToken = ""
                            refresh()
                        }) { Text("Remover") }
                    }
                }
            }
            Section("Levar para outro aparelho") {
                Text(
                    "Leve suas configurações por QR. Ele contém suas chaves: não mostre a ninguém.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        // Payload grande (várias chaves) pode estourar a capacidade do QR.
                        runCatching { showQr = qrBitmap(settings.exportPayload()) }.onFailure {
                            backupMessage = "Não consegui gerar o QR: há configurações demais para um código só."
                        }
                    }) { Text("Exportar (QR)") }
                    OutlinedButton(onClick = {
                        scanQr.launch(
                            ScanOptions()
                                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt("Aponte para o QR do Consigliere")
                                .setBeepEnabled(false)
                                .setOrientationLocked(false),
                        )
                    }) { Text("Importar") }
                }
                backupMessage?.let { Text(it) }
            }
            com.trevisolli.agendawidget.ui.settings.DiagnosticsSettings(refreshKey = resumeCount)
            com.trevisolli.agendawidget.ui.settings.BatterySettings()
            }
            com.trevisolli.agendawidget.ui.settings.AboutSettings()

                    }

                    tab == 0 -> TodayTab(
                        snapshot = snapshot,
                        briefings = briefings,
                        doneNow = doneNow.values.toList(),
                        toggling = toggling,
                        busy = busy,
                        briefBusy = briefBusy,
                        missingSetup = listOfNotNull(
                            "ler a agenda".takeIf { !calendarGranted },
                            "criar eventos".takeIf { !canWriteCalendar },
                            "Todoist".takeIf { settings.todoistToken.isBlank() },
                        ),
                        waitingAudio = waitingAudio,
                        bills = bills,
                        birthdays = birthdays,
                        parcels = parcels,
                        suggestions = suggestions,
                        onOpenSettings = { inSettings = true },
                        onRetryAudio = {
                            com.trevisolli.agendawidget.smart.VoiceQueue.schedule(this@MainActivity, now = true)
                            scope.launch { snackbar.showSnackbar("Tentando de novo…") }
                        },
                        onPrepareDay = {
                            briefNow(if (java.time.LocalTime.now().hour < 15) Briefing.Slot.MORNING else Briefing.Slot.EVENING)
                        },
                        onToggleTask = { item, done -> toggleTask(item, done) },
                        onOpenItem = { detail = it },
                        onListsChanged = { alsoRefresh ->
                            suggestionsVersion++
                            if (alsoRefresh) refresh()
                            else scope.launch {
                                runCatching { com.trevisolli.agendawidget.widget.FocusWidget.push(this@MainActivity, snapshot) }
                            }
                        },
                    )

                    tab == 1 -> AgendaTab(
                        snapshot = snapshot,
                        range = range,
                        onRange = {
                            range = it
                            settings.widgetRange = it
                            refresh()
                        },
                        doneNow = doneNow.values.toList(),
                        toggling = toggling,
                        onToggle = { item, done -> toggleTask(item, done) },
                        onMove = { item, to -> moveItem(item, to) },
                        ranges = shownRanges,
                        onOpen = { detail = it },
                    )

                    else -> ChatPanel(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                        onChanged = {
                            snapshot = AgendaRepository.load(this@MainActivity)
                            refresh()
                        },
                    )
                }
            }
        }

        detail?.let { item -> com.trevisolli.agendawidget.ui.ItemDetail(item, onDismiss = { detail = null }) }

        showQr?.let { bmp ->
            // Bloqueia captura de tela enquanto o QR com as chaves está visível.
            DisposableEffect(Unit) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                onDispose { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
            }
            AlertDialog(
                onDismissRequest = { showQr = null },
                confirmButton = { TextButton(onClick = { showQr = null }) { Text("Fechar") } },
                title = { Text("Leia no outro aparelho") },
                text = {
                    // O diálogo tem janela própria: sem este FLAG_SECURE o print pegaria o QR com as chaves.
                    val dialogView = androidx.compose.ui.platform.LocalView.current
                    DisposableEffect(dialogView) {
                        val w = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                        onDispose { w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
                    }
                    Box(Modifier.fillMaxWidth().background(Color.White).padding(8.dp), contentAlignment = Alignment.Center) {
                        Image(bmp.asImageBitmap(), contentDescription = "QR de configuração", modifier = Modifier.size(260.dp))
                    }
                },
            )
        }
    }

    private fun qrBitmap(text: String, size: Int = 640): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val pixels = IntArray(size * size) { i ->
            if (matrix[i % size, i / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    @Composable
    private fun Banner(seed: Long, opacity: Float) {
        val art = remember(seed, opacity) {
            LandscapeRenderer.render(1080, 380, seed + 1, java.time.LocalTime.now().hour, opacity, 48f)
        }
        Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(20.dp))) {
            Image(art.bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.CenterStart).padding(start = 20.dp)) {
                Text(
                    "Consigliere",
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (art.dark) Color(0xFFFFF8EC) else Color(0xFF1C2A24),
                )
                Text(
                    "🍃 ${art.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (art.dark) Color(0xFFE8EEF2) else Color(0xFF3D4E47),
                )
            }
        }
    }

    @Composable
    private fun GroupTitle(text: String) = com.trevisolli.agendawidget.ui.settings.SettingsGroupTitle(text)

    @Composable
    private fun Section(title: String, content: @Composable () -> Unit) =
        com.trevisolli.agendawidget.ui.settings.SettingsSection(title, content)

    /** Amostra compacta do widget com o fundo escolhido. */
    @Composable
    private fun Preview(snapshot: Snapshot, seed: Long, theme: WidgetTheme, scene: String, opacity: Int) {
        val art = remember(seed, theme, scene, opacity, snapshot.updatedAt) {
            Backgrounds.render(this, 900, 560, java.time.LocalTime.now().hour, 0f, seed)
        }
        val primary = if (art.dark) Color.White else Color(0xFF1C2A24)
        val secondary = if (art.dark) Color(0xFFD6DEE5) else Color(0xFF3D4E47)
        val accent = if (art.dark) Color(0xFFFFE0A3) else Color(0xFF2E6B45)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF8E9A93))) {
            Image(
                art.bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (java.time.LocalTime.now().hour < 12) "Bom dia" else "Boa tarde",
                    color = primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge,
                )
                if (snapshot.summary.isNotBlank()) {
                    Text(snapshot.summary, color = accent, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                snapshot.items.take(3).forEach { item ->
                    Column {
                        Text(item.title, color = primary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(Format.shortSubtitle(item), color = secondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}
