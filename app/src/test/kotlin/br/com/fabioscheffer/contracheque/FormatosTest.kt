package br.com.fabioscheffer.contracheque

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatosTest {
    @Test
    fun dataAceitaBarrasOuSoDigitos() {
        assertEquals("2026-11-25", Formatos.lerData("25/11/2026"))
        assertEquals("2026-11-25", Formatos.lerData("25112026"))
        assertNull(Formatos.lerData("31/02/2026"))
        assertNull(Formatos.lerData("25/11/26"))
        assertNull(Formatos.lerData(""))
    }

    @Test
    fun mesAceitaBarrasOuSoDigitos() {
        assertEquals("2026-08-01", Formatos.lerMes("08/2026"))
        assertEquals("2026-08-01", Formatos.lerMes("082026"))
        assertNull(Formatos.lerMes("13/2026"))
        assertNull(Formatos.lerMes("8/2026"))
    }

    @Test
    fun numeroAceitaVirgulaPontoEMilhar() {
        assertEquals(1234.56, Formatos.lerNumero("1.234,56")!!, 0.0)
        assertEquals(1234.56, Formatos.lerNumero("1234.56")!!, 0.0)
        assertEquals(10.0, Formatos.lerNumero("R$ 10")!!, 0.0)
        assertNull(Formatos.lerNumero(""))
        assertNull(Formatos.lerNumero("abc"))
    }

    @Test
    fun camposDeEdicaoVoltamParaOTextoOriginal() {
        assertEquals("1234,50", Formatos.numeroParaCampo(1234.5))
        assertEquals("", Formatos.numeroParaCampo(null))
        assertEquals("3", Formatos.quantidadeParaCampo(3.0))
        assertEquals("1,5", Formatos.quantidadeParaCampo(1.5))
        assertEquals("25/11/2026", Formatos.textoData("2026-11-25"))
    }

    @Test
    fun linhaDoLancamentoFalaRubricaQuantidadeValorEData() {
        val dados = Dados(rubricas = listOf(Rubrica("F", "Falta", "desconto")))
        val l = LancamentoMes("F", 100.0, 2.0, "2026-11-10", "x", "")
        assertEquals(
            "Falta, desconto, quantidade 2, R$ 100,00, em 10/11/2026",
            ResumoDoMes.linhaLancamento(l, dados),
        )
        assertTrue(ResumoDoMes.linhaLancamento(LancamentoMes(null, null, descricao = "Livre"), dados).endsWith("sem valor"))
    }

    @Test
    fun oficialListaUmBlocoPorDocumentoComDivergencias() {
        val doc = DocumentoOficial("d1", "2026-08-01", "ago.pdf", 100.0, 10.0, 90.0, "confirmado")
        val dados = Dados(
            documentos = listOf(doc),
            itens = listOf(ItemOficial("d1", "1", "Salário", "provento", 100.0)),
            divergencias = listOf(Divergencia("v", "d1", "1", "Salário", 90.0, 100.0, 10.0, "divergente")),
        )
        val linhas = ResumoDoMes.oficial("2026-08-01", dados)
        assertEquals("ago.pdf, confirmado", linhas.first())
        assertTrue(linhas.any { it.startsWith("Divergência (divergente): Salário") })
        assertEquals(listOf("Nenhum documento oficial para este mês ainda."), ResumoDoMes.oficial("2026-09-01", dados))
    }
}
