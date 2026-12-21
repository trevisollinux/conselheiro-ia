package com.trevisolli.agendawidget.smart

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Guarda o botão "Responder" das notificações do WhatsApp (e afins) para o Consigliere responder sem abrir o app.
 * Fica só na memória: some se o Android encerrar o app (aí cai no plano B, abrir o WhatsApp com o texto).
 */
object ReplyHub {
    private data class Entry(val action: Notification.Action, val time: Long)

    private val map = java.util.concurrent.ConcurrentHashMap<String, Entry>()
    private const val TTL = 12 * 3600_000L
    private const val MAX_ENTRIES = 50

    fun key(sender: String) = BillDetails.norm(sender).substringBefore(" (").trim()

    fun remember(sender: String, n: Notification) {
        val action = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true } ?: return
        val k = key(sender)
        if (k.length < 2) return
        val now = System.currentTimeMillis()
        map.entries.removeIf { now - it.value.time > TTL }
        if (map.size >= MAX_ENTRIES && !map.containsKey(k)) {
            map.entries.minByOrNull { it.value.time }?.let { map.remove(it.key) }
        }
        map[k] = Entry(action, now)
    }

    fun remove(sender: String) {
        val k = key(sender)
        if (k.length >= 2) map.remove(k)
    }

    /** Conversa que dá para responder pelo nome (exato ou palavra inteira sem ambiguidade). */
    fun has(name: String): Boolean = find(name) != null

    private fun find(name: String): Entry? {
        val q = key(name)
        if (q.length < 2) return null
        val now = System.currentTimeMillis()
        map.entries.removeIf { now - it.value.time > TTL }
        map[q]?.let { return it }
        // Evita enviar resposta silenciosamente para a pessoa errada em nomes parciais ou ambíguos ("ana" -> "mariana").
        val qTokens = q.split(Regex("\\s+")).filter { it.length >= 2 }
        if (qTokens.isEmpty()) return null
        val matches = map.entries.filter { (k, _) ->
            val kTokens = k.split(Regex("\\s+")).filter { it.length >= 2 }
            qTokens.all { it in kTokens } || (kTokens.isNotEmpty() && kTokens.all { it in qTokens })
        }
        return if (matches.size == 1) matches.single().value else null
    }

    /** Envia a resposta pela própria notificação. Devolve false se não tem como (aí use o plano B). */
    fun send(context: Context, name: String, text: String): Boolean {
        val e = find(name) ?: return false
        return runCatching {
            val inputs = e.action.remoteInputs
            val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
            val intent = Intent()
            RemoteInput.addResultsToIntent(inputs, intent, results)
            e.action.actionIntent.send(context, 0, intent)
            true
        }.getOrDefault(false)
    }
}
