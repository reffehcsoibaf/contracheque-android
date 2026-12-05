package br.com.fabioscheffer.contracheque

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Descrição de um campo de formulário; a tela monta os campos a partir dela. */
sealed interface Campo {
    val chave: String
    val rotulo: String
}

enum class Teclado { TEXTO, NUMERO, DATA, MES }

class CampoTexto(
    override val chave: String, override val rotulo: String, val valor: String = "",
    val teclado: Teclado = Teclado.TEXTO, val ajuda: String? = null, val multilinha: Boolean = false,
) : Campo

class CampoEscolha(
    override val chave: String, override val rotulo: String, val opcoes: List<Pair<String, String>>,
    val valor: String = "",
) : Campo

class CampoMarca(override val chave: String, override val rotulo: String, val valor: Boolean = false) : Campo

/** Os valores digitados, por chave. Marcas viram "true"/"false". */
typealias Valores = Map<String, String>

/** Adiciona os campos à lista da tela. [valores] guarda o que a pessoa digitou. */
fun LazyListScope.camposDoFormulario(campos: List<Campo>, valores: MutableMap<String, String>) {
    for (campo in campos) {
        item(key = "campo-" + campo.chave) {
            when (campo) {
                is CampoTexto -> CampoDeTexto(campo, valores)
                is CampoEscolha -> CampoDeEscolha(campo, valores)
                is CampoMarca -> CampoDeMarca(campo, valores)
            }
        }
    }
}

@Composable
private fun CampoDeTexto(campo: CampoTexto, valores: MutableMap<String, String>) {
    val tipo = when (campo.teclado) {
        Teclado.TEXTO -> KeyboardType.Text
        Teclado.NUMERO -> KeyboardType.Decimal
        Teclado.DATA, Teclado.MES -> KeyboardType.Number
    }
    OutlinedTextField(
        value = valores[campo.chave] ?: "",
        onValueChange = { valores[campo.chave] = it },
        label = { Text(campo.rotulo) },
        supportingText = campo.ajuda?.let { { Text(it) } },
        singleLine = !campo.multilinha,
        keyboardOptions = KeyboardOptions(keyboardType = tipo),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    )
}

@Composable
private fun CampoDeEscolha(campo: CampoEscolha, valores: MutableMap<String, String>) {
    var filtro by rememberSaveable(campo.chave) { mutableStateOf("") }
    val escolhido = valores[campo.chave] ?: ""
    val visiveis = if (filtro.isBlank()) campo.opcoes else {
        val f = Regras.semAcentos(filtro)
        campo.opcoes.filter { Regras.semAcentos(it.second).contains(f) || it.first == escolhido }
    }
    Titulo(campo.rotulo)
    if (campo.opcoes.size > 8) {
        OutlinedTextField(
            value = filtro, onValueChange = { filtro = it },
            label = { Text("Filtrar: " + campo.rotulo) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
    }
    androidx.compose.foundation.layout.Column(Modifier.selectableGroup()) {
        for ((valor, texto) in visiveis) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = valor == escolhido, role = Role.RadioButton) { valores[campo.chave] = valor },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // O toque é da linha inteira; o botão em si não fala sozinho.
                RadioButton(selected = valor == escolhido, onClick = null)
                Text(texto, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (visiveis.isEmpty()) Text("Nenhuma opção com esse filtro.")
    }
}

@Composable
private fun CampoDeMarca(campo: CampoMarca, valores: MutableMap<String, String>) {
    val marcado = valores[campo.chave] == "true"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = marcado, role = Role.Checkbox) { valores[campo.chave] = it.toString() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = marcado, onCheckedChange = null)
        Text(campo.rotulo, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Valores iniciais de uma lista de campos. */
fun valoresIniciais(campos: List<Campo>): MutableMap<String, String> {
    val mapa = mutableMapOf<String, String>()
    for (c in campos) {
        mapa[c.chave] = when (c) {
            is CampoTexto -> c.valor
            is CampoEscolha -> c.valor
            is CampoMarca -> c.valor.toString()
        }
    }
    return mapa
}

/**
 * Tela de formulário completa: título, aviso, campos, texto de apoio opcional, e os botões
 * Salvar e Cancelar. Sem janelas por cima: tudo no fluxo da página.
 */
@Composable
fun TelaFormulario(
    titulo: String, aviso: String, campos: List<Campo>, rotuloOk: String,
    aoSalvar: (Valores) -> Unit, aoCancelar: () -> Unit, ocupado: Boolean,
    apoio: List<String> = emptyList(), chaveEstado: Any = titulo,
    extras: (LazyListScope.(MutableMap<String, String>) -> Unit)? = null,
) {
    // Sobrevive à rotação; recomeça quando a tela é outra.
    val valores = remember(chaveEstado) { mutableStateMapOf<String, String>().also { it.putAll(valoresIniciais(campos)) } }
    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Titulo(titulo, grande = true) }
        item { Aviso(aviso) }
        items(apoio.size) { Text(apoio[it]) }
        camposDoFormulario(campos, valores)
        extras?.invoke(this, valores)
        item { Botao(rotuloOk, { aoSalvar(valores.toMap()) }, habilitado = !ocupado) }
        item { BotaoSecundario("Cancelar", aoCancelar) }
    }
}
