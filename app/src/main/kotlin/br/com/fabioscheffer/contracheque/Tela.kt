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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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

/** Tudo o que a tela pode pedir ao app. */
class Acoes(
    val entrar: () -> Unit,
    val atualizar: () -> Unit,
    val sair: () -> Unit,
    val abrirMes: (String) -> Unit,
    val voltar: () -> Unit,
)

@Composable
fun Tela(estado: Estado, versao: String, acoes: Acoes) {
    when {
        estado.etapa == Etapa.ENTRADA -> TelaEntrada(estado, acoes.entrar)
        estado.mesAberto != null -> {
            BackHandler { acoes.voltar() }
            TelaMes(estado, estado.mesAberto, acoes)
        }
        else -> TelaMeses(estado, versao, acoes)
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
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo("Contracheque", grande = true) }
        item { Aviso(estado.aviso) }
        item { Botao("Atualizar", acoes.atualizar, habilitado = !estado.ocupado) }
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
                    .clickable(onClickLabel = "Abrir o mês", role = Role.Button) { acoes.abrirMes(mes) }
                    .padding(vertical = 12.dp),
            )
        }
        item { Titulo("Conta") }
        item { Text("Conectado como ${estado.email}. Versão $versao.") }
        item { BotaoSecundario("Sair da conta", acoes.sair) }
    }
}

@Composable
private fun TelaMes(estado: Estado, mes: String, acoes: Acoes) {
    val hoje = LocalDate.now().toString()
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo(Formatos.mesPorExtenso(mes), grande = true) }
        item { BotaoSecundario("Voltar para os meses", acoes.voltar) }
        item { Titulo("Resumo e conferência") }
        items(ResumoDoMes.texto(mes, estado.dados, hoje)) { Text(it) }
        item { Titulo("Contracheque oficial") }
        items(ResumoDoMes.oficial(mes, estado.dados)) { Text(it) }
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
internal fun Botao(texto: String, aoClicar: () -> Unit, habilitado: Boolean = true) {
    Button(onClick = aoClicar, enabled = habilitado, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(texto)
    }
}

@Composable
internal fun BotaoSecundario(texto: String, aoClicar: () -> Unit, habilitado: Boolean = true) {
    OutlinedButton(onClick = aoClicar, enabled = habilitado, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(texto)
    }
}
