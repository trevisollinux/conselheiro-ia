package com.trevisolli.agendawidget.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.trevisolli.agendawidget.ActionActivity
import com.trevisolli.agendawidget.ConfirmActivity
import com.trevisolli.agendawidget.MainActivity
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.data.AgendaRepository
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.QuickAction
import com.trevisolli.agendawidget.smart.SuggestionStore

private val FOCUS_SNAPSHOT_KEY = stringPreferencesKey("focus_snapshot")

/**
 * Widget minimalista "Consigliere · Foco":
 * uma superfície calma com clima no topo, frase-insight discreta, um único cartão de foco
 * (título completo + comentários ou ação de 1 toque para Pix/Agenda/Todoist) e barra rápida de voz/texto.
 */
class FocusWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        updateAppWidgetState(context, id) { prefs ->
            if (prefs[FOCUS_SNAPSHOT_KEY] == null) {
                prefs[FOCUS_SNAPSHOT_KEY] = AgendaRepository.load(context).toJson()
            }
        }
        RefreshWorker.schedule(context)

        provideContent {
            val snapshot = Snapshot.fromJson(currentState<Preferences>()[FOCUS_SNAPSHOT_KEY])
            FocusContent(snapshot)
        }
    }

    companion object {
        suspend fun push(context: Context, snapshot: Snapshot) {
            val ids = GlanceAppWidgetManager(context).getGlanceIds(FocusWidget::class.java)
            if (ids.isEmpty()) return
            val json = snapshot.toJson()
            val widget = FocusWidget()
            ids.forEach { id ->
                updateAppWidgetState(context, id) { it[FOCUS_SNAPSHOT_KEY] = json }
                widget.update(context, id)
            }
        }
    }
}

class FocusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusWidget()
}

@Composable
private fun FocusContent(snapshot: Snapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val settings = Settings(context)
    val dark = Backgrounds.darkMode(context, settings)
    val surfaceAlpha = (settings.widgetOpacity / 100f).coerceIn(0.62f, 0.96f)

    val outerBg = if (dark) Color(0xFF191A1E).copy(alpha = surfaceAlpha) else Color(0xFFFBF7F0).copy(alpha = surfaceAlpha)
    val cardBg = if (dark) Color(0xFF282A31).copy(alpha = 0.92f) else Color(0xFFFFFFFF).copy(alpha = 0.94f)
    val primaryInk = if (dark) Color(0xFFF5F6F8) else Color(0xFF1F1A1C)
    val secondaryInk = if (dark) Color(0xFFB4BAC4) else Color(0xFF5D5356)
    val accentInk = if (dark) Color(0xFFE8C877) else Color(0xFF8A2B3D)
    val urgentInk = if (dark) Color(0xFFFF9C93) else Color(0xFFB3261E)
    val pillBg = if (dark) Color(0xFF8A2B3D) else Color(0xFF8A2B3D)
    val pillInk = Color(0xFFFFFFFF)
    val fieldBg = if (dark) Color(0x38FFFFFF) else Color(0x16000000)

    val weather = WeatherSource.load(context)
    val bills = Bills.all(context)
    val suggestions = SuggestionStore.all(context)
    val model = FocusCard.pick(snapshot, bills, suggestions, weather)

    val firstName = settings.userName.trim().substringBefore(' ')
    val weatherChip = weather?.let { "${weatherGlyph(it.mood, it.isDay)} ${it.label}" }
    val topLabel = when {
        firstName.isNotBlank() && weatherChip != null && size.width.value >= 245f -> "Ciao, $firstName · $weatherChip"
        weatherChip != null -> weatherChip
        firstName.isNotBlank() -> "Ciao, $firstName"
        else -> "Consigliere"
    }

    val showSummary = snapshot.summary.isNotBlank() && size.height.value >= 195f
    val showFooter = size.height.value >= 145f

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(outerBg)
            .cornerRadius(24.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        // 1. Cabeçalho mínimo: mascote + saudação/clima + atualizar.
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                provider = ImageProvider(R.drawable.mascot),
                contentDescription = "Consigliere",
                modifier = GlanceModifier.size(22.dp).clickable(actionStartActivity<MainActivity>()),
            )
            Spacer(GlanceModifier.width(7.dp))
            Text(
                text = topLabel,
                style = TextStyle(
                    color = ColorProvider(secondaryInk),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()),
            )
            Image(
                provider = ImageProvider(R.drawable.ic_refresh),
                contentDescription = "Atualizar",
                colorFilter = ColorFilter.tint(ColorProvider(secondaryInk)),
                modifier = GlanceModifier.size(16.dp).clickable(actionRunCallback<RefreshAction>()),
            )
        }

        // 2. Sussurro vivo de insight (sem caixa pesada, só tipografia limpa).
        if (showSummary) {
            Text(
                text = "✦ ${snapshot.summary}",
                style = TextStyle(
                    color = ColorProvider(accentInk),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 2,
                modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp).clickable(actionStartActivity<MainActivity>()),
            )
        }

        // 3. Cartão único de foco (inspirado na clareza do vivo/Jovi + ações rápidas do Consigliere).
        val cardIntent = cardOpenIntent(model)
        val cardClickModifier = if (cardIntent != null) {
            GlanceModifier.clickable(actionStartActivity(cardIntent))
        } else {
            GlanceModifier.clickable(actionStartActivity<MainActivity>())
        }

        Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 8.dp)) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(cardBg)
                    .cornerRadius(18.dp)
                    .padding(horizontal = 14.dp, vertical = 11.dp)
                    .then(cardClickModifier),
            ) {
                // Linha-etiqueta com ponto colorido (igual ao cartão de eventos limpo).
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = GlanceModifier
                            .size(8.dp)
                            .cornerRadius(4.dp)
                            .background(Color(model.dotColorArgb)),
                    ) {}
                    Spacer(GlanceModifier.width(7.dp))
                    Text(
                        text = model.eyebrow,
                        style = TextStyle(
                            color = ColorProvider(secondaryInk),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }

                // Título completo (até 2 linhas, sem cortar palavras importantes).
                Text(
                    text = model.title,
                    style = TextStyle(
                        color = ColorProvider(primaryInk),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 2,
                    modifier = GlanceModifier.padding(top = 5.dp),
                )

                // Data e hora / status do vencimento.
                if (!model.whenLine.isNullOrBlank()) {
                    Text(
                        text = model.whenLine,
                        style = TextStyle(
                            color = ColorProvider(if (model.urgentWhen) urgentInk else primaryInk.copy(alpha = 0.88f)),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.padding(top = 4.dp),
                    )
                }

                // Comentários / contexto do evento, conta ou sugestão.
                if (!model.contextLine.isNullOrBlank()) {
                    Text(
                        text = model.contextLine,
                        style = TextStyle(
                            color = ColorProvider(secondaryInk),
                            fontSize = 12.sp,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.padding(top = 3.dp),
                    )
                }

                // Ação de 1 toque (Copiar Pix, Agendar, Concluir) + fila discreta ao lado.
                if (model.primaryAction != null || !model.secondaryLine.isNullOrBlank()) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        model.primaryAction?.let { act ->
                            FocusActionPill(context, act, pillBg, pillInk)
                            if (!model.secondaryLine.isNullOrBlank()) Spacer(GlanceModifier.width(8.dp))
                        }
                        if (!model.secondaryLine.isNullOrBlank()) {
                            Text(
                                text = model.secondaryLine,
                                style = TextStyle(
                                    color = ColorProvider(secondaryInk),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                                modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()),
                            )
                        }
                    }
                }
            }
        }

        // 4. Rodapé mínimo para falar ou escrever em 1 toque.
        if (showFooter) {
            Box(modifier = GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
                ChatBar(context, field = fieldBg, hint = secondaryInk, height = 38.dp, placeholder = "Fale ou escreva…")
            }
        }
    }
}

@Composable
private fun FocusActionPill(context: Context, action: FocusAction, bg: Color, fg: Color) {
    val clickModifier = when (action) {
        is FocusAction.CopyCode -> GlanceModifier.clickable(
            actionStartActivity(ActionActivity.intent(context, QuickAction(QuickAction.COPY, action.label, action.code))),
        )
        is FocusAction.ReviewSuggestion -> GlanceModifier.clickable(
            actionStartActivity(
                Intent(context, ConfirmActivity::class.java)
                    .setData(Uri.parse("consigliere://confirm/suggestion/${action.suggestionId}"))
                    .putExtra(ConfirmActivity.EXTRA_SUGGESTION_ID, action.suggestionId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
        )
        is FocusAction.ScheduleBill -> GlanceModifier.clickable(
            actionStartActivity(
                Intent(context, ConfirmActivity::class.java)
                    .setData(Uri.parse("consigliere://confirm/bill/${action.billId}"))
                    .putExtra(ConfirmActivity.EXTRA_BILL_ID, action.billId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
        )
        is FocusAction.CompleteTask -> GlanceModifier.clickable(
            actionRunCallback<CompleteAction>(actionParametersOf(TASK_ID to action.taskId)),
        )
    }
    Box(
        modifier = GlanceModifier
            .background(bg)
            .cornerRadius(14.dp)
            .padding(horizontal = 11.dp, vertical = 5.dp)
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = action.label,
            style = TextStyle(color = ColorProvider(fg), fontSize = 12.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

private fun cardOpenIntent(model: FocusModel): Intent? {
    val uri = model.openUri ?: return null
    return Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (model.isCalendarEvent) {
            model.openEventStart?.let { putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }
            model.openEventEnd?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) }
        }
    }
}

private fun weatherGlyph(mood: WeatherSource.Mood, isDay: Boolean): String = when (mood) {
    WeatherSource.Mood.STORM -> "⛈"
    WeatherSource.Mood.RAIN -> "🌧"
    WeatherSource.Mood.FOG -> "🌫"
    WeatherSource.Mood.CLOUDY -> "☁"
    WeatherSource.Mood.HOT -> "☀"
    WeatherSource.Mood.CLEAR -> if (isDay) "☀" else "🌙"
}
