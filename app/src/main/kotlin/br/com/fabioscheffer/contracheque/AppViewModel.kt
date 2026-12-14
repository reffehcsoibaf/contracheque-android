package br.com.fabioscheffer.contracheque

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate

enum class Etapa { ENTRADA, CONECTADO }

/** Cada tela do app. A pilha de destinos é o "voltar". */
sealed interface Destino {
    data class Mes(val mes: String) : Destino
    data class Lancamento(val mes: String, val id: String?) : Destino
    data object Configuracoes : Destino
    data class Secao(val secao: SecaoConfig) : Destino
    data object FormSalario : Destino
    data object FormEvento : Destino
    data object FormParametro : Destino
    data class FormRubrica(val id: String?) : Destino
    data class FormCategoria(val chave: String) : Destino
    data class FormFaixa(val id: String?) : Destino
    data object FormBuscaTabela : Destino
    data object FormBuscaMinimo : Destino
    data object ConfirmarBusca : Destino
    data object Revisao : Destino
    data class FormItemRevisao(val indice: Int?) : Destino
    data object Exportar : Destino
    data object Guia : Destino
    data object Atualizacao : Destino
}

enum class SecaoConfig(val titulo: String) {
    SALARIO("Salário-base"), EVENTOS("Valores por evento"), PARAMETROS("Parâmetros de cálculo"),
    RUBRICAS("Rubricas"), CATEGORIAS("Categorias no Financeiro"), TABELAS("Tabelas oficiais (INSS e IRRF)"),
}

data class ItemRevisao(
    val codigo: String?, val descricao: String, val tipo: String, val quantidade: Double?, val valor: Double,
)

/** O contracheque lido (ou já gravado) em revisão. Os campos do cabeçalho ficam aqui para sobreviver à navegação. */
class RevisaoEmAndamento(
    val documentoId: String, val cabecalho: MutableMap<String, String>, val itens: List<ItemRevisao>,
    val aviso: String = "",
)

class PropostaExportacao(
    val documentoId: String, val campos: MutableMap<String, String>, val itens: List<ItemExportacao>,
    val bancos: List<String>, val categorias: List<String>,
)

data class ItemExportacao(val descricao: String, val tipo: String, val valor: Double)

/** Resultado de uma busca de tabela oficial ou salário mínimo, à espera de confirmação. */
sealed interface Busca {
    data class Tabela(val tipo: String, val vigencia: String, val fonte: String?, val faixas: List<Faixa>) : Busca
    data class Minimo(val valor: Double, val vigencia: String, val fonte: String?) : Busca
}

data class Estado(
    val etapa: Etapa = Etapa.ENTRADA,
    val email: String = "",
    val aviso: String = "",
    val ocupado: Boolean = false,
    val dados: Dados = Dados(),
    val pilha: List<Destino> = emptyList(),
    val revisao: RevisaoEmAndamento? = null,
    val exportacao: PropostaExportacao? = null,
    val busca: Busca? = null,
    /** Alterações feitas no aparelho que ainda esperam para ser enviadas. */
    val pendentes: Int = 0,
    /** Versão nova achada no GitHub, se houver. */
    val atualizacao: NovaVersao? = null,
    val atualizacaoVerificada: Boolean = false,
) {
    val destino: Destino? get() = pilha.lastOrNull()
}

class AppViewModel(aplicacao: Application) : AndroidViewModel(aplicacao) {
    private val api = SupabaseApi()
    private val loja = SessaoStore(aplicacao)
    private val armazem = Armazem.obter(aplicacao)
    private val sinc = Sincronizador(api, loja, armazem)
    private val _estado = MutableStateFlow(estadoInicial(""))
    val estado: StateFlow<Estado> = _estado

    /** PDFs prontos para a tela abrir num leitor. */
    val arquivosParaAbrir = MutableSharedFlow<File>(extraBufferCapacity = 1)

    /** APKs baixados prontos para o instalador do sistema. */
    val apksParaInstalar = MutableSharedFlow<File>(extraBufferCapacity = 1)

    init {
        loja.ler()?.let { sessao ->
            armazem.usarConta(sessao.userId)
            // Abre já com o que está guardado no aparelho; a atualização chega depois.
            _estado.update {
                it.copy(etapa = Etapa.CONECTADO, email = sessao.email, dados = dadosLocais(), pendentes = armazem.quantidadePendente())
            }
            carregar()
            verificarAtualizacao(manual = false)
        }
    }

    private fun estadoInicial(aviso: String) = Estado(aviso = aviso)
    private val dados get() = _estado.value.dados
    private fun hoje() = LocalDate.now().toString()

    // ------------------------------------------------------------ login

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
            armazem.usarConta(sessao.userId)
            _estado.update { it.copy(etapa = Etapa.CONECTADO, email = sessao.email, dados = dadosLocais()) }
            sincronizarTudo()
        }
    }

    fun carregar() {
        trabalhar("Carregando os dados.") { sincronizarTudo() }
    }

    /** Só sai depois de enviar o que ficou esperando; senão essas alterações se perderiam. */
    fun sair() {
        trabalhar("Verificando se há algo para enviar antes de sair.") {
            try {
                sinc.enviarFila()
            } catch (e: SemConexao) {
            } catch (e: ErroServidor) {
            }
            val n = armazem.quantidadePendente()
            if (n > 0) {
                avisar("Há $n alteração(ões) ainda não enviada(s). Conecte-se à internet e toque em Sair da conta de novo.")
                return@trabalhar
            }
            loja.limpar()
            armazem.limpar()
            _estado.value = estadoInicial("Você saiu da conta.")
        }
    }

    // ------------------------------------------------------------ atualização do app

    /** Procura uma versão nova no GitHub. Sem [manual], falha em silêncio. */
    fun verificarAtualizacao(manual: Boolean = true) {
        val atual = BuildConfig.VERSION_NAME
        if (!manual) {
            viewModelScope.launch {
                val nova = withContext(Dispatchers.IO) { runCatching { GitHubApi().buscarNovaVersao() }.getOrNull() }
                if (nova != null && Versoes.comparar(nova.versao, atual) > 0) {
                    _estado.update { it.copy(atualizacao = nova, atualizacaoVerificada = true) }
                }
            }
            return
        }
        trabalhar("Procurando uma versão nova.") {
            val nova = GitHubApi().buscarNovaVersao()
            val maisNova = nova?.takeIf { Versoes.comparar(it.versao, atual) > 0 }
            _estado.update {
                it.copy(
                    atualizacao = maisNova, atualizacaoVerificada = true,
                    aviso = if (maisNova != null) "Há uma versão nova: ${maisNova.versao}." else "O app já está na versão mais nova.",
                )
            }
        }
    }

    fun baixarAtualizacao() {
        val nova = _estado.value.atualizacao ?: return
        trabalhar("Baixando a versão ${nova.versao}. Pode levar um minuto.") {
            val pasta = File(getApplication<Application>().cacheDir, "atualizacao")
            pasta.deleteRecursively()
            val arquivo = File(pasta, nova.nomeApk)
            GitHubApi().baixar(nova, arquivo)
            _estado.update { it.copy(aviso = "Download concluído. Abrindo o instalador do Android.") }
            apksParaInstalar.tryEmit(arquivo)
        }
    }

    // ------------------------------------------------------------ navegação

    fun ir(destino: Destino) = _estado.update { it.copy(pilha = it.pilha + destino, aviso = "") }

    fun abrirMes(mes: String) = ir(Destino.Mes(mes))

    fun voltar() = _estado.update { e ->
        val saiu = e.pilha.lastOrNull()
        val pilha = e.pilha.dropLast(1)
        var novo = e.copy(pilha = pilha)
        // Cancelar a revisão, a exportação ou a busca descarta o que estava em andamento.
        if (saiu == Destino.Revisao) novo = novo.copy(revisao = null)
        if (saiu == Destino.Exportar) novo = novo.copy(exportacao = null)
        if (saiu == Destino.ConfirmarBusca) novo = novo.copy(busca = null)
        novo
    }

    /** Volta até a tela de [alvo] (ou até a lista de meses). */
    private fun voltarPara(vararg alvos: Class<out Destino>) = _estado.update { e ->
        var pilha = e.pilha
        while (pilha.isNotEmpty() && alvos.none { it.isInstance(pilha.last()) }) pilha = pilha.dropLast(1)
        e.copy(pilha = pilha, revisao = null, exportacao = null, busca = null)
    }

    // ------------------------------------------------------------ lançamentos do mês

    private fun numeroOpcional(texto: String?, nome: String): Double? {
        val t = texto.orEmpty().trim()
        if (t.isEmpty()) return null
        return Formatos.lerNumero(t) ?: throw ErroDeUso("$nome não é um número válido.")
    }

    private fun dataOpcional(texto: String?, nome: String): String? {
        val t = texto.orEmpty().trim()
        if (t.isEmpty()) return null
        return Formatos.lerData(t) ?: throw ErroDeUso("$nome não é uma data válida. Use dia/mês/ano.")
    }

    private fun nulo(v: Any?): Any = v ?: JSONObject.NULL

    fun salvarLancamento(mes: String, id: String?, v: Valores) = salvarLocal("Lançamento salvo.") {
        if (mes in dados.confirmados) throw MesConfirmado(mes)
        val codigo = v["rubrica"].orEmpty().ifBlank { null }
        val rubrica = dados.rubrica(codigo)
        val descricao = v["descricao"].orEmpty().trim().ifBlank { rubrica?.descricao }
            ?: throw ErroDeUso("Informe a descrição ou escolha uma rubrica.")
        val quantidade = numeroOpcional(v["quantidade"], "A quantidade")
        var valor = numeroOpcional(v["valor"], "O valor")
        if (valor == null && rubrica != null) {
            valor = Regras.valorEventoRecorrente(
                rubrica, quantidade, dados.salarioAtual?.valor, dados.parametros, hoje(),
            )
        }
        val campos = JSONObject()
            .put("mes_referencia", mes).put("rubrica_codigo", nulo(codigo)).put("descricao", descricao)
            .put("quantidade", nulo(quantidade)).put("valor_calculado", nulo(valor))
            .put("observacoes", nulo(v["observacoes"].orEmpty().trim().ifBlank { null }))
            .put("data_evento", nulo(dataOpcional(v["data"], "A data do evento")))
            .put("updated_at", Instant.now().toString())
        val gravado = armazem.salvar(Tab.LANCAMENTOS.nome, id, campos)
        val novo = LancamentoMes(codigo, valor, quantidade, id = gravado, descricao = descricao)
        val depois = dados.lancamentos[mes].orEmpty().filter { it.id != gravado } + novo
        // Atestado ou férias mudam os dias trabalhados do mês
        if (mexeEmDias(codigo) || mexeEmDias(dados.lancamentos[mes].orEmpty().firstOrNull { it.id == id }?.rubricaCodigo)) {
            sincronizarDiasTrabalhados(mes, depois)
        }
    }

    fun excluirLancamento(mes: String, id: String) = salvarLocal("Lançamento excluído.", sair = false) {
        if (mes in dados.confirmados) throw MesConfirmado(mes)
        val antigo = dados.lancamentos[mes].orEmpty().firstOrNull { it.id == id }
        armazem.excluir(Tab.LANCAMENTOS.nome, id)
        if (mexeEmDias(antigo?.rubricaCodigo)) {
            sincronizarDiasTrabalhados(mes, dados.lancamentos[mes].orEmpty().filter { it.id != id })
        }
    }

    private fun mexeEmDias(codigo: String?): Boolean {
        val r = dados.rubrica(codigo) ?: return false
        return r.recorrente && r.categoria in Regras.CATEGORIAS_AUSENCIA
    }

    /** Recalcula o lançamento de dias trabalhados (30 − atestados − férias) a partir da lista [depois] do mês. */
    private fun sincronizarDiasTrabalhados(mes: String, depois: List<LancamentoMes>) {
        val a = Regras.ajusteDiasTrabalhados(
            depois, dados.rubricas, dados.parametros, dados.salarioAtual?.valor, mes,
        ) ?: return
        val campos = JSONObject()
            .put("mes_referencia", mes).put("rubrica_codigo", a.rubrica).put("descricao", a.descricao)
            .put("quantidade", a.quantidade).put("valor_calculado", nulo(a.valor))
            .put("updated_at", Instant.now().toString())
        armazem.salvar(Tab.LANCAMENTOS.nome, a.id, campos)
    }

    fun alternarConfirmacao(mes: String) {
        val confirmado = mes in dados.confirmados
        salvarLocal(
            if (confirmado) "Mês reaberto para edição." else "Mês confirmado. Os lançamentos ficam protegidos.",
            sair = false,
        ) {
            if (confirmado) {
                armazem.excluirOnde(Tab.CONFIRMADOS.nome) { it.optString("mes_referencia").take(10) == mes }
            } else {
                armazem.salvar(
                    Tab.CONFIRMADOS.nome, null,
                    JSONObject().put("mes_referencia", mes).put("confirmado_em", Instant.now().toString()),
                )
            }
        }
    }

    // ------------------------------------------------------------ configurações

    fun salvarSalario(v: Valores) = salvarLocal("Salário-base atualizado.") {
        val valor = numeroOpcional(v["valor"], "O valor") ?: throw ErroDeUso("Informe o valor do salário.")
        val vigencia = dataOpcional(v["vigencia"], "A vigência") ?: throw ErroDeUso("Informe desde quando vale.")
        armazem.salvar(
            Tab.SALARIO.nome, null,
            JSONObject().put("valor", valor).put("vigencia_inicio", vigencia).put("observacao", "Atualizado manualmente"),
        )
    }

    fun salvarEvento(v: Valores) = salvarLocal("Valor por evento salvo.") {
        val codigo = v["rubrica"].orEmpty().ifBlank { throw ErroDeUso("Escolha a rubrica.") }
        val valor = numeroOpcional(v["valor"], "O valor") ?: throw ErroDeUso("Informe o novo valor por evento.")
        val rubrica = dados.rubrica(codigo)
        armazem.salvar(
            Tab.PARAMETROS.nome, null,
            JSONObject().put("chave", "valor_evento_$codigo")
                .put("descricao", "Valor por evento — " + (rubrica?.descricao ?: codigo))
                .put("tipo_valor", "fixo").put("valor", valor).put("vigencia_inicio", hoje()),
        )
    }

    fun salvarParametro(v: Valores) = salvarLocal("Parâmetro salvo.") {
        val chave = v["chave"].orEmpty().trim().ifBlank { throw ErroDeUso("Informe o identificador.") }
        val valor = numeroOpcional(v["valor"], "O valor") ?: throw ErroDeUso("Informe o valor.")
        armazem.salvar(
            Tab.PARAMETROS.nome, null,
            JSONObject().put("chave", chave).put("descricao", v["descricao"].orEmpty().trim())
                .put("tipo_valor", v["tipo"].orEmpty().ifBlank { "percentual" })
                .put("valor", valor).put("vigencia_inicio", hoje()),
        )
    }

    fun salvarRubrica(id: String?, v: Valores) = salvarLocal("Rubrica salva.") {
        val codigo = v["codigo"].orEmpty().trim().ifBlank { throw ErroDeUso("Informe o código.") }
        val descricao = v["descricao"].orEmpty().trim().ifBlank { throw ErroDeUso("Informe a descrição.") }
        if (id == null && dados.rubrica(codigo) != null) throw ErroDeUso("Já existe uma rubrica com o código $codigo.")
        val recorrente = v["recorrente"] == "true"
        val atual = dados.rubricas.firstOrNull { it.id == id }
        val campos = JSONObject().put("codigo", codigo).put("descricao", descricao)
            .put("tipo", v["tipo"].orEmpty().ifBlank { "provento" })
            .put("categoria", v["categoria"].orEmpty().ifBlank { "salario_base" })
            .put("lancamento_recorrente", recorrente)
            .put("unidade_calculo", nulo(if (recorrente) v["unidade"].orEmpty().ifBlank { "valor_fixo_evento" } else null))
            .put("origem", atual?.origem ?: "manual").put("ativo", true)
        armazem.salvar(Tab.RUBRICAS.nome, id, campos)
    }

    fun excluirRubrica(id: String) = salvarLocal("Rubrica excluída.", sair = false) {
        armazem.excluir(Tab.RUBRICAS.nome, id)
    }

    fun salvarCategoria(chave: String, nome: String) =
        salvarLocal(if (nome.isBlank()) "Categoria limpa." else "Categoria salva.") {
            val existente = dados.categorias.firstOrNull { it.contracheque == chave }
            val novoNome = nome.trim()
            if (novoNome.isEmpty()) {
                existente?.let { armazem.excluir(Tab.CATEGORIAS.nome, it.id) }
            } else {
                armazem.salvar(
                    Tab.CATEGORIAS.nome, existente?.id,
                    JSONObject().put("categoria_contracheque", chave).put("categoria_financeiro", novoNome),
                )
            }
        }

    fun salvarFaixa(id: String?, v: Valores) = salvarLocal("Faixa salva.") {
        val ordem = numeroOpcional(v["ordem"], "A ordem")?.toInt() ?: throw ErroDeUso("Informe a ordem da faixa.")
        val vigencia = dataOpcional(v["vigencia"], "A vigência") ?: throw ErroDeUso("Informe desde quando vale.")
        val de = numeroOpcional(v["de"], "O valor inicial") ?: throw ErroDeUso("Informe o valor inicial.")
        val ate = numeroOpcional(v["ate"], "O valor final")
        val aliquota = numeroOpcional(v["aliquota"], "A alíquota") ?: throw ErroDeUso("Informe a alíquota.")
        val parcela = numeroOpcional(v["parcela"], "A parcela a deduzir") ?: 0.0
        val campos = JSONObject().put("tipo", v["tipo"].orEmpty().ifBlank { "INSS" })
            .put("vigencia_inicio", vigencia).put("faixa_ordem", ordem).put("valor_de", de)
            .put("valor_ate", nulo(ate)).put("aliquota", aliquota).put("parcela_deduzir", parcela)
            .put("fonte", nulo(v["fonte"].orEmpty().trim().ifBlank { null }))
        armazem.salvar(Tab.FAIXAS.nome, id, campos)
    }

    fun excluirFaixa(id: String) = salvarLocal("Faixa excluída.", sair = false) {
        armazem.excluir(Tab.FAIXAS.nome, id)
    }

    // ------------------------------------------------------------ busca de tabela e salário mínimo (IA)

    private fun competencia(texto: String): String {
        val mes = Formatos.lerMes(texto) ?: throw ErroDeUso("Informe o mês como mm/aaaa.")
        return mes.take(7)
    }

    fun buscarTabela(tipo: String, mesTexto: String) {
        trabalhar("Consultando fontes oficiais na web. Pode levar alguns segundos.") {
            val comp = competencia(mesTexto)
            val r = api.buscarNaWeb(
                "/api/buscar-tabela-oficial", JSONObject().put("tipo", tipo).put("competenciaReferencia", comp), tokenValido(),
            )
            val tipoAchado = r.optString("tipo").takeIf { it == "INSS" || it == "IRRF" } ?: tipo
            val vigencia = r.optString("vigencia_inicio").ifBlank { "$comp-01" }
            val faixas = mutableListOf<Faixa>()
            val lista = r.optJSONArray("faixas")
            if (lista != null) for (n in 0 until lista.length()) {
                val f = lista.getJSONObject(n)
                faixas += Faixa(
                    tipoAchado, vigencia, f.optInt("faixa_ordem", n + 1), f.optDouble("valor_de", 0.0),
                    if (f.isNull("valor_ate") || !f.has("valor_ate")) null else f.getDouble("valor_ate"),
                    f.optDouble("aliquota", 0.0), f.optDouble("parcela_deduzir", 0.0),
                )
            }
            if (faixas.isEmpty()) throw ErroDeUso("A IA não achou faixas para essa tabela.")
            val fonte = r.optString("fonte").ifBlank { null }
            _estado.update {
                it.copy(
                    busca = Busca.Tabela(tipoAchado, vigencia, fonte, faixas),
                    pilha = it.pilha.dropLast(1) + Destino.ConfirmarBusca,
                    aviso = "",
                )
            }
        }
    }

    fun buscarMinimo(mesTexto: String) {
        trabalhar("Consultando fontes oficiais na web. Pode levar alguns segundos.") {
            val comp = competencia(mesTexto)
            val r = api.buscarNaWeb("/api/buscar-salario-minimo", JSONObject().put("competenciaReferencia", comp), tokenValido())
            if (!r.has("valor") || r.isNull("valor")) throw ErroDeUso("A IA não achou o salário mínimo.")
            val vigencia = r.optString("vigencia_inicio").ifBlank { "$comp-01" }
            _estado.update {
                it.copy(
                    busca = Busca.Minimo(r.getDouble("valor"), vigencia, r.optString("fonte").ifBlank { null }),
                    pilha = it.pilha.dropLast(1) + Destino.ConfirmarBusca,
                    aviso = "",
                )
            }
        }
    }

    fun confirmarBusca() {
        val busca = _estado.value.busca ?: return
        salvarLocal(if (busca is Busca.Tabela) "Tabela salva." else "Salário mínimo atualizado.") {
            when (busca) {
                is Busca.Tabela -> {
                    armazem.excluirOnde(Tab.FAIXAS.nome) {
                        it.optString("tipo") == busca.tipo && it.optString("vigencia_inicio").take(10) == busca.vigencia
                    }
                    for (f in busca.faixas) {
                        armazem.salvar(
                            Tab.FAIXAS.nome, null,
                            JSONObject().put("tipo", f.tipo).put("vigencia_inicio", f.vigenciaInicio)
                                .put("faixa_ordem", f.ordem).put("valor_de", f.valorDe)
                                .put("valor_ate", nulo(f.valorAte)).put("aliquota", f.aliquota)
                                .put("parcela_deduzir", f.parcelaDeduzir).put("fonte", nulo(busca.fonte)),
                        )
                    }
                }
                is Busca.Minimo -> armazem.salvar(
                    Tab.PARAMETROS.nome, null,
                    JSONObject().put("chave", "salario_minimo").put("descricao", "Salário mínimo nacional vigente")
                        .put("tipo_valor", "fixo").put("valor", busca.valor).put("vigencia_inicio", busca.vigencia),
                )
            }
        }
    }

    // ------------------------------------------------------------ contracheque oficial (PDF)

    private fun pastaPdf(): File = File(getApplication<Application>().cacheDir, "documentos").also { it.mkdirs() }

    private fun mesDaLeitura(texto: String?, padrao: String): String {
        val t = texto.orEmpty().trim()
        Formatos.lerMes(t)?.let { if (Regex("\\d{1,2}/\\d{4}").matches(t)) return it }
        Regex("(\\d{4})-(\\d{2})").find(t)?.let { return it.groupValues[1] + "-" + it.groupValues[2] + "-01" }
        return Formatos.lerMes(t) ?: padrao
    }

    private fun itensDaLeitura(leitura: JSONObject): List<ItemRevisao> {
        val lista = leitura.optJSONArray("itens") ?: return emptyList()
        return (0 until lista.length()).map { n ->
            val i = lista.getJSONObject(n)
            ItemRevisao(
                codigo = i.optString("codigo").trim().ifBlank { null },
                descricao = i.optString("descricao").trim(),
                tipo = if (i.optString("tipo") == "desconto") "desconto" else "provento",
                quantidade = if (i.isNull("quantidade") || !i.has("quantidade")) null else i.optDouble("quantidade"),
                valor = i.optDouble("valor", 0.0).let { if (it.isNaN()) 0.0 else it },
            )
        }
    }

    private fun numeroDaLeitura(o: JSONObject, nome: String): Double? =
        if (o.isNull(nome) || !o.has(nome)) null else o.optDouble(nome).takeIf { !it.isNaN() }

    private fun revisaoDaLeitura(doc: DocumentoOficial, leitura: JSONObject, aviso: String): RevisaoEmAndamento {
        val mes = mesDaLeitura(leitura.optString("mesReferencia"), doc.mes)
        val cab = mutableStateMapOf(
            "mes" to Formatos.textoMes(mes),
            "data" to Formatos.textoData(leitura.optString("dataPagamento").ifBlank { null }),
            "empregador" to leitura.optString("nomeEmpregador"),
            "funcionario" to leitura.optString("nomeFuncionario"),
            "proventos" to Formatos.numeroParaCampo(numeroDaLeitura(leitura, "totalProventos")),
            "descontos" to Formatos.numeroParaCampo(numeroDaLeitura(leitura, "totalDescontos")),
            "liquido" to Formatos.numeroParaCampo(numeroDaLeitura(leitura, "pagamentoLiquido")),
        )
        return RevisaoEmAndamento(doc.id, cab, itensDaLeitura(leitura), aviso)
    }

    private fun revisaoDoDocumento(doc: DocumentoOficial): RevisaoEmAndamento {
        val cab = mutableStateMapOf(
            "mes" to Formatos.textoMes(doc.mes), "data" to Formatos.textoData(doc.dataPagamento),
            "empregador" to doc.empregador.orEmpty(), "funcionario" to doc.funcionario.orEmpty(),
            "proventos" to Formatos.numeroParaCampo(doc.totalProventos),
            "descontos" to Formatos.numeroParaCampo(doc.totalDescontos),
            "liquido" to Formatos.numeroParaCampo(doc.pagamentoLiquido),
        )
        val itens = dados.itens.filter { it.documentoId == doc.id }.sortedBy { it.criadoEm }
            .map { ItemRevisao(it.rubricaCodigo, it.descricao, it.tipo, it.quantidade, it.valor) }
        return RevisaoEmAndamento(doc.id, cab, itens)
    }

    private fun abrirRevisao(r: RevisaoEmAndamento) = _estado.update {
        it.copy(revisao = r, pilha = (if (it.destino == Destino.Revisao) it.pilha.dropLast(1) else it.pilha) + Destino.Revisao, aviso = r.aviso)
    }

    /** Envia o PDF, registra o documento e pede a leitura à IA; abre a revisão. */
    fun enviarPdf(mes: String, nome: String, bytes: ByteArray) {
        trabalhar("Enviando o contracheque. Pode levar alguns segundos.") {
            if (bytes.size < 4 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "%PDF") {
                throw ErroDeUso("O arquivo escolhido não parece ser um PDF.")
            }
            val s = sessaoOnline()
            api.conferirAcessoDocumentos(s)
            val destino = api.caminhoNovoDocumento(nome, s)
            api.enviarArquivo(destino, bytes, s)
            val linha = api.inserir(
                "contracheque_documentos_oficiais",
                JSONObject().put("mes_referencia", mes).put("nome_arquivo", nome)
                    .put("storage_path", destino).put("status_extracao", "pendente"), s,
            )
            File(pastaPdf(), linha.getString("id") + ".pdf").writeBytes(bytes)
            baixar(s, setOf(Tab.DOCUMENTOS), "")
            lerDocumento(linha.getString("id"), bytes, s)
        }
    }

    fun lerDeNovo(documentoId: String) {
        trabalhar("Lendo o contracheque com a IA. Pode levar alguns segundos.") {
            val s = sessaoOnline()
            val doc = dados.documentos.first { it.id == documentoId }
            lerDocumento(documentoId, arquivoDoDocumento(doc).readBytes(), s)
        }
    }

    private fun lerDocumento(documentoId: String, bytes: ByteArray, s: Sessao) {
        val doc = dados.documentos.first { it.id == documentoId }
        val leitura = try {
            api.lerContracheque(bytes, s)
        } catch (e: ErroLeituraIa) {
            avisar("O contracheque foi enviado, mas a leitura falhou: ${e.message} Abra o mês e use Ler de novo com a IA.")
            return
        }
        if (doc.status != "confirmado") {
            api.atualizar("contracheque_documentos_oficiais", documentoId, JSONObject().put("status_extracao", "extraido"), s)
        }
        api.contarUsoIa(s)
        baixar(s, setOf(Tab.DOCUMENTOS), "")
        abrirRevisao(revisaoDaLeitura(doc, leitura, "Contracheque lido. Revise os dados e confirme."))
    }

    fun revisarDocumento(documentoId: String) {
        val doc = dados.documentos.firstOrNull { it.id == documentoId } ?: return
        abrirRevisao(revisaoDoDocumento(doc))
    }

    fun editarCabecalhoRevisao(chave: String, valor: String) {
        _estado.value.revisao?.cabecalho?.put(chave, valor)
    }

    fun salvarItemRevisao(indice: Int?, v: Valores) {
        val r = _estado.value.revisao ?: return
        try {
            val descricao = v["descricao"].orEmpty().trim().ifBlank { throw ErroDeUso("Informe a descrição.") }
            val valor = numeroOpcional(v["valor"], "O valor") ?: throw ErroDeUso("Informe o valor.")
            val item = ItemRevisao(
                v["codigo"].orEmpty().trim().ifBlank { null }, descricao,
                if (v["tipo"] == "desconto") "desconto" else "provento",
                numeroOpcional(v["quantidade"], "A quantidade"), valor,
            )
            val itens = r.itens.toMutableList()
            if (indice == null) itens += item else itens[indice] = item
            _estado.update {
                it.copy(
                    revisao = RevisaoEmAndamento(r.documentoId, r.cabecalho, itens), pilha = it.pilha.dropLast(1),
                    aviso = if (indice == null) "Item adicionado." else "Item alterado.",
                )
            }
        } catch (e: ErroDeUso) {
            avisar(e.message.orEmpty())
        }
    }

    fun removerItemRevisao(indice: Int) {
        val r = _estado.value.revisao ?: return
        val itens = r.itens.toMutableList().also { it.removeAt(indice) }
        _estado.update { it.copy(revisao = RevisaoEmAndamento(r.documentoId, r.cabecalho, itens), aviso = "Item removido.") }
    }

    /** Grava o documento como confirmado e troca os itens pelos revisados (totais em branco = soma dos itens). */
    fun confirmarRevisao() {
        val r = _estado.value.revisao ?: return
        escrever("Contracheque confirmado.", setOf(Tab.DOCUMENTOS, Tab.ITENS), ate = Destino.Mes::class.java) { s ->
            val c = r.cabecalho
            val mes = Formatos.lerMes(c["mes"].orEmpty()) ?: throw ErroDeUso("Informe o mês como mm/aaaa.")
            val data = dataOpcional(c["data"], "A data de pagamento")
            val somaProv = r.itens.filter { it.tipo == "provento" }.sumOf { it.valor }
            val somaDesc = r.itens.filter { it.tipo == "desconto" }.sumOf { it.valor }
            val totProv = numeroOpcional(c["proventos"], "O total de proventos") ?: somaProv
            val totDesc = numeroOpcional(c["descontos"], "O total de descontos") ?: somaDesc
            val liquido = numeroOpcional(c["liquido"], "O pagamento líquido") ?: (totProv - totDesc)
            api.atualizar(
                "contracheque_documentos_oficiais", r.documentoId,
                JSONObject().put("mes_referencia", mes).put("data_pagamento", nulo(data))
                    .put("nome_empregador", nulo(c["empregador"].orEmpty().trim().ifBlank { null }))
                    .put("nome_funcionario", nulo(c["funcionario"].orEmpty().trim().ifBlank { null }))
                    .put("total_proventos", totProv).put("total_descontos", totDesc)
                    .put("pagamento_liquido", liquido).put("status_extracao", "confirmado"), s,
            )
            api.excluir("contracheque_itens_oficiais", s, "documento_id" to "eq.${r.documentoId}")
            val conhecidos = dados.rubricas.map { it.codigo }.toSet()
            api.inserirVarios(
                "contracheque_itens_oficiais",
                r.itens.map {
                    JSONObject().put("documento_id", r.documentoId).put("rubrica_codigo", nulo(it.codigo))
                        .put("descricao", it.descricao).put("tipo", it.tipo).put("quantidade", nulo(it.quantidade))
                        .put("valor", it.valor).put("rubrica_desconhecida", it.codigo != null && it.codigo !in conhecidos)
                },
                s,
            )
        }
    }

    fun excluirDocumento(documentoId: String) = escrever("Documento excluído.", setOf(Tab.DOCUMENTOS, Tab.ITENS, Tab.DIVERGENCIAS), sair = false) { s ->
        // Itens e divergências saem em cascata no servidor.
        api.excluir("contracheque_documentos_oficiais", s, "id" to "eq.$documentoId")
        File(pastaPdf(), "$documentoId.pdf").delete()
    }

    /** O PDF guardado no aparelho; só baixa do servidor na primeira vez. */
    private fun arquivoDoDocumento(doc: DocumentoOficial): File {
        val arquivo = File(pastaPdf(), doc.id + ".pdf")
        if (arquivo.exists()) return arquivo
        val caminho = doc.caminhoArquivo ?: throw ErroDeUso("Este documento não tem arquivo no servidor.")
        arquivo.writeBytes(api.baixarArquivo(caminho, sessaoOnline()))
        return arquivo
    }

    fun abrirPdf(documentoId: String) {
        trabalhar("Preparando o PDF.") {
            val doc = dados.documentos.first { it.id == documentoId }
            val arquivo = arquivoDoDocumento(doc)
            _estado.update { it.copy(aviso = "") }
            arquivosParaAbrir.tryEmit(arquivo)
        }
    }

    // ------------------------------------------------------------ exportar para o Financeiro

    fun prepararExportacao(documentoId: String) {
        trabalhar("Preparando a exportação.") {
            val doc = dados.documentos.first { it.id == documentoId }
            if (doc.status != "confirmado") throw ErroDeUso("Confirme a revisão do contracheque antes de exportar.")
            if ((doc.pagamentoLiquido ?: 0.0) <= 0.0) throw ErroDeUso("Este contracheque não tem líquido a exportar.")
            val (categorias, bancos) = api.listasFinanceiro(sessaoOnline())
            val mapa = dados.categorias.associate { it.contracheque to it.financeiro }
            val itens = dados.itens.filter { it.documentoId == doc.id }.sortedBy { it.criadoEm }
            val exportaveis = itens.map {
                val rub = dados.rubrica(it.rubricaCodigo)
                val generica = rub?.categoria?.takeIf { c -> c.isNotBlank() }
                    ?: if (it.tipo == "provento") "outros_proventos" else "outros_descontos"
                val valor = Math.abs(it.valor)
                ItemExportacao(it.descricao, it.tipo, if (it.tipo == "desconto") -valor else valor) to (mapa[generica] ?: "")
            }
            val cfg = dados.exportacao
            val campos = mutableStateMapOf(
                "data" to Formatos.textoData(doc.dataPagamento),
                "banco" to (cfg?.banco ?: ""),
                "credor" to titulo(doc.funcionario).ifBlank { cfg?.credor ?: "" },
                "devedor" to titulo(doc.empregador).ifBlank { cfg?.devedor ?: "" },
            )
            exportaveis.forEachIndexed { n, (_, cat) -> campos["cat-$n"] = cat }
            val proposta = PropostaExportacao(doc.id, campos, exportaveis.map { it.first }, bancos, categorias)
            _estado.update { it.copy(exportacao = proposta, pilha = it.pilha + Destino.Exportar, aviso = "") }
        }
    }

    /** 'JOSE DA SILVA' -> 'Jose Da Silva', como o site. */
    private fun titulo(texto: String?): String {
        if (texto.isNullOrBlank()) return ""
        val saida = StringBuilder()
        var inicio = true
        for (letra in texto.trim().lowercase()) {
            saida.append(if (inicio && !letra.isWhitespace() && letra != '/') letra.uppercaseChar() else letra)
            inicio = letra.isWhitespace() || letra == '/'
        }
        return saida.toString()
    }

    fun editarCampoExportacao(chave: String, valor: String) {
        _estado.value.exportacao?.campos?.put(chave, valor)
    }

    fun exportar() {
        val p = _estado.value.exportacao ?: return
        escrever("Exportado para o Controle Financeiro.", setOf(Tab.DOCUMENTOS, Tab.EXPORTACAO), ate = Destino.Mes::class.java) { s ->
            val doc = dados.documentos.first { it.id == p.documentoId }
            val data = dataOpcional(p.campos["data"], "A data do lançamento") ?: throw ErroDeUso("Informe a data do lançamento.")
            val banco = p.campos["banco"].orEmpty().trim().ifBlank { throw ErroDeUso("Informe o banco ou cartão.") }
            val credor = p.campos["credor"].orEmpty().trim().ifBlank { null }
            val devedor = p.campos["devedor"].orEmpty().trim().ifBlank { null }
            val itens = p.itens.mapIndexed { n, i ->
                JSONObject().put("valor", i.valor).put("descricao", nulo(i.descricao.ifBlank { null }))
                    .put("categoria", nulo(p.campos["cat-$n"].orEmpty().trim().ifBlank { null }))
            }
            doc.lancamentoFinanceiroId?.let { api.excluirLancamentoFinanceiro(it, s) }
            var erroItens: ErroItensFinanceiro? = null
            val novo = try {
                api.criarLancamentoFinanceiro(
                    JSONObject().put("data_origem", data).put("valor", doc.pagamentoLiquido).put("banco", banco)
                        .put("credor", nulo(credor)).put("devedor", nulo(devedor)).put("pago", true),
                    itens, s,
                )
            } catch (e: ErroItensFinanceiro) {
                erroItens = e
                e.lancamentoId
            }
            val agora = Instant.now().toString()
            api.atualizar(
                "contracheque_documentos_oficiais", doc.id,
                JSONObject().put("financeiro_lancamento_id", novo).put("financeiro_exportado_em", agora), s,
            )
            api.gravarOuTrocar(
                "contracheque_config_exportacao",
                JSONObject().put("banco_padrao", banco).put("credor_padrao", nulo(credor))
                    .put("devedor_padrao", nulo(devedor)).put("updated_at", agora),
                "user_id", s,
            )
            val categorias = (0 until p.itens.size).mapNotNull { p.campos["cat-$it"]?.trim()?.ifBlank { null } }.toSortedSet()
            api.registrarOpcoesFinanceiro(
                listOf("banco" to banco) + listOfNotNull(credor?.let { "credor" to it }, devedor?.let { "devedor" to it }) +
                    categorias.map { "categoria" to it },
                s,
            )
            if (erroItens != null) {
                throw ErroDeUso(
                    "O lançamento foi criado no Financeiro, mas os itens não foram salvos (${erroItens.message}). Exporte de novo para refazer.",
                )
            }
        }
    }

    // ------------------------------------------------------------ infraestrutura

    private fun dadosLocais() = dadosDe(armazem.tabelas())

    /** Mostra na tela o que está guardado no aparelho (e quantas alterações esperam para ser enviadas). */
    private fun publicarLocal(aviso: String? = null) = _estado.update {
        it.copy(dados = dadosLocais(), pendentes = armazem.quantidadePendente(), aviso = aviso ?: it.aviso)
    }

    /** Lê do servidor as tabelas pedidas e troca a cópia do aparelho. A fila precisa estar enviada. */
    private fun baixar(sessao: Sessao, quais: Set<Tab>, aviso: String) {
        sinc.baixar(quais, sessao)
        val novo = dadosLocais()
        _estado.update {
            it.copy(
                dados = novo, pendentes = armazem.quantidadePendente(),
                aviso = aviso.ifBlank { if (quais.size == Tab.entries.size) "Dados atualizados: ${novo.meses.size} meses." else it.aviso },
            )
        }
    }

    private fun tokenValido(): Sessao = sinc.tokenValido()

    /** Para o que só funciona com internet (PDF, leitura por IA, Financeiro): envia a fila antes. */
    private fun sessaoOnline(): Sessao {
        sinc.enviarFila()
        return sinc.tokenValido()
    }

    private fun textoDaHora(iso: String?): String {
        if (iso == null) return "uma data desconhecida"
        val quando = Instant.parse(iso).atZone(java.time.ZoneId.systemDefault())
        return Formatos.textoData(quando.toLocalDate().toString()) + " às " +
            String.format(java.util.Locale.US, "%02d:%02d", quando.hour, quando.minute)
    }

    private fun textoPendentes(): String {
        val n = armazem.quantidadePendente()
        return if (n == 0) "" else if (n == 1) " Há 1 alteração esperando para ser enviada." else " Há $n alterações esperando para ser enviadas."
    }

    /** Envia a fila, baixa tudo e avisa. Sem internet, fica com a cópia do aparelho. */
    private fun sincronizarTudo() {
        try {
            val recusas = sinc.enviarFila()
            baixar(sinc.tokenValido(), Tab.entries.toSet(), "")
            if (recusas.isNotEmpty()) avisar(_estado.value.aviso + " " + recusas.joinToString(" "))
        } catch (e: SemConexao) {
            if (!armazem.temDados()) throw e
            publicarLocal(
                "Sem conexão com a internet. Mostrando os dados guardados no aparelho, atualizados em " +
                    textoDaHora(armazem.atualizadoEm()) + "." + textoPendentes(),
            )
        }
    }

    private fun avisar(texto: String) = _estado.update { it.copy(aviso = texto) }

    fun avisarUso(texto: String) = avisar(texto)

    /**
     * Grava no aparelho (ou recusa, com a mensagem), tenta enviar ao servidor e volta uma tela.
     * Sem internet, a alteração fica na fila e segue sozinha quando a conexão voltar.
     */
    private fun salvarLocal(
        sucesso: String, sair: Boolean = true, ate: Class<out Destino>? = null, bloco: () -> Unit,
    ) {
        trabalhar("Salvando.") {
            bloco()
            publicarLocal()
            var aviso = sucesso
            try {
                val recusas = sinc.enviarFila()
                if (recusas.isNotEmpty()) aviso += " " + recusas.joinToString(" ")
            } catch (e: SemConexao) {
                aviso += " Salvo no aparelho. Será enviado quando houver internet."
                EnvioWorker.agendar(getApplication())
            } catch (e: ErroServidor) {
                aviso += " Salvo no aparelho. O servidor não respondeu direito; o envio será tentado de novo."
                EnvioWorker.agendar(getApplication())
            }
            publicarLocal(aviso)
            if (ate != null) voltarPara(ate) else if (sair) voltar()
        }
    }

    /** Operações que precisam de internet na hora: grava no servidor, relê as tabelas mudadas e volta. */
    private fun escrever(
        sucesso: String, quais: Set<Tab>, sair: Boolean = true, ate: Class<out Destino>? = null,
        bloco: (Sessao) -> Unit,
    ) {
        trabalhar("Salvando.") {
            val s = sessaoOnline()
            bloco(s)
            baixar(s, quais, sucesso)
            if (ate != null) voltarPara(ate) else if (sair) voltar()
        }
    }

    private fun trabalhar(mensagem: String, bloco: () -> Unit) {
        if (_estado.value.ocupado) return
        _estado.update { it.copy(ocupado = true, aviso = mensagem) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { bloco() }
            } catch (e: SessaoExpirada) {
                // A fila do aparelho continua guardada: segue quando a pessoa entrar de novo.
                loja.limpar()
                _estado.value = estadoInicial("Sua sessão expirou. Entre de novo com o Google.")
            } catch (e: AcessoNegado) {
                loja.limpar()
                armazem.limpar()
                _estado.value = estadoInicial("Esta conta não tem acesso ao Contracheque.")
            } catch (e: SemConexao) {
                avisar("Sem conexão com a internet. Tente de novo mais tarde.")
            } catch (e: MesConfirmado) {
                avisar("O mês ${Formatos.textoMes(e.mes)} está confirmado. Reabra o mês para editar os lançamentos.")
            } catch (e: ErroDeUso) {
                avisar(e.message.orEmpty())
            } catch (e: ErroLeituraIa) {
                avisar("A IA não conseguiu: ${e.message}")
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
