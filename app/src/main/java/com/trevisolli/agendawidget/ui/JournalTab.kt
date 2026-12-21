package com.trevisolli.agendawidget.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.smart.BulletJournal
import com.trevisolli.agendawidget.smart.BulletJournal.BulletSymbol
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private enum class JournalView(val label: String) {
    TODAY("Hoje"),
    WEEK("Semana"),
    FUTURE("Futuro"),
    NOTES("Notas"),
}

/**
 * Aba Caderno v4.1: listas agrupadas limpas, gestos de swipe com "Desfazer",
 * captura pelo FAB global (+) e zero poluição visual.
 */
@Composable
fun JournalTab(
    snapshot: Snapshot,
    entries: List<BulletJournal.Entry>,
    doneNow: List<AgendaItem>,
    toggling: String?,
    onToggleTask: (AgendaItem, Boolean) -> Unit,
    onOpenItem: (AgendaItem) -> Unit,
    onEditEntry: (BulletJournal.Entry) -> Unit,
    onOpenCapture: () -> Unit,
    onBulletChanged: () -> Unit,
    onUndoMessage: (message: String, actionLabel: String, onAction: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val locale = Locale("pt", "BR")
    val hhmm = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val doneIds = doneNow.mapNotNull { it.taskId }.toSet()

    var view by remember { mutableStateOf(JournalView.TODAY) }

    fun dayTitle(d: LocalDate): String = when (d) {
        today -> "Hoje"
        today.plusDays(1) -> "Amanhã"
        else -> d.dayOfWeek.getDisplayName(TextStyle.FULL, locale).removeSuffix("-feira")
            .replaceFirstChar { it.uppercase() } + ", " + d.format(DateTimeFormatter.ofPattern("dd/MM"))
    }

    fun toggleBulletWithUndo(entry: BulletJournal.Entry) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val updated = BulletJournal.toggleDone(context, entry.id) ?: return
        onBulletChanged()
        val msg = if (updated.symbol == BulletSymbol.DONE) "Concluída" else "Reaberta"
        onUndoMessage(msg, "Desfazer") {
            BulletJournal.toggleDone(context, entry.id)
            onBulletChanged()
        }
    }

    fun migrateTomorrowWithUndo(entry: BulletJournal.Entry) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val moved = BulletJournal.migrate(context, entry.id, targetDate = today.plusDays(1)) ?: return
        onBulletChanged()
        onUndoMessage("Migrada para amanhã", "Desfazer") {
            BulletJournal.undoMigrate(context, entry, moved.id)
            onBulletChanged()
        }
    }

    val agendaItems = snapshot.items.filter { it.taskId !in doneIds }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Barra segmentada de visões (1 única linha, altura confortável)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                JournalView.entries.forEach { v ->
                    val selected = view == v
                    val bg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        label = "segBg",
                    )
                    val fg by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "segFg",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                view = v
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = v.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = fg,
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
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.08f),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_migrate),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        "Pendências anteriores (${overdueBullet.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                overdueBullet.forEachIndexed { idx, e ->
                                    if (idx > 0) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onEditEntry(e) }
                                            .padding(vertical = 4.dp),
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(e.text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            e.date?.let {
                                                Text(
                                                    it.format(DateTimeFormatter.ofPattern("dd/MM")),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                        TextButton(onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val moved = BulletJournal.migrate(context, e.id, targetDate = today) ?: return@TextButton
                                            onBulletChanged()
                                            onUndoMessage("Migrada para hoje", "Desfazer") {
                                                BulletJournal.undoMigrate(context, e, moved.id)
                                                onBulletChanged()
                                            }
                                        }) { Text("Trazer") }
                                        TextButton(onClick = { toggleBulletWithUndo(e) }) {
                                            Icon(Icons.Rounded.Check, contentDescription = "Concluir", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val todayBullet = entries.filter { it.date == today }.sortedWith(
                    compareBy<BulletJournal.Entry>({ it.isClosed }, { !it.priority }, { it.reminderTime ?: LocalTime.MAX }, { it.createdAt }),
                )
                val todayAgenda = agendaItems.filter {
                    it.overdue || Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() == today
                }

                if (todayBullet.isEmpty() && todayAgenda.isEmpty()) {
                    item {
                        EmptyJournalCard(
                            iconRes = R.drawable.ic_journal,
                            title = "Tudo tranquilo por hoje",
                            subtitle = "Toque em + para anotar uma tarefa, evento, nota ou criar um aviso.",
                            actionLabel = "Anotar algo",
                            onAction = onOpenCapture,
                        )
                    }
                } else {
                    if (todayBullet.isNotEmpty()) {
                        item {
                            SectionLabel("Caderno hoje")
                        }
                        item {
                            GroupedSurfaceCard {
                                todayBullet.forEachIndexed { idx, e ->
                                    if (idx > 0) SubtleDivider()
                                    SwipeableBulletRow(
                                        entry = e,
                                        hhmm = hhmm,
                                        onToggleDone = { toggleBulletWithUndo(e) },
                                        onMigrateTomorrow = { migrateTomorrowWithUndo(e) },
                                        onClick = { onEditEntry(e) },
                                    )
                                }
                            }
                        }
                    }
                    if (todayAgenda.isNotEmpty()) {
                        item {
                            SectionLabel("Agenda e Todoist")
                        }
                        item {
                            GroupedSurfaceCard {
                                todayAgenda.forEachIndexed { idx, item ->
                                    if (idx > 0) SubtleDivider()
                                    GroupedAgendaRow(
                                        item = item,
                                        zone = zone,
                                        hhmm = hhmm,
                                        toggling = toggling,
                                        onToggle = onToggleTask,
                                        onOpen = onOpenItem,
                                    )
                                }
                            }
                        }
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
                            SectionLabel(dayTitle(d))
                        }
                        if (dayBullet.isEmpty() && dayAgenda.isEmpty()) {
                            item {
                                Text(
                                    "Dia livre",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        } else {
                            item {
                                GroupedSurfaceCard {
                                    var printed = 0
                                    dayBullet.forEach { e ->
                                        if (printed++ > 0) SubtleDivider()
                                        SwipeableBulletRow(
                                            entry = e,
                                            hhmm = hhmm,
                                            onToggleDone = { toggleBulletWithUndo(e) },
                                            onMigrateTomorrow = { migrateTomorrowWithUndo(e) },
                                            onClick = { onEditEntry(e) },
                                        )
                                    }
                                    dayAgenda.forEach { item ->
                                        if (printed++ > 0) SubtleDivider()
                                        GroupedAgendaRow(
                                            item = item,
                                            zone = zone,
                                            hhmm = hhmm,
                                            toggling = toggling,
                                            onToggle = onToggleTask,
                                            onOpen = onOpenItem,
                                        )
                                    }
                                }
                            }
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
                        EmptyJournalCard(
                            iconRes = R.drawable.ic_calendar,
                            title = "Nada no futuro ainda",
                            subtitle = "Use o botão + e escolha Futuro, ou toque em um item para agendar em outro mês.",
                            actionLabel = "Anotar algo",
                            onAction = onOpenCapture,
                        )
                    }
                }
                months.forEach { ym ->
                    val mb = futureBullet.filter { (it.futureMonth ?: YearMonth.from(it.date).toString()) == ym }
                    val ma = futureAgenda.filter { YearMonth.from(Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate()).toString() == ym }
                    item {
                        SectionLabel(BulletJournal.monthLabel(ym))
                    }
                    item {
                        GroupedSurfaceCard {
                            var printed = 0
                            mb.forEach { e ->
                                if (printed++ > 0) SubtleDivider()
                                SwipeableBulletRow(
                                    entry = e,
                                    hhmm = hhmm,
                                    onToggleDone = { toggleBulletWithUndo(e) },
                                    onMigrateTomorrow = { migrateTomorrowWithUndo(e) },
                                    onClick = { onEditEntry(e) },
                                )
                            }
                            ma.forEach { item ->
                                if (printed++ > 0) SubtleDivider()
                                GroupedAgendaRow(
                                    item = item,
                                    zone = zone,
                                    hhmm = hhmm,
                                    toggling = toggling,
                                    onToggle = onToggleTask,
                                    onOpen = onOpenItem,
                                )
                            }
                        }
                    }
                }
            }

            JournalView.NOTES -> {
                val notes = entries.filter { it.symbol == BulletSymbol.NOTE || it.inspire }.sortedByDescending { it.createdAt }
                if (notes.isEmpty()) {
                    item {
                        EmptyJournalCard(
                            iconRes = R.drawable.ic_lightbulb,
                            title = "Nenhuma nota guardada",
                            subtitle = "Guarde ideias rápidas, lembranças soltas e referências no botão +.",
                            actionLabel = "Anotar ideia",
                            onAction = onOpenCapture,
                        )
                    }
                } else {
                    item {
                        GroupedSurfaceCard {
                            notes.forEachIndexed { idx, e ->
                                if (idx > 0) SubtleDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .clickable { onEditEntry(e) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (e.inspire) MaterialTheme.colorScheme.tertiaryContainer
                                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (e.inspire) {
                                            Icon(
                                                painterResource(R.drawable.ic_lightbulb),
                                                contentDescription = "Ideia",
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        } else {
                                            Text(
                                                "–",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        e.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dica sutil de gestos no rodapé
        item {
            Text(
                "Deslize para a direita para concluir · esquerda para migrar · toque para editar",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableBulletRow(
    entry: BulletJournal.Entry,
    hhmm: DateTimeFormatter,
    onToggleDone: () -> Unit,
    onMigrateTomorrow: () -> Unit,
    onClick: () -> Unit,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    onToggleDone()
                    false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    if (!entry.isClosed) onMigrateTomorrow()
                    false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = !entry.isClosed,
        backgroundContent = {
            val dir = dismissState.dismissDirection
            val bg = when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.tertiaryContainer
                SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.secondaryContainer
                SwipeToDismissBoxValue.Settled -> Color.Transparent
            }
            val align = when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                else -> Alignment.CenterEnd
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bg)
                    .padding(horizontal = 20.dp),
                contentAlignment = align,
            ) {
                if (dir == SwipeToDismissBoxValue.StartToEnd) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "Concluir",
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                } else if (dir == SwipeToDismissBoxValue.EndToStart) {
                    Icon(
                        painterResource(R.drawable.ic_migrate),
                        contentDescription = "Migrar para amanhã",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        },
        content = {
            BulletRowContent(
                entry = entry,
                hhmm = hhmm,
                onToggleDone = onToggleDone,
                onClick = onClick,
            )
        },
    )
}

@Composable
internal fun BulletRowContent(
    entry: BulletJournal.Entry,
    hhmm: DateTimeFormatter,
    sourceBadge: String? = null,
    onToggleDone: () -> Unit,
    onClick: () -> Unit,
) {
    val muted = entry.isClosed || entry.symbol == BulletSymbol.NOTE
    val accentColor = when {
        entry.isClosed -> MaterialTheme.colorScheme.onSurfaceVariant
        entry.priority -> MaterialTheme.colorScheme.error
        entry.symbol == BulletSymbol.EVENT -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Filete de prioridade lateral (elegante e discreto)
        if (entry.priority && !entry.isClosed) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(MaterialTheme.colorScheme.error),
            )
        } else {
            Spacer(Modifier.width(3.dp))
        }

        // Alvo tátil >= 48dp para marcar como feito
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onToggleDone),
            contentAlignment = Alignment.Center,
        ) {
            BulletSymbolIndicator(entry.symbol, accentColor)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp, top = 10.dp, bottom = 10.dp)
                .alpha(if (entry.isClosed) 0.55f else 1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (entry.symbol == BulletSymbol.TASK && !entry.isClosed) FontWeight.SemiBold else FontWeight.Normal,
                textDecoration = if (entry.symbol == BulletSymbol.DONE) TextDecoration.LineThrough else null,
                color = if (muted && !entry.priority) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )

            val hasMeta = entry.reminderTime != null || entry.migratedTo != null || entry.futureMonth != null || entry.inspire || sourceBadge != null
            if (hasMeta) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entry.reminderTime?.let { t ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_alarm),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                t.format(hhmm),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (entry.inspire) {
                        Icon(
                            painterResource(R.drawable.ic_lightbulb),
                            contentDescription = "Ideia",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    entry.migratedTo?.let { dest ->
                        Text(
                            "→ $dest",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (entry.futureMonth != null) {
                        Text(
                            BulletJournal.monthLabel(entry.futureMonth),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (sourceBadge != null) {
                        Text(
                            sourceBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BulletSymbolIndicator(symbol: BulletSymbol, color: Color) {
    when (symbol) {
        BulletSymbol.TASK -> Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(2.dp, color, CircleShape),
        )
        BulletSymbol.DONE -> Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.tertiaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = "Concluída",
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(14.dp),
            )
        }
        BulletSymbol.EVENT -> Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color),
        )
        BulletSymbol.NOTE -> Box(
            modifier = Modifier
                .width(14.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurfaceVariant),
        )
        BulletSymbol.MIGRATED, BulletSymbol.SCHEDULED -> Icon(
            painterResource(R.drawable.ic_migrate),
            contentDescription = symbol.label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun GroupedAgendaRow(
    item: AgendaItem,
    zone: ZoneId,
    hhmm: DateTimeFormatter,
    toggling: String?,
    onToggle: (AgendaItem, Boolean) -> Unit,
    onOpen: (AgendaItem) -> Unit,
) {
    val isEvent = item.source == Source.CALENDAR
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(item) }
            .heightIn(min = 56.dp)
            .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        if (isEvent) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .width(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(item.color).copy(alpha = 0.18f))
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (item.dateOnly) "dia" else Instant.ofEpochMilli(item.startMillis).atZone(zone).format(hhmm),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            Checkbox(
                checked = false,
                enabled = toggling != item.taskId && item.taskId != null,
                onCheckedChange = { onToggle(item, true) },
                colors = CheckboxDefaults.colors(uncheckedColor = MaterialTheme.colorScheme.primary),
            )
        }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    item.overdue -> "Atrasada · ${item.source.label}"
                    isEvent -> "Agenda"
                    else -> item.source.label
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (item.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun GroupedSurfaceCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(content = content)
    }
}

@Composable
internal fun SubtleDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
    )
}

@Composable
internal fun EmptyJournalCard(
    iconRes: Int,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            FilledTonalButton(onClick = onAction, shape = RoundedCornerShape(50)) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(actionLabel)
            }
        }
    }
}
