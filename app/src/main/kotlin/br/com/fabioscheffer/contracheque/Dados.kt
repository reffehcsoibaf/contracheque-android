package br.com.fabioscheffer.contracheque

import org.json.JSONObject

/** Salário-base com a data a partir da qual vale. */
data class Salario(val valor: Double, val vigenciaInicio: String)

data class DocumentoOficial(
    val id: String, val mes: String, val nomeArquivo: String?,
    val totalProventos: Double?, val totalDescontos: Double?, val pagamentoLiquido: Double?,
)

data class ItemOficial(
    val documentoId: String, val rubricaCodigo: String?, val descricao: String,
    val tipo: String, val valor: Double,
)

/** Tudo o que o app lê do servidor, já convertido. */
data class Dados(
    val salarios: List<Salario> = emptyList(),
    val parametros: List<Parametro> = emptyList(),
    val faixas: List<Faixa> = emptyList(),
    val rubricas: List<Rubrica> = emptyList(),
    val lancamentos: Map<String, List<LancamentoMes>> = emptyMap(),
    val documentos: List<DocumentoOficial> = emptyList(),
    val itens: List<ItemOficial> = emptyList(),
    val confirmados: Set<String> = emptySet(),
) {
    /** Meses que têm lançamento ou documento oficial, do mais recente para o mais antigo. */
    val meses: List<String>
        get() = (lancamentos.keys + documentos.map { it.mes } + confirmados).toSortedSet().toList().reversed()
}

private fun JSONObject.texto(nome: String): String? =
    if (isNull(nome) || !has(nome)) null else getString(nome)

private fun JSONObject.numero(nome: String): Double? =
    if (isNull(nome) || !has(nome)) null else getDouble(nome)

object Conversao {
    fun salario(o: JSONObject) = Salario(o.getDouble("valor"), o.getString("vigencia_inicio"))

    fun parametro(o: JSONObject) =
        Parametro(o.getString("chave"), o.getString("vigencia_inicio"), o.getDouble("valor"))

    fun faixa(o: JSONObject) = Faixa(
        o.getString("tipo"), o.getString("vigencia_inicio"), o.getInt("faixa_ordem"),
        o.getDouble("valor_de"), o.numero("valor_ate"), o.getDouble("aliquota"),
        o.numero("parcela_deduzir") ?: 0.0,
    )

    fun rubrica(o: JSONObject) = Rubrica(
        o.getString("codigo"), o.optString("descricao", ""), o.getString("tipo"), o.texto("categoria"),
        o.optBoolean("lancamento_recorrente", false), o.texto("unidade_calculo"),
    )

    fun lancamento(o: JSONObject) = LancamentoMes(
        o.texto("rubrica_codigo"), o.numero("valor_calculado"), o.numero("quantidade"), o.texto("data_evento"),
    )

    fun documento(o: JSONObject) = DocumentoOficial(
        o.getString("id"), o.getString("mes_referencia"), o.texto("nome_arquivo"),
        o.numero("total_proventos"), o.numero("total_descontos"), o.numero("pagamento_liquido"),
    )

    fun item(o: JSONObject) = ItemOficial(
        o.getString("documento_id"), o.texto("rubrica_codigo"), o.optString("descricao", ""),
        o.getString("tipo"), o.getDouble("valor"),
    )
}

/** Datas e meses como se lê no Brasil. */
object Formatos {
    private val MESES = listOf(
        "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho",
        "agosto", "setembro", "outubro", "novembro", "dezembro",
    )

    /** "2026-11-01" -> "11/2026". */
    fun textoMes(iso: String) = if (iso.length >= 7) iso.substring(5, 7) + "/" + iso.substring(0, 4) else iso

    /** "2026-11-01" -> "novembro de 2026". */
    fun mesPorExtenso(iso: String) = MESES[iso.substring(5, 7).toInt() - 1] + " de " + iso.substring(0, 4)

    /** "2026-11-25" -> "25/11/2026". */
    fun textoData(iso: String?): String {
        if (iso.isNullOrEmpty()) return ""
        val p = iso.take(10).split("-")
        return if (p.size == 3) p.reversed().joinToString("/") else iso
    }

    /** 12.0 -> "12%"; 7.5 -> "7,5%". */
    fun percentual(v: Double?): String = when {
        v == null -> "—"
        v == Math.floor(v) -> v.toLong().toString() + "%"
        else -> String.format(java.util.Locale.US, "%.2f", v).replace('.', ',') + "%"
    }
}

/** Os textos de cada área do mês, montados à parte do visual (o mesmo conteúdo do programa Windows). */
object ResumoDoMes {
    private fun moeda(v: Double?) = if (v == null) "—" else Regras.formatarMoeda(v)

    fun texto(mes: String, dados: Dados, hoje: String): List<String> {
        val lancamentos = dados.lancamentos[mes].orEmpty()
        val salario = dados.salarios.maxByOrNull { it.vigenciaInicio }
        val r = Regras.resumoMes(lancamentos, dados.rubricas)
        val auto = Regras.calcularAutomatico(
            salario?.valor, lancamentos, dados.rubricas, dados.faixas, dados.parametros, hoje,
        )
        val linhas = mutableListOf(
            "Salário-base atual: " + if (salario != null) {
                moeda(salario.valor) + ", vigente desde " + Formatos.textoData(salario.vigenciaInicio)
            } else "não cadastrado",
            "Referente a " + Formatos.mesPorExtenso(mes),
            "Proventos lançados: " + moeda(r.proventos),
            "Descontos lançados: " + moeda(r.descontos),
            "Líquido estimado: " + moeda(r.liquido),
            "INSS e IRRF calculados automaticamente (estimativa; não substitui o contracheque oficial)",
        )
        if (auto.inss == null) {
            linhas += auto.observacao
        } else {
            val faixa = auto.faixaInss?.takeIf { it.first != null }
                ?.let { "${it.first}, ${Formatos.percentual(it.second)}" } ?: "—"
            linhas += "Base de cálculo (bruto tributável): " + moeda(auto.baseBruta)
            linhas += "INSS (faixa $faixa): " + moeda(auto.inss)
            linhas += "Base do IRRF: " + moeda(auto.baseIrrf)
            linhas += "IRRF (faixa ${Formatos.percentual(auto.faixaIrrf)}): " + moeda(auto.irrf)
            linhas += auto.observacao
        }
        if (auto.insalubridade == null) {
            linhas += "Adicional de insalubridade: salário mínimo vigente não cadastrado."
        } else {
            linhas += "Salário mínimo vigente: " + moeda(auto.salarioMinimo)
            linhas += "Insalubridade (${Formatos.percentual(auto.percentualInsalubridade)}): " + moeda(auto.insalubridade)
        }
        return linhas
    }

    /** O contracheque oficial do mês: título do documento uma vez e depois proventos e descontos. */
    fun oficial(mes: String, dados: Dados): List<String> {
        val documentos = dados.documentos.filter { it.mes == mes }
        if (documentos.isEmpty()) return listOf("Nenhum documento oficial para este mês ainda.")
        val saida = mutableListOf<String>()
        for (d in documentos) {
            saida += d.nomeArquivo ?: "Documento sem nome"
            val itens = dados.itens.filter { it.documentoId == d.id }
            for ((tipo, titulo) in listOf("provento" to "Proventos", "desconto" to "Descontos")) {
                val grupo = itens.filter { (it.tipo == "provento") == (tipo == "provento") }
                if (grupo.isEmpty()) continue
                saida += "$titulo:"
                grupo.forEach {
                    saida += (it.rubricaCodigo?.let { c -> "$c " } ?: "") + it.descricao + ", " + moeda(it.valor)
                }
            }
            saida += "Total de proventos: " + moeda(d.totalProventos) +
                ". Total de descontos: " + moeda(d.totalDescontos) +
                ". Líquido: " + moeda(d.pagamentoLiquido)
        }
        return saida
    }
}
