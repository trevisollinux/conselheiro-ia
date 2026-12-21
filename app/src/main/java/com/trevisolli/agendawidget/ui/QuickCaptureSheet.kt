package com.trevisolli.agendawidget.ui

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.smart.BulletJournal
import com.trevisolli.agendawidget.smart.BulletJournal.BulletSymbol
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

private enum class CaptureTarget(val label: String) {
    TODAY("Hoje"),
    TOMORROW("Amanhã"),
    FUTURE("Futuro"),
    ;

    fun next(): CaptureTarget = entries[(ordinal + 1) % entries.size]
}

private val HHMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val SHORT_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
private val FULL_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** Captura rápida em BottomSheet com foco automático, NLP ao vivo e seletor inline de aviso. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickCaptureSheet(
    onDismiss: () -> Unit,
    onSaved: (BulletJournal.Entry) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val today = remember { LocalDate.now() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusRequester = remember { FocusRequester() }

    var input by remember { mutableStateOf("") }
    var sym by remember { mutableStateOf(BulletSymbol.TASK) }
    var priority by remember { mutableStateOf(false) }
    var inspire by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(CaptureTarget.TODAY) }
    var quickTime by remember { mutableStateOf<LocalTime?>(null) }
    var showTimeRow by remember { mutableStateOf(false) }
    var customTimeText by remember { mutableStateOf("") }

    val futureMonth = if (target == CaptureTarget.FUTURE) YearMonth.from(today).plusMonths(1).toString() else null
    val defaultDate = when (target) {
        CaptureTarget.TODAY -> today
        CaptureTarget.TOMORROW -> today.plusDays(1)
        CaptureTarget.FUTURE -> null
    }
    val preview = remember(input, sym, priority, inspire, target, quickTime) {
        BulletJournal.parseQuickInput(
            raw = input,
            defaultSymbol = sym,
            defaultPriority = priority,
            defaultInspire = inspire,
            defaultDate = defaultDate,
            defaultTime = quickTime,
            futureMonth = futureMonth,
            today = today,
        )
    }

    fun submit() {
        val entry = preview ?: return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        BulletJournal.add(context, entry)
        onSaved(entry)
    }

    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Anotar no caderno",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) {
                    Text("Fechar")
                }
            }

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ex.: ligar pro banco amanhã 15h") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
            )

            // Preview NLP em tempo real: mostra exatamente como o Consigliere entendeu.
            AnimatedVisibility(visible = preview != null) {
                preview?.let { p ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PreviewBadge(
                            label = p.symbol.label,
                            tint = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        val whenLabel = when {
                            p.futureMonth != null -> BulletJournal.monthLabel(p.futureMonth)
                            p.date == today -> "Hoje"
                            p.date == today.plusDays(1) -> "Amanhã"
                            p.date != null -> p.date.format(SHORT_DATE_FMT)
                            else -> null
                        }
                        if (whenLabel != null) {
                            PreviewBadge(
                                label = whenLabel,
                                iconRes = R.drawable.ic_calendar,
                                tint = MaterialTheme.colorScheme.surfaceContainerHigh,
                                content = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        p.reminderTime?.let { t ->
                            PreviewBadge(
                                label = "Aviso ${t.format(HHMM_FMT)}",
                                iconRes = R.drawable.ic_alarm,
                                tint = MaterialTheme.colorScheme.secondaryContainer,
                                content = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (p.priority) {
                            PreviewBadge(
                                label = "Prioridade",
                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                                content = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (p.inspire) {
                            PreviewBadge(
                                label = "Ideia",
                                iconRes = R.drawable.ic_lightbulb,
                                tint = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }
            }

            // Controles rápidos táteis (altura >= 40dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(BulletSymbol.TASK, BulletSymbol.EVENT, BulletSymbol.NOTE).forEach { s ->
                    SheetPill(
                        label = "${s.glyph} ${s.label}",
                        selected = sym == s,
                        onClick = { sym = s },
                    )
                }
                SheetDivider()
                SheetPill(
                    label = "Prioridade",
                    selected = priority,
                    accentBg = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                    accentFg = MaterialTheme.colorScheme.error,
                    accentBorder = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                    leadingIcon = {
                        Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    onClick = { priority = !priority },
                )
                SheetPill(
                    label = "Ideia",
                    selected = inspire,
                    accentBg = MaterialTheme.colorScheme.tertiaryContainer,
                    accentFg = MaterialTheme.colorScheme.onTertiaryContainer,
                    accentBorder = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_lightbulb),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { inspire = !inspire },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SheetPill(
                    label = target.label,
                    selected = target != CaptureTarget.TODAY,
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_calendar),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        target = target.next()
                        if (target == CaptureTarget.FUTURE) {
                            quickTime = null
                            showTimeRow = false
                        }
                    },
                )
                if (target != CaptureTarget.FUTURE) {
                    SheetPill(
                        label = quickTime?.format(HHMM_FMT) ?: "Aviso",
                        selected = quickTime != null || showTimeRow,
                        accentBg = MaterialTheme.colorScheme.secondaryContainer,
                        accentFg = MaterialTheme.colorScheme.onSecondaryContainer,
                        accentBorder = MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f),
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.ic_alarm),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        onClick = { showTimeRow = !showTimeRow },
                    )
                }
            }

            // Seletor de horário inline (sem abrir diálogo por cima do sheet)
            AnimatedVisibility(visible = showTimeRow && target != CaptureTarget.FUTURE) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val presets = listOf(
                            "+1h" to LocalTime.now().plusHours(1).withSecond(0).withNano(0),
                            "09:00" to LocalTime.of(9, 0),
                            "12:00" to LocalTime.of(12, 0),
                            "15:00" to LocalTime.of(15, 0),
                            "18:00" to LocalTime.of(18, 0),
                        )
                        presets.forEach { (label, t) ->
                            FilterChip(
                                selected = quickTime == t,
                                onClick = {
                                    quickTime = t
                                    customTimeText = t.format(HHMM_FMT)
                                    showTimeRow = false
                                },
                                label = { Text(label) },
                            )
                        }
                        if (quickTime != null) {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    quickTime = null
                                    customTimeText = ""
                                    showTimeRow = false
                                },
                                label = { Text("Limpar") },
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = customTimeText,
                            onValueChange = { customTimeText = it.take(5) },
                            label = { Text("Outro horário (HH:MM)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                val parsed = parseTimeInput(customTimeText)
                                if (parsed != null) {
                                    quickTime = parsed
                                    showTimeRow = false
                                }
                            },
                            enabled = parseTimeInput(customTimeText) != null,
                        ) { Text("Aplicar") }
                    }
                }
            }

            Button(
                onClick = { submit() },
                enabled = preview != null,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Anotar", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** BottomSheet completo de edição, aviso, migração e exclusão para um item do Caderno. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BulletEntryDetailSheet(
    entry: BulletJournal.Entry,
    onDismiss: () -> Unit,
    onUpdated: (BulletJournal.Entry) -> Unit,
    onMigrated: (original: BulletJournal.Entry, created: BulletJournal.Entry, destinationLabel: String) -> Unit,
    onDeleted: (BulletJournal.Entry) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val zone = ZoneId.systemDefault()
    val today = remember { LocalDate.now(zone) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var text by remember(entry.id) { mutableStateOf(entry.text) }
    var symbol by remember(entry.id) {
        mutableStateOf(
            if (entry.isClosed) BulletSymbol.TASK else entry.symbol,
        )
    }
    var priority by remember(entry.id) { mutableStateOf(entry.priority) }
    var inspire by remember(entry.id) { mutableStateOf(entry.inspire) }
    var dateText by remember(entry.id) { mutableStateOf((entry.date ?: today).format(FULL_DATE_FMT)) }
    var timeText by remember(entry.id) { mutableStateOf(entry.reminderTime?.format(HHMM_FMT).orEmpty()) }
    var useFutureMonth by remember(entry.id) { mutableStateOf(entry.futureMonth) }

    val nextMonday = remember(today) { today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) }
    val nextMonth = remember(today) { YearMonth.from(today).plusMonths(1) }
    val plusTwoMonths = remember(today) { YearMonth.from(today).plusMonths(2) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Detalhes do item",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    BulletJournal.remove(context, entry.id)
                    onDeleted(entry)
                }) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Excluir", color = MaterialTheme.colorScheme.error)
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Texto") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                minLines = 1,
                maxLines = 3,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(BulletSymbol.TASK, BulletSymbol.EVENT, BulletSymbol.NOTE).forEach { s ->
                    SheetPill(
                        label = "${s.glyph} ${s.label}",
                        selected = symbol == s,
                        onClick = { symbol = s },
                    )
                }
                SheetDivider()
                SheetPill(
                    label = "Prioridade",
                    selected = priority,
                    accentBg = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
                    accentFg = MaterialTheme.colorScheme.error,
                    accentBorder = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                    leadingIcon = { Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    onClick = { priority = !priority },
                )
                SheetPill(
                    label = "Ideia",
                    selected = inspire,
                    accentBg = MaterialTheme.colorScheme.tertiaryContainer,
                    accentFg = MaterialTheme.colorScheme.onTertiaryContainer,
                    accentBorder = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
                    leadingIcon = {
                        Icon(painterResource(R.drawable.ic_lightbulb), contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    onClick = { inspire = !inspire },
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                "Data e aviso",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Hoje" to today,
                    "Amanhã" to today.plusDays(1),
                    "+7 dias" to today.plusDays(7),
                ).forEach { (label, d) ->
                    val formatted = d.format(FULL_DATE_FMT)
                    FilterChip(
                        selected = useFutureMonth == null && dateText == formatted,
                        onClick = {
                            useFutureMonth = null
                            dateText = formatted
                        },
                        label = { Text(label) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dateText,
                    onValueChange = {
                        useFutureMonth = null
                        dateText = it
                    },
                    label = { Text("Data") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1.2f),
                )
                OutlinedTextField(
                    value = timeText,
                    onValueChange = { timeText = it.take(5) },
                    label = { Text("Aviso (HH:MM)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "+1h" to LocalTime.now().plusHours(1).format(HHMM_FMT),
                    "09:00" to "09:00",
                    "14:00" to "14:00",
                    "18:00" to "18:00",
                ).forEach { (label, h) ->
                    FilterChip(
                        selected = timeText == h,
                        onClick = { timeText = h },
                        label = { Text(label) },
                    )
                }
                if (timeText.isNotBlank()) {
                    FilterChip(
                        selected = false,
                        onClick = { timeText = "" },
                        label = { Text("Sem aviso") },
                    )
                }
            }

            if (!entry.isClosed) {
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    "Migrar ou agendar",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(onClick = {
                        val moved = BulletJournal.migrate(context, entry.id, targetDate = today.plusDays(1)) ?: return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMigrated(entry, moved, "amanhã")
                    }) {
                        Icon(painterResource(R.drawable.ic_migrate), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Amanhã (${today.plusDays(1).format(SHORT_DATE_FMT)})")
                    }
                    OutlinedButton(onClick = {
                        val moved = BulletJournal.migrate(context, entry.id, targetDate = nextMonday) ?: return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMigrated(entry, moved, "segunda")
                    }) {
                        Text("Próx. segunda (${nextMonday.format(SHORT_DATE_FMT)})")
                    }
                    OutlinedButton(onClick = {
                        val ym = nextMonth.toString()
                        val moved = BulletJournal.migrate(context, entry.id, targetDate = null, targetFutureMonth = ym) ?: return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMigrated(entry, moved, BulletJournal.monthLabel(ym))
                    }) {
                        Text("Futuro: ${BulletJournal.monthLabel(nextMonth.toString())}")
                    }
                    OutlinedButton(onClick = {
                        val ym = plusTwoMonths.toString()
                        val moved = BulletJournal.migrate(context, entry.id, targetDate = null, targetFutureMonth = ym) ?: return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMigrated(entry, moved, BulletJournal.monthLabel(ym))
                    }) {
                        Text("Futuro: ${BulletJournal.monthLabel(plusTwoMonths.toString())}")
                    }
                }
            }

            if (entry.symbol == BulletSymbol.NOTE && !entry.isClosed) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val promoted = BulletJournal.promoteNoteToTask(context, entry.id) ?: return@OutlinedButton
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onUpdated(promoted)
                    },
                ) {
                    Text("Transformar em tarefa de hoje")
                }
            }

            TextButton(
                onClick = {
                    val d = runCatching { LocalDate.parse(dateText.trim(), FULL_DATE_FMT) }.getOrNull() ?: today
                    val t = parseTimeInput(timeText)
                    val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, text.trim().ifBlank { entry.text })
                    if (t != null) {
                        val start = d.atTime(t).atZone(zone)
                        intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
                            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.plusMinutes(30).toInstant().toEpochMilli())
                    } else {
                        intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, d.atStartOfDay(zone).toInstant().toEpochMilli())
                            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                    }
                    runCatching { context.startActivity(intent) }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.ic_calendar), contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Enviar também para Agenda do celular")
            }

            Button(
                onClick = {
                    val d = if (useFutureMonth != null) null
                    else (runCatching { LocalDate.parse(dateText.trim(), FULL_DATE_FMT) }.getOrNull() ?: today)
                    val t = if (useFutureMonth != null) null else parseTimeInput(timeText)
                    val updated = BulletJournal.update(
                        context = context,
                        id = entry.id,
                        text = text,
                        symbol = symbol,
                        date = d,
                        futureMonth = useFutureMonth,
                        reminderTime = t,
                        priority = priority,
                        inspire = inspire,
                    ) ?: return@Button
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onUpdated(updated)
                },
                enabled = text.isNotBlank(),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Salvar alterações", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PreviewBadge(
    label: String,
    tint: Color,
    content: Color,
    iconRes: Int? = null,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (iconRes != null) {
            Icon(
                painterResource(iconRes),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
private fun SheetPill(
    label: String,
    selected: Boolean,
    accentBg: Color = MaterialTheme.colorScheme.primary,
    accentFg: Color = MaterialTheme.colorScheme.onPrimary,
    accentBorder: Color = MaterialTheme.colorScheme.primary,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val bg = if (selected) accentBg else MaterialTheme.colorScheme.background
    val fg = if (selected) accentFg else MaterialTheme.colorScheme.onSurfaceVariant
    val border = if (selected) accentBorder else MaterialTheme.colorScheme.outlineVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.heightIn(min = 40.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            leadingIcon?.invoke()
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SheetDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(22.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

private fun parseTimeInput(raw: String): LocalTime? {
    val clean = raw.trim()
    if (clean.isBlank()) return null
    val normalized = if (clean.length == 4 && clean[1] == ':') "0$clean" else clean
    return runCatching { LocalTime.parse(normalized, HHMM_FMT) }.getOrNull()
}
