package com.trevisolli.agendawidget.smart

import android.content.Context
import com.trevisolli.agendawidget.data.AgendaRepository
import com.trevisolli.agendawidget.data.CalendarWriter
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.TodoistSource
import com.trevisolli.agendawidget.data.WeatherSource
import com.trevisolli.agendawidget.widget.RefreshWorker
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal object GeminiLiveTools {
    const val END = "encerrar_conversa"

    fun declarations(personal: Boolean): JSONArray = JSONArray().apply {
        put(declare("consultar_previsao", "Obtém as temperaturas previstas no aparelho para hoje e amanhã."))
        put(declare(END, "Chame somente quando a pessoa se despedir ou mandar encerrar. Depois, despeça-se brevemente."))
        if (personal) {
            put(declare("consultar_agenda", "Lê compromissos e tarefas de um dia. Se a data for omitida, usa hoje.",
                field = "data", fieldDescription = "Data em formato ISO, AAAA-MM-DD."))
            put(declare("buscar_mensagens", "Busca e-mails e notificações recentes por assunto, remetente ou palavras.",
                field = "consulta", fieldDescription = "Nome ou palavras da busca.", required = true))
            put(declareMulti(
                "criar_evento",
                "Cria um compromisso na agenda do celular.",
                mapOf(
                    "titulo" to "Título curto do compromisso.",
                    "data" to "Data ISO AAAA-MM-DD.",
                    "hora" to "Hora HH:MM (opcional; omita se for o dia inteiro).",
                ),
                required = listOf("titulo", "data"),
            ))
            put(declareMulti(
                "criar_tarefa",
                "Cria uma tarefa ou lembrete no Todoist (ou na agenda se o Todoist não estiver conectado).",
                mapOf(
                    "titulo" to "O que lembrar de fazer.",
                    "data" to "Data ISO AAAA-MM-DD (opcional).",
                    "hora" to "Hora HH:MM (opcional).",
                ),
                required = listOf("titulo"),
            ))
            put(declare("guardar_memoria", "Guarda uma informação pessoal pedida pela pessoa ('lembra que...').",
                field = "fato", fieldDescription = "Fato a guardar.", required = true))
            put(declare("consultar_gastos", "Consulta a memória de gastos: contas pagas, totais por mês/semana/ano e contas ainda em aberto.",
                field = "periodo", fieldDescription = "Período ou termo opcional (ex.: 'este mês', 'mês passado', 'mercado')."))
            put(declareMulti(
                "registrar_pagamento",
                "Registra uma conta como paga (ou um gasto feito) na memória de gastos do usuário.",
                mapOf(
                    "conta" to "Nome da conta ou estabelecimento pago.",
                    "valor" to "Valor pago, ex.: 'R$ 140,00' (opcional).",
                ),
                required = listOf("conta"),
            ))
        }
    }

    private fun JSONObject.optStr(key: String): String = if (isNull(key)) "" else optString(key, "")

    fun answer(context: Context, name: String, args: JSONObject, allowPersonal: () -> Boolean): JSONObject = when (name) {
        END -> result("A pessoa encerrou a conversa. Despeça-se brevemente.")
        "consultar_previsao" -> result(
            WeatherSource.load(context)?.let(WeatherSource::dailyForecastLine)?.takeIf { it.isNotBlank() }
                ?: "Previsão atualizada indisponível.",
        )
        "consultar_agenda" -> if (allowPersonal()) agenda(context, args.optStr("data")) else locked()
        "buscar_mensagens" -> if (allowPersonal()) {
            val query = args.optStr("consulta").take(100).trim()
            if (query.isBlank()) result("Peça um assunto, remetente ou palavra para buscar.")
            else {
                val found = Assistant.lookupMessages(context, query)
                if (allowPersonal()) result(found.take(5_000)) else locked()
            }
        } else locked()
        "criar_evento" -> if (allowPersonal()) createEvent(context, args) else locked()
        "criar_tarefa" -> if (allowPersonal()) createTask(context, args) else locked()
        "guardar_memoria" -> if (allowPersonal()) {
            val fact = args.optStr("fato").trim().take(240)
            if (fact.isBlank()) result("Informe o que guardar.")
            else {
                Memory.add(context, fact)
                result("Guardado na memória: $fact")
            }
        } else locked()
        "consultar_gastos" -> if (allowPersonal()) {
            val period = args.optStr("periodo").trim()
            val answer = if (period.isNotBlank()) {
                Bills.spendingAnswerOffline(Bills.allWithHistory(context), "quanto gastei $period")
            } else null
            val block = answer ?: Bills.spendingPromptBlock(context)
                .ifBlank { "Ainda não há contas pagas nem pendentes registradas na memória de gastos." }
            result(block.take(4_000))
        } else locked()
        "registrar_pagamento" -> if (allowPersonal()) {
            val payee = args.optStr("conta").trim().take(120)
            val value = args.optStr("valor").trim().takeIf { it.isNotBlank() }
            if (payee.isBlank()) result("Informe qual conta foi paga.")
            else {
                val saved = Bills.recordManualPaid(context, payee, value)
                RefreshWorker.runNow(context)
                result("Salvo na memória de gastos: ${Bills.displayName(saved)}" + (saved.value?.let { " · $it" } ?: ""))
            }
        } else locked()
        else -> result("Função indisponível.")
    }

    private fun createEvent(context: Context, args: JSONObject): JSONObject {
        val title = args.optStr("titulo").trim().take(120)
        if (title.isBlank()) return result("Faltou o título do compromisso.")
        val date = args.optStr("data").trim().takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val time = args.optStr("hora").trim().takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalTime.parse(it.padStart(5, '0')) }.getOrNull() }
        val id = CalendarWriter.insert(context, title, date, time, 60, "Criado por voz no Consigliere")
            ?: return result("Não consegui criar na agenda. Peça para liberar a permissão de escrita na agenda.")
        RefreshWorker.runNow(context)
        return result("Evento criado na agenda (#$id): $title em $date" + (time?.let { " às $it" } ?: ""))
    }

    private fun createTask(context: Context, args: JSONObject): JSONObject {
        val title = args.optStr("titulo").trim().take(140)
        if (title.isBlank()) return result("Faltou o título da tarefa.")
        val date = args.optStr("data").trim().takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val time = args.optStr("hora").trim().takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalTime.parse(it.padStart(5, '0')) }.getOrNull() }
        val token = Settings(context).todoistToken
        return if (token.isNotBlank()) {
            runCatching {
                TodoistSource.create(token, title, date, time, null)
                RefreshWorker.runNow(context)
                result("Tarefa criada no Todoist: $title")
            }.getOrElse { result("Erro ao criar no Todoist: ${it.message?.take(80)}") }
        } else {
            val id = CalendarWriter.insert(context, title, date ?: LocalDate.now(), time, 30, "Lembrete por voz")
            if (id != null) {
                RefreshWorker.runNow(context)
                result("Lembrete criado na agenda: $title")
            } else {
                result("Conecte o Todoist ou libere a escrita na agenda nas Configurações.")
            }
        }
    }

    private fun agenda(context: Context, date: String): JSONObject {
        val day = if (date.isBlank()) LocalDate.now() else runCatching { LocalDate.parse(date) }.getOrNull()
            ?: return result("Informe uma data válida.")
        val zone = ZoneId.systemDefault()
        val snapshot = AgendaRepository.load(context)
        if (snapshot.updatedAt <= 0) return result("A agenda ainda não foi sincronizada no aplicativo.")
        val items = snapshot.items.filter { Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() == day }
        val time = DateTimeFormatter.ofPattern("HH:mm")
        return JSONObject().put("data", day.toString()).put("total", items.size).put("itens", JSONArray().apply {
            items.take(12).forEach { item ->
                put(JSONObject().put("titulo", item.title.take(140)).put("origem", item.source.label)
                    .put("hora", if (item.dateOnly) "dia inteiro"
                    else Instant.ofEpochMilli(item.startMillis).atZone(zone).format(time)))
            }
        })
    }

    private fun locked() = result("Desbloqueie o celular para consultar dados pessoais.")
    private fun result(text: String) = JSONObject().put("result", text)

    private fun declare(
        name: String, description: String, field: String? = null, fieldDescription: String = "", required: Boolean = false,
    ): JSONObject = JSONObject().put("name", name).put("description", description).apply {
        if (field != null) {
            val parameters = JSONObject().put("type", "OBJECT").put("properties", JSONObject().put(field,
                JSONObject().put("type", "STRING").put("description", fieldDescription)))
            if (required) parameters.put("required", JSONArray().put(field))
            put("parameters", parameters)
        }
    }

    private fun declareMulti(
        name: String, description: String, fields: Map<String, String>, required: List<String>,
    ): JSONObject = JSONObject().put("name", name).put("description", description).apply {
        val props = JSONObject()
        fields.forEach { (k, desc) -> props.put(k, JSONObject().put("type", "STRING").put("description", desc)) }
        val params = JSONObject().put("type", "OBJECT").put("properties", props)
        if (required.isNotEmpty()) params.put("required", JSONArray(required))
        put("parameters", params)
    }
}
