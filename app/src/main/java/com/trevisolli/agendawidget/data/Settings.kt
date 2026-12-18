package com.trevisolli.agendawidget.data

import android.content.Context
import android.util.Base64
import com.trevisolli.agendawidget.smart.AiProvider
import com.trevisolli.agendawidget.smart.AiThinking
import org.json.JSONObject

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        com.trevisolli.agendawidget.smart.AiClient.attach(prefs)
    }

    /** Boas-vindas vistas. Quem já usava o app (com algo configurado) não vê de novo. */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false) || todoistToken.isNotBlank() || aiKey.isNotBlank()
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()

    var todoistToken: String
        get() = Secrets.get(prefs, "todoist_token")
        set(value) = Secrets.put(prefs, "todoist_token", value.trim())

    /** Quantos dias à frente mostrar. */
    var days: Int
        get() = prefs.getInt("days", 7)
        set(value) = prefs.edit().putInt("days", value).apply()

    /** false = modo automático (regras no aparelho); true = IA do usuário. */
    var useAi: Boolean
        get() = prefs.getBoolean("use_ai", false)
        set(value) = prefs.edit().putBoolean("use_ai", value).apply()

    var aiProvider: AiProvider
        get() = AiProvider.entries.firstOrNull { it.name == prefs.getString("ai_provider", null) } ?: AiProvider.CLAUDE
        set(value) {
            // Migra as preferências da versão que guardava um único perfil antes de trocar de provedor.
            if (!prefs.contains("ai_profile_migrated")) {
                aiKey = aiKey
                aiModel = aiModel
                aiLightModel = aiLightModel
                Secrets.put(prefs, "ai_key", "")
            }
            prefs.edit().putString("ai_provider", value.name).putBoolean("ai_profile_migrated", true).apply()
        }

    fun keyFor(provider: AiProvider): String =
        Secrets.get(prefs, "ai_key_${provider.name}").ifBlank {
            if (provider == aiProvider && !prefs.contains("ai_profile_migrated")) Secrets.get(prefs, "ai_key") else ""
        }

    var aiKey: String
        get() = keyFor(aiProvider)
        set(value) = Secrets.put(prefs, "ai_key_${aiProvider.name}", value.trim())

    private fun aiPreference(name: String, provider: AiProvider): String =
        prefs.getString("${name}_${provider.name}", null)
            ?: if (provider == aiProvider && !prefs.contains("ai_profile_migrated")) prefs.getString(name, "").orEmpty() else ""

    fun modelFor(provider: AiProvider) = aiPreference("ai_model", provider)
    fun lightModelFor(provider: AiProvider) = aiPreference("ai_light_model", provider)
    fun thinkingFor(provider: AiProvider) = AiThinking.fromName(aiPreference("ai_thinking", provider))

    var aiModel: String
        get() = modelFor(aiProvider)
        set(value) = prefs.edit().putString("ai_model_${aiProvider.name}", value.trim()).apply()

    fun effectiveModelFor(provider: AiProvider): String = modelFor(provider).ifBlank { provider.defaultModel }

    val effectiveModel: String
        get() = effectiveModelFor(aiProvider)

    var aiThinking: AiThinking
        get() = thinkingFor(aiProvider)
        set(value) = prefs.edit().putString("ai_thinking_${aiProvider.name}", value.name).apply()

    /** Pausada após um 429: nesse intervalo tudo usa as regras, sem erro na tela. */
    val aiReady: Boolean
        get() = useAi && aiKey.isNotBlank() && com.trevisolli.agendawidget.smart.AiClient.pausedUntil(effectiveModel) == 0L

    /** Modelo leve para o automático (resumo, notificações, briefings); vazio = escolha do app. */
    var aiLightModel: String
        get() = lightModelFor(aiProvider)
        set(value) = prefs.edit().putString("ai_light_model_${aiProvider.name}", value.trim()).apply()

    /** Flash-Lite descoberto na conta do Gemini, e quando foi procurado. */
    var geminiLiteAuto: String
        get() = prefs.getString("gemini_lite_auto", "").orEmpty()
        set(value) = prefs.edit().putString("gemini_lite_auto", value).apply()

    var geminiLiteCheckedAt: Long
        get() = prefs.getLong("gemini_lite_checked", 0)
        set(value) = prefs.edit().putLong("gemini_lite_checked", value).apply()

    fun effectiveLightModelFor(provider: AiProvider): String = lightModelFor(provider).ifBlank {
        when (provider) {
            AiProvider.CLAUDE -> "claude-haiku-5-5"
            AiProvider.GEMINI -> geminiLiteAuto.ifBlank { effectiveModelFor(provider) }
            AiProvider.OPENAI -> effectiveModelFor(provider)
        }
    }

    val lightModel: String
        get() = effectiveLightModelFor(aiProvider)

    val aiLightReady: Boolean
        get() = useAi && aiKey.isNotBlank() && com.trevisolli.agendawidget.smart.AiClient.pausedUntil(lightModel) == 0L

    /** Token de integração interna do Notion ("Internal Integration Secret"). */
    var notionToken: String
        get() = Secrets.get(prefs, "notion_token")
        set(value) = Secrets.put(prefs, "notion_token", value.trim())

    var notionLastScan: Long
        get() = prefs.getLong("notion_last_scan", 0)
        set(value) = prefs.edit().putLong("notion_last_scan", value).apply()

    fun hasSeen(key: String) = key in prefs.getStringSet("seen", emptySet()).orEmpty()

    /** Trechos de notas já analisados, para não sugerir de novo o que foi descartado. */
    fun markSeen(key: String): Boolean = synchronized(seenLock) {
        val seen = prefs.getStringSet("seen", emptySet()).orEmpty()
        if (key in seen) return false
        // Poda gradual (~500 mais antigas) em vez de zerar todas as 2.000 de uma vez.
        val next = if (seen.size > 2000) seen.drop(500).toSet() + key else seen + key
        prefs.edit().putStringSet("seen", next).apply()
        return true
    }

    /** true = paisagem que muda sozinha; false = escuro clássico. */
    var artBackground: Boolean
        get() = prefs.getBoolean("art_bg", true)
        set(value) = prefs.edit().putBoolean("art_bg", value).apply()

    /** Fundo do widget. Migra o antigo liga/desliga da paisagem. */
    var widgetTheme: WidgetTheme
        get() = WidgetTheme.entries.firstOrNull { it.name == prefs.getString("widget_theme", null) }
            // Instalação nova: Noir. Quem usava a paisagem antiga continua nela.
            ?: if (prefs.contains("art_bg") && artBackground) WidgetTheme.LANDSCAPE else WidgetTheme.DARK
        set(value) = prefs.edit().putString("widget_theme", value.name).apply()

    /** Cena fixa da paisagem; vazio = muda sozinha. */
    var sceneChoice: String
        get() = prefs.getString("scene_choice", "").orEmpty()
        set(value) = prefs.edit().putString("scene_choice", value).apply()

    var artStyle: ArtStyle
        get() = ArtStyle.entries.firstOrNull { it.name == prefs.getString("art_style", null) } ?: ArtStyle.GENERAL
        set(value) = prefs.edit().putString("art_style", value.name).apply()

    /** De quanto em quanto tempo a paisagem/obra muda. */
    var rotateMinutes: Int
        get() = prefs.getInt("rotate_minutes", 60)
        set(value) = prefs.edit().putInt("rotate_minutes", value).apply()

    /** Cidade para a previsão do tempo (vazio = sem clima). */
    var city: String
        get() = prefs.getString("city", "").orEmpty()
        set(value) = prefs.edit().putString("city", value.trim()).apply()

    /** true = acompanha a localização do aparelho em vez da cidade digitada. */
    var useLocation: Boolean
        get() = prefs.getBoolean("use_location", false)
        set(value) = prefs.edit().putBoolean("use_location", value).apply()

    var cityLat: Double
        get() = prefs.getFloat("city_lat", 0f).toDouble()
        set(value) = prefs.edit().putFloat("city_lat", value.toFloat()).apply()

    var cityLon: Double
        get() = prefs.getFloat("city_lon", 0f).toDouble()
        set(value) = prefs.edit().putFloat("city_lon", value.toFloat()).apply()

    /** Estado da obra de arte atual. */
    var artFetchedAt: Long
        get() = prefs.getLong("art_fetched_at", 0)
        set(value) = prefs.edit().putLong("art_fetched_at", value).apply()

    var artFetchedStyle: String
        get() = prefs.getString("art_fetched_style", "").orEmpty()
        set(value) = prefs.edit().putString("art_fetched_style", value).apply()

    /** Último problema ao buscar obra (mostrado só nas Configurações, nunca no widget). */
    var artError: String
        get() = prefs.getString("art_error", "").orEmpty()
        set(value) = prefs.edit().putString("art_error", value).apply()

    var artCaption: String
        get() = prefs.getString("art_caption", "").orEmpty()
        set(value) = prefs.edit().putString("art_caption", value).apply()

    var appTheme: AppTheme
        get() = AppTheme.entries.firstOrNull { it.name == prefs.getString("app_theme", null) } ?: AppTheme.SYSTEM
        set(value) = prefs.edit().putString("app_theme", value.name).apply()

    /** Somado à semente da paisagem: o ↻ do widget sorteia outra cena na hora. */
    var sceneNonce: Long
        get() = prefs.getLong("scene_nonce", 0)
        set(value) = prefs.edit().putLong("scene_nonce", value).apply()

    /** Opacidade do fundo do widget, em %. */
    var widgetOpacity: Int
        get() = prefs.getInt("widget_opacity", 70)
        set(value) = prefs.edit().putInt("widget_opacity", value).apply()

    /** Além de aparecer no app, o resumo também chega como notificação. */
    var briefNotify: Boolean
        get() = prefs.getBoolean("brief_notify", true)
        set(value) = prefs.edit().putBoolean("brief_notify", value).apply()

    var briefMorningOn: Boolean
        get() = prefs.getBoolean("brief_morning", true)
        set(value) = prefs.edit().putBoolean("brief_morning", value).apply()

    var briefMorningHour: Int
        get() = prefs.getInt("brief_morning_hour", 8)
        set(value) = prefs.edit().putInt("brief_morning_hour", value).apply()

    var briefEveningOn: Boolean
        get() = prefs.getBoolean("brief_evening", true)
        set(value) = prefs.edit().putBoolean("brief_evening", value).apply()

    var briefEveningHour: Int
        get() = prefs.getInt("brief_evening_hour", 18)
        set(value) = prefs.edit().putInt("brief_evening_hour", value).apply()

    /** Tarefas concluídas pelo widget hoje (reserva caso a API de concluídas falhe). */
    fun logCompletion(title: String) = synchronized(completionLock) {
        val today = java.time.LocalDate.now().toString()
        val kept = prefs.getStringSet("completions", emptySet()).orEmpty().filter { it.startsWith(today) }.toSet()
        prefs.edit().putStringSet("completions", kept + "$today|$title").apply()
    }

    fun completionsToday(): List<String> {
        val today = java.time.LocalDate.now().toString()
        return prefs.getStringSet("completions", emptySet()).orEmpty()
            .filter { it.startsWith("$today|") }.map { it.substringAfter('|') }
    }

    /** Como o assistente te chama ("Bom dia, Gustavo"). */
    var userName: String
        get() = prefs.getString("user_name", "").orEmpty()
        set(value) = prefs.edit().putString("user_name", value.trim()).apply()

    /** Período da lista no widget e na aba Agenda. */
    /** Quais períodos aparecem nos botões do widget e da aba Agenda. */
    var visibleRanges: List<Range>
        get() {
            val saved = prefs.getString("visible_ranges", null)?.split(",")?.mapNotNull { n -> Range.entries.firstOrNull { it.name == n } }
            return saved?.takeIf { it.isNotEmpty() }?.sortedBy { it.ordinal } ?: listOf(Range.DAY, Range.TOMORROW, Range.WEEK, Range.MONTH)
        }
        set(value) = prefs.edit().putString("visible_ranges", value.joinToString(",") { it.name }).apply()

    var widgetRange: Range
        get() = (Range.entries.firstOrNull { it.name == prefs.getString("widget_range", null) } ?: Range.WEEK)
            .let { r -> if (r in visibleRanges) r else visibleRanges.first() }
        set(value) = prefs.edit().putString("widget_range", value.name).apply()

    /** Agenda onde a conversa cria eventos; -1 = escolher automaticamente. */
    var targetCalendarId: Long
        get() = prefs.getLong("target_calendar", -1L)
        set(value) = prefs.edit().putLong("target_calendar", value).apply()

    /** Ler também grupos (WhatsApp e afins). Desligado: grupos geram muita sugestão sem sentido. */
    var notifGroups: Boolean
        get() = prefs.getBoolean("notif_groups", false)
        set(value) = prefs.edit().putBoolean("notif_groups", value).apply()

    /** Palavra que liga a conversa por voz. */
    var wakeWord: com.trevisolli.agendawidget.smart.WakeWord
        get() = com.trevisolli.agendawidget.smart.WakeWord.entries
            .firstOrNull { it.name == prefs.getString("wake_word", null) }
            ?: com.trevisolli.agendawidget.smart.WakeWord.CONSIGLIERE
        set(value) = prefs.edit().putString("wake_word", value.name).apply()

    var geminiLiveVoice: Boolean
        get() = prefs.getBoolean("gemini_live_voice", false)
        set(value) = prefs.edit().putBoolean("gemini_live_voice", value).apply()

    var speakWidgetReplies: Boolean
        get() = prefs.getBoolean("speak_widget_replies", false)
        set(value) = prefs.edit().putBoolean("speak_widget_replies", value).apply()

    var detectNotifications: Boolean
        get() = prefs.getBoolean("detect_notifications", false)
        set(value) = prefs.edit().putBoolean("detect_notifications", value).apply()

    var summaryCacheKey: String
        get() = prefs.getString("summary_key", "").orEmpty()
        set(value) = prefs.edit().putString("summary_key", value).apply()

    var summaryCacheAt: Long
        get() = prefs.getLong("summary_at", 0)
        set(value) = prefs.edit().putLong("summary_at", value).apply()

    var summaryCacheText: String
        get() = prefs.getString("summary_text", "").orEmpty()
        set(value) = prefs.edit().putString("summary_text", value).apply()

    /** Conteúdo do QR de backup (inclui todos os perfis de IA, e-mail IMAP e voz). Contém chaves: tratar como senha. */
    fun exportPayload(): String {
        val profiles = JSONObject().apply {
            AiProvider.entries.forEach { p ->
                val k = keyFor(p)
                val m = modelFor(p)
                val l = lightModelFor(p)
                val t = thinkingFor(p)
                if (k.isNotBlank() || m.isNotBlank() || l.isNotBlank() || t != AiThinking.AUTO) {
                    put(
                        p.name,
                        JSONObject().put("key", k).put("model", m).put("light", l).put("thinking", t.name),
                    )
                }
            }
        }
        val json = JSONObject()
            .put("todoist", todoistToken)
            .put("days", days)
            .put("useAi", useAi)
            .put("provider", aiProvider.name)
            .put("aiKey", aiKey)
            .put("aiModel", aiModel)
            .put("aiLightModel", aiLightModel)
            .put("aiThinking", aiThinking.name)
            .put("profiles", profiles)
            .put("detect", detectNotifications)
            .put("groups", notifGroups)
            .put("notion", notionToken)
            .put("mailAddr", prefs.getString("mail_address", "").orEmpty())
            .put("mailPass", Secrets.get(prefs, "mail_password"))
            .put("speakWidget", speakWidgetReplies)
            .put("liveVoice", geminiLiveVoice)
            .put("name", userName)
            .put("city", city)
            .put("lat", cityLat)
            .put("lon", cityLon)
        return PREFIX + Base64.encodeToString(json.toString().toByteArray(), Base64.NO_WRAP)
    }

    /** Retorna false se o QR não for do app. */
    fun importPayload(payload: String): Boolean {
        if (!payload.startsWith(PREFIX)) return false
        val json = try {
            JSONObject(String(Base64.decode(payload.removePrefix(PREFIX), Base64.NO_WRAP)))
        } catch (e: Exception) {
            return false
        }
        todoistToken = json.optString("todoist")
        days = json.optInt("days", 7)
        useAi = json.optBoolean("useAi")
        val selected = AiProvider.entries.firstOrNull { it.name == json.optString("provider") } ?: AiProvider.CLAUDE
        aiProvider = selected
        aiKey = json.optString("aiKey")
        aiModel = json.optString("aiModel")
        aiLightModel = json.optString("aiLightModel")
        aiThinking = AiThinking.fromName(json.optString("aiThinking"))
        json.optJSONObject("profiles")?.let { profs ->
            AiProvider.entries.forEach { p ->
                profs.optJSONObject(p.name)?.let { o ->
                    Secrets.put(prefs, "ai_key_${p.name}", o.optString("key").trim())
                    prefs.edit()
                        .putString("ai_model_${p.name}", o.optString("model").trim())
                        .putString("ai_light_model_${p.name}", o.optString("light").trim())
                        .putString("ai_thinking_${p.name}", AiThinking.fromName(o.optString("thinking")).name)
                        .apply()
                }
            }
        }
        detectNotifications = json.optBoolean("detect")
        if (json.has("groups")) notifGroups = json.optBoolean("groups")
        notionToken = json.optString("notion")
        val mailAddr = json.optString("mailAddr").trim()
        val mailPass = json.optString("mailPass").replace(" ", "")
        if (mailAddr.isNotBlank() && mailPass.isNotBlank()) {
            Secrets.put(prefs, "mail_password", mailPass)
            prefs.edit().putString("mail_address", mailAddr)
                .putLong("mail_generation", prefs.getLong("mail_generation", 0) + 1)
                .remove("mail_uid").remove("mail_uid_validity").remove("mail_peeked")
                .remove("mail_ok").remove("mail_error").remove("mail_count").apply()
        }
        if (json.has("speakWidget")) speakWidgetReplies = json.optBoolean("speakWidget")
        if (json.has("liveVoice")) geminiLiveVoice = json.optBoolean("liveVoice")
        userName = json.optString("name")
        val importedCity = json.optString("city")
        if (importedCity.isNotBlank()) useLocation = false
        city = importedCity
        cityLat = json.optDouble("lat", 0.0)
        cityLon = json.optDouble("lon", 0.0)
        notionLastScan = 0
        summaryCacheKey = ""
        return true
    }

    private companion object {
        val seenLock = Any()
        val completionLock = Any()
        const val PREFIX = "consigliere1:"
    }
}

/** Períodos da lista: [from]..[to] dias a partir de hoje. */
enum class Range(val label: String, val from: Long, val to: Long) {
    DAY("Hoje", 0, 0),
    TOMORROW("Amanhã", 1, 1),
    THREE("3 dias", 0, 2),
    WEEK("Semana", 0, 7),
    MONTH("Mês", 0, 31),
    ;

    /** Atrasados entram nos períodos que começam hoje; eventos multi-dia ou noturnos entram se cruzam a janela. */
    fun includes(
        item: AgendaItem,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
        today: java.time.LocalDate = java.time.LocalDate.now(zone),
    ): Boolean {
        if (item.overdue) return from == 0L
        val winStart = today.plusDays(from)
        val winEnd = today.plusDays(to)
        val startDate = java.time.Instant.ofEpochMilli(item.startMillis).atZone(zone).toLocalDate()
        val endDate = item.endMillis?.let { endMs ->
            // Fim exclusivo (meia-noite seguinte em dia inteiro): subtrai 1 ms para achar o último dia inclusivo.
            val lastMs = if (endMs > item.startMillis) endMs - 1L else endMs
            java.time.Instant.ofEpochMilli(lastMs).atZone(zone).toLocalDate()
        } ?: startDate
        return !endDate.isBefore(winStart) && !startDate.isAfter(winEnd)
    }
}

enum class WidgetTheme(val label: String) {
    LANDSCAPE("Paisagem"),
    ART("Obras de arte"),
    LIGHT("Creme"),
    DARK("Noir"),
    NOTEBOOK("Caderno"),
    POSTIT("Post-it"),
}

/**
 * Estilos de obra do Met Museum (domínio público, sem chave). Cada estilo junta algumas buscas;
 * "isHighlight" = só os destaques escolhidos pelos curadores do museu.
 */
enum class ArtStyle(val label: String, val queries: List<String>) {
    GENERAL(
        "Geral",
        listOf("isHighlight=true&hasImages=true&departmentId=11&q=painting"),
    ),
    JAPANESE(
        "Japonesa",
        listOf(
            "isHighlight=true&hasImages=true&departmentId=6&artistOrCulture=true&q=Japan",
            "hasImages=true&artistOrCulture=true&q=Hokusai",
            "hasImages=true&artistOrCulture=true&q=Hiroshige",
        ),
    ),
    RENAISSANCE(
        "Renascença",
        listOf("isHighlight=true&hasImages=true&departmentId=11&dateBegin=1400&dateEnd=1600&q=painting"),
    ),
    IMPRESSIONISM(
        "Impressionismo",
        listOf(
            "isHighlight=true&hasImages=true&departmentId=11&dateBegin=1860&dateEnd=1910&q=landscape",
            "isHighlight=true&hasImages=true&artistOrCulture=true&q=Monet",
        ),
    ),
    SOCIAL_REALISM(
        "Realismo social",
        listOf(
            "hasImages=true&departmentId=11&artistOrCulture=true&q=Millet",
            "hasImages=true&departmentId=11&artistOrCulture=true&q=Courbet",
            "hasImages=true&departmentId=11&artistOrCulture=true&q=Daumier",
            "hasImages=true&departmentId=1&artistOrCulture=true&q=Bellows",
            "hasImages=true&departmentId=1&artistOrCulture=true&q=Sloan",
        ),
    ),
}

enum class AppTheme(val label: String) {
    SYSTEM("Seguir o celular"),
    LIGHT("Creme"),
    DARK("Noir"),
}
