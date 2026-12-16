package com.trevisolli.agendawidget

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * O regex do Android é o ICU, não o do Java: flags embutidas como (?U) ou UNICODE_CHARACTER_CLASS
 * passam nos testes de JVM mas derrubam o app no celular (foi o bug da v3.7). Este teste barra o uso.
 */
class AndroidRegexGuardTest {
    @Test fun semRecursosDeRegexQueOAndroidNaoTem() {
        val forbiddenFlag = Regex("""\(\?[a-zA-Z]*U[a-zA-Z]*[:)]""")
        val files = File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue("Nenhum arquivo Kotlin encontrado em src/main/java", files.isNotEmpty())
        val offenders = files.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val code = line.replace(Regex("(?<!http:)(?<!https:)//.*$"), "")
                if ("UNICODE_CHARACTER_CLASS" in code || forbiddenFlag.containsMatchIn(code)) "${f.name}:${i + 1}" else null
            }
        }
        assertTrue("Regex não suportado no Android em: $offenders", offenders.isEmpty())
    }
}
