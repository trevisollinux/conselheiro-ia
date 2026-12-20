package com.trevisolli.agendawidget.smart

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Ação que o Consigliere prepara e a pessoa confirma com um toque:
 * mandar mensagem, ligar, abrir rota, rastrear encomenda. Nada é enviado sozinho.
 */
data class QuickAction(val kind: String, val label: String, val target: String = "", val text: String = "") {
    fun toJson(): JSONObject = JSONObject().put("kind", kind).put("label", label).put("target", target).put("text", text)

    companion object {
        const val WHATSAPP = "whatsapp"
        const val SMS = "sms"
        const val CALL = "call"
        const val MAP = "map"
        const val TRACK = "track"
        const val COPY = "copy"
        /** Responde pela notificação do WhatsApp (sem abrir); sem ela, abre o WhatsApp com o texto. */
        const val REPLY = "reply"
        /** Apaga evento ("E:<id>") ou tarefa do Todoist ("T:<id>") depois do toque de confirmação. */
        const val DELETE = "delete"
        /** Marca uma conta como paga e salva na memória de gastos. */
        const val PAY_BILL = "pay_bill"
        /** Ignora uma conta/falso positivo para não aparecer mais nem entrar em gastos. */
        const val DISMISS_BILL = "dismiss_bill"
        /** Conclui um aviso/tarefa do Caderno (Bullet Journal) direto pela notificação. */
        const val BULLET_DONE = "bullet_done"
        /** Adia em 1h um aviso do Caderno direto pela notificação. */
        const val BULLET_SNOOZE = "bullet_snooze"

        fun fromJson(o: JSONObject) = QuickAction(o.getString("kind"), o.getString("label"), o.optString("target"), o.optString("text"))
    }
}

object QuickActions {
    private val CORREIOS_APPS = listOf("br.com.correios.preatendimento", "br.com.correios.sro", "br.gov.correios")

    fun hasContacts(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Executa a ação (precisa vir de uma tela aberta). */
    fun launch(context: Context, a: QuickAction) {
        when (a.kind) {
            QuickAction.COPY -> {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Consigliere", a.target))
                Toast.makeText(context, "Copiado", Toast.LENGTH_SHORT).show()
                return
            }
            QuickAction.PAY_BILL -> {
                Bills.markPaid(context, a.target)
                androidx.core.app.NotificationManagerCompat.from(context).cancel(a.target.hashCode())
                com.trevisolli.agendawidget.widget.RefreshWorker.runNow(context)
                Toast.makeText(context, "✓ Paga e salva na memória de gastos", Toast.LENGTH_SHORT).show()
                return
            }
            QuickAction.DISMISS_BILL -> {
                Bills.dismiss(context, a.target)
                androidx.core.app.NotificationManagerCompat.from(context).cancel(a.target.hashCode())
                com.trevisolli.agendawidget.widget.RefreshWorker.runNow(context)
                Toast.makeText(context, "Conta ignorada", Toast.LENGTH_SHORT).show()
                return
            }
            QuickAction.BULLET_DONE -> {
                BulletJournal.toggleDone(context, a.target)
                androidx.core.app.NotificationManagerCompat.from(context).cancel(BulletAlarm.notificationId(a.target))
                com.trevisolli.agendawidget.widget.RefreshWorker.runNow(context)
                Toast.makeText(context, "× Concluído no caderno", Toast.LENGTH_SHORT).show()
                return
            }
            QuickAction.BULLET_SNOOZE -> {
                BulletJournal.snooze(context, a.target, 60)
                androidx.core.app.NotificationManagerCompat.from(context).cancel(BulletAlarm.notificationId(a.target))
                Toast.makeText(context, "⏰ Aviso adiado em 1 hora", Toast.LENGTH_SHORT).show()
                return
            }
            QuickAction.DELETE -> {
                val app = context.applicationContext
                Thread {
                    val err = deleteNow(app, a)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(app, err?.let { "Não consegui apagar: $it" } ?: "Apagado 🗑️ (dá para desfazer na conversa)", Toast.LENGTH_LONG).show()
                    }
                }.start()
                return
            }
            QuickAction.REPLY -> {
                if (ReplyHub.send(context, a.target, a.text)) {
                    Toast.makeText(context, "Resposta enviada para ${a.target}", Toast.LENGTH_SHORT).show()
                    return
                }
                return launch(context, a.copy(kind = QuickAction.WHATSAPP))
            }
        }
        val intent: Intent? = when (a.kind) {
            QuickAction.WHATSAPP -> {
                val phone = phoneFor(context, a.target)
                if (phone != null) {
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$phone?text=" + URLEncoder.encode(a.text, "UTF-8")))
                } else {
                    // Sem o número: abre o WhatsApp com o texto pronto e a pessoa escolhe o contato.
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.text).setPackage("com.whatsapp")
                }
            }
            QuickAction.SMS -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + (phoneFor(context, a.target) ?: "")))
                .putExtra("sms_body", a.text)
            QuickAction.CALL -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + (phoneFor(context, a.target)?.let { "+$it" } ?: "")))
            QuickAction.MAP -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(a.target)))
            QuickAction.TRACK -> {
                // O código vai para a área de transferência; abre o app dos Correios (ou o site) para colar.
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Rastreio", a.target))
                Toast.makeText(context, "Código ${a.target} copiado: é só colar", Toast.LENGTH_LONG).show()
                CORREIOS_APPS.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://rastreamento.correios.com.br/app/index.php"))
            }
            else -> null
        }
        intent ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            if (a.kind == QuickAction.WHATSAPP) {
                // WhatsApp não instalado: escolhe outro app para mandar.
                runCatching {
                    context.startActivity(
                        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, a.text), "Enviar com")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            } else {
                Toast.makeText(context, "Não encontrei um app para isso", Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Apaga de verdade (chamar fora da thread principal) e registra na conversa com "Desfazer".
     * Devolve null se deu certo, ou o motivo do erro.
     */
    fun deleteNow(context: Context, a: QuickAction): String? = runCatching {
        val copy = com.trevisolli.agendawidget.data.Trash.delete(context, a.target)
        ChatStore.add(
            context,
            ChatMessage(
                fromUser = false,
                text = "🗑️ Apagado: ${com.trevisolli.agendawidget.data.Trash.title(copy)}",
                undo = listOf(Undo(Undo.RESTORE, copy)),
            ),
        )
        com.trevisolli.agendawidget.widget.RefreshWorker.runNow(context)
        null
    }.getOrElse { e ->
        FailLog.add(context, "Apagar", e)
        e.message?.take(100) ?: "erro"
    }

    /** Número já no formato internacional, só dígitos (ex.: 5511999990000). Aceita nome do contato ou número. */
    fun phoneFor(context: Context, target: String): String? {
        val digits = target.filter { it.isDigit() }
        if (digits.length >= 8) return normalize(digits)
        if (target.isBlank() || !hasContacts(context)) return null
        return findContact(context, target)?.second?.let { normalize(it.filter { c -> c.isDigit() }) }
    }

    /** (nome, telefone) do contato que melhor bate com o nome falado. */
    fun findContact(context: Context, name: String): Pair<String, String>? {
        if (!hasContacts(context)) return null
        val q = norm(name)
        val found = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val display = c.getString(0).orEmpty()
                val number = c.getString(1).orEmpty()
                if (number.isNotBlank() && norm(display).contains(q)) found += display to number
            }
        }
        return found.minByOrNull { (display, _) ->
            val d = norm(display)
            when {
                d == q -> 0
                d.startsWith("$q ") -> 1
                d.startsWith(q) -> 2
                else -> 3 + d.length
            }
        }
    }

    private fun normalize(digits: String): String {
        val d = digits.trimStart('0')
        // Número brasileiro sem DDI (10 ou 11 dígitos com DDD): acrescenta 55.
        return if (d.length in 10..11) "55$d" else d
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "").lowercase().trim()
}
