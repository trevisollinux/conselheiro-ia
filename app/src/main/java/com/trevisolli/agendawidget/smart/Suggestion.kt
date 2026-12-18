package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.AtomicJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

enum class Kind { EVENT, TASK }

data class Suggestion(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val date: LocalDate?,
    val time: LocalTime?,
    val durationMin: Int = 60,
    val kind: Kind,
    /** De onde veio: "Compartilhado", "WhatsApp"… */
    val origin: String,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** Resposta curta sugerida pela IA e a conversa para onde vai (WhatsApp). */
    val reply: String? = null,
    val replyTo: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("date", date?.toString() ?: JSONObject.NULL)
        .put("time", time?.toString() ?: JSONObject.NULL)
        .put("duration", durationMin)
        .put("kind", kind.name)
        .put("origin", origin)
        .put("text", text)
        .put("createdAt", createdAt)
        .put("reply", reply ?: JSONObject.NULL)
        .put("replyTo", replyTo ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = Suggestion(
            id = o.getString("id"),
            title = o.getString("title"),
            date = if (o.isNull("date")) null else LocalDate.parse(o.getString("date")),
            time = if (o.isNull("time")) null else LocalTime.parse(o.getString("time")),
            durationMin = o.optInt("duration", 60),
            kind = Kind.valueOf(o.getString("kind")),
            origin = o.optString("origin"),
            text = o.optString("text"),
            createdAt = o.optLong("createdAt"),
            reply = if (o.isNull("reply")) null else o.optString("reply").ifBlank { null },
            replyTo = if (o.isNull("replyTo")) null else o.optString("replyTo").ifBlank { null },
        )
    }
}

/** Sugestões pendentes de revisão (detectadas nas notificações). */
object SuggestionStore {
    private const val MAX = 30
    private fun file(context: Context) = File(context.filesDir, "suggestions.json")

    @Synchronized
    fun all(context: Context): List<Suggestion> {
        val raw = AtomicJson.readText(file(context)) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { Suggestion.fromJson(arr.getJSONObject(it)) }.filterNot { expired(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Some sozinha: data/hora que já passou há mais de 1h, ou sem data e com mais de 5 dias. */
    internal fun expired(s: Suggestion, now: LocalDateTime = LocalDateTime.now(), nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (s.date != null) {
            if (s.date.isBefore(now.toLocalDate())) return true
            if (s.time != null) return LocalDateTime.of(s.date, s.time).isBefore(now.minusHours(1))
            return false
        }
        return nowMillis - s.createdAt > 5 * 86_400_000L
    }

    @Synchronized
    fun clear(context: Context) = save(context, emptyList())

    fun get(context: Context, id: String): Suggestion? = all(context).firstOrNull { it.id == id }

    /** Retorna false se já existia uma sugestão com o mesmo texto. */
    @Synchronized
    fun add(context: Context, s: Suggestion): Boolean {
        val current = all(context)
        if (current.any { it.text == s.text && it.origin == s.origin && it.date == s.date && it.time == s.time }) return false
        save(context, (listOf(s) + current).take(MAX))
        return true
    }

    @Synchronized
    fun remove(context: Context, id: String) = save(context, all(context).filterNot { it.id == id })

    private fun save(context: Context, list: List<Suggestion>) {
        AtomicJson.writeText(file(context), JSONArray().apply { list.forEach { put(it.toJson()) } }.toString())
    }
}
