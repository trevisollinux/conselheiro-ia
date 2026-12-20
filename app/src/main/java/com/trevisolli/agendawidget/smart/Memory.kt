package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.AtomicJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Memória pessoal: "lembra que a senha do Wi-Fi da mãe é…". Fica só no celular e vai para a IA como contexto. */
object Memory {
    data class Fact(val id: String = UUID.randomUUID().toString(), val text: String, val time: Long = System.currentTimeMillis())

    private const val MAX = 200
    private val STOPWORDS = setOf(
        "qual", "quais", "como", "esta", "estao", "tenho", "hoje", "amanha", "ontem", "agora",
        "sobre", "para", "pelo", "pela", "isso", "esse", "essa", "aqui", "onde", "quando",
        "quanto", "quem", "porque", "voce", "pode", "fazer", "algum", "alguma", "algo", "tudo",
        "mais", "menos", "muito", "minha", "meu", "meus", "minhas", "semana", "agenda", "tarefa",
    )
    private fun file(context: Context) = File(context.filesDir, "memory.json")

    @Synchronized
    fun all(context: Context): List<Fact> = runCatching {
        val raw = AtomicJson.readText(file(context)) ?: return emptyList()
        val arr = JSONArray(raw)
        List(arr.length()) { arr.getJSONObject(it) }.map { Fact(it.getString("id"), it.getString("text"), it.optLong("time")) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(context: Context, text: String): Fact {
        val clean = text.replace(Regex("[\\r\\n<>]+"), " ").replace(Regex("\\s+"), " ").trim().take(240)
            .replaceFirstChar { it.uppercase() }
        val f = Fact(text = clean)
        save(context, (all(context).filterNot { it.text.equals(f.text, ignoreCase = true) } + f).takeLast(MAX))
        return f
    }

    @Synchronized
    fun remove(context: Context, id: String) = save(context, all(context).filterNot { it.id == id })

    /** Apaga o que mais parece com o texto (para "esquece a senha do Wi-Fi"). */
    @Synchronized
    fun forget(context: Context, about: String): Fact? {
        val words = BillDetails.norm(about).split(Regex("\\W+")).filter { it.length > 2 && it !in STOPWORDS }
        if (words.isEmpty()) return null
        val hit = all(context).maxByOrNull { f -> words.count { BillDetails.norm(f.text).contains(it) } }
            ?.takeIf { f -> words.count { BillDetails.norm(f.text).contains(it) } > 0 } ?: return null
        remove(context, hit.id)
        return hit
    }

    /** Sem IA: o fato que mais compartilha palavras significativas (por palavra inteira) com a pergunta. */
    fun search(context: Context, question: String): Fact? = matchFact(all(context), question)

    internal fun matchFact(facts: List<Fact>, question: String): Fact? {
        val words = BillDetails.norm(question).split(Regex("\\W+")).filter { it.length > 3 && it !in STOPWORDS }
        if (words.isEmpty()) return null
        return facts.maxByOrNull { f ->
            val tokens = BillDetails.norm(f.text).split(Regex("\\W+")).toSet()
            words.count { it in tokens }
        }?.takeIf { f ->
            val tokens = BillDetails.norm(f.text).split(Regex("\\W+")).toSet()
            words.count { it in tokens } >= 1
        }
    }

    fun promptBlock(context: Context): String {
        val facts = all(context)
        if (facts.isEmpty()) return ""
        return "Memória do usuário (fatos que ele pediu para guardar):\n" + facts.joinToString("\n") { "- ${it.text}" } + "\n"
    }

    private fun save(context: Context, list: List<Fact>) = AtomicJson.writeText(
        file(context),
        JSONArray().apply { list.forEach { put(JSONObject().put("id", it.id).put("text", it.text).put("time", it.time)) } }.toString(),
    )
}
