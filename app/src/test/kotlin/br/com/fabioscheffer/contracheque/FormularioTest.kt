package br.com.fabioscheffer.contracheque

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FormularioTest {
    @get:Rule
    val regra = createComposeRule()

    @Test
    fun formularioDevolveTextoOpcaoEscolhidaEMarca() {
        var recebido: Valores? = null
        regra.setContent {
            TemaApp {
                TelaFormulario(
                    titulo = "Nova rubrica", aviso = "", rotuloOk = "Salvar a rubrica", ocupado = false,
                    campos = listOf(
                        CampoTexto("codigo", "Código"),
                        CampoEscolha("tipo", "Tipo", Rotulos.TIPOS_RUBRICA, "provento"),
                        CampoMarca("recorrente", "Lançamento recorrente"),
                    ),
                    aoSalvar = { recebido = it }, aoCancelar = {},
                )
            }
        }
        regra.onNodeWithText("Código").performTextInput("123")
        regra.onNodeWithText("Desconto").performClick()
        regra.onNodeWithText("Lançamento recorrente").performClick()
        regra.onNodeWithText("Salvar a rubrica").performClick()
        val v = recebido
        assertNotNull(v)
        assertEquals("123", v!!["codigo"])
        assertEquals("desconto", v["tipo"])
        assertEquals("true", v["recorrente"])
    }

    @Test
    fun listaLongaDeOpcoesGanhaFiltro() {
        val opcoes = (1..12).map { "c$it" to "Rubrica número $it" }
        regra.setContent {
            TemaApp {
                TelaFormulario(
                    "Lançamento", "", listOf(CampoEscolha("rubrica", "Rubrica", opcoes, "")), "Salvar", {}, {}, false,
                )
            }
        }
        regra.onNodeWithText("Rubrica número 2").assertIsDisplayed()
        regra.onNodeWithText("Filtrar: Rubrica").performTextInput("número 3")
        regra.onNodeWithText("Rubrica número 3").assertIsDisplayed()
        regra.onNodeWithText("Rubrica número 2").assertDoesNotExist()
    }

    @Test
    fun excluirPedeConfirmacaoNoProprioLugar() {
        var excluiu = 0
        regra.setContent {
            TemaApp { LinhaComAcoes("Falta, R$ 100,00", emptyList(), aoExcluir = { excluiu++ }) }
        }
        regra.onNodeWithContentDescription("Excluir: Falta, R$ 100,00").performClick()
        assertEquals(0, excluiu)
        regra.onNodeWithContentDescription("Manter: Falta, R$ 100,00").performClick()
        regra.onNodeWithContentDescription("Excluir: Falta, R$ 100,00").performClick()
        regra.onNodeWithContentDescription("Confirmar exclusão de: Falta, R$ 100,00").performClick()
        assertEquals(1, excluiu)
    }

    @Test
    fun avisoApareceNoFormulario() {
        regra.setContent {
            TemaApp { TelaFormulario("Salário", "Informe o valor do salário.", emptyList(), "Salvar", {}, {}, false) }
        }
        regra.onNode(hasText("Informe o valor do salário.")).assertIsDisplayed()
    }
}
