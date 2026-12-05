package br.com.fabioscheffer.contracheque

import org.json.JSONArray
import org.json.JSONObject

/** Salário-base com a data a partir da qual vale. */
data class Salario(val valor: Double, val vigenciaInicio: String, val id: String = "", val observacao: String? = null)

data class DocumentoOficial(
    val id: String, val mes: String, val nomeArquivo: String?,
    val totalProventos: Double?, val totalDescontos: Double?, val pagamentoLiquido: Double?,
    val status: String = "pendente", val dataPagamento: String? = null,
    val empregador: String? = null, val funcionario: String? = null,
    val caminhoArquivo: String? = null, val lancamentoFinanceiroId: Long? = null,
    val exportadoEm: String? = null,
)

data class ItemOficial(
    val documentoId: String, val rubricaCodigo: String?, val descricao: String,
    val tipo: String, val valor: Double, val id: String = "", val quantidade: Double? = null,
    val criadoEm: String = "",
)

data class Divergencia(
    val id: String, val documentoId: String, val rubricaCodigo: String?, val descricao: String?,
    val valorCalculado: Double?, val valorOficial: Double?, val diferenca: Double?, val status: String,
)

data class CategoriaMapa(val id: String, val contracheque: String, val financeiro: String)

data class ConfigExportacao(val credor: String?, val devedor: String?, val banco: String?)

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
    val divergencias: List<Divergencia> = emptyList(),
    val categorias: List<CategoriaMapa> = emptyList(),
    val exportacao: ConfigExportacao? = null,
) {
    /** Meses que têm lançamento ou documento oficial, do mais recente para o mais antigo. */
    val meses: List<String>
        get() = (lancamentos.keys + documentos.map { it.mes } + confirmados).toSortedSet().toList().reversed()

    val salarioAtual: Salario? get() = salarios.maxByOrNull { it.vigenciaInicio }

    fun rubrica(codigo: String?): Rubrica? = rubricas.firstOrNull { it.codigo == codigo }
}

/** Monta os dados da tela a partir das tabelas guardadas (do servidor ou do aparelho). */
fun dadosDe(t: Map<String, List<JSONObject>>): Dados {
    fun l(tab: Tab) = t[tab.nome].orEmpty()
    return Dados(
        salarios = l(Tab.SALARIO).map(Conversao::salario),
        parametros = l(Tab.PARAMETROS).map(Conversao::parametro),
        faixas = l(Tab.FAIXAS).map(Conversao::faixa),
        rubricas = l(Tab.RUBRICAS).map(Conversao::rubrica),
        lancamentos = l(Tab.LANCAMENTOS).groupBy({ it.getString("mes_referencia").take(10) }, { Conversao.lancamento(it) })
            .mapValues { (_, v) -> v.sortedWith(compareBy({ it.dataEvento ?: "" }, { it.descricao })) },
        documentos = l(Tab.DOCUMENTOS).map(Conversao::documento),
        itens = l(Tab.ITENS).map(Conversao::item),
        confirmados = l(Tab.CONFIRMADOS).map { it.getString("mes_referencia").take(10) }.toSet(),
        divergencias = l(Tab.DIVERGENCIAS).map(Conversao::divergencia),
        categorias = l(Tab.CATEGORIAS).map(Conversao::categoria),
        exportacao = l(Tab.EXPORTACAO).firstOrNull()?.let(Conversao::exportacao),
    )
}

private fun JSONObject.texto(nome: String): String? =
    if (isNull(nome) || !has(nome)) null else getString(nome)

private fun JSONObject.numero(nome: String): Double? =
    if (isNull(nome) || !has(nome)) null else getDouble(nome)

object Conversao {
    fun salario(o: JSONObject) =
        Salario(o.getDouble("valor"), o.getString("vigencia_inicio"), o.optString("id"), o.texto("observacao"))

    fun parametro(o: JSONObject) = Parametro(
        o.getString("chave"), o.getString("vigencia_inicio"), o.getDouble("valor"),
        o.optString("id"), o.texto("descricao"), o.optString("tipo_valor", "percentual"),
    )

    fun faixa(o: JSONObject) = Faixa(
        o.getString("tipo"), o.getString("vigencia_inicio"), o.getInt("faixa_ordem"),
        o.getDouble("valor_de"), o.numero("valor_ate"), o.getDouble("aliquota"),
        o.numero("parcela_deduzir") ?: 0.0, o.optString("id"), o.texto("fonte"),
    )

    fun rubrica(o: JSONObject) = Rubrica(
        o.getString("codigo"), o.optString("descricao", ""), o.getString("tipo"), o.texto("categoria"),
        o.optBoolean("lancamento_recorrente", false), o.texto("unidade_calculo"),
        o.optString("id"), o.texto("regra_calculo"), o.optBoolean("ativo", true), o.optString("origem", "manual"),
    )

    fun lancamento(o: JSONObject) = LancamentoMes(
        o.texto("rubrica_codigo"), o.numero("valor_calculado"), o.numero("quantidade"), o.texto("data_evento"),
        o.optString("id"), o.optString("descricao", ""), o.texto("observacoes"),
    )

    fun documento(o: JSONObject) = DocumentoOficial(
        o.getString("id"), o.getString("mes_referencia"), o.texto("nome_arquivo"),
        o.numero("total_proventos"), o.numero("total_descontos"), o.numero("pagamento_liquido"),
        o.optString("status_extracao", "pendente"), o.texto("data_pagamento"),
        o.texto("nome_empregador"), o.texto("nome_funcionario"), o.texto("storage_path"),
        if (o.isNull("financeiro_lancamento_id") || !o.has("financeiro_lancamento_id")) null
        else o.getLong("financeiro_lancamento_id"),
        o.texto("financeiro_exportado_em"),
    )

    fun item(o: JSONObject) = ItemOficial(
        o.getString("documento_id"), o.texto("rubrica_codigo"), o.optString("descricao", ""),
        o.getString("tipo"), o.getDouble("valor"), o.optString("id"), o.numero("quantidade"),
        o.optString("created_at", ""),
    )

    fun divergencia(o: JSONObject) = Divergencia(
        o.getString("id"), o.getString("documento_id"), o.texto("rubrica_codigo"), o.texto("descricao"),
        o.numero("valor_calculado"), o.numero("valor_oficial"), o.numero("diferenca"),
        o.optString("status", "divergente"),
    )

    fun categoria(o: JSONObject) =
        CategoriaMapa(o.getString("id"), o.getString("categoria_contracheque"), o.getString("categoria_financeiro"))

    fun exportacao(o: JSONObject) =
        ConfigExportacao(o.texto("credor_padrao"), o.texto("devedor_padrao"), o.texto("banco_padrao"))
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

    /** "25/11/2026" (ou "25112026") -> "2026-11-25"; null se não for uma data válida. */
    fun lerData(texto: String): String? {
        val digitos = texto.filter { it.isDigit() }
        if (digitos.length != 8) return null
        val dia = digitos.substring(0, 2).toInt()
        val mes = digitos.substring(2, 4).toInt()
        val ano = digitos.substring(4, 8).toInt()
        return try {
            java.time.LocalDate.of(ano, mes, dia).toString()
        } catch (e: java.time.DateTimeException) {
            null
        }
    }

    /** "11/2026" (ou "112026") -> "2026-11-01"; null se inválido. */
    fun lerMes(texto: String): String? {
        val digitos = texto.filter { it.isDigit() }
        if (digitos.length != 6) return null
        val mes = digitos.substring(0, 2).toInt()
        val ano = digitos.substring(2, 6).toInt()
        if (mes !in 1..12) return null
        return "%04d-%02d-01".format(ano, mes)
    }

    /** "1.234,56" ou "1234.56" -> 1234.56; null se não for número. */
    fun lerNumero(texto: String): Double? {
        var t = texto.trim().replace("R$", "").replace(" ", "")
        if (t.isEmpty()) return null
        if (t.contains(',')) t = t.replace(".", "").replace(',', '.')
        return t.toDoubleOrNull()
    }

    /** 1234.5 -> "1234,50", para preencher campos de edição. */
    fun numeroParaCampo(v: Double?): String =
        if (v == null) "" else String.format(java.util.Locale.US, "%.2f", v).replace('.', ',')

    /** Quantidades podem ter casas decimais (horas): sem zeros sobrando. */
    fun quantidadeParaCampo(v: Double?): String = when {
        v == null -> ""
        v == Math.floor(v) -> v.toLong().toString()
        else -> v.toString().replace('.', ',')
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
        val salario = dados.salarioAtual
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

    /** Uma linha por lançamento, como se lê: rubrica, quantidade, valor e data. */
    fun linhaLancamento(l: LancamentoMes, dados: Dados): String {
        val rub = dados.rubrica(l.rubricaCodigo)
        val nome = l.descricao.ifBlank { rub?.descricao ?: "Sem descrição" }
        val partes = mutableListOf(nome)
        if (rub != null) partes += if (rub.tipo == "desconto") "desconto" else "provento"
        if (l.quantidade != null) partes += "quantidade " + Formatos.quantidadeParaCampo(l.quantidade)
        partes += if (l.valor != null) moeda(l.valor) else "sem valor"
        if (!l.dataEvento.isNullOrEmpty()) partes += "em " + Formatos.textoData(l.dataEvento)
        return partes.joinToString(", ")
    }

    /** O contracheque oficial do mês: um bloco por documento. */
    fun oficial(mes: String, dados: Dados): List<String> {
        val documentos = dados.documentos.filter { it.mes == mes }
        if (documentos.isEmpty()) return listOf("Nenhum documento oficial para este mês ainda.")
        return documentos.flatMap { documento(it, dados) }
    }

    /** Título do documento uma vez, depois proventos, descontos, totais e divergências. */
    fun documento(d: DocumentoOficial, dados: Dados): List<String> {
        val saida = mutableListOf((d.nomeArquivo ?: "Documento sem nome") + ", " + situacao(d))
        val itens = dados.itens.filter { it.documentoId == d.id }.sortedBy { it.criadoEm }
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
        for (v in dados.divergencias.filter { it.documentoId == d.id }) {
            saida += "Divergência (" + v.status + "): " + (v.descricao ?: v.rubricaCodigo ?: "item") +
                ", calculado " + moeda(v.valorCalculado) + ", oficial " + moeda(v.valorOficial) +
                ", diferença " + moeda(v.diferenca)
        }
        return saida
    }

    fun situacao(d: DocumentoOficial): String = when (d.status) {
        "confirmado" -> if (d.lancamentoFinanceiroId != null) {
            "confirmado, exportado em " + Formatos.textoData(d.exportadoEm?.take(10))
        } else "confirmado"
        "extraido" -> "lido, falta revisar"
        "erro" -> "erro na leitura"
        else -> "pendente"
    }
}

/** Anotações de JSON usadas na gravação. */
fun JSONArray.objetos(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
