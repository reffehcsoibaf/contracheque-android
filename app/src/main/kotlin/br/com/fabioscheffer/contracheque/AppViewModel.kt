package br.com.fabioscheffer.contracheque

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Etapa { ENTRADA, CONECTADO }

data class Estado(
    val etapa: Etapa = Etapa.ENTRADA,
    val email: String = "",
    val aviso: String = "",
    val ocupado: Boolean = false,
    val dados: Dados = Dados(),
    /** Mês aberto na tela de detalhe (aaaa-mm-01), ou null na lista. */
    val mesAberto: String? = null,
)

class AppViewModel(aplicacao: Application) : AndroidViewModel(aplicacao) {
    private val api = SupabaseApi()
    private val loja = SessaoStore(aplicacao)
    private val _estado = MutableStateFlow(estadoInicial(""))
    val estado: StateFlow<Estado> = _estado

    init {
        loja.ler()?.let { sessao ->
            _estado.update { it.copy(etapa = Etapa.CONECTADO, email = sessao.email) }
            carregar()
        }
    }

    private fun estadoInicial(aviso: String) = Estado(aviso = aviso)

    fun prepararLogin(): String {
        val par = Pkce.novo()
        loja.guardarVerificador(par.verificador)
        _estado.update { it.copy(aviso = "Abrindo o login com Google no navegador.") }
        return api.urlLogin(par.desafio)
    }

    fun receberRetorno(uri: Uri) {
        val erro = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        val codigo = uri.getQueryParameter("code")
        if (!erro.isNullOrBlank() || codigo.isNullOrBlank()) {
            avisar("O login não foi concluído. Toque em Entrar com Google para tentar de novo.")
            return
        }
        val verificador = loja.tomarVerificador()
        if (verificador == null) {
            avisar("O login foi interrompido. Toque em Entrar com Google para tentar de novo.")
            return
        }
        trabalhar("Entrando.") {
            val sessao = api.trocarCodigo(codigo, verificador)
            api.conferirAcesso(sessao)
            loja.salvar(sessao)
            _estado.update { it.copy(etapa = Etapa.CONECTADO, email = sessao.email) }
            baixar(sessao)
        }
    }

    fun carregar() {
        trabalhar("Carregando os dados.") { baixar(tokenValido()) }
    }

    fun abrirMes(mes: String) = _estado.update { it.copy(mesAberto = mes) }

    fun voltar() = _estado.update { it.copy(mesAberto = null) }

    fun sair() {
        loja.limpar()
        _estado.value = estadoInicial("Você saiu da conta.")
    }

    private fun baixar(sessao: Sessao) {
        fun lista(tabela: String, chave: String = "id") = api.baixarTabela("contracheque_$tabela", chave, sessao)
        val lancamentos = lista("lancamentos_mes").groupBy({ it.getString("mes_referencia") }, { Conversao.lancamento(it) })
        val dados = Dados(
            salarios = lista("salario_base").map(Conversao::salario),
            parametros = lista("parametros_calculo").map(Conversao::parametro),
            faixas = lista("tabelas_oficiais").map(Conversao::faixa),
            rubricas = lista("rubricas_catalogo").map(Conversao::rubrica),
            lancamentos = lancamentos,
            documentos = lista("documentos_oficiais").map(Conversao::documento),
            itens = lista("itens_oficiais").map(Conversao::item),
            confirmados = lista("meses_confirmados").map { it.getString("mes_referencia") }.toSet(),
        )
        _estado.update {
            it.copy(
                dados = dados,
                aviso = "Dados atualizados: ${dados.meses.size} meses.",
            )
        }
    }

    private fun tokenValido(): Sessao {
        var sessao = loja.ler() ?: throw SessaoExpirada("sem sessão")
        if (sessao.expiraEm - System.currentTimeMillis() / 1000 < 60) {
            sessao = api.renovar(sessao.refreshToken)
            loja.salvar(sessao)
        }
        return sessao
    }

    private fun avisar(texto: String) = _estado.update { it.copy(aviso = texto) }

    private fun trabalhar(mensagem: String, bloco: () -> Unit) {
        if (_estado.value.ocupado) return
        _estado.update { it.copy(ocupado = true, aviso = mensagem) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { bloco() }
            } catch (e: SessaoExpirada) {
                loja.limpar()
                _estado.value = estadoInicial("Sua sessão expirou. Entre de novo com o Google.")
            } catch (e: AcessoNegado) {
                loja.limpar()
                _estado.value = estadoInicial("Esta conta não tem acesso ao Contracheque.")
            } catch (e: SemConexao) {
                avisar("Sem conexão com a internet. Tente de novo mais tarde.")
            } catch (e: ErroServidor) {
                avisar(e.message ?: "O servidor não respondeu direito.")
            } catch (e: Exception) {
                avisar("Algo deu errado: ${e.javaClass.simpleName}.")
            } finally {
                _estado.update { it.copy(ocupado = false) }
            }
        }
    }
}
