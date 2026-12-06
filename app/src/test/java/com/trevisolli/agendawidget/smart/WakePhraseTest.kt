package com.trevisolli.agendawidget.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePhraseTest {
    private fun result(vararg words: Triple<String, Double, Double>): String =
        """{"result":[""" + words.joinToString(",") { (w, conf, dur) ->
            """{"word":"$w","conf":$conf,"start":0.0,"end":$dur}"""
        } + """],"text":"x"}"""

    @Test fun palavraLongaAtiva() {
        assertEquals(
            WakePhrase.Activation.WORD,
            WakePhrase.activation(result(Triple("consigliere", 0.9, 0.6)), WakeWord.CONSIGLIERE),
        )
    }

    @Test fun palavraCurtaNaoAtivaNoModoLongo() {
        assertNull(WakePhrase.activation(result(Triple("consi", 0.95, 0.4)), WakeWord.CONSIGLIERE))
    }

    @Test fun palavraCurtaAtivaNoModoCurto() {
        assertEquals(
            WakePhrase.Activation.WORD,
            WakePhrase.activation(result(Triple("consi", 0.95, 0.4)), WakeWord.CONSI),
        )
    }

    @Test fun modoCurtoAindaAceitaAPalavraInteira() {
        assertEquals(
            WakePhrase.Activation.WORD,
            WakePhrase.activation(result(Triple("consigliere", 0.9, 0.6)), WakeWord.CONSI),
        )
    }

    @Test fun modoCurtoExigeMaisCerteza() {
        // 0,6 passaria no modo longo, mas não no curto: "consi" é fácil de confundir com fala comum.
        assertTrue(WakePhrase.isActivation("consigliere", 0.6, WakeWord.CONSIGLIERE))
        assertFalse(WakePhrase.isActivation("consi", 0.6, WakeWord.CONSI))
        assertTrue(WakePhrase.isActivation("consi", 0.9, WakeWord.CONSI))
    }

    @Test fun perguntaColadaNaPalavra() {
        val r = result(Triple("consi", 0.95, 0.4), Triple("agenda", 0.9, 0.5))
        assertEquals(WakePhrase.Activation.QUESTION, WakePhrase.activation(r, WakeWord.CONSI))
    }

    @Test fun gramaticaTemAPalavraEAsIscas() {
        val g = WakePhrase.grammar(WakeWord.CONSI)
        assertTrue(""""consi"""" in g)
        assertTrue(""""cosi"""" in g)
        assertTrue(""""[unk]"""" in g)
        assertFalse(""""consi"""" in WakePhrase.grammar(WakeWord.CONSIGLIERE))
    }
}
