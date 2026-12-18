package com.trevisolli.agendawidget.data

import android.content.Context
import com.trevisolli.agendawidget.smart.FailLog
import com.trevisolli.agendawidget.smart.NotionScanner
import com.trevisolli.agendawidget.smart.SuggestionStore
import com.trevisolli.agendawidget.smart.Summary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

object AgendaRepository {
    private fun cacheFile(context: Context) = File(context.filesDir, "snapshot.json")

    fun load(context: Context): Snapshot =
        Snapshot.fromJson(AtomicJson.readText(cacheFile(context)))

    fun save(context: Context, snapshot: Snapshot) {
        AtomicJson.writeText(cacheFile(context), snapshot.toJson())
    }

    private inline fun <T> safeCall(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    /** Busca todas as fontes em paralelo; uma fonte com erro não derruba as outras. */
    suspend fun refresh(context: Context): Snapshot = withContext(Dispatchers.IO) {
        val settings = Settings(context)
        val days = 31
        val items = mutableListOf<AgendaItem>()
        val errors = mutableListOf<String>()

        coroutineScope {
            val calDeferred = async { safeCall { CalendarSource.fetch(context, days) } }
            val todoistToken = settings.todoistToken
            val todoistDeferred = if (todoistToken.isNotBlank()) {
                async { safeCall { TodoistSource.fetch(todoistToken, days) } }
            } else null
            val weatherDeferred = if (settings.city.isNotBlank()) {
                async { safeCall { WeatherSource.refresh(context) } }
            } else null
            val artDeferred = if (settings.widgetTheme == WidgetTheme.ART) {
                async { safeCall { ArtSource.refreshIfDue(context) } }
            } else null
            val notionDeferred = if (settings.notionToken.isNotBlank()) {
                async { safeCall { NotionScanner.scan(context) } }
            } else null

            calDeferred.await()
                .onSuccess { items += it }
                .onFailure { errors += "Agenda: ${it.message?.take(120)}" }
            todoistDeferred?.await()
                ?.onSuccess { items += it }
                ?.onFailure { errors += "Todoist: ${it.message?.take(120)}" }
            weatherDeferred?.await()
                ?.onFailure { errors += "Tempo: ${it.message?.take(80)}" }
            artDeferred?.await()
                ?.onFailure { settings.artError = it.message?.take(120).orEmpty() }
            notionDeferred?.await()
                ?.onFailure { errors += "Notion: ${it.message?.take(120)}" }
        }

        currentCoroutineContext().ensureActive()
        errors.forEach { FailLog.add(context, it.substringBefore(':'), it.substringAfter(": ")) }
        // Atrasadas primeiro; depois por data, com itens de dia inteiro antes dos com hora.
        items.sortWith(compareBy<AgendaItem>({ !it.overdue }, { it.startMillis }, { !it.dateOnly }, { it.title }))
        val summary = Summary.build(context, items, errors)
        val snapshot = Snapshot(
            items = items,
            errors = errors,
            updatedAt = System.currentTimeMillis(),
            summary = summary,
            pendingSuggestions = SuggestionStore.all(context).size,
        )
        save(context, snapshot)
        snapshot
    }
}
