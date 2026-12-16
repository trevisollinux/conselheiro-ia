package com.trevisolli.agendawidget.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** Regras sem IA: se alguma quebrar, o build da branch avisa antes de virar APK. */
class ParsersTest {
    // Quarta-feira.
    private val today = LocalDate.of(2026, 11, 11)

    @Test fun amanhaComHora() {
        val r = RuleParser.parse("consulta amanhã às 9h", today)
        assertEquals(today.plusDays(1), r.date)
        assertEquals(LocalTime.of(9, 0), r.time)
        assertTrue(r.hasKeyword)
        assertEquals("Consulta", r.title.replaceFirstChar { it.uppercase() })
    }

    @Test fun diaDaSemanaComMinutos() {
        val r = RuleParser.parse("reunião sexta 14:30", today)
        assertEquals(LocalDate.of(2026, 11, 13), r.date)
        assertEquals(LocalTime.of(14, 30), r.time)
    }

    @Test fun dataNumerica() {
        val r = RuleParser.parse("prova dia 21/12", today)
        assertEquals(LocalDate.of(2026, 12, 21), r.date)
        assertNull(r.time)
    }

    @Test fun semData() {
        val r = RuleParser.parse("comprar pão", today)
        assertNull(r.date)
        assertNull(r.time)
    }

    @Test fun boletoComValorEVencimento() {
        val linha = "23793.38128 60000.000004 00000.000406 8 84340000012345"
        val b = Bills.find("Sua fatura de R$ 123,45 vence em 20/11/2026. Linha: $linha", "Claro", today).single()
        assertEquals("boleto", b.kind)
        assertEquals(47, b.code.length)
        assertEquals("R$ 123,45", b.value)
        assertEquals(LocalDate.of(2026, 11, 20), b.due)
    }

    @Test fun textoSemBoleto() {
        assertTrue(Bills.find("Oi, tudo bem? Te ligo amanhã às 10h", "João").isEmpty())
    }

    @Test fun pixDaCrecheSemVencimento() {
        val bill = Bills.find("Mensagem da escola\nPagar creche\nFicou R\$ 350,00. Pix: financeiro@example.test", "Tesouraria", today).single()
        assertEquals("Pagar creche", bill.title)
        assertEquals("R$ 350,00", bill.value)
        assertEquals("financeiro@example.test", bill.code)
        assertEquals("pix_key", bill.kind)
        assertNull(bill.due)
    }

    @Test fun cobrançaSemCodigoComPrazoRelativo() {
        val bill = Bills.find("Pagar creche\nValor R\$ 350. Pagar até amanhã.", "Tesouraria", today).single()
        assertEquals("payment", bill.kind)
        assertTrue(bill.code.isBlank())
        assertEquals(today.plusDays(1), bill.due)
    }

    @Test fun comprovanteEChaveSemPedidoNaoCriamConta() {
        assertTrue(Bills.find("Comprovante: pagamento já realizado de R\$ 350,00. Pix: e@example.test", "Creche").isEmpty())
        assertTrue(Bills.find("Minha chave Pix: e@example.test", "Amigo").isEmpty())
        assertTrue(Bills.find("Certo, já paguei.\n> Pagar creche R\$ 350,00", "Amigo").isEmpty())
        assertTrue(Bills.find("Cobrança cancelada. Valor R\$ 350", "Creche").isEmpty())
    }

    @Test fun pixCopiaEColaPreservaEspacos() {
        val payload = "00020126580014br.gov.bcb.pix0136TESTEDEFORMATO12345678901234567890125204000053039865802BR5912ESCOLA TESTE6009SAO PAULO63048102"
        assertEquals(payload, Bills.find("Pix copia e cola: $payload", "Creche", today).single().code)
    }

    @Test fun whatsappJuntaAcaoComHorarioSemJuntarConversasSoltas() {
        val combined = WhatsAppContext.combine("Consegue buscar a Ana?", "Amanhã às 17h", today)!!
        val parsed = RuleParser.parse(combined, today)
        assertTrue(RuleParser.isStrong(parsed))
        assertTrue(parsed.title.contains("Ana"))
        assertEquals(today.plusDays(1), parsed.date)
        assertEquals(LocalTime.of(17, 0), parsed.time)
        assertNull(WhatsAppContext.combine("Consegue buscar a Ana?", "Muito obrigado", today))
        assertNull(WhatsAppContext.combine("Consulta amanhã às 15h", "Amanhã às 17h", today))
    }

    @Test fun whatsappCapturaAPendenciaEPixEmMensagensSeparadas() {
        val combined = WhatsAppContext.combinePayment("Pagar creche", "R\$ 350,00. Pix: escola@example.test")!!
        assertEquals("escola@example.test", Bills.find(combined, "Creche").single().code)
        assertNull(WhatsAppContext.combinePayment("Pagar creche R\$ 350,00", "Comprovante R\$ 350,00"))
    }

    @Test fun codigoDeRastreio() {
        assertEquals(listOf("AB123456789BR"), Parcels.find("Seu pedido foi postado: ab 123 456 789 br"))
        assertTrue(Parcels.find("pedido 123456").isEmpty())
    }

    @Test fun perguntaVaiParaConversa() {
        assertTrue(Assistant.isConversation("o que chegou de e-mail hoje"))
        assertTrue(Assistant.isConversation("tenho algo amanhã?"))
        assertTrue(Assistant.isConversation("você acha que dá tempo de ir à academia"))
        assertFalse(Assistant.isConversation("dentista amanhã 10h"))
        assertFalse(Assistant.isConversation("comprar leite"))
    }

    @Test fun emailAutomaticoIgnorado() {
        assertTrue(NotificationWatcher.AUTOMATED.containsMatchIn("no-reply@accounts.google.com alerta de segurança"))
        assertFalse(NotificationWatcher.AUTOMATED.containsMatchIn("joão: consulta com dr. paulo quinta às 15h"))
        assertFalse(NotificationWatcher.AUTOMATED.containsMatchIn("clínica: confirmação do seu pedido de consulta quinta às 10h"))
    }

    @Test fun vendasERecebimentosNaoViramContasAPagar() {
        assertTrue(Bills.find("Parabéns, você vendeu! O comprador escolheu boleto: pagamento pendente de R$ 250,00 com vencimento em 20/11/2026.", "Mercado Livre", today).isEmpty())
        assertTrue(Bills.find("Nova venda aprovada! Valor a receber: R$ 180,00. Envie o produto até amanhã.", "OLX", today).isEmpty())
        assertTrue(Bills.find("Você recebeu um Pix de R$ 95,00. Chave Pix: meu@email.com", "Nubank", today).isEmpty())
        assertTrue(Bills.find("Reembolso aprovado de R$ 49,90 na sua fatura.", "Loja", today).isEmpty())
    }

    @Test fun boletoReconheceNbspHifenQuebraDeLinhaEFatorFebraban() {
        // &nbsp; (\u00A0) e quebra de linha no meio da linha digitável do Itaú (341), fator 1656 = 10/12/2026, valor R$ 642,80.
        val itauMultiline = "34191.79001\u00A001043.510047\n91020.150008\u00A09\u00A016560000064280"
        val b = Bills.find("Segue boleto do condomínio:\nBeneficiário: CONDOMINIO ED AURORA\n$itauMultiline", "Administradora", LocalDate.of(2026, 12, 5)).single()
        assertEquals("boleto", b.kind)
        assertEquals("Itaú", b.institution)
        assertEquals("Condominio ED Aurora", b.beneficiary)
        assertEquals("R$ 642,80", b.value)
        assertEquals(LocalDate.of(2026, 12, 10), b.due)

        // Concessionária (48 dígitos com hífens: Energia / Gás, valor R$ 143,59).
        val luz = "83640000001-1 43590024020-9 02405000243-5 83121010211-5"
        val contaLuz = Bills.find("Fatura de energia vence em 18/11/2026:\n$luz", "Enel", today).single()
        assertEquals("boleto", contaLuz.kind)
        assertEquals(48, contaLuz.code.length)
        assertEquals("Energia / Gás", contaLuz.institution)
        assertEquals("R$ 143,59", contaLuz.value)
    }

    @Test fun bolePixUneQrCodePixELinhaDigitavelNumUnicoCardRico() {
        val linha = "34191.79001 01043.510047 91020.150008 9 16560000064280"
        val qrPix = "00020101021226580014br.gov.bcb.pix2536pix.exemplo.com/qr/v2/cobv/abc1234565204000053039865406642.805802BR5920CONDOMINIO ED AURORA6009SAO PAULO63048105"
        val extracted = "Referente a: Taxa condominial Dez/2026\nLinha digitável: $linha\nPix copia e cola: $qrPix"
        val bill = Bills.find(extracted, "Administradora", LocalDate.of(2026, 12, 5)).single()
        assertTrue(Bills.isHybridBolePix(bill))
        assertEquals(qrPix, Bills.pixPayload(bill))
        assertEquals(47, bill.code.length)
        assertEquals("Itaú", bill.institution)
        assertEquals("Condominio ED Aurora", bill.beneficiary)
        assertEquals("R$ 642,80", bill.value)
        assertEquals(LocalDate.of(2026, 12, 10), bill.due)
        assertEquals(2, Bills.copyActions(bill).size)
        assertEquals("⚡ Copiar Pix", Bills.copyActions(bill)[0].label)
    }

    @Test fun datasHorariosEConversaPicadaDoWhatsApp() {
        val r1 = RuleParser.parse("bora tomar um café amanhã umas 3 da tarde?", today)
        assertEquals(today.plusDays(1), r1.date)
        assertEquals(LocalTime.of(15, 0), r1.time)
        assertTrue(r1.hasKeyword)

        val r2 = RuleParser.parse("exame marcado para 10 de dez às 9 e meia", today)
        assertEquals(LocalDate.of(2026, 12, 10), r2.date)
        assertEquals(LocalTime.of(9, 30), r2.time)

        // 3 mensagens seguidas no WhatsApp (mais recente primeiro na lista de anteriores)
        val joined = WhatsAppContext.combineWindow(
            previousNewestFirst = listOf("Quinta agora", "Bora tomar um café?"),
            latest = "Pode ser às 16h",
            today = today,
        )!!
        val parsed = RuleParser.parse(joined, today)
        assertTrue(RuleParser.isStrong(parsed))
        assertEquals(LocalDate.of(2026, 11, 12), parsed.date)
        assertEquals(LocalTime.of(16, 0), parsed.time)

        // Agradecimento solto depois não regera sugestão
        assertNull(WhatsAppContext.combineWindow(listOf("Consulta amanhã às 15h"), "Muito obrigado", today))
    }
}

class AudioImportTest {
    @Test fun cabecalhoAdts() {
        // AAC-LC, 44,1 kHz, estéreo, quadro de 100 bytes.
        val h = AudioImport.adtsHeader(100, 2, 44100, 2).map { it.toInt() and 0xFF }
        assertEquals(listOf(0xFF, 0xF1, 0x50, 0x80, 0x0D, 0x7F, 0xFC), h)
    }
}

class AiUsageTest {
    @Test fun precoPorFamilia() {
        assertEquals(0.30 to 2.50, AiUsage.price("gemini-3.5-flash-lite"))
        assertEquals(0.75 to 3.75, AiUsage.price("gemini-3.8-flash", LocalDate.of(2026, 12, 31)))
        assertEquals(1.50 to 7.50, AiUsage.price("gemini-3.8-flash", LocalDate.of(2027, 1, 1)))
        assertEquals(2.0 to 10.0, AiUsage.price("gemini-4-carbon", LocalDate.of(2026, 11, 30)))
        assertEquals(4.0 to 20.0, AiUsage.price("gemini-4-carbon", LocalDate.of(2026, 12, 1)))
        assertEquals(1.0 to 5.0, AiUsage.price("claude-haiku-5-5"))
    }
}


class ModelSelectionTest {
    @Test fun usaModelosQueAChaveListou() {
        val gemini = listOf("gemini-4-carbon", "gemini-4-hydrogen", "gemini-3.5-flash-lite")
        assertEquals("gemini-4-hydrogen", AiClient.recommendMain(AiProvider.GEMINI, gemini))
        assertEquals("gemini-3.5-flash-lite", AiClient.recommendLight(AiProvider.GEMINI, gemini))
        assertEquals("gpt-5-mini", AiClient.recommendLight(AiProvider.OPENAI, listOf("gpt-5", "gpt-5-mini")))
        assertEquals("claude-haiku-5-5", AiClient.recommendLight(AiProvider.CLAUDE, listOf("claude-opus-5-5", "claude-haiku-5-5")))
    }

    @Test fun versoesDoLiteSaoComparadasPorComponente() {
        assertEquals("gemini-3.10-flash-lite", AiClient.recommendGeminiLite(listOf(
            "gemini-3.8-flash-lite", "gemini-3.10-flash-lite", "gemini-4.0-flash-lite-preview",
        )))
    }
}

/** Casos que já quebraram em produção: número decimal lido como data e título cortado no ponto. */
class DatasComNumerosTest {
    private val today = LocalDate.of(2026, 12, 6)

    @Test fun decimalNaoViraData() {
        val r = RuleParser.parse("comprar 3.2 kg de carne dia 15", today)
        assertEquals(LocalDate.of(2026, 12, 15), r.date)
        assertEquals("Comprar 3.2 kg de carne", r.title)
    }

    @Test fun notaComPontoNaoViraData() {
        val r = RuleParser.parse("nota 8.5 na prova de 18/12", today)
        assertEquals(LocalDate.of(2026, 12, 18), r.date)
        assertEquals("Nota 8.5 na prova", r.title)
    }

    @Test fun milharNaoCortaOTitulo() {
        val r = RuleParser.parse("pagar 1.500 reais dia 20", today)
        assertEquals(LocalDate.of(2026, 12, 20), r.date)
        assertEquals("Pagar 1.500 reais", r.title)
    }

    @Test fun telefoneComHifenNaoViraData() {
        val r = RuleParser.parse("ligar para 11-99999 no dia 10", today)
        assertEquals(LocalDate.of(2026, 12, 10), r.date)
    }

    @Test fun dataComPontoEHifenAindaFunciona() {
        assertEquals(LocalDate.of(2026, 12, 15), RuleParser.parse("reunião 15.12", today).date)
        assertEquals(LocalDate.of(2026, 12, 15), RuleParser.parse("reunião 15-12", today).date)
        assertEquals(LocalDate.of(2027, 3, 5), RuleParser.parse("consulta 5/3", today).date)
    }
}

/** Regressões críticas da Fase 1: NF-e, CRC16 Pix, estorno em fatura, virada de ano, rota offline, meia-noite e multi-dia. */
class ConfiabilidadeFase1Test {
    @Test fun chaveNfeDe44DigitosNaoViraBoleto() {
        val nfe = "35261212345678000199550010000012341000012345"
        val email = "Segue sua nota fiscal (documento NF-e). Chave de acesso: $nfe"
        assertTrue(Bills.find(email, "Loja", LocalDate.of(2026, 12, 15)).isEmpty())
    }

    @Test fun faturaCartaoComEstornoEBoletoValidoAindaEhAceita() {
        val linha = "34191.79001 01043.510047 91020.150008 9 16560000064280"
        val email = "Fatura do cartão\nEstorno realizado R$ 20,00\nMulta por atraso R$ 2,00\nLinha digitável: $linha"
        val b = Bills.find(email, "Nubank", LocalDate.of(2026, 12, 5)).single()
        // Prioriza o valor do código de barras (R$ 642,80), não o "R$ 20,00" do estorno ou "R$ 2,00" da multa.
        assertEquals("R$ 642,80", b.value)
        assertEquals(LocalDate.of(2026, 12, 10), b.due)
    }

    @Test fun pixComCrcInvalidoRejeitadoEQuebradoEmLinhasAceito() {
        val badCrc = "00020126580014br.gov.bcb.pix0136TESTEDEFORMATO12345678901234567890125204000053039865802BR5912ESCOLA TESTE6009SAO PAULO6304FFFF"
        assertTrue(Bills.find("Pix copia e cola: $badCrc", "Creche", LocalDate.of(2026, 12, 15)).isEmpty())

        val wrapped = "00020126580014br.gov.bcb.pix0136TESTEDEFORMATO1234567890123456789012\n5204000053039865802BR5912ESCOLA TESTE6009SAO PAULO63048102"
        val bill = Bills.find("Pix copia e cola:\n$wrapped", "Creche", LocalDate.of(2026, 12, 15)).single()
        assertFalse(bill.code.contains('\n'))
        assertTrue(BillDetails.isValidPixCrc(bill.code))
    }

    @Test fun vencimentoSemAnoEmDezembroRolaParaAnoSeguinte() {
        val b = Bills.find("Pagar condomínio R$ 400,00. Vencimento 05/01.", "Síndico", LocalDate.of(2026, 12, 20)).single()
        assertEquals(LocalDate.of(2027, 1, 5), b.due)
    }

    @Test fun comandoDeRotaOfflineNaoCrasha() {
        val act = Assistant.rulesActionsForTest("como chego no shopping")
        assertTrue(act != null && act.contains("shopping"))
    }

    @Test fun sugestaoNaoExpiraEntreMeiaNoiteEUmaHora() {
        val s = Suggestion(
            title = "Dentista",
            date = LocalDate.of(2026, 12, 16),
            time = LocalTime.of(15, 0),
            kind = Kind.EVENT,
            origin = "WhatsApp",
            text = "dentista às 15h",
        )
        assertFalse(SuggestionStore.expired(s, java.time.LocalDateTime.of(2026, 12, 16, 0, 30)))
        assertTrue(SuggestionStore.expired(s, java.time.LocalDateTime.of(2026, 12, 16, 16, 30)))
    }

    @Test fun memoriaNaoSequestraPerguntaDeAgenda() {
        val facts = listOf(Memory.Fact(text = "A festa de aniversário da tia é no restaurante"))
        assertNull(Memory.matchFact(facts, "O que tenho amanhã?"))
        assertTrue(Memory.matchFact(facts, "Onde é o aniversário da tia?") != null)
    }

    @Test fun eventoMultiDiaContinuaVisivelEmHoje() {
        val zone = java.time.ZoneId.of("America/Sao_Paulo")
        val today = LocalDate.of(2026, 12, 15)
        val item = com.trevisolli.agendawidget.data.AgendaItem(
            title = "Viagem",
            source = com.trevisolli.agendawidget.data.Source.CALENDAR,
            startMillis = LocalDate.of(2026, 12, 12).atStartOfDay(zone).toInstant().toEpochMilli(),
            endMillis = LocalDate.of(2026, 12, 18).atStartOfDay(zone).toInstant().toEpochMilli(),
            dateOnly = true,
            overdue = false,
            color = 0,
            openUri = null,
        )
        assertTrue(com.trevisolli.agendawidget.data.Range.DAY.includes(item, zone, today))
    }

    @Test fun voiceQueuePreservaMimeDosFormatosDeAudio() {
        for (mime in listOf("audio/ogg", "audio/mp3", "audio/wav", "audio/mp4", "audio/flac", "audio/aac")) {
            val ext = VoiceQueue.extensionFor(mime)
            assertEquals(mime, VoiceQueue.mimeFor(ext))
        }
    }
}

/** Fase 2: insights práticos de clima, janelas livres (Slots) e contexto rico no resumo. */
class InsightsPhase2Test {
    private val zone = java.time.ZoneId.of("America/Sao_Paulo")

    private fun event(
        title: String,
        start: java.time.LocalDateTime,
        end: java.time.LocalDateTime,
    ) = com.trevisolli.agendawidget.data.AgendaItem(
        title = title,
        source = com.trevisolli.agendawidget.data.Source.CALENDAR,
        startMillis = start.atZone(zone).toInstant().toEpochMilli(),
        endMillis = end.atZone(zone).toInstant().toEpochMilli(),
        dateOnly = false,
        overdue = false,
        color = 0,
        openUri = null,
    )

    @Test fun climaDetectaJanelaSecaEQuedaDeTemperatura() {
        val day = LocalDate.of(2026, 12, 16)
        val now = java.time.LocalDateTime.of(day, LocalTime.of(11, 0))
        val hours = listOf(
            com.trevisolli.agendawidget.data.WeatherSource.Hour(now, 10, 2, 26.0),
            com.trevisolli.agendawidget.data.WeatherSource.Hour(now.plusHours(1), 15, 2, 27.0),
            com.trevisolli.agendawidget.data.WeatherSource.Hour(now.plusHours(2), 20, 2, 28.0),
            com.trevisolli.agendawidget.data.WeatherSource.Hour(now.plusHours(4), 75, 61, 24.0),
            com.trevisolli.agendawidget.data.WeatherSource.Hour(now.plusHours(8), 30, 3, 18.0),
        )
        val w = com.trevisolli.agendawidget.data.WeatherSource.Weather(
            code = 2,
            temp = 26.0,
            isDay = true,
            hours = hours,
            fetchedAt = System.currentTimeMillis(),
            sunset = "18:45",
        )
        val insights = com.trevisolli.agendawidget.data.WeatherSource.insights(w, emptyList(), now, zone)
        assertTrue(insights.any { it.contains("Janela seca até 15h") })
        assertTrue(insights.any { it.contains("Esfria mais tarde") && it.contains("casaco") })
        assertTrue(com.trevisolli.agendawidget.data.WeatherSource.forecastLine(w, now).contains("pôr do sol 18:45"))
    }

    @Test fun climaDetectaCalorComUvENaoQuebraComNaN() {
        val day = LocalDate.of(2026, 12, 16)
        val now = java.time.LocalDateTime.of(day, LocalTime.of(10, 0))
        val hot = com.trevisolli.agendawidget.data.WeatherSource.Weather(
            code = 0,
            temp = 31.0,
            isDay = true,
            hours = listOf(
                com.trevisolli.agendawidget.data.WeatherSource.Hour(now, 0, 0, 31.0, apparentTemp = 35.0, uvIndex = 9.0),
            ),
            fetchedAt = System.currentTimeMillis(),
            apparentTemp = 34.0,
            uvMax = 9.5,
        )
        val insights = com.trevisolli.agendawidget.data.WeatherSource.insights(hot, emptyList(), now, zone)
        assertTrue(insights.any { it.contains("Calor forte") && it.contains("UV alto") })

        val nanWeather = com.trevisolli.agendawidget.data.WeatherSource.Weather(
            code = 0,
            temp = Double.NaN,
            isDay = true,
            hours = emptyList(),
            fetchedAt = 0L,
        )
        assertEquals("Céu limpo", nanWeather.label)
        assertTrue(com.trevisolli.agendawidget.data.WeatherSource.insights(nanWeather, emptyList(), now, zone).isEmpty())
    }

    @Test fun weatherParseAceitaCacheAntigoENovoFormato() {
        val legacy = org.json.JSONObject(
            """{"fetchedAt":123,"current":{"temperature_2m":23.4,"weather_code":3,"is_day":1},"hourly":{"time":["2026-12-16T12:00"],"precipitation_probability":[20],"weather_code":[3],"temperature_2m":[24.0]}}""",
        )
        val parsedLegacy = com.trevisolli.agendawidget.data.WeatherSource.parse(legacy)
        assertEquals(23.4, parsedLegacy.temp, 0.01)
        assertEquals(-1, parsedLegacy.humidity)
        assertNull(parsedLegacy.sunset)

        val rich = org.json.JSONObject(
            """{"fetchedAt":456,"current":{"temperature_2m":28.0,"apparent_temperature":31.5,"relative_humidity_2m":82,"wind_speed_10m":18.0,"weather_code":1,"is_day":1},"hourly":{"time":["2026-12-16T12:00"],"precipitation_probability":[10],"weather_code":[1],"temperature_2m":[28.0],"apparent_temperature":[31.5],"uv_index":[8.4]},"daily":{"sunrise":["2026-12-16T05:18"],"sunset":["2026-12-16T18:52"],"uv_index_max":[9.2]}}""",
        )
        val parsedRich = com.trevisolli.agendawidget.data.WeatherSource.parse(rich)
        assertEquals(82, parsedRich.humidity)
        assertEquals("18:52", parsedRich.sunset)
        assertEquals(9.2, parsedRich.uvMax, 0.01)
    }

    @Test fun slotsTrataEventoMultidiaMeiaNoiteEDepoisDas20h() {
        val day = LocalDate.of(2026, 12, 16)
        val items = listOf(
            // Evento multidia que começou ontem e termina hoje às 10:30.
            event("Conferência", java.time.LocalDateTime.of(day.minusDays(1), LocalTime.of(18, 0)), java.time.LocalDateTime.of(day, LocalTime.of(10, 30))),
            // Evento à noite que atravessa a meia-noite (21:00 -> 01:00): não pode poluir janela 8h–20h!
            event("Show", java.time.LocalDateTime.of(day, LocalTime.of(21, 0)), java.time.LocalDateTime.of(day.plusDays(1), LocalTime.of(1, 0))),
        )
        val ranges = Slots.freeRangesForDay(items, day, zone)
        assertEquals(listOf(LocalTime.of(10, 30) to LocalTime.of(20, 0)), ranges)

        val highlight = Slots.todayHighlight(items, zone, java.time.LocalDateTime.of(day, LocalTime.of(9, 0)))
        assertEquals("janela livre 10:30–20:00", highlight)

        // Depois das 19h não sugere janela livre diurna.
        assertNull(Slots.todayHighlight(items, zone, java.time.LocalDateTime.of(day, LocalTime.of(19, 30))))
    }

    @Test fun summaryDestacaContaUrgenteComPixEContextoDoDia() {
        val today = LocalDate.of(2026, 12, 16)
        val now = java.time.LocalDateTime.of(today, LocalTime.of(9, 30))
        val bill = Bills.Bill(
            payee = "Alta Rede",
            value = "R$ 129,90",
            due = today,
            code = "000201pix",
            kind = "pix",
            title = "Internet fibra",
        )
        val distant = Bills.Bill(
            payee = "IPTU",
            value = "R$ 500,00",
            due = today.plusDays(20),
            code = "123",
            kind = "boleto",
        )
        val urgent = Summary.urgentBills(listOf(distant, bill), today)
        assertEquals(listOf(bill), urgent)

        val ruleText = Summary.rules(emptyList(), urgentBill = bill, today = today, zone = zone)
        assertTrue(ruleText.contains("Internet fibra") && ruleText.contains("Pix pronto"))

        val prompt = Summary.buildPrompt(
            now = now,
            relevant = emptyList(),
            weather = null,
            weatherInsights = emptyList(),
            bills = urgent,
            suggestions = listOf(
                Suggestion(title = "Almoço com João", date = today, time = LocalTime.of(12, 30), kind = Kind.EVENT, origin = "WhatsApp", text = "almoço 12h30"),
            ),
            birthdays = listOf(Birthdays.Person("Ana Silva", 32)),
            parcels = emptyList(),
            freeSlot = "tarde livre 14:00–18:00",
            memories = listOf(Memory.Fact(text = "Otomax da Amelie antes de dormir")),
        )
        assertTrue(prompt.contains("Pix pronto para copiar"))
        assertTrue(prompt.contains("Almoço com João"))
        assertTrue(prompt.contains("Ana Silva (32 anos)"))
        assertTrue(prompt.contains("tarde livre 14:00–18:00"))
        assertTrue(prompt.contains("Otomax da Amelie"))
    }
}

/** Fase 3: widget minimalista Consigliere · Foco (prioridade de cartão, comentários de eventos e ações de 1 toque). */
class FocusWidgetPhase3Test {
    private val zone = java.time.ZoneId.of("America/Sao_Paulo")

    private fun calEvent(
        title: String,
        start: java.time.LocalDateTime,
        end: java.time.LocalDateTime,
        desc: String? = null,
    ) = com.trevisolli.agendawidget.data.AgendaItem(
        title = title,
        source = com.trevisolli.agendawidget.data.Source.CALENDAR,
        startMillis = start.atZone(zone).toInstant().toEpochMilli(),
        endMillis = end.atZone(zone).toInstant().toEpochMilli(),
        dateOnly = false,
        overdue = false,
        color = 0xFF4C8DF6.toInt(),
        openUri = "content://com.android.calendar/events/1",
        description = desc,
    )

    @Test fun agendaItemDescriptionRoundTripECompatibilidadeAntiga() {
        val original = calEvent(
            title = "Cancelar assinatura Standard (ayml.com)",
            start = java.time.LocalDateTime.of(2026, 12, 20, 10, 0),
            end = java.time.LocalDateTime.of(2026, 12, 20, 10, 15),
            desc = "Mês grátis da promoção termina amanhã",
        )
        val restored = com.trevisolli.agendawidget.data.AgendaItem.fromJson(original.toJson())
        assertEquals("Mês grátis da promoção termina amanhã", restored.description)

        val legacyJson = original.toJson().apply { remove("desc") }
        assertNull(com.trevisolli.agendawidget.data.AgendaItem.fromJson(legacyJson).description)
    }

    @Test fun focusCardPriorizaSugestaoDepoisBolePixDepoisCompromissoComComentarios() {
        val now = java.time.LocalDateTime.of(2026, 12, 16, 10, 0)
        val today = now.toLocalDate()
        val futureEvent = calEvent(
            title = "Cancelar assinatura Standard (ayml.com)",
            start = java.time.LocalDateTime.of(2026, 12, 20, 10, 0),
            end = java.time.LocalDateTime.of(2026, 12, 20, 10, 15),
            desc = "Mês grátis da promoção termina",
        )
        val snapshot = com.trevisolli.agendawidget.data.Snapshot(listOf(futureEvent), emptyList(), 1L)
        val bill = Bills.Bill(
            id = "b1",
            payee = "Alta Rede",
            value = "R$ 129,90",
            due = today,
            code = "34191790010104351004791020150008916560000064280",
            kind = "boleto",
            title = "Alta Rede Fiber",
            pixCode = "000201pixvalido",
            institution = "Itaú",
        )
        val suggestion = Suggestion(
            id = "s1",
            title = "Dentista Dra. Paula",
            date = today.plusDays(1),
            time = LocalTime.of(15, 0),
            kind = Kind.EVENT,
            origin = "WhatsApp · Ana",
            text = "Confirmado dentista amanhã às 15h",
        )

        // 1. Sugestão pendente vence primeiro com botão "📅 Agendar".
        val m1 = com.trevisolli.agendawidget.widget.FocusCard.pick(snapshot, listOf(bill), listOf(suggestion), null, now, zone)
        assertEquals("Dentista Dra. Paula", m1.title)
        assertTrue(m1.primaryAction is com.trevisolli.agendawidget.widget.FocusAction.ReviewSuggestion)
        assertEquals("📅 Agendar", m1.primaryAction?.label)

        // 2. Sem sugestão, BolePix urgente vence com botão "⚡ Copiar Pix".
        val m2 = com.trevisolli.agendawidget.widget.FocusCard.pick(snapshot, listOf(bill), emptyList(), null, now, zone)
        assertEquals("Alta Rede Fiber · R$ 129,90", m2.title)
        val copy = m2.primaryAction as com.trevisolli.agendawidget.widget.FocusAction.CopyCode
        assertEquals("⚡ Copiar Pix", copy.label)
        assertEquals("000201pixvalido", copy.code)

        // 3. Sem sugestão nem boleto urgente, mostra evento completo com data/hora e Comentários (estilo vivo/Jovi).
        val m3 = com.trevisolli.agendawidget.widget.FocusCard.pick(snapshot, emptyList(), emptyList(), null, now, zone)
        assertEquals("Consigliere · Eventos", m3.eyebrow)
        assertEquals("Cancelar assinatura Standard (ayml.com)", m3.title)
        assertEquals("domingo, 20/12/2026 · 10:00–10:15", m3.whenLine)
        assertEquals("Comentários: Mês grátis da promoção termina", m3.contextLine)
    }

    @Test fun focusCardMostraTarefaComConcluirEDiaLivreComClima() {
        val now = java.time.LocalDateTime.of(2026, 12, 16, 10, 0)
        val task = com.trevisolli.agendawidget.data.AgendaItem(
            title = "Otomax aplicar Amelie",
            source = com.trevisolli.agendawidget.data.Source.TODOIST,
            startMillis = LocalDate.of(2026, 12, 12).atStartOfDay(zone).toInstant().toEpochMilli(),
            endMillis = null,
            dateOnly = true,
            overdue = true,
            color = 0xFFE44332.toInt(),
            openUri = "https://app.todoist.com/app/task/t42",
            taskId = "t42",
        )
        val mTask = com.trevisolli.agendawidget.widget.FocusCard.pick(
            com.trevisolli.agendawidget.data.Snapshot(listOf(task), emptyList(), 1L),
            emptyList(),
            emptyList(),
            null,
            now,
            zone,
        )
        assertEquals("Consigliere · Atrasada", mTask.eyebrow)
        val complete = mTask.primaryAction as com.trevisolli.agendawidget.widget.FocusAction.CompleteTask
        assertEquals("t42", complete.taskId)

        val w = com.trevisolli.agendawidget.data.WeatherSource.Weather(
            code = 0,
            temp = 12.0,
            isDay = true,
            hours = emptyList(),
            fetchedAt = System.currentTimeMillis(),
        )
        val mFree = com.trevisolli.agendawidget.widget.FocusCard.pick(
            com.trevisolli.agendawidget.data.Snapshot.EMPTY,
            emptyList(),
            emptyList(),
            w,
            now,
            zone,
        )
        assertEquals("Agenda livre por agora", mFree.title)
        assertTrue(mFree.contextLine != null && mFree.contextLine!!.contains("Tempo frio"))
    }
}
