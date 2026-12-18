package com.trevisolli.agendawidget.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.smart.AiProvider
import com.trevisolli.agendawidget.smart.WakeModel
import com.trevisolli.agendawidget.smart.WakeVoiceService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WakeVoiceSettings(aiVersion: Int = 0) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val status by WakeVoiceService.status.collectAsState()
    val timing by WakeVoiceService.timing.collectAsState()
    val activation by WakeVoiceService.activationTime.collectAsState()
    val microphoneStatus by WakeVoiceService.microphoneStatus.collectAsState()
    // [aiVersion] muda ao salvar a IA (ou voltar à tela): o botão libera sem precisar sair das Configurações.
    val settings = remember(aiVersion) { Settings(context) }
    val geminiReady = remember(aiVersion) {
        settings.useAi && settings.aiProvider == AiProvider.GEMINI && settings.aiKey.isNotBlank()
    }
    val active = WakeVoiceService.active(status)
    var live by remember(aiVersion) { mutableStateOf(settings.geminiLiveVoice) }
    var word by remember(aiVersion) { mutableStateOf(settings.wakeWord) }
    var installed by remember { mutableStateOf(WakeModel.installed(context)) }
    var preparing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun enable() {
        preparing = true
        message = null
        scope.launch {
            try {
                if (!installed) {
                    runInterruptible(Dispatchers.IO) { WakeModel.install(context.applicationContext) }
                    installed = true
                }
                // Depois da permissão, dá ao Android um turno para reativar a janela.
                kotlinx.coroutines.yield()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    WakeVoiceService.start(context)
                } else {
                    message = "Modelo pronto. Volte a esta tela e toque em Ativar."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Não consegui iniciar a escuta"
            } finally {
                preparing = false
            }
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (WakeVoiceService.hasMicrophone(context)) enable() else message = "Permita o microfone para ativar."
    }

    SettingsSection("Ativação por voz") {
        Text(
            "Diga “${word.label}” com a tela ligada ou apagada. Depois do bip, faça a pergunta.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Palavra de ativação", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.trevisolli.agendawidget.smart.WakeWord.entries.forEach { option ->
                FilterChip(
                    selected = word == option,
                    // Trocar a palavra recria o reconhecedor: só com a escuta desligada.
                    enabled = !active && !preparing,
                    onClick = {
                        settings.wakeWord = option
                        word = option
                    },
                    label = { Text(option.label) },
                )
            }
        }
        Text(word.hint, style = MaterialTheme.typography.bodySmall)
        if (active) Hint("Para trocar a palavra, desative a escuta primeiro.")
        Text(
            "A palavra é detectada no aparelho. Depois da ativação, a pergunta vai ao Gemini. " +
                "O microfone fica ativo até você desligar pela notificação ou pelo app e usa bateria.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Com o celular bloqueado, o Consigliere responde perguntas gerais. Desbloqueie para acessar dados pessoais ou executar ações.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Modo rápido com Gemini Live", modifier = Modifier.weight(1f))
            Switch(checked = live, enabled = geminiReady, onCheckedChange = {
                settings.geminiLiveVoice = it
                live = it
            })
        }
        Text(
            "O modo rápido envia o áudio em tempo real enquanto a conversa está aberta e usa a voz Aoede do Gemini. " +
                "Para usar sua voz personalizada, desligue o modo rápido.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(if (preparing) "Baixando e preparando o modelo…" else status)
        if (active && status in setOf(WakeVoiceService.LISTENING, WakeVoiceService.WAITING_FOR_MIC)) {
            microphoneStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        activation?.let {
            val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it))
            Text("Última ativação às $time", style = MaterialTheme.typography.bodySmall)
        }
        timing?.let {
            val locale = java.util.Locale.forLanguageTag("pt-BR")
            val model = String.format(locale, "%.1f s", it.modelMs / 1000.0)
            val audio = it.audioMs?.let { ms -> String.format(locale, "%.1f s", ms / 1000.0) } ?: "aguardando áudio"
            Text(
                if (it.live) "Gemini Live · fim da fala até o áudio, aproximadamente $model"
                else "Última resposta · Gemini $model · início da fala $audio",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (!geminiReady && !active) Text("Ative o Gemini em Inteligência para usar este modo.", style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                if (active) {
                    WakeVoiceService.stop(context)
                } else {
                    val requested = buildList {
                        if (!WakeVoiceService.hasMicrophone(context)) add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33 && !com.trevisolli.agendawidget.smart.Notify.allowed(context)) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    if (requested.isEmpty()) enable() else permissions.launch(requested.toTypedArray())
                }
            },
            enabled = !preparing && (active || geminiReady),
        ) {
            Text(when {
                active -> "Desativar escuta"
                installed -> "Ativar escuta"
                else -> "Baixar modelo (48 MB) e ativar"
            })
        }
    }
}
