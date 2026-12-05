package br.com.fabioscheffer.contracheque

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private fun moeda(v: Double?) = if (v == null) "—" else Regras.formatarMoeda(v)

/** Campo de texto cujo valor mora no modelo, para sobreviver à navegação entre telas. */
@Composable
private fun CampoDoModelo(
    rotulo: String, valor: String, aoMudar: (String) -> Unit, teclado: KeyboardType = KeyboardType.Text, ajuda: String? = null,
) {
    OutlinedTextField(
        value = valor, onValueChange = aoMudar, label = { Text(rotulo) },
        supportingText = ajuda?.let { { Text(it) } }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = teclado),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    )
}

@Composable
fun TelaRevisao(estado: Estado, m: AppViewModel) {
    val r = estado.revisao
    if (r == null) {
        TelaFormulario("Revisão", estado.aviso, emptyList(), "Voltar", { m.voltar() }, m::voltar, false)
        return
    }
    val c = r.cabecalho
    val somaProv = r.itens.filter { it.tipo == "provento" }.sumOf { it.valor }
    val somaDesc = r.itens.filter { it.tipo == "desconto" }.sumOf { it.valor }
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Revisar o contracheque", grande = true) }
        item { Aviso(estado.aviso) }
        item { Text("Confira os dados lidos. Nada é gravado até você confirmar.") }
        item { Titulo("Dados do documento") }
        item { CampoDoModelo("Mês de referência (mm/aaaa)", c["mes"].orEmpty(), { m.editarCabecalhoRevisao("mes", it) }, KeyboardType.Number) }
        item { CampoDoModelo("Data de pagamento (dia/mês/ano)", c["data"].orEmpty(), { m.editarCabecalhoRevisao("data", it) }, KeyboardType.Number) }
        item { CampoDoModelo("Empregador", c["empregador"].orEmpty(), { m.editarCabecalhoRevisao("empregador", it) }) }
        item { CampoDoModelo("Funcionário", c["funcionario"].orEmpty(), { m.editarCabecalhoRevisao("funcionario", it) }) }
        item {
            CampoDoModelo(
                "Total de proventos", c["proventos"].orEmpty(), { m.editarCabecalhoRevisao("proventos", it) }, KeyboardType.Decimal,
                "Em branco usa a soma dos itens.",
            )
        }
        item {
            CampoDoModelo(
                "Total de descontos", c["descontos"].orEmpty(), { m.editarCabecalhoRevisao("descontos", it) }, KeyboardType.Decimal,
                "Em branco usa a soma dos itens.",
            )
        }
        item {
            CampoDoModelo(
                "Pagamento líquido", c["liquido"].orEmpty(), { m.editarCabecalhoRevisao("liquido", it) }, KeyboardType.Decimal,
                "Em branco usa proventos menos descontos.",
            )
        }
        item { Titulo("Itens, " + r.itens.size) }
        item {
            Text(
                "Soma dos itens: proventos " + moeda(somaProv) + ", descontos " + moeda(somaDesc) +
                    ", líquido " + moeda(somaProv - somaDesc),
            )
        }
        item { BotaoSecundario("Adicionar item", { m.ir(Destino.FormItemRevisao(null)) }) }
        itemsIndexed(r.itens) { n, i ->
            val texto = (if (i.tipo == "desconto") "Desconto" else "Provento") + ": " +
                (i.codigo?.let { "$it " } ?: "") + i.descricao +
                (i.quantidade?.let { ", quantidade " + Formatos.quantidadeParaCampo(it) } ?: "") + ", " + moeda(i.valor)
            LinhaComAcoes(
                texto, listOf("Editar" to { m.ir(Destino.FormItemRevisao(n)) }),
                aoExcluir = { m.removerItemRevisao(n) },
            )
        }
        item { Botao("Confirmar revisão e salvar", m::confirmarRevisao, !estado.ocupado) }
        item { BotaoSecundario("Cancelar, nada será salvo", m::voltar) }
    }
}

@Composable
fun FormItemRevisao(estado: Estado, indice: Int?, m: AppViewModel) {
    val i = indice?.let { estado.revisao?.itens?.getOrNull(it) }
    TelaFormulario(
        if (i == null) "Novo item" else "Editar item", estado.aviso,
        listOf(
            CampoTexto("codigo", "Código da rubrica (opcional)", i?.codigo.orEmpty()),
            CampoTexto("descricao", "Descrição", i?.descricao.orEmpty()),
            CampoEscolha("tipo", "Tipo", Rotulos.TIPOS_RUBRICA, i?.tipo ?: "provento"),
            CampoTexto("quantidade", "Quantidade (opcional)", Formatos.quantidadeParaCampo(i?.quantidade), Teclado.NUMERO),
            CampoTexto("valor", "Valor em reais", Formatos.numeroParaCampo(i?.valor), Teclado.NUMERO),
        ),
        "Salvar o item", { m.salvarItemRevisao(indice, it) }, m::voltar, estado.ocupado, chaveEstado = indice ?: "novo",
    )
}

@Composable
fun TelaExportar(estado: Estado, m: AppViewModel) {
    val p = estado.exportacao
    if (p == null) {
        TelaFormulario("Exportar", estado.aviso, emptyList(), "Voltar", { m.voltar() }, m::voltar, false)
        return
    }
    val c = p.campos
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Exportar para o Financeiro", grande = true) }
        item { Aviso(estado.aviso) }
        item {
            Text(
                "Cria no Controle Financeiro um lançamento já pago com o valor líquido e um item por linha do contracheque. " +
                    "Exportar de novo troca o lançamento anterior.",
            )
        }
        item { Titulo("Lançamento") }
        item { CampoDoModelo("Data do lançamento (dia/mês/ano)", c["data"].orEmpty(), { m.editarCampoExportacao("data", it) }, KeyboardType.Number) }
        item {
            CampoDoModelo(
                "Banco ou cartão", c["banco"].orEmpty(), { m.editarCampoExportacao("banco", it) },
                ajuda = if (p.bancos.isNotEmpty()) "Já usados: " + p.bancos.joinToString(", ") else null,
            )
        }
        item { CampoDoModelo("Credor (quem recebe)", c["credor"].orEmpty(), { m.editarCampoExportacao("credor", it) }) }
        item { CampoDoModelo("Devedor (quem paga)", c["devedor"].orEmpty(), { m.editarCampoExportacao("devedor", it) }) }
        item { Titulo("Itens e categorias, " + p.itens.size) }
        if (p.categorias.isNotEmpty()) item { Text("Categorias do Financeiro: " + p.categorias.joinToString(", ")) }
        itemsIndexed(p.itens) { n, i ->
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CampoDoModelo(
                    i.descricao + ", " + moeda(i.valor) + ": categoria no Financeiro", c["cat-$n"].orEmpty(),
                    { m.editarCampoExportacao("cat-$n", it) },
                )
            }
        }
        item { Botao("Exportar", m::exportar, !estado.ocupado) }
        item { BotaoSecundario("Cancelar", m::voltar) }
    }
}

private val GUIA = listOf(
    "Para que serve" to listOf(
        "O Contracheque guarda seus lançamentos do mês, confere os cálculos de INSS, IRRF e insalubridade e guarda os contracheques oficiais em PDF.",
        "É a mesma conta e os mesmos dados do site e do programa do Windows.",
    ),
    "Lançamentos do mês" to listOf(
        "Abra um mês na lista e use Novo lançamento. Escolha a rubrica, ou faça um lançamento livre.",
        "Em rubricas recorrentes (falta, atraso, refeição), informe a quantidade e deixe o valor em branco: o app calcula.",
        "Mês confirmado fica protegido contra alteração. Use Reabrir mês para editar de novo.",
    ),
    "Contracheque oficial" to listOf(
        "No mês, use Enviar contracheque em PDF. O app envia o arquivo, a IA lê os itens e você revisa antes de confirmar.",
        "Só depois de confirmar o contracheque os itens são gravados.",
        "Exportar para o Financeiro cria um lançamento já pago com o líquido e um item por linha do contracheque.",
    ),
    "Cálculo automático" to listOf(
        "INSS, IRRF e insalubridade são estimativas feitas com o salário-base e as tabelas cadastradas. Não substituem o contracheque oficial.",
        "Saldo devedor não entra na base de cálculo de INSS e IRRF, mas entra no resumo do mês e na exportação.",
    ),
    "Configurações" to listOf(
        "Cadastre o salário-base, os parâmetros, as rubricas e as tabelas de INSS e IRRF. A busca com IA acha as tabelas e o salário mínimo; você confere antes de salvar.",
    ),
)

@Composable
fun TelaGuia(estado: Estado, m: AppViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Guia de uso", grande = true) }
        item { BotaoSecundario("Voltar", m::voltar) }
        for ((titulo, paragrafos) in GUIA) {
            item { Titulo(titulo) }
            for (p in paragrafos) item { Text(p) }
        }
    }
}

/** O tamanho do arquivo em MB, com vírgula: "12,3 MB". */
internal fun tamanhoEmMb(bytes: Long): String =
    String.format(java.util.Locale("pt", "BR"), "%.1f MB", bytes / (1024.0 * 1024.0))

/** Atualizar o app: diz a versão instalada, procura uma nova no GitHub e entrega o APK ao instalador. */
@Composable
fun TelaAtualizacao(estado: Estado, versao: String, m: AppViewModel) {
    val nova = estado.atualizacao
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Atualizar o app", grande = true) }
        item { Aviso(estado.aviso) }
        item { BotaoSecundario("Voltar", m::voltar) }
        item { Text("Versão instalada: $versao.") }
        item { Botao("Procurar versão nova", { m.verificarAtualizacao() }, !estado.ocupado) }
        if (nova != null) {
            item { Titulo("Versão " + nova.versao) }
            item { Text("Há uma versão nova. Tamanho: " + tamanhoEmMb(nova.tamanho) + ".") }
            if (nova.notas.isNotBlank()) item { Text(nova.notas) }
            item { Botao("Baixar e instalar a versão " + nova.versao, { m.baixarAtualizacao() }, !estado.ocupado) }
        } else if (estado.atualizacaoVerificada) {
            item { Text("O app já está na versão mais nova.") }
        }
    }
}
