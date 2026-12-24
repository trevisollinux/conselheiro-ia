package com.trevisolli.agendawidget

import android.Manifest
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.AgendaRepository
import com.trevisolli.agendawidget.data.CalendarSource
import com.trevisolli.agendawidget.data.CalendarWriter
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.TodoistSource
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.smart.AiClient
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.Birthdays
import com.trevisolli.agendawidget.smart.Briefing
import com.trevisolli.agendawidget.smart.BulletAlarm
import com.trevisolli.agendawidget.smart.BulletJournal
import com.trevisolli.agendawidget.smart.FailLog
import com.trevisolli.agendawidget.smart.MailWorker
import com.trevisolli.agendawidget.smart.NotificationWatcher
import com.trevisolli.agendawidget.smart.Parcels
import com.trevisolli.agendawidget.smart.QuickActions
import com.trevisolli.agendawidget.smart.Suggestion
import com.trevisolli.agendawidget.smart.SuggestionStore
import com.trevisolli.agendawidget.smart.VoiceQueue
import com.trevisolli.agendawidget.ui.AppLogo
import com.trevisolli.agendawidget.ui.BulletEntryDetailSheet
import com.trevisolli.agendawidget.ui.ChatPanel
import com.trevisolli.agendawidget.ui.ConsigliereTheme
import com.trevisolli.agendawidget.ui.ItemDetail
import com.trevisolli.agendawidget.ui.JournalTab
import com.trevisolli.agendawidget.ui.Onboarding
import com.trevisolli.agendawidget.ui.QuickCaptureSheet
import com.trevisolli.agendawidget.ui.TodayTab
import com.trevisolli.agendawidget.ui.isDarkTheme
import com.trevisolli.agendawidget.ui.settings.SettingsCategory
import com.trevisolli.agendawidget.ui.settings.SettingsScreen
import com.trevisolli.agendawidget.widget.AgendaWidget
import com.trevisolli.agendawidget.widget.RefreshWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    /** Incrementa a cada onResume para recarregar estado vindo de fora (sugestões, permissões). */
    private var resumeCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = isDarkTheme(
            Settings(this).appTheme,
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
        )
        enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        RefreshWorker.schedule(this)
        Briefing.scheduleAll(this)
        BulletAlarm.rescheduleAll(this)
        setContent {
            ConsigliereTheme {
                Surface(modifier = Modifier.fillMaxSize()) { AppRoot() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        NotificationWatcher.rebind(this)
        resumeCount++
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun AppRoot() {
        val settings = remember { Settings(this) }
        var onboarded by remember { mutableStateOf(settings.onboarded) }
        if (!onboarded) {
            Onboarding(onDone = {
                settings.onboarded = true
                onboarded = true
                RefreshWorker.runNow(this)
            })
            return
        }

        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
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
        var aiTesting by remember { mutableStateOf(false) }
        var aiTest by remember { mutableStateOf<String?>(null) }
        var aiVersion by remember { mutableIntStateOf(0) }
        var speakWidgetReplies by remember { mutableStateOf(settings.speakWidgetReplies) }

        var detect by remember { mutableStateOf(settings.detectNotifications) }
        var groups by remember { mutableStateOf(settings.notifGroups) }
        var suggestionsVersion by remember { mutableIntStateOf(0) }
        var bulletVersion by remember { mutableIntStateOf(0) }

        val bulletEntries by produceState(emptyList<BulletJournal.Entry>(), resumeCount, bulletVersion) {
            value = withContext(Dispatchers.IO) { BulletJournal.all(this@MainActivity) }
        }
        val suggestions by produceState(emptyList<Suggestion>(), resumeCount, snapshot, suggestionsVersion) {
            value = withContext(Dispatchers.IO) { SuggestionStore.all(this@MainActivity) }
        }
        val parcels by produceState(emptyList<Parcels.Parcel>(), resumeCount, snapshot, suggestionsVersion) {
            value = withContext(Dispatchers.IO) { Parcels.all(this@MainActivity) }
        }
        val birthdays by produceState(emptyList<Birthdays.Person>(), resumeCount) {
            value = withContext(Dispatchers.IO) { Birthdays.on(this@MainActivity) }
        }
        val bills by produceState(emptyList<Bills.Bill>(), resumeCount, snapshot, suggestionsVersion) {
            value = withContext(Dispatchers.IO) { Bills.all(this@MainActivity) }
        }
        val waitingAudio by produceState(0, resumeCount, snapshot) {
            value = withContext(Dispatchers.IO) { VoiceQueue.pending(this@MainActivity).size }
        }

        var contactsOk by remember { mutableStateOf(QuickActions.hasContacts(this)) }
        val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOk = it }
        val listenerOn = remember(resumeCount) { NotificationWatcher.isEnabled(this) }

        var widgetTheme by remember { mutableStateOf(settings.widgetTheme) }
        var widgetFollowsApp by remember { mutableStateOf(settings.widgetFollowsAppTheme) }
        var opacity by remember { mutableStateOf(settings.widgetOpacity) }
        var cityInput by remember { mutableStateOf(settings.city) }
        var cityStatus by remember { mutableStateOf<String?>(WeatherSource.load(this)?.label) }
        var morningOn by remember { mutableStateOf(settings.briefMorningOn) }
        var morningHour by remember { mutableStateOf(settings.briefMorningHour) }
        var eveningOn by remember { mutableStateOf(settings.briefEveningOn) }
        var eveningHour by remember { mutableStateOf(settings.briefEveningHour) }
        var briefings by remember { mutableStateOf(Briefing.history(this)) }
        var briefBusy by remember { mutableStateOf(false) }
        var notifyBrief by remember { mutableStateOf(settings.briefNotify) }

        val doneNow = remember { mutableStateMapOf<String, AgendaItem>() }
        var toggling by remember { mutableStateOf<String?>(null) }

        var showQr by remember { mutableStateOf<Bitmap?>(null) }
        var detail by remember { mutableStateOf<AgendaItem?>(null) }
        var tab by remember { mutableIntStateOf(0) }
        var inSettings by remember { mutableStateOf(false) }
        var settingsCategory by remember { mutableStateOf<SettingsCategory?>(null) }
        var showQuickCapture by remember { mutableStateOf(false) }
        var editingBullet by remember { mutableStateOf<BulletJournal.Entry?>(null) }

        BackHandler(enabled = inSettings) {
            if (settingsCategory != null) settingsCategory = null
            else inSettings = false
        }

        var userName by remember { mutableStateOf(settings.userName) }
        var shownRanges by remember { mutableStateOf(settings.visibleRanges) }
        var targetCal by remember { mutableStateOf(settings.targetCalendarId) }
        var canWriteCalendar by remember { mutableStateOf(CalendarWriter.canWrite(this)) }
        var backupMessage by remember { mutableStateOf<String?>(null) }
        var refreshJob by remember { mutableStateOf<Job?>(null) }

        fun showUndoSnackbar(message: String, actionLabel: String, onAction: () -> Unit) {
            scope.launch {
                val res = snackbar.showSnackbar(
                    message = message,
                    actionLabel = actionLabel,
                    duration = SnackbarDuration.Short,
                )
                if (res == SnackbarResult.ActionPerformed) onAction()
            }
        }

        fun refresh() {
            refreshJob?.cancel()
            busy = true
            refreshJob = scope.launch {
                try {
                    val s = AgendaRepository.refresh(this@MainActivity)
                    AgendaWidget.push(this@MainActivity, s)
                    snapshot = s
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    FailLog.add(this@MainActivity, "Atualização", e)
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
            userName = settings.userName
            cityInput = settings.city
            widgetTheme = settings.widgetTheme
            widgetFollowsApp = settings.widgetFollowsAppTheme
            aiVersion++
            MailWorker.schedule(this@MainActivity)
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

        fun saveAiAndTest(knownModels: List<String>) {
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
                        val models = knownModels.ifEmpty {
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
                    aiTest = "${selectedProvider.label} respondeu. Principal: $effective · Leve: ${settings.lightModel}"
                    refresh()
                } catch (e: Exception) {
                    aiTest = "Erro: ${AiClient.friendly(e).take(200)}"
                } finally {
                    aiTesting = false
                }
            }
        }

        LaunchedEffect(Unit) {
            if (calendarGranted) refresh()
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
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    FailLog.add(this@MainActivity, "Briefing", e)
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

        fun saveBriefSchedule() {
            settings.briefMorningOn = morningOn
            settings.briefMorningHour = morningHour
            settings.briefEveningOn = eveningOn
            settings.briefEveningHour = eveningHour
            Briefing.scheduleAll(this@MainActivity)
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!inSettings) {
                                AppLogo(30.dp)
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                text = when {
                                    !inSettings -> "Consigliere"
                                    settingsCategory != null -> settingsCategory!!.title
                                    else -> "Configurações"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    navigationIcon = {
                        if (inSettings) {
                            IconButton(onClick = {
                                if (settingsCategory != null) settingsCategory = null
                                else inSettings = false
                            }) {
                                Icon(Icons.Rounded.ArrowBack, contentDescription = "Voltar")
                            }
                        }
                    },
                    actions = {
                        if (!inSettings) {
                            IconButton(onClick = { refresh() }, enabled = !busy) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Atualizar")
                            }
                            IconButton(onClick = {
                                settingsCategory = null
                                inSettings = true
                            }) {
                                Icon(Icons.Rounded.Settings, contentDescription = "Configurações")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            floatingActionButton = {
                if (!inSettings && (tab == 0 || tab == 1)) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SmallFloatingActionButton(
                            onClick = { startActivity(VoiceActivity.conversationIntent(this@MainActivity)) },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_mic),
                                contentDescription = "Conversar por voz",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        FloatingActionButton(
                            onClick = { showQuickCapture = true },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Anotar no caderno")
                        }
                    }
                }
            },
            bottomBar = {
                if (!inSettings) {
                    Column {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            tonalElevation = 0.dp,
                        ) {
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                                label = { Text("Hoje") },
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                icon = {
                                    Icon(
                                        painterResource(R.drawable.ic_journal),
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                    )
                                },
                                label = { Text("Caderno") },
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = { tab = 2 },
                                icon = {
                                    Icon(
                                        painterResource(R.drawable.ic_chat),
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                    )
                                },
                                label = { Text("Conversa") },
                            )
                        }
                    }
                }
            },
        ) { inner ->
            Box(Modifier.padding(inner).fillMaxSize()) {
                when {
                    inSettings -> SettingsScreen(
                        category = settingsCategory,
                        onSelectCategory = { settingsCategory = it },
                        settings = settings,
                        snapshot = snapshot,
                        resumeCount = resumeCount,
                        userName = userName,
                        onUserNameChange = { userName = it },
                        calendarGranted = calendarGranted,
                        canWriteCalendar = canWriteCalendar,
                        targetCal = targetCal,
                        onTargetCalChange = {
                            targetCal = it
                            settings.targetCalendarId = it
                        },
                        onRequestCalendarRead = { calendarPermission.launch(Manifest.permission.READ_CALENDAR) },
                        onRequestCalendarWrite = { writePermission.launch(Manifest.permission.WRITE_CALENDAR) },
                        token = token,
                        onTokenChange = { token = it },
                        useAi = useAi,
                        onUseAiChange = { useAi = it },
                        provider = provider,
                        onProviderChange = { provider = it },
                        aiKey = aiKey,
                        onAiKeyChange = { aiKey = it },
                        aiModel = aiModel,
                        onAiModelChange = { aiModel = it },
                        aiLight = aiLight,
                        onAiLightChange = { aiLight = it },
                        aiThinking = aiThinking,
                        onAiThinkingChange = { aiThinking = it },
                        aiTesting = aiTesting,
                        aiTest = aiTest,
                        onAiTestClear = { aiTest = null },
                        onSaveAiAndTest = { models -> saveAiAndTest(models) },
                        aiVersion = aiVersion,
                        speakWidgetReplies = speakWidgetReplies,
                        onSpeakWidgetRepliesChange = { speakWidgetReplies = it },
                        detect = detect,
                        onDetectChange = { detect = it },
                        groups = groups,
                        onGroupsChange = { groups = it },
                        listenerOn = listenerOn,
                        notificationPermission = notificationPermission,
                        contactsOk = contactsOk,
                        onRequestContacts = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) },
                        widgetTheme = widgetTheme,
                        onWidgetThemeChange = {
                            widgetTheme = it
                            settings.widgetTheme = it
                            refresh()
                        },
                        widgetFollowsApp = widgetFollowsApp,
                        onWidgetFollowsAppChange = {
                            widgetFollowsApp = it
                            settings.widgetFollowsAppTheme = it
                            refresh()
                        },
                        opacity = opacity,
                        onOpacityChange = {
                            opacity = it
                            settings.widgetOpacity = it
                            refresh()
                        },
                        shownRanges = shownRanges,
                        onShownRangesChange = {
                            shownRanges = it
                            settings.visibleRanges = it
                            refresh()
                        },
                        onAppThemeChange = { t ->
                            settings.appTheme = t
                            RefreshWorker.runNow(this@MainActivity)
                            recreate()
                        },
                        cityInput = cityInput,
                        onCityInputChange = { cityInput = it },
                        cityStatus = cityStatus,
                        onCityStatusChange = { cityStatus = it },
                        morningOn = morningOn,
                        onMorningOnChange = {
                            morningOn = it
                            saveBriefSchedule()
                        },
                        morningHour = morningHour,
                        onMorningHourChange = {
                            morningHour = it
                            saveBriefSchedule()
                        },
                        eveningOn = eveningOn,
                        onEveningOnChange = {
                            eveningOn = it
                            saveBriefSchedule()
                        },
                        eveningHour = eveningHour,
                        onEveningHourChange = {
                            eveningHour = it
                            saveBriefSchedule()
                        },
                        notifyBrief = notifyBrief,
                        onNotifyBriefChange = { notifyBrief = it },
                        briefings = briefings,
                        briefBusy = briefBusy,
                        onBriefNow = { slot -> briefNow(slot) },
                        onExportQr = {
                            runCatching { showQr = qrBitmap(settings.exportPayload()) }.onFailure {
                                backupMessage = "Não consegui gerar o QR: há configurações demais para um código só."
                            }
                        },
                        onImportQr = { opts -> scanQr.launch(opts) },
                        backupMessage = backupMessage,
                        onRefresh = { refresh() },
                    )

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
                        bulletToday = bulletEntries.filter { it.date == LocalDate.now() },
                        overdueBulletCount = bulletEntries.count {
                            it.symbol == BulletJournal.BulletSymbol.TASK && it.date != null && it.date.isBefore(LocalDate.now())
                        },
                        onOpenSettings = {
                            settingsCategory = null
                            inSettings = true
                        },
                        onRetryAudio = {
                            VoiceQueue.schedule(this@MainActivity, now = true)
                            scope.launch { snackbar.showSnackbar("Tentando de novo…") }
                        },
                        onPrepareDay = {
                            briefNow(if (LocalTime.now().hour < 15) Briefing.Slot.MORNING else Briefing.Slot.EVENING)
                        },
                        onToggleTask = { item, done -> toggleTask(item, done) },
                        onOpenItem = { detail = it },
                        onEditEntry = { editingBullet = it },
                        onOpenCapture = { showQuickCapture = true },
                        onListsChanged = { alsoRefresh ->
                            suggestionsVersion++
                            if (alsoRefresh) refresh()
                        },
                        onBulletChanged = { bulletVersion++ },
                        onOpenJournal = { tab = 1 },
                        onUndoMessage = { msg, action, onAction -> showUndoSnackbar(msg, action, onAction) },
                    )

                    tab == 1 -> JournalTab(
                        snapshot = snapshot,
                        entries = bulletEntries,
                        doneNow = doneNow.values.toList(),
                        toggling = toggling,
                        onToggleTask = { item, done -> toggleTask(item, done) },
                        onOpenItem = { detail = it },
                        onEditEntry = { editingBullet = it },
                        onOpenCapture = { showQuickCapture = true },
                        onBulletChanged = { bulletVersion++ },
                        onUndoMessage = { msg, action, onAction -> showUndoSnackbar(msg, action, onAction) },
                    )

                    else -> ChatPanel(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                        onChanged = {
                            bulletVersion++
                            snapshot = AgendaRepository.load(this@MainActivity)
                            refresh()
                        },
                    )
                }
            }
        }

        if (showQuickCapture) {
            QuickCaptureSheet(
                onDismiss = { showQuickCapture = false },
                onSaved = { entry ->
                    showQuickCapture = false
                    bulletVersion++
                    val hhmm = DateTimeFormatter.ofPattern("HH:mm")
                    val msg = buildString {
                        append("Anotado no caderno")
                        entry.reminderTime?.let { append(" · aviso ").append(it.format(hhmm)) }
                    }
                    showUndoSnackbar(msg, "Desfazer") {
                        BulletJournal.remove(this@MainActivity, entry.id)
                        bulletVersion++
                    }
                },
            )
        }

        editingBullet?.let { entry ->
            BulletEntryDetailSheet(
                entry = entry,
                onDismiss = { editingBullet = null },
                onUpdated = {
                    editingBullet = null
                    bulletVersion++
                    scope.launch { snackbar.showSnackbar("Alterações salvas") }
                },
                onMigrated = { original, created, destLabel ->
                    editingBullet = null
                    bulletVersion++
                    showUndoSnackbar("Migrado para $destLabel", "Desfazer") {
                        BulletJournal.undoMigrate(this@MainActivity, original, created.id)
                        bulletVersion++
                    }
                },
                onDeleted = { deleted ->
                    editingBullet = null
                    bulletVersion++
                    showUndoSnackbar("Item excluído", "Desfazer") {
                        BulletJournal.restore(this@MainActivity, deleted)
                        bulletVersion++
                    }
                },
            )
        }

        detail?.let { item -> ItemDetail(item, onDismiss = { detail = null }) }

        showQr?.let { bmp ->
            DisposableEffect(Unit) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            }
            AlertDialog(
                onDismissRequest = { showQr = null },
                confirmButton = { TextButton(onClick = { showQr = null }) { Text("Fechar") } },
                title = { Text("Leia no outro aparelho") },
                text = {
                    val dialogView = LocalView.current
                    DisposableEffect(dialogView) {
                        val w = (dialogView.parent as? DialogWindowProvider)?.window
                        w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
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
}
