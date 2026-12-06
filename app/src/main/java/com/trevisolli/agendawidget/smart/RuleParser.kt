package com.trevisolli.agendawidget.smart

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Modo automático: encontra datas e horas em português sem IA.
 * Ex.: "consulta amanhã às 9h", "reunião sexta 14:30", "prova dia 21/10", "exame quinta de manhã".
 */
object RuleParser {

    data class Result(val title: String, val date: LocalDate?, val time: LocalTime?, val hasKeyword: Boolean)

    private val WEEKDAYS = mapOf(
        "segunda" to DayOfWeek.MONDAY, "terca" to DayOfWeek.TUESDAY, "quarta" to DayOfWeek.WEDNESDAY,
        "quinta" to DayOfWeek.THURSDAY, "sexta" to DayOfWeek.FRIDAY, "sabado" to DayOfWeek.SATURDAY,
        "domingo" to DayOfWeek.SUNDAY,
    )
    private val MONTHS = listOf(
        "janeiro", "fevereiro", "marco", "abril", "maio", "junho",
        "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
    )
    private val MONTHS_SHORT = listOf(
        "jan", "fev", "mar", "abr", "mai", "jun",
        "jul", "ago", "set", "out", "nov", "dez",
    )
    private val KEYWORDS = Regex(
        "\\b(consulta|reuniao|exame|prova|entrega|vencimento|vence|pagar|pagamento|aniversario|encontro|" +
            "marcad[oa]|agendad[oa]|agendar|horario|compromisso|evento|aula|festa|almoco|jantar|viagem|voo|" +
            "dentista|medic[oa]|call|meet|entrevista|prazo|lembrar|lembrete|buscar|levar|" +
            "cafe|lanche|churrasco|janta|cinema|show|jogo|treino|academia|fisio|fisioterapia|terapia|psicolog[oa]|" +
            "pediatra|veterinari[oa]|vacina|barbeiro|cabelo|salao|oficina|revisao|cartorio|reserva|ingresso|" +
            "casamento|formatura|visita|visitar|combinar|confirmar|assinar|devolver|retirar|cortar|renovar)\\b",
    )
    private val FILLER = setOf(
        "as", "a", "na", "no", "nesta", "neste", "nessa", "nesse", "de", "da", "do", "para", "pra", "em",
        "e", "dia", "que", "vem", "proxima", "proximo", "ate", "pelas", "por", "volta", "hoje", "amanha",
        "ok", "blz", "beleza", "ta", "viu", "ne", "certo", "combinado",
    )
    /** Palavras de ligação logo antes de uma data/hora ("para quinta às 9h") também saem do título. */
    private val CONNECTORS = setOf(
        "as", "a", "na", "no", "nesta", "neste", "nessa", "nesse", "para", "pra", "ate", "pelas", "em", "dia", "de", "do", "da",
    )

    private fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "").lowercase()

    fun parse(original: String, today: LocalDate = LocalDate.now()): Result {
        val text = Normalizer.normalize(original, Normalizer.Form.NFC)
        val n = normalize(text)
        val spans = mutableListOf<IntRange>()

        var date: LocalDate? = null
        fun dateMatch(regex: Regex, f: (MatchResult) -> LocalDate?) {
            if (date != null) return
            // Percorre todas as ocorrências: um trecho parecido com data no começo ("11-99999")
            // não pode impedir que a data de verdade mais adiante seja lida.
            for (m in regex.findAll(n)) {
                val d = f(m) ?: continue
                date = d
                spans += m.range
                return
            }
        }

        dateMatch(Regex("\\bdepois de amanha\\b")) { today.plusDays(2) }
        dateMatch(Regex("\\bamanha\\b")) { today.plusDays(1) }
        dateMatch(Regex("\\b(hoje|hj)\\b")) { today }
        dateMatch(Regex("\\b(20\\d{2})-(\\d{2})-(\\d{2})\\b")) { m ->
            safeDate(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
        // Com barra, o mês pode ter 1 dígito ("5/3"). Com ponto ou hífen, exige 2 dígitos no mês
        // (ou o ano junto), senão "3.2 kg" e "nota 8.5" viravam 3 de fevereiro e 8 de maio.
        dateMatch(Regex("\\b(\\d{1,2})(?:/(\\d{1,2})(?:/(\\d{2,4}))?|[.\\-](\\d{2})(?:[.\\-](\\d{2,4}))?)(?![\\d,])\\b")) { m ->
            val day = m.groupValues[1].toInt()
            // Grupos 2/3 são a forma com barra; 4/5, a forma com ponto ou hífen.
            val month = m.groupValues[2].ifEmpty { m.groupValues[4] }.toInt()
            val yearRaw = m.groupValues[3].ifEmpty { m.groupValues[5] }
            val year = when {
                yearRaw.isEmpty() -> today.year
                yearRaw.length == 2 -> 2000 + yearRaw.toInt()
                else -> yearRaw.toInt()
            }
            safeDate(year, month, day)?.let { d -> if (yearRaw.isEmpty() && d.isBefore(today)) d.plusYears(1) else d }
        }
        dateMatch(Regex("\\b(?:dia )?(\\d{1,2})\\s*(?:de\\s+|/)?(${MONTHS.joinToString("|")}|${MONTHS_SHORT.joinToString("|")})\\.?\\b")) { m ->
            val token = m.groupValues[2]
            val month = (MONTHS.indexOf(token).takeIf { it >= 0 } ?: MONTHS_SHORT.indexOf(token)) + 1
            val d = safeDate(today.year, month, m.groupValues[1].toInt())
            if (d != null && d.isBefore(today)) d.plusYears(1) else d
        }
        dateMatch(Regex("\\bdia (\\d{1,2})\\b")) { m ->
            val day = m.groupValues[1].toInt()
            val d = safeDate(today.year, today.monthValue, day)
            if (d != null && d.isBefore(today)) safeDate(today.plusMonths(1).year, today.plusMonths(1).monthValue, day) else d
        }
        dateMatch(
            Regex(
                "\\b(?:(proxim[ao]|nest[ae]|ness[ae]|na|no)\\s+)?(segunda|terca|quarta|quinta|sexta|sabado|domingo)" +
                    "(?:[- ]feira)?(\\s+que\\s+vem|\\s+agora)?\\b",
            ),
        ) { m ->
            val dow = WEEKDAYS.getValue(m.groupValues[2])
            val next = m.groupValues[1].startsWith("proxim") || m.groupValues[3].contains("vem")
            var d = today.with(TemporalAdjusters.nextOrSame(dow))
            if (next && d == today) d = d.plusWeeks(1)
            d
        }
        dateMatch(Regex("\\b(fim de semana|fds)\\b")) {
            today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        }

        var time: LocalTime? = null
        fun timeMatch(regex: Regex, f: (MatchResult) -> LocalTime?) {
            if (time != null) return
            val m = regex.findAll(n).firstNotNullOfOrNull { mr -> f(mr)?.let { mr to it } } ?: return
            time = m.second
            spans += m.first.range
        }
        timeMatch(Regex("\\bmeio[- ]dia\\b")) { LocalTime.NOON }
        timeMatch(Regex("\\bmeia[- ]noite\\b")) { LocalTime.MIDNIGHT }
        timeMatch(Regex("\\b(\\d{1,2})(?::|h)(\\d{2})(?:min)?\\b")) { m -> safeTime(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        timeMatch(Regex("\\b(\\d{1,2})\\s+e\\s+meia\\b")) { m -> safeTime(m.groupValues[1].toInt(), 30) }
        timeMatch(Regex("\\b(\\d{1,2})\\s?(?:h|hs|hrs|horas)\\b")) { m -> safeTime(m.groupValues[1].toInt(), 0) }
        timeMatch(Regex("\\b(?:as|a partir das|pelas|la pelas|umas|por volta das)\\s+(\\d{1,2})\\b(?![/\\-])")) { m ->
            safeTime(m.groupValues[1].toInt(), 0)
        }

        // "3 da tarde", "8 da noite"
        val t = time
        if (t != null && t.hour < 12) {
            val pm = Regex("\\b(da|de) (tarde|noite)\\b").find(n)
            if (pm != null) {
                time = t.plusHours(12)
                spans += pm.range
            }
        }
        Regex("\\b(da|de|pela) manha\\b").find(n)?.let { spans += it.range }

        return Result(
            title = buildTitle(text, spans),
            date = date,
            time = time,
            hasKeyword = KEYWORDS.containsMatchIn(n),
        )
    }

    /** Para notificações: só aceita quando há sinal forte, para não encher de falsos positivos. */
    fun isStrong(r: Result): Boolean =
        (r.time != null && (r.date != null || r.hasKeyword)) || (r.date != null && r.hasKeyword)

    private fun buildTitle(text: String, spans: List<IntRange>): String {
        // Usa a frase que contém a primeira data/hora encontrada.
        val anchor = spans.minOfOrNull { it.first } ?: 0
        // Ponto entre dígitos não termina frase: senão "3.2 kg" e "R$ 1.500" cortavam o título ao meio.
        val sentenceBreaks = Regex("[!?\\n]|\\.(?!\\d)")
        val start = sentenceBreaks.findAll(text).map { it.range.last + 1 }.filter { it <= anchor }.maxOrNull() ?: 0
        val end = sentenceBreaks.findAll(text).map { it.range.first }.firstOrNull { it >= anchor } ?: text.length

        val chars = text.toCharArray()
        val n = normalize(text)
        spans.forEach { r ->
            for (i in r) if (i in chars.indices) chars[i] = ' '
            // Volta engolindo conectores ("para", "às", "dia"…) imediatamente antes do trecho removido.
            var i = r.first - 1
            while (n.length == chars.size) {
                while (i >= 0 && chars[i] == ' ') i--
                if (i < 0 || !chars[i].isLetter()) break
                var j = i
                while (j > 0 && chars[j - 1].isLetter()) j--
                if (n.substring(j, i + 1) !in CONNECTORS) break
                for (k in j..i) chars[k] = ' '
                i = j - 1
            }
        }
        val sentence = String(chars).substring(start, end)

        val words = sentence.split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        fun isFiller(w: String) = normalize(w.trim(',', ';', ':', '-', '(', ')')) in FILLER || w.all { !it.isLetterOrDigit() }
        while (words.isNotEmpty() && isFiller(words.first())) words.removeAt(0)
        while (words.isNotEmpty() && isFiller(words.last())) words.removeAt(words.lastIndex)

        val title = words.joinToString(" ").trim(',', ';', ':', '-', ' ')
        if (title.isBlank()) return "Compromisso"
        val capped = if (title.length > 60) title.take(57).trimEnd() + "…" else title
        return capped.replaceFirstChar { it.uppercase() }
    }

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = try {
        LocalDate.of(y, m, d)
    } catch (e: Exception) {
        null
    }

    private fun safeTime(h: Int, m: Int): LocalTime? = if (h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
}
