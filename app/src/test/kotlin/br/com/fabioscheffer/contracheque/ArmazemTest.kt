package br.com.fabioscheffer.contracheque

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArmazemTest {
    @get:Rule
    val pasta = TemporaryFolder()

    private fun novo(arquivo: File = File(pasta.root, "armazem.json")) = Armazem.em(arquivo)

    @Test
    fun salvarCriaLinhaComIdELogoEntraNaFila() {
        val a = novo()
        a.usarConta("u1")
        val id = a.salvar("lancamentos_mes", null, JSONObject().put("mes_referencia", "2026-08-01").put("descricao", "Falta"))
        val linha = a.linha("lancamentos_mes", id)!!
        assertEquals("u1", linha.getString("user_id"))
        assertEquals("Falta", linha.getString("descricao"))
        val fila = a.filaPendente()
        assertEquals(1, fila.size)
        assertEquals(Operacao.SALVAR, fila[0].tipo)
        assertEquals(id, fila[0].linha.getString("id"))
    }

    @Test
    fun editarJuntaOsCamposELevaALinhaInteira() {
        val a = novo()
        a.usarConta("u1")
        val id = a.salvar("lancamentos_mes", null, JSONObject().put("descricao", "Falta").put("valor_calculado", 10.0))
        a.salvar("lancamentos_mes", id, JSONObject().put("valor_calculado", 20.0))
        val linha = a.linha("lancamentos_mes", id)!!
        assertEquals("Falta", linha.getString("descricao"))
        assertEquals(20.0, linha.getDouble("valor_calculado"), 0.0)
        assertEquals(1, a.tabelas()["lancamentos_mes"]!!.size)
        // Duas alterações na fila, a última com a linha inteira.
        assertEquals(2, a.filaPendente().size)
        assertEquals("Falta", a.filaPendente()[1].linha.getString("descricao"))
    }

    @Test
    fun excluirTiraDaListaEEnfileiraSoOId() {
        val a = novo()
        a.usarConta("u1")
        val id = a.salvar("rubricas_catalogo", null, JSONObject().put("codigo", "X"))
        a.excluir("rubricas_catalogo", id)
        assertNull(a.linha("rubricas_catalogo", id))
        val ultima = a.filaPendente().last()
        assertEquals(Operacao.EXCLUIR, ultima.tipo)
        assertEquals(id, ultima.linha.getString("id"))
    }

    @Test
    fun excluirOndeApagaSoOQueCumpreOCriterio() {
        val a = novo()
        a.usarConta("u1")
        a.salvar("tabelas_oficiais", null, JSONObject().put("tipo", "INSS"))
        a.salvar("tabelas_oficiais", null, JSONObject().put("tipo", "IRRF"))
        a.excluirOnde("tabelas_oficiais") { it.optString("tipo") == "INSS" }
        assertEquals(listOf("IRRF"), a.tabelas()["tabelas_oficiais"]!!.map { it.getString("tipo") })
    }

    @Test
    fun concluirTiraDaFilaESubstituirTrocaATabela() {
        val a = novo()
        a.usarConta("u1")
        a.salvar("salario_base", null, JSONObject().put("valor", 100.0))
        a.concluir(a.filaPendente()[0].seq)
        assertEquals(0, a.quantidadePendente())
        a.substituir("salario_base", listOf(JSONObject().put("id", "s1").put("valor", 200.0)))
        assertEquals(200.0, a.linha("salario_base", "s1")!!.getDouble("valor"), 0.0)
    }

    @Test
    fun tudoSobreviveAoFecharEAbrirDeNovo() {
        val arquivo = File(pasta.root, "armazem.json")
        val a = novo(arquivo)
        a.usarConta("u1")
        val id = a.salvar("lancamentos_mes", null, JSONObject().put("descricao", "Falta"))
        a.marcarAtualizado("2026-11-29T10:00:00Z")
        val b = novo(arquivo)
        assertNotNull(b.linha("lancamentos_mes", id))
        assertEquals(1, b.quantidadePendente())
        assertEquals("u1", b.conta())
        assertTrue(b.temDados())
        // A numeração da fila continua de onde parou.
        b.salvar("lancamentos_mes", null, JSONObject().put("descricao", "Atraso"))
        assertEquals(listOf(1L, 2L), b.filaPendente().map { it.seq })
    }

    @Test
    fun outraContaNaoHerdaCopiaNemFila() {
        val a = novo()
        a.usarConta("u1")
        a.salvar("lancamentos_mes", null, JSONObject().put("descricao", "Falta"))
        a.usarConta("u2")
        assertEquals(0, a.quantidadePendente())
        assertTrue(a.tabelas()["lancamentos_mes"].isNullOrEmpty())
        assertFalse(a.temDados())
    }

    @Test
    fun arquivoCorrompidoComecaDoZero() {
        val arquivo = File(pasta.root, "armazem.json")
        arquivo.writeText("{ isto não é json")
        val a = novo(arquivo)
        assertEquals(0, a.quantidadePendente())
        assertFalse(a.temDados())
    }

    @Test
    fun dadosDeMontaOsMesesEOrdenaOsLancamentos() {
        val t = mapOf(
            "lancamentos_mes" to listOf(
                JSONObject().put("id", "2").put("mes_referencia", "2026-08-01").put("descricao", "B").put("data_evento", "2026-08-10"),
                JSONObject().put("id", "1").put("mes_referencia", "2026-08-01").put("descricao", "A").put("data_evento", "2026-08-02"),
            ),
            "meses_confirmados" to listOf(JSONObject().put("id", "c").put("mes_referencia", "2026-07-01")),
            "rubricas_catalogo" to listOf(
                JSONObject().put("id", "r").put("codigo", "F").put("descricao", "Falta").put("tipo", "desconto"),
            ),
        )
        val d = dadosDe(t)
        assertEquals(listOf("2026-08-01", "2026-07-01"), d.meses)
        assertEquals(listOf("A", "B"), d.lancamentos["2026-08-01"]!!.map { it.descricao })
        assertEquals("Falta", d.rubrica("F")!!.descricao)
        assertTrue("2026-07-01" in d.confirmados)
    }
}
