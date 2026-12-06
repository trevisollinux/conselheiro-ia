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
        val linha = "23793.38128 60000.000003 00000.000400 1 84340000012345"
        val b = Bills.find("Sua fatura de R$ 123,45 vence em 20/11/2026. Linha: $linha", "Claro").single()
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
        val payload = "00020126580014br.gov.bcb.pix0136TESTEDEFORMATO12345678901234567890520400005912ESCOLA TESTE6304ABCD"
        assertEquals(payload, Bills.find("Pix copia e cola: $payload", "Creche").single().code)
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
        val itauMultiline = "34191.79001\u00A001043.510047\n91020.150008\u00A08\u00A016560000064280"
        val b = Bills.find("Segue boleto do condomínio:\nBeneficiário: CONDOMINIO ED AURORA\n$itauMultiline", "Administradora", LocalDate.of(2026, 12, 5)).single()
        assertEquals("boleto", b.kind)
        assertEquals("Itaú", b.institution)
        assertEquals("Condominio ED Aurora", b.beneficiary)
        assertEquals("R$ 642,80", b.value)
        assertEquals(LocalDate.of(2026, 12, 10), b.due)

        // Concessionária (48 dígitos com hífens: Energia / Gás, valor R$ 143,59).
        val luz = "83670000001-7 43590024020-9 02405000243-5 83121010211-0"
        val contaLuz = Bills.find("Fatura de energia vence em 18/11/2026:\n$luz", "Enel", today).single()
        assertEquals("boleto", contaLuz.kind)
        assertEquals(48, contaLuz.code.length)
        assertEquals("Energia / Gás", contaLuz.institution)
        assertEquals("R$ 143,59", contaLuz.value)
    }

    @Test fun bolePixUneQrCodePixELinhaDigitavelNumUnicoCardRico() {
        val linha = "34191.79001 01043.510047 91020.150008 8 16560000064280"
        val qrPix = "00020101021226580014br.gov.bcb.pix2536pix.exemplo.com/qr/v2/cobv/abc1234565204000053039865406642.805802BR5920CONDOMINIO ED AURORA6009SAO PAULO6304ABCD"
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
