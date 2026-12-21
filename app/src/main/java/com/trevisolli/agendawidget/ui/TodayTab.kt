package com.trevisolli.agendawidget.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.trevisolli.agendawidget.ConfirmActivity
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.VoiceActivity
import com.trevisolli.agendawidget.smart.BulletJournal
import com.trevisolli.agendawidget.data.AgendaItem
import com.trevisolli.agendawidget.data.Format
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.Snapshot
import com.trevisolli.agendawidget.data.Source
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.smart.Bills
import com.trevisolli.agendawidget.smart.Birthdays
import com.trevisolli.agendawidget.smart.Briefing
import com.trevisolli.agendawidget.smart.Parcels
import com.trevisolli.agendawidget.smart.QuickAction
import com.trevisolli.agendawidget.smart.QuickActions
import com.trevisolli.agendawidget.smart.Suggestion
import com.trevisolli.agendawidget.smart.SuggestionStore
import com.trevisolli.agendawidget.smart.VoiceQueue
import com.trevisolli.agendawidget.ui.settings.SettingsSection
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Aba Hoje: conselho do dia, compromissos/tarefas de hoje, contas (BolePix), aniversários, encomendas e sugestões. */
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
    onOpenSettings: () -> Unit,
    onRetryAudio: () -> Unit,
    onPrepareDay: () -> Unit,
    onToggleTask: (AgendaItem, Boolean) -> Unit,
    onOpenItem: (AgendaItem) -> Unit,
    onListsChanged: (alsoRefreshAgenda: Boolean) -> Unit,
    onBulletChanged: () -> Unit,
    onOpenJournal: () -> Unit,
) {
    val context = LocalContext.current
    var showAllSuggestions by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (missingSetup.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onOpenSettings() },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("🎩", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Vamos terminar de configurar?", fontWeight = FontWeight.Bold)
                        Text(missingSetup.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Abrir ›", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (waitingAudio > 0) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "⏳ " + if (waitingAudio == 1) "1 áudio esperando a IA" else "$waitingAudio áudios esperando a IA",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onRetryAudio) { Text("Tentar agora") }
                }
            }
        }

        DayCard(
            snapshot = snapshot,
            briefings = briefings,
            doneNow = doneNow,
            toggling = toggling,
            busy = briefBusy,
            onPrepare = onPrepareDay,
            onToggle = onToggleTask,
            onOpen = onOpenItem,
        )

        OutlinedButton(
            onClick = { context.startActivity(VoiceActivity.conversationIntent(context)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("🎤 Conversar por voz") }

        SettingsSection("📓 No caderno hoje") {
            val openBullet = bulletToday.filterNot { it.isClosed }
            val hhmm = DateTimeFormatter.ofPattern("HH:mm")
            if (openBullet.isEmpty()) {
                Text(
                    "Nada pendente no Bullet Journal para hoje.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                openBullet.take(5).forEach { e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (e.priority) "* " else "") + e.symbol.glyph,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (e.priority) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                BulletJournal.toggleDone(context, e.id)
                                onBulletChanged()
                            }.padding(end = 10.dp, top = 4.dp, bottom = 4.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(e.text, style = MaterialTheme.typography.bodyMedium)
                            e.reminderTime?.let {
                                Text("⏰ ${it.format(hhmm)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            TextButton(onClick = onOpenJournal) {
                Text(if (openBullet.isEmpty()) "➕ Anotar ou criar aviso no caderno ›" else "Abrir caderno ›")
            }
        }

        if (bills.isNotEmpty()) {
            SettingsSection("💸 Contas a pagar") {
                val today = LocalDate.now()
                bills.sortedBy { it.due ?: LocalDate.MAX }.forEach { b ->
                    val urgent = b.due != null && b.due.isBefore(today.plusDays(1))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (urgent) MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
                            else MaterialTheme.colorScheme.background,
                        ),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                                Bills.copyActions(b).forEachIndexed { idx, action ->
                                    if (idx == 0) {
                                        Button(onClick = { QuickActions.launch(context, action) }) { Text(action.label) }
                                    } else {
                                        OutlinedButton(onClick = { QuickActions.launch(context, action) }) { Text(action.label) }
                                    }
                                }
                                TextButton(onClick = {
                                    context.startActivity(
                                        Intent(context, ConfirmActivity::class.java).putExtra(ConfirmActivity.EXTRA_BILL_ID, b.id),
                                    )
                                }) { Text("⏰ Lembrar") }
                                TextButton(onClick = {
                                    Bills.markPaid(context, b.id)
                                    Toast.makeText(
                                        context,
                                        "✓ Salvo na memória de gastos: ${Bills.displayName(b)}" + (b.value?.let { " ($it)" } ?: ""),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    onListsChanged(false)
                                }) { Text("✓ Paga", color = MaterialTheme.colorScheme.primary) }
                                TextButton(onClick = {
                                    Bills.dismiss(context, b.id)
                                    Toast.makeText(context, "Conta ignorada", Toast.LENGTH_SHORT).show()
                                    onListsChanged(false)
                                }) { Text("✕ Ignorar", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        }

        if (birthdays.isNotEmpty()) {
            SettingsSection("🎂 Aniversários hoje") {
                birthdays.forEach { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            b.name + (b.age?.let { " · $it anos" } ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            QuickActions.launch(
                                context,
                                QuickAction(QuickAction.WHATSAPP, "", b.name, Birthdays.greeting(b)),
                            )
                        }) { Text("🎉 Parabéns") }
                    }
                }
            }
        }

        if (parcels.isNotEmpty()) {
            SettingsSection("📦 Encomendas") {
                parcels.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.code, style = MaterialTheme.typography.titleSmall)
                            Text(p.origin, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        TextButton(onClick = {
                            QuickActions.launch(context, QuickAction(QuickAction.TRACK, "", p.code))
                        }) { Text("Rastrear") }
                        IconButton(onClick = {
                            Parcels.remove(context, p.code)
                            onListsChanged(false)
                        }) { Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }

        if (suggestions.isNotEmpty()) {
            SettingsSection("📌 Sugestões para revisar") {
                val shown = if (showAllSuggestions) suggestions else suggestions.take(3)
                shown.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).clickable {
                                context.startActivity(
                                    Intent(context, ConfirmActivity::class.java).putExtra(ConfirmActivity.EXTRA_SUGGESTION_ID, s.id),
                                )
                            }.padding(vertical = 6.dp),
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
                        }) { Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                Row {
                    if (suggestions.size > 3) {
                        TextButton(onClick = { showAllSuggestions = !showAllSuggestions }) {
                            Text(if (showAllSuggestions) "Mostrar menos" else "Ver todas (${suggestions.size})")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        SuggestionStore.clear(context)
                        onListsChanged(true)
                    }) { Text("Limpar todas") }
                }
            }
        }

        Text(
            "Atualizado às ${Format.updatedAt(snapshot.updatedAt)}" + if (busy) " · atualizando…" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DayCard(
    snapshot: Snapshot,
    briefings: List<Briefing.Entry>,
    doneNow: List<AgendaItem>,
    toggling: String?,
    busy: Boolean,
    onPrepare: () -> Unit,
    onToggle: (AgendaItem, Boolean) -> Unit,
    onOpen: (AgendaItem) -> Unit = {},
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val brief = briefings.firstOrNull { dateOf(it.time) == today }
    val doneIds = doneNow.mapNotNull { it.taskId }.toSet()
    val dayItems = snapshot.items.filter { it.overdue || dateOf(it.startMillis) == today }
    val tasks = dayItems.filter { it.source != Source.CALENDAR && it.taskId !in doneIds }
    val events = dayItems.filter { it.source == Source.CALENDAR }
    val overdue = tasks.count { it.overdue }
    val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    val locale = Locale("pt", "BR")
    val name = remember(snapshot.updatedAt) { Settings(context).userName }
    val hour = LocalTime.now().hour
    val hello = when (hour) {
        in 5..11 -> "Buongiorno"
        in 12..17 -> "Buon pomeriggio"
        else -> "Buonasera"
    } + if (name.isNotBlank()) ", $name" else ""
    val weather = remember(snapshot.updatedAt) { WeatherSource.load(context) }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Image(painterResource(R.drawable.mascot), contentDescription = null, modifier = Modifier.size(72.dp))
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "✦ CONSELHO DO DIA" + (brief?.let { " · ${it.slot.label.lowercase()}" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
            )
            val advice = brief?.text ?: snapshot.summary.ifBlank { "Ainda não preparei o resumo de hoje." }
            Text(
                advice,
                style = if (advice.length > 120) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Button(
                onClick = onPrepare,
                enabled = !busy,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) { Text(if (busy) "Escrevendo…" else if (brief == null) "Preparar meu dia" else "Conversar de novo") }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Pill("${events.size}", if (events.size == 1) "evento" else "eventos", Color(0xFFE6E0F5), Modifier.weight(1f))
        Pill("${tasks.size - overdue}", if (tasks.size - overdue == 1) "tarefa" else "tarefas", Color(0xFFFCE3CF), Modifier.weight(1f))
        if (overdue > 0) Pill("$overdue", if (overdue == 1) "atrasada" else "atrasadas", Color(0xFFF6D9D4), Modifier.weight(1f))
        else Pill("${doneNow.size}", if (doneNow.size == 1) "feita" else "feitas", Color(0xFFD9EEDF), Modifier.weight(1f))
    }

    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Para hoje", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
            if (tasks.isEmpty() && events.isEmpty() && doneNow.isEmpty()) {
                Text(
                    "Nada pendente. Aproveite o dia 🍃",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            events.forEach { e ->
                ItemRowCard(tint = Color(e.color).copy(alpha = 0.14f), onClick = { onOpen(e) }) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Color(e.color).copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (e.dateOnly) "dia" else Instant.ofEpochMilli(e.startMillis).atZone(zone).format(hhmm),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text("Agenda", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            tasks.forEach { t ->
                ItemRowCard(
                    tint = if (t.overdue) MaterialTheme.colorScheme.error.copy(alpha = 0.08f) else MaterialTheme.colorScheme.background,
                    onClick = { onOpen(t) },
                ) {
                    Checkbox(
                        checked = false,
                        enabled = toggling != t.taskId && t.taskId != null,
                        onCheckedChange = { onToggle(t, true) },
                        colors = CheckboxDefaults.colors(uncheckedColor = MaterialTheme.colorScheme.primary),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (t.overdue) "Atrasada · ${Format.subtitle(t).substringAfter("Atrasada · ")}" else t.source.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (t.overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            doneNow.forEach { t ->
                ItemRowCard(tint = Color(0xFFD9EEDF).copy(alpha = 0.5f)) {
                    Checkbox(checked = true, enabled = toggling != t.taskId, onCheckedChange = { onToggle(t, false) })
                    Text(
                        t.title,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = TextDecoration.LineThrough,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (doneNow.isNotEmpty()) {
                Text(
                    "Concluiu sem querer? Desmarque que ela volta no Todoist.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Pill(number: String, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(color).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(number, style = MaterialTheme.typography.headlineSmall, color = Color(0xFF2A2124))
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFF5A4B4E))
    }
}

@Composable
private fun ItemRowCard(
    tint: Color,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tint)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
