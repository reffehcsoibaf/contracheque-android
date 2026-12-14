package br.com.fabioscheffer.contracheque

import java.text.Normalizer
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Regras de cálculo, sem interface: as mesmas do site e do programa Windows.
 * A referência é `contracheque/regras.py` (ramo `windows`) e, antes dela, o `index.html` do repositório
 * `contracheque`. Se uma mudar, muda nos três lugares.
 */
data class Faixa(
    val tipo: String, val vigenciaInicio: String, val ordem: Int,
    val valorDe: Double, val valorAte: Double?, val aliquota: Double, val parcelaDeduzir: Double,
    val id: String = "", val fonte: String? = null,
)

data class Parametro(
    val chave: String, val vigenciaInicio: String, val valor: Double,
    val id: String = "", val descricao: String? = null, val tipoValor: String = "percentual",
)

data class Rubrica(
    val codigo: String, val descricao: String, val tipo: String, val categoria: String? = null,
    val recorrente: Boolean = false, val unidadeCalculo: String? = null,
    val id: String = "", val regraCalculo: String? = null, val ativo: Boolean = true, val origem: String = "manual",
)

/** Um lançamento do mês; [valor] é o valor_calculado do servidor (nulo = ainda sem valor). */
data class LancamentoMes(
    val rubricaCodigo: String?, val valor: Double?, val quantidade: Double? = null,
    val dataEvento: String? = null,
    val id: String = "", val descricao: String = "", val observacoes: String? = null,
)

data class Progressivo(val valor: Double, val faixaOrdem: Int?, val aliquota: Double?)

data class CalculoAutomatico(
    val baseBruta: Double,
    val inss: Double? = null,
    val faixaInss: Pair<Int?, Double?>? = null,
    val baseIrrf: Double? = null,
    val irrf: Double? = null,
    val faixaIrrf: Double? = null,
    val salarioMinimo: Double? = null,
    val percentualInsalubridade: Double? = null,
    val insalubridade: Double? = null,
    val observacao: String = "",
)

data class Resumo(val proventos: Double, val descontos: Double, val liquido: Double)

object Regras {
    /** Constantes da redução mensal do IRRF (Lei 15.270/2025), fixas no site. */
    const val REDUCAO_FIXA = 978.62
    const val REDUCAO_COEF = 0.133145

    /** Math.round(x * 100) / 100 do JavaScript (meio para cima). */
    fun arredondar(valor: Double): Double = floor(valor * 100 + 0.5) / 100

    /** Faixas do [tipo] cuja vigência mais recente já começou em [dataRef] (aaaa-mm-dd), em ordem de faixa. */
    fun tabelaVigente(tabelas: List<Faixa>, tipo: String, dataRef: String): List<Faixa> {
        val candidatas = tabelas.filter { it.tipo == tipo && it.vigenciaInicio <= dataRef }
        if (candidatas.isEmpty()) return emptyList()
        val recente = candidatas.maxOf { it.vigenciaInicio }
        return candidatas.filter { it.vigenciaInicio == recente }.sortedBy { it.ordem }
    }

    /** (base x alíquota da faixa) - parcela a deduzir, nunca negativo. */
    fun calcularProgressivo(base: Double, faixas: List<Faixa>): Progressivo {
        if (faixas.isEmpty()) return Progressivo(0.0, null, null)
        val achada = faixas.firstOrNull { base >= it.valorDe && (it.valorAte == null || base <= it.valorAte) }
            ?: faixas.last()
        val bruto = base * (achada.aliquota / 100) - achada.parcelaDeduzir
        return Progressivo(max(0.0, bruto), achada.ordem, achada.aliquota)
    }

    /** Parâmetro de vigência mais recente já iniciada; se nenhuma, o primeiro com a chave; senão [padrao]. */
    fun valorParametro(parametros: List<Parametro>, chave: String, padrao: Double?, dataRef: String): Double? {
        val candidatos = parametros.filter { it.chave == chave && it.vigenciaInicio <= dataRef }
            .sortedByDescending { it.vigenciaInicio }
        if (candidatos.isNotEmpty()) return candidatos.first().valor
        return parametros.firstOrNull { it.chave == chave }?.valor ?: padrao
    }

    private fun parametro(parametros: List<Parametro>, chave: String, padrao: Double, dataRef: String) =
        valorParametro(parametros, chave, padrao, dataRef) ?: padrao

    /** Valor automático de uma rubrica recorrente, ou null se não se aplica. */
    fun valorEventoRecorrente(
        rubrica: Rubrica?, quantidade: Double?, salario: Double?, parametros: List<Parametro>, dataRef: String,
    ): Double? {
        if (rubrica == null || !rubrica.recorrente || quantidade == null || quantidade == 0.0) return null
        return when (rubrica.unidadeCalculo) {
            "valor_fixo_evento" ->
                valorParametro(parametros, "valor_evento_" + rubrica.codigo, null, dataRef)?.let { it * quantidade }
            "salario_por_dia" ->
                salario?.let { it / parametro(parametros, "dias_mes_referencia", 30.0, dataRef) * quantidade }
            "salario_por_hora" ->
                salario?.let { it / parametro(parametros, "carga_horaria_mensal", 220.0, dataRef) * quantidade }
            else -> null
        }
    }

    /** Categorias cujos dias saem dos dias trabalhados: atestado e férias lançados com quantidade. */
    val CATEGORIAS_AUSENCIA = listOf("atestado_afastamento", "ferias")

    /** Soma dos dias de atestado e de férias do mês: lançamentos de rubricas recorrentes dessas categorias. */
    fun diasAusentes(lancamentos: List<LancamentoMes>, rubricas: List<Rubrica>): Double =
        lancamentos.sumOf { l ->
            val r = rubricas.firstOrNull { it.codigo == l.rubricaCodigo }
            if (r != null && r.recorrente && r.categoria in CATEGORIAS_AUSENCIA) l.quantidade ?: 0.0 else 0.0
        }

    /** A rubrica de salário que calcula por dia (10Z3), ou null se ainda não está configurada assim. */
    fun rubricaDiasTrabalhados(rubricas: List<Rubrica>): Rubrica? =
        rubricas.firstOrNull { it.categoria == "salario_base" && it.recorrente && it.unidadeCalculo == "salario_por_dia" }

    /** Dias do mês de referência menos atestados e férias (nunca negativo). */
    fun diasTrabalhados(
        lancamentos: List<LancamentoMes>, rubricas: List<Rubrica>, parametros: List<Parametro>, dataRef: String,
    ): Double = max(0.0, parametro(parametros, "dias_mes_referencia", 30.0, dataRef) - diasAusentes(lancamentos, rubricas))

    /** Lançamento de dias trabalhados recalculado, pronto para gravar (id vazio = novo). */
    data class AjusteDias(val id: String?, val rubrica: String, val descricao: String, val quantidade: Double, val valor: Double?)

    /** Recalcula os dias trabalhados do mês; null se não se aplica (rubrica ou salário não configurados) ou nada mudou. */
    fun ajusteDiasTrabalhados(
        lancamentos: List<LancamentoMes>, rubricas: List<Rubrica>, parametros: List<Parametro>,
        salario: Double?, dataRef: String,
    ): AjusteDias? {
        val rub = rubricaDiasTrabalhados(rubricas)
        if (rub == null || salario == null) return null
        val dias = diasTrabalhados(lancamentos, rubricas, parametros, dataRef)
        val valor = valorEventoRecorrente(rub, dias, salario, parametros, dataRef)?.let { arredondar(it) }
        val atual = lancamentos.firstOrNull { it.rubricaCodigo == rub.codigo }
        if (atual != null && (atual.quantidade ?: 0.0) == dias && atual.valor == valor) return null
        return AjusteDias(atual?.id, rub.codigo, atual?.descricao?.ifBlank { null } ?: "Dias trabalhados", dias, valor)
    }

    /**
     * INSS, IRRF e insalubridade do mês. [salario] é o salário-base atual (null se não cadastrado).
     * Proventos entram na base; lançamento de rubrica de desconto não, nem o saldo devedor.
     */
    fun calcularAutomatico(
        salario: Double?, lancamentos: List<LancamentoMes>, rubricas: List<Rubrica>,
        tabelas: List<Faixa>, parametros: List<Parametro>, hoje: String,
    ): CalculoAutomatico {
        if (salario == null) {
            return CalculoAutomatico(
                0.0, observacao = "Cadastre o salário-base em Configurações para ver o cálculo automático.",
            )
        }
        val porCodigo = rubricas.associateBy { it.codigo }
        var proventos = 0.0
        for (l in lancamentos) {
            val valor = l.valor ?: continue
            val rub = porCodigo[l.rubricaCodigo]
            if (rub != null && rub.categoria == "saldo_devedor") continue // não é remuneração
            if (rub == null || rub.tipo == "provento") proventos += valor
        }
        val base = salario + proventos

        val faixasInss = tabelaVigente(tabelas, "INSS", hoje)
        val faixasIrrf = tabelaVigente(tabelas, "IRRF", hoje)
        if (faixasInss.isEmpty() || faixasIrrf.isEmpty()) {
            return CalculoAutomatico(
                base, observacao = "Tabelas de INSS/IRRF ainda não cadastradas para a competência atual.",
            )
        }
        val inss = calcularProgressivo(base, faixasInss)
        val dependentes = 0
        val deducaoDependentes = parametro(parametros, "irrf_dependente_deducao", 0.0, hoje) * dependentes
        val simplificado = parametro(parametros, "irrf_desconto_simplificado", 0.0, hoje)
        val baseLegal = base - inss.valor - deducaoDependentes
        val baseSimplificada = base - simplificado
        val baseIrrf = max(0.0, min(baseLegal, baseSimplificada))
        val irrfBruto = calcularProgressivo(baseIrrf, faixasIrrf)

        val tetoIsencao = parametro(parametros, "irrf_teto_isencao_lei15270", 5000.0, hoje)
        val tetoReducao = parametro(parametros, "irrf_teto_reducao_lei15270", 7350.0, hoje)
        var reducao = 0.0
        if (base <= tetoIsencao) reducao = irrfBruto.valor
        else if (base <= tetoReducao) reducao = max(0.0, REDUCAO_FIXA - REDUCAO_COEF * base)
        val irrf = max(0.0, irrfBruto.valor - reducao)

        val observacao =
            if (irrf == 0.0 && base <= tetoIsencao) {
                "IRRF zerado pela redução mensal (Lei 15.270/2025), pois a base bruta está até R$ 5.000,00."
            } else {
                "Cálculo estimado pela fórmula simplificada, com a redução mensal aplicável já descontada quando o caso."
            }
        var resultado = CalculoAutomatico(
            base, inss.valor, inss.faixaOrdem to inss.aliquota, baseIrrf, irrf, irrfBruto.aliquota,
            observacao = observacao,
        )
        val salarioMinimo = parametro(parametros, "salario_minimo", 0.0, hoje)
        if (salarioMinimo > 0) {
            val pct = parametro(parametros, "insalubridade", 0.0, hoje)
            resultado = resultado.copy(
                salarioMinimo = salarioMinimo, percentualInsalubridade = pct,
                insalubridade = salarioMinimo * (pct / 100),
            )
        }
        return resultado
    }

    /** Proventos, descontos e líquido dos lançamentos com valor (soma tudo, para conferir com o oficial). */
    fun resumoMes(lancamentos: List<LancamentoMes>, rubricas: List<Rubrica>): Resumo {
        val porCodigo = rubricas.associateBy { it.codigo }
        var proventos = 0.0
        var descontos = 0.0
        for (l in lancamentos) {
            val valor = l.valor ?: continue
            if (porCodigo[l.rubricaCodigo]?.tipo == "desconto") descontos += valor else proventos += valor
        }
        return Resumo(proventos, descontos, proventos - descontos)
    }

    /** 1234.5 -> "R$ 1.234,50"; negativo leva o sinal antes do R$. */
    fun formatarMoeda(valor: Double): String {
        val texto = String.format(Locale.US, "%,.2f", Math.abs(valor))
            .replace(",", "X").replace(".", ",").replace("X", ".")
        return (if (valor < 0) "-" else "") + "R$ " + texto
    }

    fun semAcentos(texto: String): String =
        Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
}
