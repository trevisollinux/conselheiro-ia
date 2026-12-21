package com.trevisolli.agendawidget.ui.settings

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanOptions
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.data.AppTheme
import com.trevisolli.agendawidget.data.CalendarWriter
import com.trevisolli.agendawidget.data.Format
import com.trevisolli.agendawidget.data.Range
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.data.WidgetTheme
import com.trevisolli.agendawidget.smart.AiClient
import com.trevisolli.agendawidget.smart.AiProvider
import com.trevisolli.agendawidget.smart.AiThinking
import com.trevisolli.agendawidget.smart.Briefing
import com.trevisolli.agendawidget.smart.MailSource
import com.trevisolli.agendawidget.smart.NotifLog
import com.trevisolli.agendawidget.smart.QuickActions
import com.trevisolli.agendawidget.widget.Backgrounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class SettingsCategory(val title: String, val iconRes: Int) {
    APPEARANCE("Aparência & Widget", R.drawable.ic_palette),
    CONNECTIONS("Conexões", R.drawable.ic_link),
    AI_VOICE("IA, Voz & Resumos", R.drawable.ic_sparkle),
    SYSTEM("Sistema", R.drawable.ic_sliders),
}

/** Configurações v4.1: Hub limpo com 4 categorias em vez de 19 seções soltas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    category: SettingsCategory?,
    onSelectCategory: (SettingsCategory?) -> Unit,
    settings: Settings,
    snapshot: Snapshot,
    resumeCount: Int,
    userName: String,
    onUserNameChange: (String) -> Unit,
    calendarGranted: Boolean,
    canWriteCalendar: Boolean,
    targetCal: Long,
    onTargetCalChange: (Long) -> Unit,
    onRequestCalendarRead: () -> Unit,
    onRequestCalendarWrite: () -> Unit,
    token: String,
    onTokenChange: (String) -> Unit,
    useAi: Boolean,
    onUseAiChange: (Boolean) -> Unit,
    provider: AiProvider,
    onProviderChange: (AiProvider) -> Unit,
    aiKey: String,
    onAiKeyChange: (String) -> Unit,
    aiModel: String,
    onAiModelChange: (String) -> Unit,
    aiLight: String,
    onAiLightChange: (String) -> Unit,
    aiThinking: AiThinking,
    onAiThinkingChange: (AiThinking) -> Unit,
    aiTesting: Boolean,
    aiTest: String?,
    onAiTestClear: () -> Unit,
    onSaveAiAndTest: (List<String>) -> Unit,
    aiVersion: Int,
    speakWidgetReplies: Boolean,
    onSpeakWidgetRepliesChange: (Boolean) -> Unit,
    detect: Boolean,
    onDetectChange: (Boolean) -> Unit,
    groups: Boolean,
    onGroupsChange: (Boolean) -> Unit,
    listenerOn: Boolean,
    notificationPermission: ManagedActivityResultLauncher<String, Boolean>,
    contactsOk: Boolean,
    onRequestContacts: () -> Unit,
    widgetTheme: WidgetTheme,
    onWidgetThemeChange: (WidgetTheme) -> Unit,
    widgetFollowsApp: Boolean,
    onWidgetFollowsAppChange: (Boolean) -> Unit,
    opacity: Int,
    onOpacityChange: (Int) -> Unit,
    shownRanges: List<Range>,
    onShownRangesChange: (List<Range>) -> Unit,
    onAppThemeChange: (AppTheme) -> Unit,
    cityInput: String,
    onCityInputChange: (String) -> Unit,
    cityStatus: String?,
    onCityStatusChange: (String?) -> Unit,
    morningOn: Boolean,
    onMorningOnChange: (Boolean) -> Unit,
    morningHour: Int,
    onMorningHourChange: (Int) -> Unit,
    eveningOn: Boolean,
    onEveningOnChange: (Boolean) -> Unit,
    eveningHour: Int,
    onEveningHourChange: (Int) -> Unit,
    notifyBrief: Boolean,
    onNotifyBriefChange: (Boolean) -> Unit,
    briefings: List<Briefing.Entry>,
    briefBusy: Boolean,
    onBriefNow: (Briefing.Slot) -> Unit,
    onExportQr: () -> Unit,
    onImportQr: (ScanOptions) -> Unit,
    backupMessage: String?,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var notifDisclosure by remember { mutableStateOf(false) }
    var showNotifLog by remember { mutableStateOf(false) }
    var aiModels by remember(provider, aiKey) { mutableStateOf(emptyList<String>()) }
    var aiModelStatus by remember(provider, aiKey) { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (category) {
            null -> {
                // Card compacto "Você"
                SettingsSection("Você") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = userName,
                            onValueChange = onUserNameChange,
                            label = { Text("Como devo te chamar?") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = {
                            settings.userName = userName
                            onRefresh()
                        }) { Text("Salvar") }
                    }
                }

                // 4 categorias limpas
                val connectionsSummary = buildList {
                    if (calendarGranted) add("Agenda")
                    if (settings.todoistToken.isNotBlank()) add("Todoist")
                    if (MailSource.configured(context)) add("E-mail")
                    if (detect) add("Notificações")
                }.ifEmpty { listOf("Nenhuma fonte ativa") }.joinToString(" · ")

                val aiSummary = if (useAi) "${provider.label} · ${settings.effectiveModel}" else "Modo automático (sem IA)"
                val appearanceSummary = settings.appTheme.label + if (widgetFollowsApp) " · Widget sincronizado" else " · Widget ${widgetTheme.label}"

                CategoryRowCard(
                    category = SettingsCategory.APPEARANCE,
                    subtitle = appearanceSummary,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = { onSelectCategory(SettingsCategory.APPEARANCE) },
                )
                CategoryRowCard(
                    category = SettingsCategory.CONNECTIONS,
                    subtitle = connectionsSummary,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = { onSelectCategory(SettingsCategory.CONNECTIONS) },
                )
                CategoryRowCard(
                    category = SettingsCategory.AI_VOICE,
                    subtitle = aiSummary,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconTint = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = { onSelectCategory(SettingsCategory.AI_VOICE) },
                )
                CategoryRowCard(
                    category = SettingsCategory.SYSTEM,
                    subtitle = "Backup por QR, uso da IA, bateria e sobre",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = { onSelectCategory(SettingsCategory.SYSTEM) },
                )
            }

            SettingsCategory.APPEARANCE -> {
                SettingsSection("Tema do app", R.drawable.ic_palette) {
                    Hint("Aplica as cores e o tom de papel escolhidos em todo o app.")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppTheme.entries.forEach { t ->
                            FilterChip(
                                selected = settings.appTheme == t,
                                onClick = { onAppThemeChange(t) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(themeSwatch(t))
                                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                                    )
                                },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }

                SettingsSection("Widget na tela inicial") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Widget acompanha o tema do app", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Hint("Mantém o fundo do widget sempre combinando com o app.")
                        }
                        Switch(checked = widgetFollowsApp, onCheckedChange = onWidgetFollowsAppChange)
                    }
                    if (!widgetFollowsApp) {
                        Text("Fundo do widget", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WidgetTheme.entries.forEach { t ->
                                FilterChip(
                                    selected = widgetTheme == t,
                                    onClick = { onWidgetThemeChange(t) },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    }
                    Text("Opacidade", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(100, 85, 70, 55, 40).forEach { o ->
                            FilterChip(
                                selected = opacity == o,
                                onClick = { onOpacityChange(o) },
                                label = { Text("$o%") },
                            )
                        }
                    }
                    WidgetPreview(snapshot, widgetTheme, widgetFollowsApp, opacity)
                }

                SettingsSection("Períodos do widget") {
                    Hint("Escolha os períodos exibidos nos botões do widget.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Range.entries.forEach { r ->
                            FilterChip(
                                selected = r in shownRanges,
                                onClick = {
                                    val next = if (r in shownRanges) shownRanges - r else (shownRanges + r).sortedBy { it.ordinal }
                                    if (next.isNotEmpty()) onShownRangesChange(next)
                                },
                                label = { Text(r.label) },
                            )
                        }
                    }
                }
            }

            SettingsCategory.CONNECTIONS -> {
                SettingsSection("Agenda do celular", R.drawable.ic_calendar) {
                    if (calendarGranted) {
                        Text("Conectada (todas as agendas visíveis, inclusive Google).")
                    } else {
                        Button(onClick = onRequestCalendarRead) { Text("Permitir acesso à agenda") }
                    }
                    Text("Criar eventos pela conversa", style = MaterialTheme.typography.labelLarge)
                    if (!canWriteCalendar) {
                        Hint("Para criar eventos direto (\"dentista quinta 15h\"), libere a escrita na agenda.")
                        OutlinedButton(onClick = onRequestCalendarWrite) { Text("Permitir criar eventos") }
                    } else {
                        val calendars = remember(canWriteCalendar, resumeCount) { CalendarWriter.writableCalendars(context) }
                        val current = calendars.firstOrNull { it.id == targetCal } ?: calendars.firstOrNull()
                        Hint("Novos eventos vão para:")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            calendars.forEach { c ->
                                FilterChip(
                                    selected = current?.id == c.id,
                                    onClick = { onTargetCalChange(c.id) },
                                    label = { Text(c.name.ifBlank { c.account }, maxLines = 1) },
                                )
                            }
                        }
                    }
                }

                SettingsSection("Todoist") {
                    OutlinedTextField(
                        value = token,
                        onValueChange = onTokenChange,
                        label = { Text("Token da API") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Hint("Pegue em app.todoist.com/app/settings/integrations/developer")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            settings.todoistToken = token
                            onRefresh()
                        }) { Text("Salvar") }
                        if (settings.todoistToken.isNotBlank()) {
                            OutlinedButton(onClick = {
                                onTokenChange("")
                                settings.todoistToken = ""
                                onRefresh()
                            }) { Text("Remover") }
                        }
                    }
                }

                MailSettings(onChanged = onRefresh)

                SettingsSection("Ler notificações (WhatsApp, Gmail…)") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Detectar compromissos nas notificações", modifier = Modifier.weight(1f))
                        Switch(checked = detect, onCheckedChange = {
                            if (it) {
                                notifDisclosure = true
                            } else {
                                onDetectChange(false)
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
                                    onDetectChange(true)
                                    settings.detectNotifications = true
                                    if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }) { Text("Concordo") }
                            },
                            dismissButton = { TextButton(onClick = { notifDisclosure = false }) { Text("Agora não") } },
                        )
                    }
                    Hint("Só o que parece compromisso seu vira sugestão para você confirmar.")
                    if (detect) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Incluir grupos do WhatsApp", modifier = Modifier.weight(1f))
                            Switch(checked = groups, onCheckedChange = {
                                onGroupsChange(it)
                                settings.notifGroups = it
                            })
                        }
                    }
                    if (detect && !listenerOn) {
                        Text("Falta liberar o acesso às notificações:", color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }) { Text("Abrir acesso a notificações") }
                    } else if (detect) {
                        Text("Acesso liberado.", color = MaterialTheme.colorScheme.primary)
                        Hint(
                            "Só dá para ler o que vira notificação: conversa aberta, conversa silenciada e mensagens enviadas " +
                                "por você não geram aviso.",
                        )
                    }
                    if (detect || MailSource.configured(context)) {
                        TextButton(onClick = { showNotifLog = !showNotifLog }) {
                            Text(if (showNotifLog) "Ocultar últimas leituras" else "Ver últimas leituras")
                        }
                        if (showNotifLog) {
                            var log by remember { mutableStateOf(emptyList<NotifLog.Entry>()) }
                            LaunchedEffect(Unit) {
                                while (true) {
                                    log = withContext(Dispatchers.IO) { NotifLog.all(context) }
                                    delay(2000)
                                }
                            }
                            if (log.isEmpty()) Hint("Nenhuma mensagem lida ainda.")
                            val fmt = DateTimeFormatter.ofPattern("dd/MM HH:mm")
                            log.forEach { e ->
                                Column(Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault()).format(fmt) + " · " + e.from,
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

                SettingsSection("Contatos") {
                    Hint(
                        "Para \"avisa a Helena que…\" abrir direto a conversa dela no WhatsApp e \"liga pro dentista\" já discar. " +
                            "Os contatos são lidos só no celular; nada é enviado.",
                    )
                    if (contactsOk) {
                        Text("Acesso liberado.", color = MaterialTheme.colorScheme.primary)
                    } else {
                        OutlinedButton(onClick = onRequestContacts) { Text("Permitir acesso aos contatos") }
                    }
                }

                SettingsSection("Tempo") {
                    Hint("O resumo do dia avisa de chuva nos seus compromissos.")
                    OutlinedTextField(
                        value = cityInput,
                        onValueChange = onCityInputChange,
                        label = { Text("Sua cidade (ou use a localização)") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        if (!granted) {
                            onCityStatusChange("Sem permissão de localização. Digite a cidade.")
                            return@rememberLauncherForActivityResult
                        }
                        onCityStatusChange("Localizando…")
                        scope.launch {
                            val next = try {
                                val place = WeatherSource.useDeviceLocation(context)
                                if (place == null) {
                                    "Não consegui a localização agora. Ligue a localização ou digite a cidade."
                                } else {
                                    withContext(Dispatchers.IO) { WeatherSource.refresh(context) }
                                    onCityInputChange(place)
                                    "$place · " + (WeatherSource.load(context)?.label ?: "")
                                }
                            } catch (e: Exception) {
                                "Erro: ${e.message?.take(80)}"
                            }
                            onCityStatusChange(next)
                            onRefresh()
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) {
                            Text("Usar localização")
                        }
                        Button(onClick = {
                            onCityStatusChange("Procurando…")
                            scope.launch {
                                val next = try {
                                    val found = withContext(Dispatchers.IO) {
                                        WeatherSource.setCity(context, cityInput)?.also { WeatherSource.refresh(context) }
                                    }
                                    if (found == null) {
                                        if (cityInput.isBlank()) "Tempo desligado." else "Cidade não encontrada."
                                    } else {
                                        onCityInputChange(found)
                                        "$found · " + (WeatherSource.load(context)?.label ?: "")
                                    }
                                } catch (e: Exception) {
                                    "Erro: ${e.message?.take(80)}"
                                }
                                onCityStatusChange(next)
                                onRefresh()
                            }
                        }) { Text("Salvar cidade") }
                    }
                    cityStatus?.let { Hint(it) }
                }
            }

            SettingsCategory.AI_VOICE -> {
                SettingsSection("Inteligência", R.drawable.ic_sparkle) {
                    Hint("Usada no resumo do dia e para entender mensagens compartilhadas ou recebidas.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !useAi, onClick = { onUseAiChange(false) }, label = { Text("Automático (sem IA)") })
                        FilterChip(selected = useAi, onClick = { onUseAiChange(true) }, label = { Text("Minha IA") })
                    }
                    if (!useAi) {
                        Hint("Regras no próprio celular: entende \"amanhã às 9h\", \"sexta 14:30\", \"dia 21/10\"… Grátis e privado.")
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AiProvider.entries.forEach { p ->
                                FilterChip(
                                    selected = provider == p,
                                    enabled = !aiTesting,
                                    onClick = {
                                        if (provider != p) {
                                            onProviderChange(p)
                                            onAiKeyChange(settings.keyFor(p))
                                            onAiModelChange(settings.modelFor(p))
                                            onAiLightChange(settings.lightModelFor(p))
                                            onAiThinkingChange(settings.thinkingFor(p))
                                            onAiTestClear()
                                        }
                                    },
                                    label = { Text(p.label) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = aiKey,
                            onValueChange = {
                                onAiKeyChange(it)
                                onAiTestClear()
                            },
                            enabled = !aiTesting,
                            label = { Text("Chave da API (${provider.label})") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Hint("Onde pegar: ${provider.keyHint}")
                        LaunchedEffect(provider, aiKey) {
                            val key = aiKey.trim()
                            val selectedProvider = provider
                            if (key.length >= 20) {
                                delay(500)
                                aiModelStatus = "Buscando modelos em ${selectedProvider.label}…"
                                try {
                                    aiModels = withContext(Dispatchers.IO) { AiClient.availableModels(selectedProvider, key) }
                                    aiModelStatus = if (aiModels.isEmpty()) "Nenhum modelo compatível na lista da chave." else null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    aiModelStatus = "Não consegui listar os modelos. ${AiClient.friendly(e).take(100)}"
                                }
                            }
                        }
                        aiModelStatus?.let { Hint(it) }
                        val suggestedMain = AiClient.recommendMain(provider, aiModels)
                        val suggestedLight = AiClient.recommendLight(provider, aiModels)
                        AiModelPicker("Modelo principal (conversa, áudio e fotos)", aiModel, suggestedMain, aiModels, onAiModelChange)
                        AiModelPicker("Modelo leve (comandos, resumo e notificações)", aiLight, suggestedLight, aiModels, onAiLightChange)
                        val selectedModel = aiModel.ifBlank { suggestedMain ?: provider.defaultModel }
                        if (AiClient.supportsThinking(provider, selectedModel)) {
                            Text("Raciocínio do modelo principal", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AiThinking.entries.forEach { level ->
                                    FilterChip(
                                        selected = aiThinking == level,
                                        onClick = { onAiThinkingChange(level) },
                                        label = { Text(level.label) },
                                    )
                                }
                            }
                        }
                        Hint("Usa a sua chave; o uso é cobrado na sua conta da ${provider.label}.")
                        listOf("Principal" to settings.effectiveModel, "Leve" to settings.lightModel).distinctBy { it.second }.forEach { (nome, modelo) ->
                            val paused = AiClient.pausedUntil(modelo)
                            if (paused > 0) {
                                val hora = Instant.ofEpochMilli(paused).atZone(ZoneId.systemDefault())
                                    .format(DateTimeFormatter.ofPattern("HH:mm"))
                                Text(
                                    "$nome ($modelo): limite atingido, pausado até $hora; enquanto isso, modo automático.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                    Button(onClick = { onSaveAiAndTest(aiModels) }, enabled = !aiTesting) {
                        Text(if (useAi) "Salvar e testar" else "Salvar")
                    }
                    aiTest?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }

                // Voz unificada em um único card
                SettingsSection("Voz", R.drawable.ic_mic) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Falar respostas do microfone do widget", modifier = Modifier.weight(1f))
                        Switch(checked = speakWidgetReplies, onCheckedChange = {
                            settings.speakWidgetReplies = it
                            onSpeakWidgetRepliesChange(it)
                        })
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    GeminiVoiceSettings(aiVersion = aiVersion + resumeCount, embedded = true)
                }

                SettingsSection("Resumos automáticos", R.drawable.ic_alarm) {
                    Hint("Plano do dia de manhã e balanço no fim do dia, no topo da aba Hoje.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Também avisar por notificação", modifier = Modifier.weight(1f))
                        Switch(checked = notifyBrief, onCheckedChange = {
                            onNotifyBriefChange(it)
                            settings.briefNotify = it
                        })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Manhã", modifier = Modifier.weight(1f))
                        Switch(checked = morningOn, onCheckedChange = onMorningOnChange)
                    }
                    if (morningOn) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(6, 7, 8, 9, 10).forEach { h ->
                                FilterChip(selected = morningHour == h, onClick = { onMorningHourChange(h) }, label = { Text("${h}h") })
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Fim do dia", modifier = Modifier.weight(1f))
                        Switch(checked = eveningOn, onCheckedChange = onEveningOnChange)
                    }
                    if (eveningOn) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(16, 17, 18, 19, 20, 21).forEach { h ->
                                FilterChip(selected = eveningHour == h, onClick = { onEveningHourChange(h) }, label = { Text("${h}h") })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onBriefNow(Briefing.Slot.MORNING) }, enabled = !briefBusy) { Text("Testar manhã") }
                        OutlinedButton(onClick = { onBriefNow(Briefing.Slot.EVENING) }, enabled = !briefBusy) { Text("Testar fim do dia") }
                    }
                    if (briefBusy) Hint("Escrevendo…")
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

                MemorySettings(refreshKey = resumeCount)
            }

            SettingsCategory.SYSTEM -> {
                SettingsSection("Levar para outro aparelho") {
                    Hint("Leve suas configurações por QR. Ele contém suas chaves: não mostre a ninguém.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onExportQr) { Text("Exportar (QR)") }
                        OutlinedButton(onClick = {
                            onImportQr(
                                ScanOptions()
                                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                    .setPrompt("Aponte para o QR do Consigliere")
                                    .setBeepEnabled(false)
                                    .setOrientationLocked(false),
                            )
                        }) { Text("Importar") }
                    }
                    backupMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }

                DiagnosticsSettings(refreshKey = resumeCount)
                BatterySettings()
                AboutSettings()
            }
        }
        Spacer(Modifier.size(12.dp))
    }
}

@Composable
private fun CategoryRowCard(
    category: SettingsCategory,
    subtitle: String,
    containerColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(containerColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(category.iconRes),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(category.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Icon(
                Icons.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun themeSwatch(t: AppTheme): Color = when (t) {
    AppTheme.SYSTEM -> Color(0xFF8A7A70)
    AppTheme.LIGHT -> Color(0xFF8A2B3D)
    AppTheme.DARK -> Color(0xFF1D181C)
    AppTheme.MINT -> Color(0xFF246144)
    AppTheme.NOTEBOOK -> Color(0xFF2B4666)
}

@Composable
private fun WidgetPreview(snapshot: Snapshot, theme: WidgetTheme, followsApp: Boolean, opacity: Int) {
    val context = LocalContext.current
    val art = remember(theme, followsApp, opacity, snapshot.updatedAt) {
        Backgrounds.render(context, 900, 560, 0f)
    }
    val primary = if (art.dark) Color.White else Color(0xFF1C2A24)
    val secondary = if (art.dark) Color(0xFFD6DEE5) else Color(0xFF3D4E47)
    val accent = if (art.dark) Color(0xFFFFE0A3) else Color(0xFF2E6B45)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF8E9A93))) {
        Image(
            art.bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (LocalTime.now().hour < 12) "Bom dia" else "Boa tarde",
                color = primary,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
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
