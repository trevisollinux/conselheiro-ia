package com.trevisolli.agendawidget.ui

import android.content.Intent
import android.provider.CalendarContract
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.smart.BulletJournal
import com.trevisolli.agendawidget.smart.BulletJournal.BulletSymbol
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private enum class JournalView(val label: String) {
    TODAY("Hoje"),
    WEEK("Semana"),
    FUTURE("Futuro"),
    NOTES("Notas"),
}

private enum class QuickTarget(val label: String) {
    TODAY("Hoje"),
    TOMORROW("Amanhã"),
    FUTURE("Futuro"),
    ;

    fun next(): QuickTarget = entries[(ordinal + 1) % entries.size]
}

/**
 * Aba Caderno: unifica Agenda/Todoist com o Bullet Journal (• × > < ○ – * !)
 * em um layout compacto e responsivo para celular.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JournalTab(
    snapshot: Snapshot,
    entries: List<BulletJournal.Entry>,
    doneNow: List<AgendaItem>,
    toggling: String?,
    onToggleTask: (AgendaItem, Boolean) -> Unit,
    onOpenItem: (AgendaItem) -> Unit,
    onBulletChanged: () -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val locale = Locale("pt", "BR")
    val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    val doneIds = doneNow.mapNotNull { it.taskId }.toSet()

    var view by remember { mutableStateOf(JournalView.TODAY) }

    // Estado da captura rápida
    var input by remember { mutableStateOf("") }
    var sym by remember { mutableStateOf(BulletSymbol.TASK) }
    var priority by remember { mutableStateOf(false) }
    var inspire by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(QuickTarget.TODAY) }
    var quickTime by remember { mutableStateOf<LocalTime?>(null) }
    var showTimePicker by remember { mutableStateOf(false) }

    // Diálogos de edição de entrada
    var reminderFor by remember { mutableStateOf<BulletJournal.Entry?>(null) }
    var migrateFor by remember { mutableStateOf<BulletJournal.Entry?>(null) }

    fun submitCapture() {
        val futureMonth = if (target == QuickTarget.FUTURE) YearMonth.from(today).plusMonths(1).toString() else null
        val defaultDate = when (target) {
            QuickTarget.TODAY -> today
            QuickTarget.TOMORROW -> today.plusDays(1)
            QuickTarget.FUTURE -> null
        }
        val parsed = BulletJournal.parseQuickInput(
            raw = input,
            defaultSymbol = sym,
            defaultPriority = priority,
            defaultInspire = inspire,
            defaultDate = defaultDate,
            defaultTime = quickTime,
            futureMonth = futureMonth,
            today = today,
        ) ?: return
        BulletJournal.add(context, parsed)
        val msg = buildString {
            append(parsed.symbol.glyph).append(" Anotado no caderno")
            parsed.reminderTime?.let { append(" · ⏰ ").append(it.format(hhmm)) }
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        input = ""
        priority = false
        inspire = false
        quickTime = null
        onBulletChanged()
    }

    fun dayTitle(d: LocalDate): String = when (d) {
        today -> "Hoje"
        today.plusDays(1) -> "Amanhã"
        else -> d.dayOfWeek.getDisplayName(TextStyle.FULL, locale).removeSuffix("-feira")
            .replaceFirstChar { it.uppercase() } + ", " + d.format(DateTimeFormatter.ofPattern("dd/MM"))
    }

    val agendaItems = snapshot.items.filter { it.taskId !in doneIds }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Captura rápida compacta (2 linhas, alto contraste em qualquer tema)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = { Text("Anotar no caderno…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = { submitCapture() },
                            enabled = input.isNotBlank(),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Text("Salvar", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf(BulletSymbol.TASK, BulletSymbol.EVENT, BulletSymbol.NOTE).forEach { s ->
                            CompactPill(
                                label = s.glyph,
                                selected = sym == s,
                                onClick = { sym = s },
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(20.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        CompactPill(
                            label = "*",
                            selected = priority,
                            accentBg = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            accentFg = MaterialTheme.colorScheme.error,
                            accentBorder = MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
                            onClick = { priority = !priority },
                        )
                        CompactPill(
                            label = "!",
                            selected = inspire,
                            accentBg = MaterialTheme.colorScheme.secondaryContainer,
                            accentFg = MaterialTheme.colorScheme.onSecondaryContainer,
                            accentBorder = MaterialTheme.colorScheme.secondary,
                            onClick = { inspire = !inspire },
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(20.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        )
                        CompactPill(
                            label = "📅 ${target.label}",
                            selected = target != QuickTarget.TODAY,
                            onClick = {
                                target = target.next()
                                if (target == QuickTarget.FUTURE) quickTime = null
                            },
                        )
                        if (target != QuickTarget.FUTURE) {
                            CompactPill(
                                label = quickTime?.let { "⏰ ${it.format(hhmm)}" } ?: "⏰",
                                selected = quickTime != null,
                                onClick = { showTimePicker = true },
                            )
                        }
                    }
                }
            }
        }

        // Barra segmentada de visões (sempre em 1 única linha)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                JournalView.entries.forEach { v ->
                    val selected = view == v
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { view = v }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = v.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        when (view) {
            JournalView.TODAY -> {
                val overdueBullet = entries.filter { it.symbol == BulletSymbol.TASK && it.date != null && it.date.isBefore(today) }
                if (overdueBullet.isNotEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.08f)),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "🔄 Pendências anteriores (${overdueBullet.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold,
                                )
                                overdueBullet.forEach { e ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${e.date?.format(DateTimeFormatter.ofPattern("dd/MM"))} · ${BulletJournal.formatEntryLine(e)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = {
                                            BulletJournal.migrate(context, e.id, targetDate = today)
                                            Toast.makeText(context, "> Migrada para hoje", Toast.LENGTH_SHORT).show()
                                            onBulletChanged()
                                        }) { Text("> Hoje") }
                                        TextButton(onClick = {
                                            BulletJournal.toggleDone(context, e.id)
                                            onBulletChanged()
                                        }) { Text("×") }
                                    }
                                }
                            }
                        }
                    }
                }

                val todayBullet = entries.filter { it.date == today }.sortedWith(
                    compareBy<BulletJournal.Entry>({ it.isClosed }, { !it.priority }, { it.reminderTime ?: LocalTime.MAX }, { it.createdAt }),
                )
                item {
                    Text("No caderno hoje", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
                if (todayBullet.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Text(
                                "Nada anotado para hoje.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                } else {
                    items(todayBullet, key = { it.id }) { e ->
                        BulletEntryRow(
                            entry = e,
                            onToggleDone = {
                                BulletJournal.toggleDone(context, e.id)
                                onBulletChanged()
                            },
                            onTogglePriority = {
                                BulletJournal.togglePriority(context, e.id)
                                onBulletChanged()
                            },
                            onReminder = { reminderFor = e },
                            onMigrate = { migrateFor = e },
                            onDelete = {
                                BulletJournal.remove(context, e.id)
                                onBulletChanged()
                            },
                        )
                    }
                }

                val todayAgenda = agendaItems.filter {
                    it.overdue || Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() == today
                }
                if (todayAgenda.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(2.dp))
                        Text("Agenda e Todoist", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    items(todayAgenda) { item ->
                        AgendaRow(item = item, zone = zone, hhmm = hhmm, toggling = toggling, onToggle = onToggleTask, onOpen = onOpenItem)
                    }
                }
            }

            JournalView.WEEK -> {
                (0L..6L).forEach { offset ->
                    val d = today.plusDays(offset)
                    val dayBullet = entries.filter { it.date == d && !it.isClosed }
                        .sortedWith(compareBy<BulletJournal.Entry>({ !it.priority }, { it.reminderTime ?: LocalTime.MAX }))
                    val dayAgenda = agendaItems.filter {
                        if (offset == 0L && it.overdue) true
                        else Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() == d
                    }
                    if (dayBullet.isNotEmpty() || dayAgenda.isNotEmpty() || offset <= 1L) {
                        item {
                            Text(
                                dayTitle(d),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        if (dayBullet.isEmpty() && dayAgenda.isEmpty()) {
                            item {
                                Text("Livre 🍃", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        items(dayBullet, key = { "w_${it.id}" }) { e ->
                            BulletEntryRow(
                                entry = e,
                                onToggleDone = { BulletJournal.toggleDone(context, e.id); onBulletChanged() },
                                onTogglePriority = { BulletJournal.togglePriority(context, e.id); onBulletChanged() },
                                onReminder = { reminderFor = e },
                                onMigrate = { migrateFor = e },
                                onDelete = { BulletJournal.remove(context, e.id); onBulletChanged() },
                            )
                        }
                        items(dayAgenda) { item ->
                            AgendaRow(item = item, zone = zone, hhmm = hhmm, toggling = toggling, onToggle = onToggleTask, onOpen = onOpenItem)
                        }
                    }
                }
            }

            JournalView.FUTURE -> {
                val futureBullet = entries.filter {
                    !it.isClosed && (it.futureMonth != null || (it.date != null && it.date.isAfter(today.plusDays(6))))
                }
                val futureAgenda = agendaItems.filter {
                    !it.overdue && Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate().isAfter(today.plusDays(6))
                }
                val months = buildSet {
                    futureBullet.forEach { e -> add(e.futureMonth ?: YearMonth.from(e.date).toString()) }
                    futureAgenda.forEach { i -> add(YearMonth.from(Instant.ofEpochMilli(i.startMillis).atZone(zone).toLocalDate()).toString()) }
                }.sorted()
                if (months.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Text(
                                "Nada no Registro Futuro. Toque em 📅 para alternar o destino ou use > para agendar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
                months.forEach { ym ->
                    item {
                        Text(
                            BulletJournal.monthLabel(ym),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    val mb = futureBullet.filter { (it.futureMonth ?: YearMonth.from(it.date).toString()) == ym }
                    val ma = futureAgenda.filter { YearMonth.from(Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate()).toString() == ym }
                    items(mb, key = { "f_${it.id}" }) { e ->
                        BulletEntryRow(
                            entry = e,
                            onToggleDone = { BulletJournal.toggleDone(context, e.id); onBulletChanged() },
                            onTogglePriority = { BulletJournal.togglePriority(context, e.id); onBulletChanged() },
                            onReminder = { reminderFor = e },
                            onMigrate = { migrateFor = e },
                            onDelete = { BulletJournal.remove(context, e.id); onBulletChanged() },
                        )
                    }
                    items(ma) { item ->
                        AgendaRow(item = item, zone = zone, hhmm = hhmm, toggling = toggling, onToggle = onToggleTask, onOpen = onOpenItem)
                    }
                }
            }

            JournalView.NOTES -> {
                val notes = entries.filter { it.symbol == BulletSymbol.NOTE || it.inspire }.sortedByDescending { it.createdAt }
                if (notes.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Text(
                                "Nenhuma nota (–) ou ideia (!) guardada.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                } else {
                    items(notes, key = { "n_${it.id}" }) { e ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    (if (e.inspire) "! " else "") + e.symbol.glyph,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(e.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (e.symbol == BulletSymbol.NOTE) {
                                    TextButton(onClick = {
                                        BulletJournal.promoteNoteToTask(context, e.id)
                                        Toast.makeText(context, "• Virou tarefa de hoje", Toast.LENGTH_SHORT).show()
                                        onBulletChanged()
                                    }) { Text("• Tarefa") }
                                }
                                IconButton(onClick = {
                                    BulletJournal.remove(context, e.id)
                                    onBulletChanged()
                                }) { Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        }

        // Legenda compacta no rodapé
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                "• Tarefa · × Feita · > Migrada · ○ Evento · – Nota · * Prioridade · ! Ideia",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
        }
    }

    // Seletor rápido de horário na captura
    if (showTimePicker) {
        var customTime by remember { mutableStateOf(quickTime?.format(hhmm).orEmpty()) }
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("⏰ Horário do aviso") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "+1h" to LocalTime.now().plusHours(1).withSecond(0).withNano(0),
                            "09:00" to LocalTime.of(9, 0),
                            "12:00" to LocalTime.of(12, 0),
                            "15:00" to LocalTime.of(15, 0),
                            "18:00" to LocalTime.of(18, 0),
                        ).forEach { (label, t) ->
                            FilterChip(
                                selected = quickTime == t,
                                onClick = {
                                    quickTime = t
                                    showTimePicker = false
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = customTime,
                        onValueChange = { customTime = it },
                        label = { Text("Ou digite HH:MM") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = runCatching { LocalTime.parse(customTime.trim().padStart(5, '0'), hhmm) }.getOrNull()
                    quickTime = parsed
                    showTimePicker = false
                }) { Text("Usar") }
            },
            dismissButton = {
                TextButton(onClick = {
                    quickTime = null
                    showTimePicker = false
                }) { Text("Sem aviso") }
            },
        )
    }

    // Diálogo para criar/editar aviso de uma entrada existente
    reminderFor?.let { entry ->
        var dateInput by remember(entry.id) { mutableStateOf((entry.date ?: today).format(dateFmt)) }
        var timeInput by remember(entry.id) { mutableStateOf(entry.reminderTime?.format(hhmm).orEmpty()) }
        AlertDialog(
            onDismissRequest = { reminderFor = null },
            title = { Text("⏰ Aviso para \"${entry.text.take(36)}\"") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Hoje" to today, "Amanhã" to today.plusDays(1), "+7 dias" to today.plusDays(7)).forEach { (lbl, d) ->
                            FilterChip(
                                selected = dateInput == d.format(dateFmt),
                                onClick = { dateInput = d.format(dateFmt) },
                                label = { Text(lbl) },
                            )
                        }
                    }
                    OutlinedTextField(dateInput, { dateInput = it }, label = { Text("Data (dd/mm/aaaa)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("+1h" to LocalTime.now().plusHours(1).format(hhmm), "09:00" to "09:00", "14:00" to "14:00", "18:00" to "18:00").forEach { (lbl, h) ->
                            FilterChip(selected = timeInput == h, onClick = { timeInput = h }, label = { Text(lbl) })
                        }
                    }
                    OutlinedTextField(timeInput, { timeInput = it }, label = { Text("Hora (HH:MM)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = {
                        val d = runCatching { LocalDate.parse(dateInput.trim(), dateFmt) }.getOrNull() ?: today
                        val t = runCatching { LocalTime.parse(timeInput.trim().padStart(5, '0'), hhmm) }.getOrNull()
                        val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                            .putExtra(CalendarContract.Events.TITLE, entry.text)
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
                        reminderFor = null
                    }) { Text("📅 Enviar também para Agenda") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val d = runCatching { LocalDate.parse(dateInput.trim(), dateFmt) }.getOrNull() ?: today
                    val t = timeInput.trim().takeIf { it.isNotBlank() }?.let { runCatching { LocalTime.parse(it.padStart(5, '0'), hhmm) }.getOrNull() }
                    BulletJournal.setReminder(context, entry.id, d, t)
                    Toast.makeText(context, if (t != null) "⏰ Aviso marcado para ${d.format(DateTimeFormatter.ofPattern("dd/MM"))} ${t.format(hhmm)}" else "Data atualizada", Toast.LENGTH_SHORT).show()
                    onBulletChanged()
                    reminderFor = null
                }) { Text("Salvar aviso") }
            },
            dismissButton = {
                Row {
                    if (entry.reminderTime != null) {
                        TextButton(onClick = {
                            BulletJournal.setReminder(context, entry.id, entry.date ?: today, null)
                            onBulletChanged()
                            reminderFor = null
                        }) { Text("Remover aviso") }
                    }
                    TextButton(onClick = { reminderFor = null }) { Text("Cancelar") }
                }
            },
        )
    }

    // Diálogo de migração rápida (>)
    migrateFor?.let { entry ->
        val nextMonday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val nextMonth = YearMonth.from(today).plusMonths(1)
        val plusTwoMonths = YearMonth.from(today).plusMonths(2)
        AlertDialog(
            onDismissRequest = { migrateFor = null },
            title = { Text("> Migrar ou agendar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        BulletJournal.migrate(context, entry.id, targetDate = today.plusDays(1))
                        Toast.makeText(context, "> Migrada para amanhã", Toast.LENGTH_SHORT).show()
                        onBulletChanged()
                        migrateFor = null
                    }) { Text("> Amanhã (${today.plusDays(1).format(DateTimeFormatter.ofPattern("dd/MM"))})") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        BulletJournal.migrate(context, entry.id, targetDate = nextMonday)
                        Toast.makeText(context, "> Migrada para segunda", Toast.LENGTH_SHORT).show()
                        onBulletChanged()
                        migrateFor = null
                    }) { Text("> Próxima segunda (${nextMonday.format(DateTimeFormatter.ofPattern("dd/MM"))})") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        BulletJournal.migrate(context, entry.id, targetDate = null, targetFutureMonth = nextMonth.toString())
                        Toast.makeText(context, "< Agendada para ${BulletJournal.monthLabel(nextMonth.toString())}", Toast.LENGTH_SHORT).show()
                        onBulletChanged()
                        migrateFor = null
                    }) { Text("< Futuro: ${BulletJournal.monthLabel(nextMonth.toString())}") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        BulletJournal.migrate(context, entry.id, targetDate = null, targetFutureMonth = plusTwoMonths.toString())
                        Toast.makeText(context, "< Agendada para ${BulletJournal.monthLabel(plusTwoMonths.toString())}", Toast.LENGTH_SHORT).show()
                        onBulletChanged()
                        migrateFor = null
                    }) { Text("< Futuro: ${BulletJournal.monthLabel(plusTwoMonths.toString())}") }
                }
            },
            confirmButton = { TextButton(onClick = { migrateFor = null }) { Text("Fechar") } },
        )
    }
}

@Composable
private fun CompactPill(
    label: String,
    selected: Boolean,
    accentBg: Color = MaterialTheme.colorScheme.primary,
    accentFg: Color = MaterialTheme.colorScheme.onPrimary,
    accentBorder: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val bg = if (selected) accentBg else MaterialTheme.colorScheme.background
    val fg = if (selected) accentFg else MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = if (selected) accentBorder else MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun BulletEntryRow(
    entry: BulletJournal.Entry,
    onToggleDone: () -> Unit,
    onTogglePriority: () -> Unit,
    onReminder: () -> Unit,
    onMigrate: () -> Unit,
    onDelete: () -> Unit,
) {
    val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = if (entry.isClosed) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).clickable { onToggleDone() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    entry.symbol.glyph,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (entry.priority && !entry.isClosed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.weight(1f).clickable { onTogglePriority() }) {
                Text(
                    buildString {
                        if (entry.priority) append("* ")
                        if (entry.inspire) append("! ")
                        append(entry.text)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (entry.isClosed) TextDecoration.LineThrough else null,
                    color = if (entry.isClosed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                val meta = buildList {
                    entry.reminderTime?.let { add("⏰ ${it.format(hhmm)}") }
                    entry.migratedTo?.let { add("${entry.symbol.glyph} $it") }
                    if (entry.futureMonth != null) add("Futuro: ${BulletJournal.monthLabel(entry.futureMonth)}")
                }
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (!entry.isClosed) {
                IconButton(onClick = onReminder, modifier = Modifier.size(34.dp)) { Text("⏰") }
                IconButton(onClick = onMigrate, modifier = Modifier.size(34.dp)) {
                    Text(">", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AgendaRow(
    item: AgendaItem,
    zone: ZoneId,
    hhmm: DateTimeFormatter,
    toggling: String?,
    onToggle: (AgendaItem, Boolean) -> Unit,
    onOpen: (AgendaItem) -> Unit,
) {
    val isEvent = item.source == Source.CALENDAR
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.dp,
            if (item.overdue) MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
            else MaterialTheme.colorScheme.outlineVariant,
        ),
        colors = CardDefaults.cardColors(
            containerColor = when {
                item.overdue -> MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
                isEvent -> Color(item.color).copy(alpha = 0.14f)
                else -> MaterialTheme.colorScheme.surfaceContainer
            },
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpen(item) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            if (item.taskId != null) {
                Checkbox(checked = false, enabled = toggling != item.taskId, onCheckedChange = { onToggle(item, true) })
            } else {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "○",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    item.source.label + if (!item.dateOnly) " · " + Instant.ofEpochMilli(item.startMillis).atZone(zone).format(hhmm) else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
