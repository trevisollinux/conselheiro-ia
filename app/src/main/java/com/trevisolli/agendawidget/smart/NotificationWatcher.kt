package com.trevisolli.agendawidget.smart

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.trevisolli.agendawidget.ConfirmActivity
import com.trevisolli.agendawidget.R
import com.trevisolli.agendawidget.data.Format
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.widget.RefreshWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.launch

/** Lê notificações de apps de mensagem e sugere compromissos encontrados nelas. */
class NotificationWatcher : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = Channel<Batch>(Channel.UNLIMITED)
    private val threads = LinkedHashMap<String, List<Incoming>>()

    private data class Incoming(val sender: String, val body: String, val time: Long)
    private data class Batch(
        val origin: String, val conversation: String, val title: String, val messages: List<Incoming>,
        val isEmail: Boolean, val isGroup: Boolean, val whatsApp: Boolean,
    )

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            for (batch in pending) {
                if (!Settings(applicationContext).detectNotifications) continue
                for (message in batch.messages) {
                    runCatching { analyze(batch, message) }.onFailure {
                        FailLog.add(applicationContext, "Leitura de ${batch.origin}", it)
                    }
                }
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching { activeNotifications }.getOrNull()
            ?.sortedBy { it.postTime }?.forEach(::onNotificationPosted)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val origin = WATCHED[sbn.packageName] ?: return
        if (!Settings(this).detectNotifications) return
        val n = sbn.notification
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val isEmail = sbn.packageName in EMAIL_APPS
        if (sbn.packageName == "com.google.android.gm" && MailSource.coversGmailNotification(
                this, extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            )) {
            // Chegou e-mail novo no Gmail: puxa já pelo IMAP (corpo completo e boletos em PDF).
            MailWorker.runNow(applicationContext)
            return
        }

        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val isGroup = when {
            extras.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION) ->
                extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
            style != null -> style.isGroupConversation
            else -> GROUP_TITLE.containsMatchIn(title)
        }
        val whatsApp = sbn.packageName in WHATSAPP
        if (!summary && !isEmail && !isGroup) ReplyHub.remember(title, n)

        val cutOff = System.currentTimeMillis() - 2 * 3_600_000L
        val messageTime = n.`when`.takeIf { it > 0 } ?: sbn.postTime
        val messages = style?.messages.orEmpty().mapNotNull { item ->
            // No MessagingStyle do Android, person == null ou igual a style.user é mensagem enviada pelo próprio usuário.
            val person = item.person
            if (person == null || isSelf(person, style?.user)) return@mapNotNull null
            val text = item.text?.toString()?.trim()?.take(4000)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val senderName = person.name?.toString().orEmpty().ifBlank { title }
            Incoming(senderName, text, item.timestamp.takeIf { it > 0 } ?: messageTime)
        }.ifEmpty {
            if (summary) emptyList()
            else {
                // Alguns fabricantes entregam InboxStyle (linhas) ou só o texto expandido.
                val lines = if (whatsApp) extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.map(CharSequence::toString).orEmpty() else emptyList()
                val texts = lines.ifEmpty {
                    listOfNotNull((extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                        ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString())
                }
                texts.map { Incoming(title, it.trim().take(4000), messageTime) }
            }
        }.filter { it.time >= cutOff && it.body.length >= 3 && !SUMMARY_TEXT.matches(it.body) }
            .sortedBy { it.time }
        if (messages.isEmpty()) return

        val shortcut = if (Build.VERSION.SDK_INT >= 26) n.shortcutId else null
        val conversation = sbn.packageName + ":" + (shortcut ?: sbn.key)
        pending.trySend(Batch(origin, conversation, title, messages, isEmail, isGroup, whatsApp))
    }

    private fun analyze(batch: Batch, message: Incoming) {
        val context = applicationContext
        val settings = Settings(context)
        val previous = if (batch.whatsApp) {
            val cached = threads.remove(batch.conversation).orEmpty()
            val combined = (cached + message).filter { kotlin.math.abs(it.time - message.time) <= CONTEXT_MS }
                .distinctBy { Triple(it.sender, it.body, it.time) }.takeLast(12)
            threads[batch.conversation] = combined
            if (threads.size > 32) threads.keys.iterator().apply { next(); remove() }
            cached.asReversed().filter { item ->
                item != message && item.sender == message.sender && message.time - item.time in 0..CONTEXT_MS &&
                    dateOf(item.time) == dateOf(message.time)
            }
        } else emptyList()
        val id = UUID.nameUUIDFromBytes(
            listOf(batch.conversation, message.sender, message.time.toString(), message.body).joinToString("\u0000").toByteArray(),
        ).toString()
        val seen = "notif:$id"
        if (settings.hasSeen(seen)) return

        val day = dateOf(message.time)
        val combined = WhatsAppContext.combineWindow(previous.map { it.body }, message.body, day)
        val payment = previous.firstNotNullOfOrNull { WhatsAppContext.combinePayment(it.body, message.body) }
        Intake.process(
            context, batch.origin, message.sender, message.body,
            isEmail = batch.isEmail, isGroup = batch.isGroup,
            replyTo = batch.title.takeIf { !batch.isEmail && !batch.isGroup && it.isNotBlank() },
            sourceId = seen, receivedAt = message.time, conversationContext = combined, paymentContext = payment,
        )
        settings.markSeen(seen)
    }

    private fun dateOf(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun isSelf(person: androidx.core.app.Person, self: androidx.core.app.Person?): Boolean {
        if (self == null) return false
        val pKey = person.key?.takeIf { it.isNotBlank() }
        val sKey = self.key?.takeIf { it.isNotBlank() }
        if (pKey != null && sKey != null) return pKey == sKey
        val pName = person.name?.toString()?.trim().orEmpty()
        val sName = self.name?.toString()?.trim().orEmpty()
        return pName.isNotBlank() && sName.isNotBlank() && pName.equals(sName, ignoreCase = true)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        if (sbn.packageName in WHATSAPP || sbn.packageName == "org.telegram.messenger") {
            val title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            if (title.isNotBlank()) ReplyHub.remove(title)
        }
    }

    /** O Android às vezes derruba o leitor (bateria, atualização): pede para religar. */
    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        runCatching { requestRebind(ComponentName(this, NotificationWatcher::class.java)) }
    }

    override fun onDestroy() {
        pending.close()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "suggestions"
        private const val CONTEXT_MS = 10 * 60_000L
        private val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")

        /** "3 novas mensagens", "2 mensagens de 2 conversas": resumo, não conteúdo. */
        private val SUMMARY_TEXT = Regex("^\\d+ (novas? )?(mensagens?|messages?)( de \\d+ conversas?)?$", RegexOption.IGNORE_CASE)

        /** Religa o leitor se o sistema o derrubou (chamado ao abrir o app). */
        fun rebind(context: Context) {
            if (isEnabled(context)) runCatching { requestRebind(ComponentName(context, NotificationWatcher::class.java)) }
        }

        // "(2 mensagens)" aparece também em conversas individuais 1-a-1 no WhatsApp: não classificar como grupo.
        private val GROUP_TITLE = Regex(": ~|\\s@\\s")

        private val EMAIL_APPS = setOf("com.google.android.gm", "com.microsoft.office.outlook")

        internal val AUTOMATED = Regex(
            "newsletter|você está recebendo este e-mail|" +
                "voce esta recebendo|fazer login|login com o google|alerta de segurança|alerta de seguranca|" +
                "código de verificação|codigo de verificacao|redefinir (a )?senha|cancelar inscrição|cancelar inscricao|" +
                "unsubscribe|promoção|promocao|cupom|% off|pedido enviado|pedido entregue|" +
                "compartilhou alguns dados|conta do google|novas condições|novas condicoes|termos de uso|política de privacidade|" +
                "politica de privacidade|atualização dos termos|seu extrato|webinar|inscreva-se|" +
                "via linkedin|linkedin|descadastrar|descadastre-se|gerenciar preferências|gerenciar preferencias|" +
                "última chance|ultima chance|cyber sprint|black friday|oferta exclusiva|receba em casa|" +
                "aviso importante sobre o preço|aviso importante sobre o preco|reajuste de preço|reajuste de preco|" +
                "boletim informativo|ver no navegador|saiba quando|saiba como",
        )

        val WATCHED = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram",
            "com.google.android.gm" to "Gmail",
            "com.google.android.apps.messaging" to "Mensagens",
            "com.android.mms" to "Mensagens",
            "com.samsung.android.messaging" to "Mensagens",
            "com.microsoft.office.outlook" to "Outlook",
        )

        fun isEnabled(context: Context): Boolean {
            val flat = AndroidSettings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            val me = ComponentName(context, NotificationWatcher::class.java)
            return flat.split(':').any { entry ->
                val trimmed = entry.trim()
                trimmed == me.flattenToString() || ComponentName.unflattenFromString(trimmed) == me
            }
        }

        fun notifyParcel(context: Context, code: String, origin: String) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Sugestões de compromisso", NotificationManager.IMPORTANCE_DEFAULT))
            val pending = PendingIntent.getActivity(
                context, code.hashCode(),
                Intent(context, com.trevisolli.agendawidget.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val track = PendingIntent.getActivity(
                context, code.hashCode() + 1,
                com.trevisolli.agendawidget.ActionActivity.intent(context, QuickAction(QuickAction.TRACK, "Rastrear", code)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(context, CHANNEL)
                .addAction(0, "📦 Rastrear", track)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle("📦 Encomenda $code")
                .setContentText("Guardei o rastreio · $origin")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(code.hashCode(), n)
        }

        fun notifySuggestion(context: Context, s: Suggestion) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Sugestões de compromisso", NotificationManager.IMPORTANCE_DEFAULT),
            )
            val intent = Intent(context, ConfirmActivity::class.java)
                .putExtra(ConfirmActivity.EXTRA_SUGGESTION_ID, s.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pending = PendingIntent.getActivity(
                context,
                s.id.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            // Botões na própria notificação: cria ou ignora sem abrir o app.
            fun broadcast(action: String, code: Int) = PendingIntent.getBroadcast(
                context, s.id.hashCode() + code,
                Intent(context, SuggestionReceiver::class.java).setAction(action).putExtra(SuggestionActions.EXTRA_ID, s.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .addAction(0, if (s.kind == Kind.TASK) "✅ Criar tarefa" else "📅 Criar", broadcast(SuggestionActions.ACTION_CREATE, 1))
                .addAction(0, "Ignorar", broadcast(SuggestionActions.ACTION_DISMISS, 2))
                .apply {
                    // Resposta pronta pelo próprio WhatsApp, sem abrir.
                    val to = s.replyTo
                    val text = s.reply
                    if (to != null && text != null) {
                        val pi = PendingIntent.getActivity(
                            context, s.id.hashCode() + 3,
                            com.trevisolli.agendawidget.ActionActivity.intent(context, QuickAction(QuickAction.REPLY, "Responder", to, text)),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        )
                        addAction(0, "💬 \"" + text.take(28) + "…\"", pi)
                    }
                }
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle("📌 ${s.title}")
                .setContentText(listOfNotNull(Format.suggestionWhen(s.date, s.time), s.origin).joinToString(" · "))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(s.id.hashCode(), notification)
        }
    }
}
