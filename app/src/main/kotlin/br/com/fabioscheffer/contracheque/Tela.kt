package br.com.fabioscheffer.contracheque

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Acompanha o tema claro/escuro do sistema. */
@Composable
fun TemaApp(conteudo: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            conteudo()
        }
    }
}

/** O que a tela pede ao app: o modelo (todas as gravações) e o que só a atividade sabe fazer. */
class Acoes(
    val modelo: AppViewModel,
    val entrar: () -> Unit,
    /** Abre o seletor de arquivos para escolher o PDF do mês dado. */
    val escolherPdf: (String) -> Unit,
)

@Composable
fun Tela(estado: Estado, versao: String, acoes: Acoes) {
    if (estado.etapa == Etapa.ENTRADA) {
        TelaEntrada(estado, acoes.entrar)
        return
    }
    BackHandler(enabled = estado.pilha.isNotEmpty()) { acoes.modelo.voltar() }
    val m = acoes.modelo
    when (val d = estado.destino) {
        null -> TelaMeses(estado, versao, acoes)
        is Destino.Mes -> TelaMes(estado, d.mes, acoes)
        is Destino.Lancamento -> FormLancamento(estado, d, m)
        Destino.Configuracoes -> TelaConfiguracoes(estado, m)
        is Destino.Secao -> TelaSecao(estado, d.secao, m)
        Destino.FormSalario -> FormSalario(estado, m)
        Destino.FormEvento -> FormEvento(estado, m)
        Destino.FormParametro -> FormParametro(estado, m)
        is Destino.FormRubrica -> FormRubrica(estado, d.id, m)
        is Destino.FormCategoria -> FormCategoria(estado, d.chave, m)
        is Destino.FormFaixa -> FormFaixa(estado, d.id, m)
        Destino.FormBuscaTabela -> FormBuscaTabela(estado, m)
        Destino.FormBuscaMinimo -> FormBuscaMinimo(estado, m)
        Destino.ConfirmarBusca -> TelaConfirmarBusca(estado, m)
        Destino.Revisao -> TelaRevisao(estado, m)
        is Destino.FormItemRevisao -> FormItemRevisao(estado, d.indice, m)
        Destino.Exportar -> TelaExportar(estado, m)
        Destino.Guia -> TelaGuia(estado, m)
        Destino.Atualizacao -> TelaAtualizacao(estado, versao, m)
    }
}

@Composable
private fun TelaEntrada(estado: Estado, aoEntrar: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Contracheque", grande = true) }
        item { Aviso(estado.aviso) }
        item { Text("Entre com a mesma conta Google que você usa no site e no programa do Windows.") }
        item { Botao("Entrar com Google", aoEntrar, habilitado = !estado.ocupado) }
    }
}

@Composable
private fun TelaMeses(estado: Estado, versao: String, acoes: Acoes) {
    val meses = estado.dados.meses
    val m = acoes.modelo
    var mesNovo by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Contracheque", grande = true) }
        item { Aviso(estado.aviso) }
        if (estado.pendentes > 0) {
            item {
                Text(
                    "Alterações esperando para serem enviadas: ${estado.pendentes}. " +
                        "Elas seguem sozinhas quando houver internet.",
                )
            }
        }
        item { Botao(if (estado.pendentes > 0) "Enviar agora e atualizar" else "Atualizar", m::carregar, habilitado = !estado.ocupado) }
        item { Botao("Configurações", { m.ir(Destino.Configuracoes) }) }
        item { BotaoSecundario("Guia de uso", { m.ir(Destino.Guia) }) }
        item {
            BotaoSecundario(
                if (estado.atualizacao != null) "Atualizar o app: há versão nova ${estado.atualizacao.versao}" else "Atualizar o app",
                { m.ir(Destino.Atualizacao) },
            )
        }
        item { Titulo("Abrir um mês") }
        item {
            OutlinedTextField(
                value = mesNovo, onValueChange = { mesNovo = it },
                label = { Text("Mês (mm/aaaa), por exemplo " + Formatos.textoMes(LocalDate.now().toString())) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            )
        }
        item {
            BotaoSecundario("Abrir este mês", {
                val iso = Formatos.lerMes(mesNovo)
                if (iso == null) m.avisarUso("Informe o mês como mm/aaaa.") else m.abrirMes(iso)
            })
        }
        item { Titulo("Meses") }
        if (meses.isEmpty()) item { Text("Nenhum mês ainda.") }
        items(meses, key = { it }) { mes ->
            val confirmado = mes in estado.dados.confirmados
            val texto = Formatos.mesPorExtenso(mes) + if (confirmado) ", confirmado" else ""
            Text(
                texto,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = "Abrir o mês", role = Role.Button) { m.abrirMes(mes) }
                    .padding(vertical = 12.dp),
            )
        }
        item { Titulo("Conta") }
        item { Text("Conectado como ${estado.email}. Versão $versao.") }
        item { BotaoSecundario("Sair da conta", m::sair) }
    }
}

@Composable
internal fun Titulo(texto: String, grande: Boolean = false) {
    Text(
        texto,
        style = if (grande) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() },
    )
}

/** Região ativa: o leitor de tela fala o texto novo sempre que ele muda. */
@Composable
internal fun Aviso(texto: String) {
    Text(texto, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun Botao(texto: String, aoClicar: () -> Unit, habilitado: Boolean = true, descricao: String? = null) {
    Button(
        onClick = aoClicar, enabled = habilitado,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { if (descricao != null) contentDescription = descricao },
    ) {
        Text(texto)
    }
}

@Composable
internal fun BotaoSecundario(texto: String, aoClicar: () -> Unit, habilitado: Boolean = true, descricao: String? = null) {
    OutlinedButton(
        onClick = aoClicar, enabled = habilitado,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { if (descricao != null) contentDescription = descricao },
    ) {
        Text(texto)
    }
}

/**
 * Uma linha de texto seguida dos botões da própria linha. Excluir pede confirmação no próprio lugar,
 * sem janela por cima: o botão vira "Confirmar exclusão" e aparece "Manter".
 */
@Composable
internal fun LinhaComAcoes(
    texto: String, acoes: List<Pair<String, () -> Unit>>, aoExcluir: (() -> Unit)? = null,
    habilitado: Boolean = true,
) {
    var confirmando by rememberSaveable(texto) { mutableStateOf(false) }
    androidx.compose.foundation.layout.Column(
        verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp),
    ) {
        Text(texto, style = MaterialTheme.typography.bodyLarge)
        for ((rotulo, acao) in acoes) BotaoSecundario(rotulo, acao, habilitado, "$rotulo: $texto")
        if (aoExcluir != null) {
            if (confirmando) {
                Botao("Confirmar exclusão", { confirmando = false; aoExcluir() }, habilitado, "Confirmar exclusão de: $texto")
                BotaoSecundario("Manter", { confirmando = false }, true, "Manter: $texto")
            } else {
                BotaoSecundario("Excluir", { confirmando = true }, habilitado, "Excluir: $texto")
            }
        }
    }
}
