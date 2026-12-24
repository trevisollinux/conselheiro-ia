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

class BulletJournalTest {
    private val today = LocalDate.of(2026, 12, 19)

    @Test fun parseQuickInputReconheceSimbolosEHorario() {
        val t1 = BulletJournal.parseQuickInput("* ligar pro contador amanhã 10h", today = today)!!
        assertEquals(BulletJournal.BulletSymbol.TASK, t1.symbol)
        assertTrue(t1.priority)
        assertFalse(t1.inspire)
        assertEquals(today.plusDays(1), t1.date)
        assertEquals(LocalTime.of(10, 0), t1.reminderTime)

        val e1 = BulletJournal.parseQuickInput("o Dentista sexta 15:30", today = today)!!
        assertEquals(BulletJournal.BulletSymbol.EVENT, e1.symbol)
        assertEquals(LocalTime.of(15, 30), e1.reminderTime)

        val n1 = BulletJournal.parseQuickInput("! - Ideia de presente para o Natal", today = today)!!
        assertEquals(BulletJournal.BulletSymbol.NOTE, n1.symbol)
        assertTrue(n1.inspire)

        assertNull(BulletJournal.parseQuickInput("* !  ", today = today))
    }

    @Test fun promptBlockDestacaPrioridadesEAvisosEIgnoraConcluidas() {
        val entries = listOf(
            BulletJournal.Entry(symbol = BulletJournal.BulletSymbol.TASK, text = "Pagar IPVA", date = today, reminderTime = LocalTime.of(14, 0), priority = true),
            BulletJournal.Entry(symbol = BulletJournal.BulletSymbol.DONE, text = "Feito ontem", date = today),
            BulletJournal.Entry(symbol = BulletJournal.BulletSymbol.TASK, text = "Pendência antiga", date = today.minusDays(2)),
            BulletJournal.Entry(symbol = BulletJournal.BulletSymbol.NOTE, text = "Comprar livro novo", date = today),
        )
        val block = BulletJournal.promptBlock(entries, today)
        assertTrue(block.contains("* • Pagar IPVA"))
        assertTrue(block.contains("14:00"))
        assertTrue(block.contains("Pendência antiga"))
        assertTrue(block.contains("Comprar livro novo"))
        assertFalse(block.contains("Feito ontem"))
    }

    @Test fun entryJsonRoundTrip() {
        val original = BulletJournal.Entry(
            id = "b-1",
            symbol = BulletJournal.BulletSymbol.EVENT,
            text = "Consulta médica",
            date = today.plusDays(3),
            reminderTime = LocalTime.of(9, 30),
            priority = true,
            inspire = false,
            migratedTo = "22/12",
        )
        val restored = BulletJournal.Entry.fromJson(original.toJson())
        assertEquals(original.id, restored.id)
        assertEquals(original.symbol, restored.symbol)
        assertEquals(original.text, restored.text)
        assertEquals(original.date, restored.date)
        assertEquals(original.reminderTime, restored.reminderTime)
        assertEquals(original.priority, restored.priority)
        assertEquals(original.migratedTo, restored.migratedTo)
    }

    @Test fun temasMentaECadernoSaoClarosENoirEscuro() {
        assertFalse(com.trevisolli.agendawidget.ui.isDarkTheme(com.trevisolli.agendawidget.data.AppTheme.LIGHT, true))
        assertFalse(com.trevisolli.agendawidget.ui.isDarkTheme(com.trevisolli.agendawidget.data.AppTheme.MINT, true))
        assertFalse(com.trevisolli.agendawidget.ui.isDarkTheme(com.trevisolli.agendawidget.data.AppTheme.NOTEBOOK, true))
        assertTrue(com.trevisolli.agendawidget.ui.isDarkTheme(com.trevisolli.agendawidget.data.AppTheme.DARK, false))
        assertTrue(com.trevisolli.agendawidget.ui.isDarkTheme(com.trevisolli.agendawidget.data.AppTheme.SYSTEM, true))
        assertFalse(com.trevisolli.agendawidget.ui.isDarkTheme(com.trevisolli.agendawidget.data.AppTheme.SYSTEM, false))
    }

    @Test fun appThemeMapeiaParaWidgetTheme() {
        assertEquals(com.trevisolli.agendawidget.data.WidgetTheme.LIGHT, com.trevisolli.agendawidget.data.AppTheme.LIGHT.toWidgetTheme(true))
        assertEquals(com.trevisolli.agendawidget.data.WidgetTheme.DARK, com.trevisolli.agendawidget.data.AppTheme.DARK.toWidgetTheme(false))
        assertEquals(com.trevisolli.agendawidget.data.WidgetTheme.MINT, com.trevisolli.agendawidget.data.AppTheme.MINT.toWidgetTheme(true))
        assertEquals(com.trevisolli.agendawidget.data.WidgetTheme.NOTEBOOK, com.trevisolli.agendawidget.data.AppTheme.NOTEBOOK.toWidgetTheme(true))
        assertEquals(com.trevisolli.agendawidget.data.WidgetTheme.DARK, com.trevisolli.agendawidget.data.AppTheme.SYSTEM.toWidgetTheme(true))
        assertEquals(com.trevisolli.agendawidget.data.WidgetTheme.LIGHT, com.trevisolli.agendawidget.data.AppTheme.SYSTEM.toWidgetTheme(false))
    }

    @Test fun silentTriageLabelsResumePendenciasSemRuido() {
        assertTrue(com.trevisolli.agendawidget.ui.silentTriageLabels(0, 0, 0).isEmpty())
        assertEquals(
            listOf("1 conta vencendo", "1 pendência de ontem", "1 sugestão para revisar"),
            com.trevisolli.agendawidget.ui.silentTriageLabels(1, 1, 1),
        )
        assertEquals(
            listOf("2 contas vencendo", "3 pendências anteriores", "4 sugestões para revisar"),
            com.trevisolli.agendawidget.ui.silentTriageLabels(2, 3, 4),
        )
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

/** Filtro de promoções/newsletters dos prints reais e memória de gastos (contas pagas vs ignoradas). */
class FiltroContasEMemoriaGastosTest {
    private val today = LocalDate.of(2026, 12, 19)
    private val zone = java.time.ZoneId.of("America/Sao_Paulo")

    @Test fun promocoesNewslettersEAvisosDePrecoNaoViramConta() {
        // Alura (promoção com "cobrança anual" e "cancelar inscrição")
        assertTrue(
            Bills.find(
                "⏳ Última chance de 2026: a Cyber Sprint acaba hoje.\nCobrança anual de R$ 97,60. Cancelar inscrição.",
                "Laura | Alura",
                today,
                isEmail = true,
                isBulk = true,
            ).isEmpty(),
        )
        // HBO Max (aviso de reajuste de preço)
        assertTrue(
            Bills.find(
                "Aviso importante sobre o preço da sua assinatura\nO novo valor será R$ 334,80/ano. Vencimento automático.",
                "HBO Max",
                today,
                isEmail = true,
            ).isEmpty(),
        )
        // News Sindpd (artigo informativo em 3ª pessoa)
        assertTrue(
            Bills.find(
                "Saiba quando a empresa precisa pagar a 2ª parcela do 13\nMulta de R$ 10 por atraso.",
                "News Sindpd",
                today,
                isEmail = true,
            ).isEmpty(),
        )
        // Folha de S.Paulo (propaganda de assinatura)
        assertTrue(
            Bills.find(
                "Receba em casa a cobertura diária dos temas mais relevantes\nAssine agora por R$ 144,90 com vencimento mensal.",
                "Folha de S.Paulo",
                today,
                isEmail = true,
            ).isEmpty(),
        )
        // Intercept Brasil (newsletter jornalística)
        assertTrue(
            Bills.find(
                "Senador Van Hattem radicaliza crianças e adolescentes\nCusto de R$ 5.389,20. Leia na íntegra. Cancelar inscrição.",
                "Vinícius Madureira | Intercept Brasil",
                today,
                isEmail = true,
                isBulk = true,
            ).isEmpty(),
        )
        // LinkedIn
        assertTrue(
            Bills.find(
                "Tiago Henrique Bona via LinkedIn\nPagar R$ 1.200,00 em cursos. Vence em 25/12.",
                "Tiago Henrique Bona via LinkedIn",
                today,
                isEmail = true,
            ).isEmpty(),
        )
        // Propaganda no WhatsApp
        assertTrue(
            Bills.find(
                "Promoção imperdível! Última chance só hoje de R$ 200 por apenas R$ 99,90, vencimento do cupom 20/12",
                "Loja Online",
                today,
                isEmail = false,
            ).isEmpty(),
        )
        // Newsletters / redes sociais bloqueadas também na triagem de sugestões
        assertTrue(BillDetails.isPromotionalOrNewsletter("Pioneira diretora húngara, um dos maiores nomes do cinema", "FILMICCA | Newsletter"))
        assertTrue(NotificationWatcher.AUTOMATED.containsMatchIn("tiago henrique bona via linkedin"))
    }

    @Test fun faturaRealECobrancaWhatsAppContinuamDetectadas() {
        // Mercado Pago com mês por extenso e header de disparo em massa (isBulk = true)
        val mp = Bills.find(
            "Pague seu cartão, a fatura vence em 17/dezembro\nValor total R$ 116,20\nCancelar inscrição.",
            "Mercado Pago",
            today,
            isEmail = true,
            isBulk = true,
        ).single()
        assertEquals("R$ 116,20", mp.value)
        assertEquals(LocalDate.of(2026, 12, 17), mp.due)

        // Boleto FEBRABAN real enviado em e-mail em massa
        val linha = "34191.79001 01043.510047 91020.150008 9 16560000064280"
        val bol = Bills.find(
            "Segue seu boleto:\n$linha\nCancelar inscrição.",
            "Administradora",
            LocalDate.of(2026, 12, 5),
            isEmail = true,
            isBulk = true,
        ).single()
        assertEquals("boleto", bol.kind)
        assertEquals("R$ 642,80", bol.value)

        // Cobranças diretas no WhatsApp
        assertEquals(1, Bills.find("Consegue me pagar R$ 80,00 até sexta?", "Amigo", today).size)
        assertEquals(1, Bills.find("Pagar creche R$ 350,00", "Tesouraria", today).size)
    }

    @Test fun memoriaDeGastosSomaPagasIgnoraDescartadasERespondeOffline() {
        assertEquals(java.math.BigDecimal("1234.56"), Bills.parseAmount("R$ 1.234,56"))
        assertEquals(java.math.BigDecimal("10"), Bills.parseAmount("R$ 10"))
        assertEquals(java.math.BigDecimal("116.20"), Bills.parseAmount("R$ 116,20"))
        assertEquals("R$ 1.234,56", Bills.formatAmount(java.math.BigDecimal("1234.56")))

        val dec10 = LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val dec18 = LocalDate.of(2026, 12, 18).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val nov15 = LocalDate.of(2026, 11, 15).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val all = listOf(
            Bills.Bill(payee = "Mercado Pago", value = "R$ 116,20", due = null, code = "", kind = "payment", paid = true, paidAt = dec18, addedAt = dec18),
            Bills.Bill(payee = "Enel", value = "R$ 183,80", due = null, code = "", kind = "boleto", paid = true, paidAt = dec10, addedAt = dec10),
            Bills.Bill(payee = "Alura Promo", value = "R$ 97,60", due = null, code = "", kind = "payment", dismissed = true, addedAt = dec18),
            Bills.Bill(payee = "Internet", value = "R$ 120,00", due = null, code = "", kind = "boleto", paid = true, paidAt = nov15, addedAt = nov15),
            Bills.Bill(payee = "Condomínio", value = "R$ 500,00", due = LocalDate.of(2026, 12, 22), code = "", kind = "boleto", paid = false, addedAt = dec18),
        )

        val block = Bills.spendingPromptBlock(all, today, zone)
        assertTrue(block.contains("R$ 300,00")) // 116,20 + 183,80 (Alura ignorada NÃO entra!)
        assertTrue(block.contains("R$ 120,00")) // mês anterior
        assertTrue(block.contains("Condomínio")) // conta aberta
        assertFalse(block.contains("Alura Promo")) // nunca aparece na memória de gastos

        val monthAns = Bills.spendingAnswerOffline(all, "quanto gastamos esse mês?", today, zone)!!
        assertTrue(monthAns.contains("R$ 300,00"))
        assertTrue(monthAns.contains("Mercado Pago"))
        assertTrue(monthAns.contains("Enel"))
        assertFalse(monthAns.contains("Alura Promo"))

        val mpAns = Bills.spendingAnswerOffline(all, "quanto paguei no Mercado Pago?", today, zone)!!
        assertTrue(mpAns.contains("R$ 116,20"))

        assertNull(Bills.spendingAnswerOffline(all, "o que tenho amanhã?", today, zone))
    }

    @Test fun origemDaContaExtraiLinkLimpoSnippetEGmailSearch() {
        val links = """
            Veja a imagem https://cdn.exemplo.com/logo.png
            Cancelar inscrição: https://exemplo.com/unsubscribe?id=123
            Redes: https://instagram.com/empresa
            Baixe sua fatura: https://pagamentos.exemplo.com/fatura/segunda-via?token=abc.
        """.trimIndent()
        assertEquals(
            "https://pagamentos.exemplo.com/fatura/segunda-via?token=abc",
            Bills.extractSourceUrl(links),
        )

        val pix = "00020101021226580014br.gov.bcb.pix2536pix.exemplo.com/qr/v2/cobv/abc1234565204000053039865406642.805802BR5920CONDOMINIO ED AURORA6009SAO PAULO63048105"
        val snippet = Bills.cleanSnippet("Olá,  segue   sua cobrança:\n\n\n$pix")!!
        assertTrue(snippet.contains("[código Pix]"))
        assertFalse(snippet.contains("0002010102"))

        val gmailBill = Bills.Bill(
            payee = "Mercado Pago",
            value = "R$ 116,20",
            due = null,
            code = "",
            kind = "payment",
            origin = "Gmail",
            senderAddress = "fatura@mercadopago.com",
            sourceSubject = "Sua fatura fechou",
        )
        val searchUrl = Bills.gmailSearchUrl(gmailBill)!!
        assertTrue(searchUrl.startsWith("https://mail.google.com/mail/u/0/#search/"))
        assertTrue(searchUrl.contains("fatura%40mercadopago.com"))
        assertEquals("Gmail · fatura@mercadopago.com", Bills.originSummary(gmailBill))

        val waBill = gmailBill.copy(origin = "WhatsApp", senderAddress = null, sourceSubject = null)
        assertNull(Bills.gmailSearchUrl(waBill))
        assertEquals("WhatsApp · Mercado Pago", Bills.originSummary(waBill))
    }
}
