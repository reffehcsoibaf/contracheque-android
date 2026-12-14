package br.com.fabioscheffer.contracheque

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Os mesmos casos de `testes/test_regras.py` do programa Windows. */
class RegrasTest {
    private val inss = listOf(
        Faixa("INSS", "2026-01-01", 1, 0.0, 1000.0, 10.0, 0.0),
        Faixa("INSS", "2026-01-01", 2, 1000.01, null, 20.0, 100.0),
        Faixa("INSS", "2025-01-01", 1, 0.0, null, 5.0, 0.0),
    )
    private val irrf = listOf(Faixa("IRRF", "2026-01-01", 1, 0.0, null, 10.0, 0.0))
    private val parametros = listOf(
        Parametro("salario_minimo", "2025-01-01", 1500.0),
        Parametro("salario_minimo", "2026-01-01", 1600.0),
        Parametro("insalubridade", "2026-01-01", 20.0),
        Parametro("irrf_desconto_simplificado", "2026-01-01", 0.0),
    )

    @Test
    fun tabelaVigentePegaAVigenciaMaisRecenteIniciada() {
        assertEquals(listOf(1, 2), Regras.tabelaVigente(inss, "INSS", "2026-06-01").map { it.ordem })
        assertEquals(5.0, Regras.tabelaVigente(inss, "INSS", "2025-06-01")[0].aliquota, 0.0)
        assertTrue(Regras.tabelaVigente(inss, "INSS", "2024-01-01").isEmpty())
    }

    @Test
    fun progressivoPelaFormulaSimplificada() {
        val faixas = Regras.tabelaVigente(inss, "INSS", "2026-06-01")
        val r = Regras.calcularProgressivo(2000.0, faixas)
        assertEquals(300.0, r.valor, 0.0)
        assertEquals(2, r.faixaOrdem)
        assertEquals(50.0, Regras.calcularProgressivo(500.0, faixas).valor, 0.0)
    }

    @Test
    fun parametroUsaAVigenciaMaisRecente() {
        assertEquals(1600.0, Regras.valorParametro(parametros, "salario_minimo", 0.0, "2026-06-01")!!, 0.0)
        assertEquals(1500.0, Regras.valorParametro(parametros, "salario_minimo", 0.0, "2025-06-01")!!, 0.0)
        // Antes de qualquer vigência, cai no primeiro cadastrado.
        assertEquals(1500.0, Regras.valorParametro(parametros, "salario_minimo", 0.0, "2024-01-01")!!, 0.0)
        assertEquals(7.0, Regras.valorParametro(parametros, "x", 7.0, "2026-06-01")!!, 0.0)
    }

    @Test
    fun eventoRecorrente() {
        var rub = Rubrica("HE", "Hora extra", "provento", recorrente = true, unidadeCalculo = "salario_por_hora")
        assertEquals(100.0, Regras.valorEventoRecorrente(rub, 10.0, 2200.0, emptyList(), "2026-06-01")!!, 1e-9)
        rub = rub.copy(unidadeCalculo = "salario_por_dia")
        assertEquals(300.0, Regras.valorEventoRecorrente(rub, 3.0, 3000.0, emptyList(), "2026-06-01")!!, 1e-9)
        rub = rub.copy(unidadeCalculo = "valor_fixo_evento")
        assertNull(Regras.valorEventoRecorrente(rub, 2.0, 3000.0, emptyList(), "2026-06-01"))
        val p = listOf(Parametro("valor_evento_HE", "2026-01-01", 50.0))
        assertEquals(100.0, Regras.valorEventoRecorrente(rub, 2.0, 3000.0, p, "2026-06-01")!!, 1e-9)
        assertNull(Regras.valorEventoRecorrente(rub, 0.0, 3000.0, p, "2026-06-01"))
    }

    @Test
    fun calculoSemSalarioESemTabelas() {
        val semSalario = Regras.calcularAutomatico(null, emptyList(), emptyList(), inss, parametros, "2026-06-01")
        assertTrue(semSalario.observacao.contains("Cadastre o salário-base"))
        val semTabelas = Regras.calcularAutomatico(3000.0, emptyList(), emptyList(), emptyList(), parametros, "2026-06-01")
        assertTrue(semTabelas.observacao.contains("ainda não cadastradas"))
    }

    @Test
    fun calculoCompletoEIsencao() {
        val rubricas = listOf(Rubrica("P", "Provento", "provento"), Rubrica("D", "Desconto", "desconto"))
        val lanc = listOf(
            LancamentoMes("P", 500.0), LancamentoMes("D", 900.0),
            LancamentoMes(null, 100.0), LancamentoMes("P", null),
        )
        val r = Regras.calcularAutomatico(3000.0, lanc, rubricas, inss + irrf, parametros, "2026-06-01")
        assertEquals(3600.0, r.baseBruta, 0.0) // desconto fora da base
        assertEquals(3600 * 0.2 - 100, r.inss!!, 1e-9)
        assertEquals(0.0, r.irrf!!, 0.0)
        assertTrue(r.observacao.contains("Lei 15.270")) // base até 5.000
        assertEquals(1600.0, r.salarioMinimo!!, 0.0)
        assertEquals(320.0, r.insalubridade!!, 1e-9)
    }

    @Test
    fun saldoDevedorFicaForaDaBaseTributavel() {
        val rubricas = listOf(
            Rubrica("P", "Provento", "provento", "salario_base"),
            Rubrica("S", "Saldo", "provento", "saldo_devedor"),
        )
        val lanc = listOf(LancamentoMes("P", 500.0), LancamentoMes("S", 5000.0))
        val r = Regras.calcularAutomatico(3000.0, lanc, rubricas, inss + irrf, parametros, "2026-06-01")
        assertEquals(3500.0, r.baseBruta, 0.0)
        // O resumo do mês (conferência com o oficial) continua somando tudo.
        assertEquals(5500.0, Regras.resumoMes(lanc, rubricas).proventos, 0.0)
    }

    @Test
    fun reducaoParcialAcimaDoTetoDeIsencao() {
        val r = Regras.calcularAutomatico(6000.0, emptyList(), emptyList(), inss + irrf, parametros, "2026-06-01")
        val baseIrrf = 6000 - (6000 * 0.2 - 100)
        val esperado = maxOf(0.0, baseIrrf * 0.10 - maxOf(0.0, 978.62 - 0.133145 * 6000))
        assertTrue(abs(r.irrf!! - esperado) < 1e-9)
    }

    @Test
    fun resumoEMoeda() {
        val rub = listOf(Rubrica("D", "Desconto", "desconto"))
        val r = Regras.resumoMes(listOf(LancamentoMes("D", 10.0), LancamentoMes(null, 100.0)), rub)
        assertEquals(Resumo(100.0, 10.0, 90.0), r)
        assertEquals("R$ 1.234,50", Regras.formatarMoeda(1234.5))
        assertEquals("-R$ 5,00", Regras.formatarMoeda(-5.0))
    }

    private val rubDias = listOf(
        Rubrica("10Z3", "Salário", "provento", "salario_base", true, "salario_por_dia"),
        Rubrica("2B05", "Atestado", "provento", "atestado_afastamento", true, "salario_por_dia"),
        Rubrica("MC03", "Férias no mês", "provento", "ferias", true, "sem_calculo"),
        Rubrica("MZ00", "Férias", "provento", "ferias", false, null),
    )

    @Test
    fun diasTrabalhadosDescontamAtestadoEFerias() {
        val l = listOf(
            LancamentoMes("2B05", null, 1.0), LancamentoMes("MC03", null, 10.0), LancamentoMes("MZ00", 500.0, 10.0),
        )
        assertEquals(11.0, Regras.diasAusentes(l, rubDias), 1e-9)
        assertEquals(19.0, Regras.diasTrabalhados(l, rubDias, emptyList(), "2026-12-01"), 1e-9)
        assertEquals(0.0, Regras.diasTrabalhados(listOf(LancamentoMes("MC03", null, 40.0)), rubDias, emptyList(), "2026-12-01"), 1e-9)
    }

    @Test
    fun ajusteCriaEAtualizaDiasTrabalhados() {
        val mes = "2026-12-01"
        val l = mutableListOf(LancamentoMes("2B05", null, 2.0, id = "a"), LancamentoMes("MC03", null, 15.0, id = "m"))
        val novo = Regras.ajusteDiasTrabalhados(l, rubDias, emptyList(), 3643.20, mes)!!
        assertEquals(13.0, novo.quantidade, 1e-9)
        assertEquals(1578.72, novo.valor!!, 1e-9)
        assertNull(novo.id)
        l.add(LancamentoMes("10Z3", 1578.72, 13.0, id = "b", descricao = "dias trabalhados"))
        assertNull(Regras.ajusteDiasTrabalhados(l, rubDias, emptyList(), 3643.20, mes))
        l[0] = LancamentoMes("2B05", null, 3.0, id = "a")
        val atual = Regras.ajusteDiasTrabalhados(l, rubDias, emptyList(), 3643.20, mes)!!
        assertEquals("b", atual.id)
        assertEquals("dias trabalhados", atual.descricao)
        assertNull(Regras.ajusteDiasTrabalhados(l, rubDias, emptyList(), null, mes))
    }
}
