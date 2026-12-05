package br.com.fabioscheffer.contracheque

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
fun TelaMes(estado: Estado, mes: String, acoes: Acoes) {
    val m = acoes.modelo
    val dados = estado.dados
    val hoje = LocalDate.now().toString()
    val confirmado = mes in dados.confirmados
    val lancamentos = dados.lancamentos[mes].orEmpty()
    val documentos = dados.documentos.filter { it.mes == mes }
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo(Formatos.mesPorExtenso(mes), grande = true) }
        item { Aviso(estado.aviso) }
        item { BotaoSecundario("Voltar para os meses", m::voltar) }

        item { Titulo("Situação do mês") }
        item {
            Text(
                if (confirmado) "Mês confirmado: os lançamentos estão protegidos contra alteração."
                else "Mês aberto para edição.",
            )
        }
        item {
            BotaoSecundario(
                if (confirmado) "Reabrir mês para edição" else "Confirmar o mês",
                { m.alternarConfirmacao(mes) }, !estado.ocupado,
            )
        }

        item { Titulo("Lançamentos do mês") }
        item { Botao("Novo lançamento", { m.ir(Destino.Lancamento(mes, null)) }, !confirmado && !estado.ocupado) }
        if (lancamentos.isEmpty()) item { Text("Nenhum lançamento neste mês.") }
        items(lancamentos, key = { it.id.ifEmpty { it.hashCode().toString() } }) { l ->
            LinhaComAcoes(
                ResumoDoMes.linhaLancamento(l, dados),
                listOf("Editar" to { m.ir(Destino.Lancamento(mes, l.id)) }),
                aoExcluir = { m.excluirLancamento(mes, l.id) },
                habilitado = !confirmado && !estado.ocupado,
            )
        }

        item { Titulo("Resumo e conferência") }
        items(ResumoDoMes.texto(mes, dados, hoje)) { Text(it) }

        item { Titulo("Contracheque oficial") }
        item {
            Botao("Enviar contracheque em PDF", { acoes.escolherPdf(mes) }, !estado.ocupado)
        }
        if (documentos.isEmpty()) item { Text("Nenhum documento oficial para este mês ainda.") }
        for (d in documentos) {
            items(ResumoDoMes.documento(d, dados)) { Text(it) }
            item(key = "acoes-" + d.id) {
                androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val nome = d.nomeArquivo ?: "documento"
                    val livre = !estado.ocupado
                    BotaoSecundario(
                        if (d.status == "confirmado") "Ver ou corrigir os itens" else "Revisar os itens",
                        { m.revisarDocumento(d.id) }, livre, "Revisar os itens de $nome",
                    )
                    BotaoSecundario("Ler de novo com a IA", { m.lerDeNovo(d.id) }, livre, "Ler de novo com a IA: $nome")
                    if (d.status == "confirmado") {
                        BotaoSecundario(
                            if (d.lancamentoFinanceiroId != null) "Exportar de novo para o Financeiro" else "Exportar para o Financeiro",
                            { m.prepararExportacao(d.id) }, livre, "Exportar para o Financeiro: $nome",
                        )
                    }
                    BotaoSecundario("Abrir o PDF", { m.abrirPdf(d.id) }, livre, "Abrir o PDF: $nome")
                }
            }
            item(key = "excluir-" + d.id) {
                LinhaComAcoes(
                    "Documento " + (d.nomeArquivo ?: "sem nome"), emptyList(),
                    aoExcluir = { m.excluirDocumento(d.id) }, habilitado = !estado.ocupado,
                )
            }
        }
        item { Text("", modifier = Modifier.padding(bottom = 16.dp)) }
    }
}

@Composable
fun FormLancamento(estado: Estado, destino: Destino.Lancamento, m: AppViewModel) {
    val dados = estado.dados
    val existente = destino.id?.let { id -> dados.lancamentos[destino.mes].orEmpty().firstOrNull { it.id == id } }
    val rubricas = dados.rubricas.filter { it.ativo || it.codigo == existente?.rubricaCodigo }.sortedBy { it.descricao }
    val opcoes = listOf("" to "Lançamento livre, sem rubrica") + rubricas.map {
        it.codigo to (it.descricao + " (" + it.codigo + ", " + (if (it.tipo == "desconto") "desconto" else "provento") +
            (if (it.recorrente) ", recorrente" else "") + ")")
    }
    val campos = listOf(
        CampoEscolha("rubrica", "Rubrica", opcoes, existente?.rubricaCodigo.orEmpty()),
        CampoTexto("descricao", "Descrição (vazio usa a da rubrica)", existente?.descricao.orEmpty()),
        CampoTexto("quantidade", "Quantidade (dias, horas ou eventos)", Formatos.quantidadeParaCampo(existente?.quantidade), Teclado.NUMERO),
        CampoTexto(
            "valor", "Valor em reais (vazio calcula pela rubrica recorrente)",
            Formatos.numeroParaCampo(existente?.valor), Teclado.NUMERO,
        ),
        CampoTexto("data", "Data do evento (dia/mês/ano, opcional)", Formatos.textoData(existente?.dataEvento), Teclado.DATA),
        CampoTexto("observacoes", "Observações", existente?.observacoes.orEmpty(), multilinha = true),
    )
    TelaFormulario(
        titulo = (if (existente == null) "Novo lançamento em " else "Editar lançamento em ") + Formatos.mesPorExtenso(destino.mes),
        aviso = estado.aviso, campos = campos, rotuloOk = "Salvar o lançamento",
        aoSalvar = { m.salvarLancamento(destino.mes, destino.id, it) }, aoCancelar = m::voltar,
        ocupado = estado.ocupado, chaveEstado = destino,
    )
}
