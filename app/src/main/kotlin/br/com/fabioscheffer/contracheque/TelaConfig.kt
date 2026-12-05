package br.com.fabioscheffer.contracheque

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private fun moeda(v: Double?) = if (v == null) "—" else Regras.formatarMoeda(v)

private fun numero(v: Double?) = if (v == null) "—" else Formatos.numeroParaCampo(v)

@Composable
fun TelaConfiguracoes(estado: Estado, m: AppViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Configurações", grande = true) }
        item { Aviso(estado.aviso) }
        item { BotaoSecundario("Voltar", m::voltar) }
        items(SecaoConfig.entries.toList()) { secao ->
            Botao(secao.titulo, { m.ir(Destino.Secao(secao)) })
        }
    }
}

@Composable
fun TelaSecao(estado: Estado, secao: SecaoConfig, m: AppViewModel) {
    val dados = estado.dados
    val livre = !estado.ocupado
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo(secao.titulo, grande = true) }
        item { Aviso(estado.aviso) }
        item { BotaoSecundario("Voltar para as configurações", m::voltar) }
        when (secao) {
            SecaoConfig.SALARIO -> {
                item { Botao("Novo salário-base", { m.ir(Destino.FormSalario) }, livre) }
                val lista = dados.salarios.sortedByDescending { it.vigenciaInicio }
                if (lista.isEmpty()) item { Text("Salário-base não cadastrado.") }
                items(lista) {
                    Text(
                        "Desde " + Formatos.textoData(it.vigenciaInicio) + ": " + moeda(it.valor) +
                            (it.observacao?.let { o -> ". $o" } ?: ""),
                    )
                }
            }
            SecaoConfig.EVENTOS -> {
                item { Botao("Alterar valor por evento", { m.ir(Destino.FormEvento) }, livre) }
                val eventos = dados.rubricas.filter { it.recorrente && it.unidadeCalculo == "valor_fixo_evento" }
                if (eventos.isEmpty()) item { Text("Nenhuma rubrica recorrente com valor fixo por evento.") }
                items(eventos) {
                    val atual = Regras.valorParametro(dados.parametros, "valor_evento_" + it.codigo, null, LocalDate.now().toString())
                    Text(it.descricao + " (" + it.codigo + "): " + (if (atual != null) moeda(atual) else "ainda não definido"))
                }
            }
            SecaoConfig.PARAMETROS -> {
                item { Botao("Novo parâmetro", { m.ir(Destino.FormParametro) }, livre) }
                item { BotaoSecundario("Buscar salário mínimo com IA", { m.ir(Destino.FormBuscaMinimo) }, livre) }
                if (dados.parametros.isEmpty()) item { Text("Nenhum parâmetro cadastrado.") }
                items(dados.parametros.sortedWith(compareBy({ it.chave }, { it.vigenciaInicio }))) {
                    val valor = if (it.tipoValor == "percentual") Formatos.percentual(it.valor) else moeda(it.valor)
                    Text(
                        it.chave + (if (!it.descricao.isNullOrBlank()) ", ${it.descricao}" else "") + ": " + valor +
                            ", desde " + Formatos.textoData(it.vigenciaInicio),
                    )
                }
            }
            SecaoConfig.RUBRICAS -> {
                item { Botao("Nova rubrica", { m.ir(Destino.FormRubrica(null)) }, livre) }
                if (dados.rubricas.isEmpty()) item { Text("Nenhuma rubrica cadastrada.") }
                items(dados.rubricas.sortedBy { it.codigo }, key = { it.id.ifEmpty { it.codigo } }) { r ->
                    val texto = r.codigo + " " + r.descricao + ", " + (if (r.tipo == "provento") "provento" else "desconto") +
                        ", " + Rotulos.categoria(r.categoria) +
                        if (r.recorrente) ", recorrente (" + (Rotulos.UNIDADE_CURTA[r.unidadeCalculo] ?: "sim") + ")" else ""
                    LinhaComAcoes(
                        texto, listOf("Editar" to { m.ir(Destino.FormRubrica(r.id)) }),
                        aoExcluir = { m.excluirRubrica(r.id) }, habilitado = livre,
                    )
                }
            }
            SecaoConfig.CATEGORIAS -> {
                item {
                    Text(
                        "Cada categoria do contracheque pode ter uma categoria correspondente no Controle Financeiro, " +
                            "usada como sugestão ao exportar.",
                    )
                }
                val mapa = dados.categorias.associate { it.contracheque to it.financeiro }
                items(Rotulos.CATEGORIAS, key = { it.first }) { (chave, rotulo) ->
                    LinhaComAcoes(
                        rotulo + ": " + (mapa[chave] ?: "sem categoria definida"),
                        listOf("Alterar" to { m.ir(Destino.FormCategoria(chave)) }),
                    )
                }
            }
            SecaoConfig.TABELAS -> {
                item { Botao("Nova faixa", { m.ir(Destino.FormFaixa(null)) }, livre) }
                item { BotaoSecundario("Buscar tabela oficial com IA", { m.ir(Destino.FormBuscaTabela) }, livre) }
                if (dados.faixas.isEmpty()) item { Text("Nenhuma tabela cadastrada.") }
                val faixas = dados.faixas.sortedWith(
                    compareBy<Faixa>({ it.tipo }).thenByDescending { it.vigenciaInicio }.thenBy { it.ordem },
                )
                items(faixas, key = { it.id.ifEmpty { it.hashCode().toString() } }) { f ->
                    val texto = f.tipo + " desde " + Formatos.textoData(f.vigenciaInicio) + ", faixa " + f.ordem +
                        ": de " + numero(f.valorDe) + " até " + (if (f.valorAte == null) "sem teto" else numero(f.valorAte)) +
                        ", alíquota " + Formatos.percentual(f.aliquota) + ", parcela a deduzir " + numero(f.parcelaDeduzir)
                    LinhaComAcoes(
                        texto, listOf("Editar" to { m.ir(Destino.FormFaixa(f.id)) }),
                        aoExcluir = { m.excluirFaixa(f.id) }, habilitado = livre,
                    )
                }
            }
        }
    }
}

private fun hojeTexto() = Formatos.textoData(LocalDate.now().toString())

@Composable
fun FormSalario(estado: Estado, m: AppViewModel) = TelaFormulario(
    "Novo salário-base", estado.aviso,
    listOf(
        CampoTexto("valor", "Valor do salário em reais", "", Teclado.NUMERO),
        CampoTexto("vigencia", "Vale desde (dia/mês/ano)", hojeTexto(), Teclado.DATA),
    ),
    "Salvar o salário", m::salvarSalario, m::voltar, estado.ocupado,
)

@Composable
fun FormEvento(estado: Estado, m: AppViewModel) {
    val eventos = estado.dados.rubricas.filter { it.recorrente && it.unidadeCalculo == "valor_fixo_evento" }
        .sortedBy { it.descricao }.map { it.codigo to (it.descricao + " (" + it.codigo + ")") }
    TelaFormulario(
        "Valor por evento", estado.aviso,
        listOf(
            CampoEscolha("rubrica", "Rubrica", eventos, eventos.firstOrNull()?.first.orEmpty()),
            CampoTexto("valor", "Novo valor por evento em reais", "", Teclado.NUMERO),
        ),
        "Salvar o valor", m::salvarEvento, m::voltar, estado.ocupado,
    )
}

@Composable
fun FormParametro(estado: Estado, m: AppViewModel) = TelaFormulario(
    "Novo parâmetro", estado.aviso,
    listOf(
        CampoTexto("chave", "Identificador"),
        CampoTexto("descricao", "Descrição"),
        CampoEscolha("tipo", "Tipo", listOf("percentual" to "Percentual", "fixo" to "Valor fixo"), "percentual"),
        CampoTexto("valor", "Valor", "", Teclado.NUMERO),
    ),
    "Salvar o parâmetro", m::salvarParametro, m::voltar, estado.ocupado,
    apoio = listOf("O parâmetro vale a partir de hoje."),
)

@Composable
fun FormRubrica(estado: Estado, id: String?, m: AppViewModel) {
    val r = estado.dados.rubricas.firstOrNull { it.id == id }
    TelaFormulario(
        if (r == null) "Nova rubrica" else "Editar rubrica", estado.aviso,
        listOf(
            CampoTexto("codigo", "Código", r?.codigo.orEmpty()),
            CampoTexto("descricao", "Descrição", r?.descricao.orEmpty()),
            CampoEscolha("tipo", "Tipo", Rotulos.TIPOS_RUBRICA, r?.tipo ?: "provento"),
            CampoEscolha("categoria", "Categoria genérica", Rotulos.CATEGORIAS, r?.categoria ?: "salario_base"),
            CampoMarca("recorrente", "Lançamento recorrente diário (ex.: refeição, falta, atraso, atestado)", r?.recorrente ?: false),
            CampoEscolha(
                "unidade", "Como calcular o valor de cada evento (só vale se for recorrente)", Rotulos.UNIDADES,
                r?.unidadeCalculo ?: "valor_fixo_evento",
            ),
        ),
        "Salvar a rubrica", { m.salvarRubrica(id, it) }, m::voltar, estado.ocupado, chaveEstado = id ?: "nova",
    )
}

@Composable
fun FormCategoria(estado: Estado, chave: String, m: AppViewModel) {
    val atual = estado.dados.categorias.firstOrNull { it.contracheque == chave }?.financeiro.orEmpty()
    TelaFormulario(
        "Categoria no Financeiro: " + Rotulos.categoria(chave), estado.aviso,
        listOf(CampoTexto("categoria", "Categoria no Financeiro (vazio para limpar)", atual)),
        "Salvar a categoria", { m.salvarCategoria(chave, it["categoria"].orEmpty()) }, m::voltar, estado.ocupado,
        chaveEstado = chave,
    )
}

@Composable
fun FormFaixa(estado: Estado, id: String?, m: AppViewModel) {
    val f = estado.dados.faixas.firstOrNull { it.id == id }
    TelaFormulario(
        if (f == null) "Nova faixa de tabela oficial" else "Editar faixa", estado.aviso,
        listOf(
            CampoEscolha("tipo", "Tabela", Rotulos.TIPOS_TABELA, f?.tipo ?: "INSS"),
            CampoTexto("vigencia", "Vigente desde (dia/mês/ano)", if (f != null) Formatos.textoData(f.vigenciaInicio) else hojeTexto(), Teclado.DATA),
            CampoTexto("ordem", "Ordem da faixa", f?.ordem?.toString().orEmpty(), Teclado.NUMERO),
            CampoTexto("de", "Valor inicial (de)", Formatos.numeroParaCampo(f?.valorDe), Teclado.NUMERO),
            CampoTexto("ate", "Valor final (até; vazio = sem teto)", Formatos.numeroParaCampo(f?.valorAte), Teclado.NUMERO),
            CampoTexto("aliquota", "Alíquota (%)", Formatos.numeroParaCampo(f?.aliquota), Teclado.NUMERO),
            CampoTexto("parcela", "Parcela a deduzir", Formatos.numeroParaCampo(f?.parcelaDeduzir ?: 0.0), Teclado.NUMERO),
            CampoTexto("fonte", "Fonte", f?.fonte.orEmpty()),
        ),
        "Salvar a faixa", { m.salvarFaixa(id, it) }, m::voltar, estado.ocupado, chaveEstado = id ?: "nova",
    )
}

@Composable
fun FormBuscaTabela(estado: Estado, m: AppViewModel) = TelaFormulario(
    "Buscar tabela oficial com IA", estado.aviso,
    listOf(
        CampoEscolha("tipo", "Tabela", Rotulos.TIPOS_TABELA, "INSS"),
        CampoTexto("mes", "Mês de referência (mm/aaaa)", Formatos.textoMes(LocalDate.now().toString()), Teclado.MES),
    ),
    "Buscar", { m.buscarTabela(it["tipo"].orEmpty().ifBlank { "INSS" }, it["mes"].orEmpty()) }, m::voltar, estado.ocupado,
    apoio = listOf("A IA consulta fontes oficiais na web. Você confere o resultado antes de salvar."),
)

@Composable
fun FormBuscaMinimo(estado: Estado, m: AppViewModel) = TelaFormulario(
    "Buscar salário mínimo com IA", estado.aviso,
    listOf(CampoTexto("mes", "Mês de referência (mm/aaaa)", Formatos.textoMes(LocalDate.now().toString()), Teclado.MES)),
    "Buscar", { m.buscarMinimo(it["mes"].orEmpty()) }, m::voltar, estado.ocupado,
    apoio = listOf("A IA consulta fontes oficiais na web. Você confere o resultado antes de salvar."),
)

@Composable
fun TelaConfirmarBusca(estado: Estado, m: AppViewModel) {
    val busca = estado.busca
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Revisar o que a IA achou", grande = true) }
        item { Aviso(estado.aviso) }
        when (busca) {
            is Busca.Tabela -> {
                item {
                    Text(
                        (busca.fonte?.let { "Fonte indicada pela IA: $it. Confira antes de salvar." }
                            ?: "A IA não indicou uma fonte: confira os valores com atenção antes de salvar.")
                    )
                }
                item { Text("Tabela " + busca.tipo + ", vigente desde " + Formatos.textoData(busca.vigencia) + ", " + busca.faixas.size + " faixas. Salvar troca a tabela dessa vigência.") }
                items(busca.faixas) {
                    Text(
                        "Faixa " + it.ordem + ": de " + numero(it.valorDe) + " até " + (if (it.valorAte == null) "sem teto" else numero(it.valorAte)) +
                            ", alíquota " + Formatos.percentual(it.aliquota) + ", parcela a deduzir " + numero(it.parcelaDeduzir),
                    )
                }
            }
            is Busca.Minimo -> {
                item { Text("Fonte: " + (busca.fonte ?: "não informada") + ". Confira antes de salvar.") }
                item { Text("Salário mínimo " + moeda(busca.valor) + ", vigente desde " + Formatos.textoData(busca.vigencia) + ".") }
            }
            null -> item { Text("Nada para revisar.") }
        }
        item { Botao("Confirmar e salvar", m::confirmarBusca, estado.busca != null && !estado.ocupado) }
        item { BotaoSecundario("Cancelar, nada será salvo", m::voltar) }
    }
}
