package com.trevisolli.agendawidget.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.ConfirmActivity
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Format
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.Birthdays
import com.trevisolli.agendawidget.smart.Briefing
import com.trevisolli.agendawidget.smart.BulletJournal
import com.trevisolli.agendawidget.smart.Parcels
import com.trevisolli.agendawidget.smart.QuickAction
import com.trevisolli.agendawidget.smart.QuickActions
import com.trevisolli.agendawidget.smart.Suggestion
import com.trevisolli.agendawidget.smart.SuggestionStore
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Rótulos curtos da triagem silenciosa dentro do Conselho do Dia (sem ruído quando zerado). */
internal fun silentTriageLabels(urgentBills: Int, overdueBullet: Int, pendingSuggestions: Int): List<String> = buildList {
    if (urgentBills > 0) add(if (urgentBills == 1) "1 conta vencendo" else "$urgentBills contas vencendo")
    if (overdueBullet > 0) add(if (overdueBullet == 1) "1 pendência de ontem" else "$overdueBullet pendências anteriores")
    if (pendingSuggestions > 0) add(if (pendingSuggestions == 1) "1 sugestão para revisar" else "$pendingSuggestions sugestões para revisar")
}

/** Aba Hoje v4.2: edição radical — direto no Conselho + triagem silenciosa + Seu dia na primeira dobra. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TodayTab(
    snapshot: Snapshot,
    briefings: List<Briefing.Entry>,
    doneNow: List<AgendaItem>,
    toggling: String?,
    busy: Boolean,
    briefBusy: Boolean,
    missingSetup: List<String>,
    waitingAudio: Int,
    bills: List<Bills.Bill>,
    birthdays: List<Birthdays.Person>,
    parcels: List<Parcels.Parcel>,
    suggestions: List<Suggestion>,
    bulletToday: List<BulletJournal.Entry>,
    overdueBulletCount: Int = 0,
    onOpenSettings: () -> Unit,
    onRetryAudio: () -> Unit,
    onPrepareDay: () -> Unit,
    onToggleTask: (AgendaItem, Boolean) -> Unit,
    onOpenItem: (AgendaItem) -> Unit,
    onEditEntry: (BulletJournal.Entry) -> Unit,
    onOpenCapture: () -> Unit,
    onListsChanged: (alsoRefreshAgenda: Boolean) -> Unit,
    onBulletChanged: () -> Unit,
    onOpenJournal: () -> Unit,
    onUndoMessage: (message: String, actionLabel: String, onAction: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val today = LocalDate.now()
    val urgentBillsCount = remember(bills, today) { bills.count { it.due != null && it.due.isBefore(today.plusDays(1)) } }
    val hasUrgentBill = urgentBillsCount > 0

    var billsExpanded by remember(bills.size, hasUrgentBill) { mutableStateOf(bills.size <= 2 || hasUrgentBill) }
    var parcelsExpanded by remember { mutableStateOf(false) }
    var suggestionsExpanded by remember { mutableStateOf(false) }
    var inspectingBill by remember { mutableStateOf<Bills.Bill?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (missingSetup.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                onClick = onOpenSettings,
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Vamos terminar de configurar?",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            missingSetup.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        )
                    }
                    Icon(
                        Icons.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (waitingAudio > 0) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_alarm),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        if (waitingAudio == 1) "1 áudio esperando a IA" else "$waitingAudio áudios esperando a IA",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    TextButton(onClick = onRetryAudio) { Text("Tentar agora") }
                }
            }
        }

        DayUnifiedSection(
            snapshot = snapshot,
            briefings = briefings,
            doneNow = doneNow,
            bulletToday = bulletToday,
            urgentBillsCount = urgentBillsCount,
            overdueBulletCount = overdueBulletCount,
            pendingSuggestionsCount = suggestions.size,
            toggling = toggling,
            busy = briefBusy,
            onPrepare = onPrepareDay,
            onOpenBills = { billsExpanded = true },
            onOpenSuggestions = { suggestionsExpanded = true },
            onToggleTask = onToggleTask,
            onOpenItem = onOpenItem,
            onEditEntry = onEditEntry,
            onOpenCapture = onOpenCapture,
            onOpenJournal = onOpenJournal,
            onToggleBullet = { e ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                val updated = BulletJournal.toggleDone(context, e.id) ?: return@DayUnifiedSection
                onBulletChanged()
                val msg = if (updated.symbol == BulletJournal.BulletSymbol.DONE) "Concluída" else "Reaberta"
                onUndoMessage(msg, "Desfazer") {
                    BulletJournal.toggleDone(context, e.id)
                    onBulletChanged()
                }
            },
        )

        if (bills.isNotEmpty()) {
            CollapsibleCard(
                title = "Contas a pagar",
                iconRes = R.drawable.ic_wallet,
                count = bills.size,
                urgent = hasUrgentBill,
                expanded = billsExpanded,
                onToggle = { billsExpanded = !billsExpanded },
            ) {
                val sorted = bills.sortedBy { it.due ?: LocalDate.MAX }
                sorted.forEachIndexed { idx, b ->
                    if (idx > 0) SubtleDivider()
                    val urgent = b.due != null && b.due.isBefore(today.plusDays(1))
                    val hasPdf = remember(b.id, b.attachmentPath) { Bills.attachmentFile(context, b) != null }
                    val originLine = remember(b.id, b.origin, b.senderAddress, b.payee, hasPdf) {
                        buildList {
                            Bills.originSummary(b)?.let { add(it) }
                            if (hasPdf) add("PDF salvo")
                        }.joinToString(" · ").ifBlank { null }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { inspectingBill = b }
                            .background(
                                if (urgent) MaterialTheme.colorScheme.error.copy(alpha = 0.06f)
                                else Color.Transparent,
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Bills.badge(b),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                Bills.dueStatus(b.due, today).replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(Bills.displayName(b), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Bills.subtitle(b)?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                originLine?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                        maxLines = 1,
                                    )
                                }
                            }
                            b.value?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Bills.copyActions(b).forEachIndexed { aIdx, action ->
                                if (aIdx == 0) {
                                    Button(
                                        onClick = { QuickActions.launch(context, action) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    ) { Text(action.label) }
                                } else {
                                    OutlinedButton(
                                        onClick = { QuickActions.launch(context, action) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    ) { Text(action.label) }
                                }
                            }
                            if (hasPdf) {
                                TextButton(onClick = {
                                    if (!Bills.openAttachment(context, b)) {
                                        Toast.makeText(context, "Nenhum leitor de PDF encontrado.", Toast.LENGTH_SHORT).show()
                                    }
                                }) {
                                    Icon(painterResource(R.drawable.ic_journal), contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("PDF")
                                }
                            }
                            TextButton(onClick = { inspectingBill = b }) {
                                Icon(painterResource(R.drawable.ic_link), contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Origem")
                            }
                            TextButton(onClick = {
                                context.startActivity(
                                    Intent(context, ConfirmActivity::class.java).putExtra(ConfirmActivity.EXTRA_BILL_ID, b.id),
                                )
                            }) {
                                Icon(painterResource(R.drawable.ic_alarm), contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Lembrar")
                            }
                            TextButton(onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                Bills.markPaid(context, b.id)
                                Toast.makeText(
                                    context,
                                    "Salvo na memória de gastos: ${Bills.displayName(b)}" + (b.value?.let { " ($it)" } ?: ""),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                onListsChanged(false)
                            }) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Paga", color = MaterialTheme.colorScheme.primary)
                            }
                            TextButton(onClick = {
                                Bills.dismiss(context, b.id)
                                Toast.makeText(context, "Conta ignorada", Toast.LENGTH_SHORT).show()
                                onListsChanged(false)
                            }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Ignorar", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        if (birthdays.isNotEmpty()) {
            GroupedSurfaceCard {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_cake),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text("Aniversários hoje", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                birthdays.forEachIndexed { idx, b ->
                    if (idx > 0) SubtleDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            b.name + (b.age?.let { " · $it anos" } ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = {
                                QuickActions.launch(
                                    context,
                                    QuickAction(QuickAction.WHATSAPP, "", b.name, Birthdays.greeting(b)),
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) { Text("Parabéns") }
                    }
                }
            }
        }

        if (parcels.isNotEmpty()) {
            CollapsibleCard(
                title = "Encomendas",
                iconRes = R.drawable.ic_package,
                count = parcels.size,
                urgent = false,
                expanded = parcelsExpanded,
                onToggle = { parcelsExpanded = !parcelsExpanded },
            ) {
                parcels.forEachIndexed { idx, p ->
                    if (idx > 0) SubtleDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.code, style = MaterialTheme.typography.titleSmall)
                            Text(
                                p.origin,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        TextButton(onClick = {
                            QuickActions.launch(context, QuickAction(QuickAction.TRACK, "", p.code))
                        }) { Text("Rastrear") }
                        IconButton(onClick = {
                            Parcels.remove(context, p.code)
                            onListsChanged(false)
                        }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Remover encomenda",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        if (suggestions.isNotEmpty()) {
            CollapsibleCard(
                title = "Sugestões para revisar",
                iconRes = R.drawable.ic_sparkle,
                count = suggestions.size,
                urgent = false,
                expanded = suggestionsExpanded,
                onToggle = { suggestionsExpanded = !suggestionsExpanded },
            ) {
                suggestions.forEachIndexed { idx, s ->
                    if (idx > 0) SubtleDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable {
                                    context.startActivity(
                                        Intent(context, ConfirmActivity::class.java).putExtra(ConfirmActivity.EXTRA_SUGGESTION_ID, s.id),
                                    )
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(s.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOfNotNull(Format.suggestionWhen(s.date, s.time), s.origin).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        IconButton(onClick = {
                            SuggestionStore.remove(context, s.id)
                            onListsChanged(true)
                        }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Descartar sugestão",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (suggestions.size > 1) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = {
                            SuggestionStore.clear(context)
                            onListsChanged(true)
                        }) { Text("Limpar todas") }
                    }
                }
            }
        }

        Text(
            "Atualizado às ${Format.updatedAt(snapshot.updatedAt)}" + if (busy) " · atualizando…" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
    }

    inspectingBill?.let { b ->
        BillOriginSheet(
            bill = b,
            onDismiss = { inspectingBill = null },
            onMarkPaid = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                Bills.markPaid(context, b.id)
                Toast.makeText(
                    context,
                    "Salvo na memória de gastos: ${Bills.displayName(b)}" + (b.value?.let { " ($it)" } ?: ""),
                    Toast.LENGTH_SHORT,
                ).show()
                inspectingBill = null
                onListsChanged(false)
            },
            onIgnore = {
                Bills.dismiss(context, b.id)
                Toast.makeText(context, "Conta ignorada", Toast.LENGTH_SHORT).show()
                inspectingBill = null
                onListsChanged(false)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayUnifiedSection(
    snapshot: Snapshot,
    briefings: List<Briefing.Entry>,
    doneNow: List<AgendaItem>,
    bulletToday: List<BulletJournal.Entry>,
    urgentBillsCount: Int,
    overdueBulletCount: Int,
    pendingSuggestionsCount: Int,
    toggling: String?,
    busy: Boolean,
    onPrepare: () -> Unit,
    onOpenBills: () -> Unit,
    onOpenSuggestions: () -> Unit,
    onToggleTask: (AgendaItem, Boolean) -> Unit,
    onOpenItem: (AgendaItem) -> Unit,
    onEditEntry: (BulletJournal.Entry) -> Unit,
    onOpenCapture: () -> Unit,
    onOpenJournal: () -> Unit,
    onToggleBullet: (BulletJournal.Entry) -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val brief = briefings.firstOrNull { dateOf(it.time) == today }
    val doneIds = doneNow.mapNotNull { it.taskId }.toSet()
    val dayItems = snapshot.items.filter { it.overdue || dateOf(it.startMillis) == today }
    val agendaTasks = dayItems.filter { it.source != Source.CALENDAR && it.taskId !in doneIds }
    val agendaEvents = dayItems.filter { it.source == Source.CALENDAR }
    val openBullet = bulletToday.filterNot { it.isClosed }
    val closedBullet = bulletToday.filter { it.isClosed }
    val triageItems = buildList {
        val labels = silentTriageLabels(urgentBillsCount, overdueBulletCount, pendingSuggestionsCount)
        var i = 0
        if (urgentBillsCount > 0) add(Triple(labels[i++], true, onOpenBills))
        if (overdueBulletCount > 0) add(Triple(labels[i++], false, onOpenJournal))
        if (pendingSuggestionsCount > 0) add(Triple(labels[i], false, onOpenSuggestions))
    }

    val hhmm = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val locale = remember { Locale("pt", "BR") }
    val name = remember(snapshot.updatedAt) { Settings(context).userName }
    val hour = LocalTime.now().hour
    val hello = when (hour) {
        in 5..11 -> "Buongiorno"
        in 12..17 -> "Buon pomeriggio"
        else -> "Buonasera"
    } + if (name.isNotBlank()) ", $name" else ""
    val weather = remember(snapshot.updatedAt) { WeatherSource.load(context) }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Image(painterResource(R.drawable.mascot), contentDescription = null, modifier = Modifier.size(64.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(hello, style = MaterialTheme.typography.headlineMedium)
            Text(
                today.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", locale)).replaceFirstChar { it.uppercase() } +
                    (weather?.let { " · ${it.label}" } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    // Conselho do dia editorial — sem botão pesado, com triagem silenciosa viva
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_sparkle),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "CONSELHO DO DIA" + (brief?.let { " · ${it.slot.label.lowercase()}" } ?: ""),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.weight(1f))
                if (busy) {
                    Text(
                        "Escrevendo…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                } else if (brief != null || snapshot.summary.isNotBlank()) {
                    IconButton(
                        onClick = onPrepare,
                        enabled = !busy,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Atualizar conselho",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            val advice = brief?.text ?: snapshot.summary.ifBlank { "Ainda não preparei o resumo de hoje." }
            Text(
                advice,
                style = if (advice.length > 120) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(end = 8.dp),
            )
            if (brief == null && snapshot.summary.isBlank() && !busy) {
                FilledTonalButton(
                    onClick = onPrepare,
                    shape = RoundedCornerShape(50),
                ) {
                    Text("Preparar meu dia")
                }
            }
            if (triageItems.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.14f),
                    modifier = Modifier.padding(end = 8.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    triageItems.forEach { (label, urgent, onClick) ->
                        Surface(
                            onClick = onClick,
                            shape = RoundedCornerShape(50),
                            color = if (urgent) MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (urgent) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    // Lista unificada "Seu dia" direto na primeira dobra
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Seu dia", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        TextButton(onClick = onOpenJournal) {
            Text("Caderno")
            Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }

    val allEmpty = agendaEvents.isEmpty() && agendaTasks.isEmpty() && openBullet.isEmpty() && doneNow.isEmpty() && closedBullet.isEmpty()
    if (allEmpty) {
        EmptyJournalCard(
            iconRes = R.drawable.ic_calendar,
            title = "Tudo livre por hoje",
            subtitle = "Aproveite o respiro ou toque em + para anotar algo rápido.",
            actionLabel = "Anotar algo",
            onAction = onOpenCapture,
        )
    } else {
        GroupedSurfaceCard {
            var printed = 0
            agendaEvents.forEach { e ->
                if (printed++ > 0) SubtleDivider()
                GroupedAgendaRow(item = e, zone = zone, hhmm = hhmm, toggling = toggling, onToggle = onToggleTask, onOpen = onOpenItem)
            }
            openBullet.forEach { e ->
                if (printed++ > 0) SubtleDivider()
                BulletRowContent(
                    entry = e,
                    hhmm = hhmm,
                    sourceBadge = "Caderno",
                    onToggleDone = { onToggleBullet(e) },
                    onClick = { onEditEntry(e) },
                )
            }
            agendaTasks.forEach { t ->
                if (printed++ > 0) SubtleDivider()
                GroupedAgendaRow(item = t, zone = zone, hhmm = hhmm, toggling = toggling, onToggle = onToggleTask, onOpen = onOpenItem)
            }
            doneNow.forEach { t ->
                if (printed++ > 0) SubtleDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(0.6f)
                        .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = true, enabled = toggling != t.taskId, onCheckedChange = { onToggleTask(t, false) })
                    Text(
                        t.title,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = TextDecoration.LineThrough,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            closedBullet.forEach { e ->
                if (printed++ > 0) SubtleDivider()
                BulletRowContent(
                    entry = e,
                    hhmm = hhmm,
                    sourceBadge = "Caderno",
                    onToggleDone = { onToggleBullet(e) },
                    onClick = { onEditEntry(e) },
                )
            }
        }
    }
}

@Composable
private fun CollapsibleCard(
    title: String,
    iconRes: Int,
    count: Int,
    urgent: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    tint = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (urgent) MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        "$count",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (urgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Recolher" else "Expandir",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    )
                    content()
                }
            }
        }
    }
}
