package br.com.fabioscheffer.contracheque

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Chamadas ao Supabase e ao Worker do site, as mesmas que o programa Windows faz. Bloqueiam: chamar fora da thread principal. */
class SupabaseApi(
    private val base: String = Config.SUPABASE_URL,
    private val chave: String = Config.SUPABASE_KEY,
) {
    private val cliente = OkHttpClient.Builder()
        .connectTimeout(TEMPO_REDE, TimeUnit.SECONDS)
        .readTimeout(TEMPO_REDE, TimeUnit.SECONDS)
        .writeTimeout(TEMPO_REDE, TimeUnit.SECONDS)
        .build()

    /** A leitura por IA demora mais que as outras chamadas. */
    private val clienteIa = cliente.newBuilder().readTimeout(TEMPO_IA, TimeUnit.SECONDS).build()

    fun urlLogin(desafio: String): String =
        base + "/auth/v1/authorize?" + consulta(
            "provider" to "google", "redirect_to" to Config.URL_RETORNO,
            "code_challenge" to desafio, "code_challenge_method" to "s256",
        )

    fun trocarCodigo(codigo: String, verificador: String): Sessao =
        sessaoDe(
            pedir(
                "/auth/v1/token?grant_type=pkce", "POST",
                JSONObject().put("auth_code", codigo).put("code_verifier", verificador),
            )
        )

    fun renovar(refreshToken: String): Sessao =
        sessaoDe(
            pedir(
                "/auth/v1/token?grant_type=refresh_token", "POST",
                JSONObject().put("refresh_token", refreshToken),
            )
        )

    /** Como no site e no Windows: só entra quem está habilitado no módulo. */
    fun conferirAcesso(sessao: Sessao) {
        val linhas = JSONArray(
            pedir(
                "/rest/v1/profiles_modulos?" + consulta(
                    "select" to "habilitado", "user_id" to "eq." + sessao.userId,
                    "modulo" to "eq." + Config.MODULO,
                ),
                token = sessao.accessToken,
            )
        )
        if (linhas.length() == 0 || linhas.getJSONObject(0).opt("habilitado") != true) throw AcessoNegado()
    }

    /**
     * Lê a tabela inteira, de TAMANHO_PAGINA em TAMANHO_PAGINA, pois o servidor limita cada resposta.
     * [chavePrimaria] é a coluna de ordenação (a mesma do programa Windows).
     */
    fun baixarTabela(nome: String, chavePrimaria: String, sessao: Sessao): List<JSONObject> {
        val todas = ArrayList<JSONObject>()
        var deslocamento = 0
        while (true) {
            val pagina = JSONArray(
                pedir(
                    "/rest/v1/$nome?" + consulta(
                        "select" to "*", "user_id" to "eq." + sessao.userId, "order" to chavePrimaria,
                        "limit" to Config.TAMANHO_PAGINA.toString(), "offset" to deslocamento.toString(),
                    ),
                    token = sessao.accessToken,
                )
            )
            for (i in 0 until pagina.length()) todas.add(pagina.getJSONObject(i))
            if (pagina.length() < Config.TAMANHO_PAGINA) return todas
            deslocamento += Config.TAMANHO_PAGINA
        }
    }

    // ---- Gravação ----

    /** Cria uma linha e devolve a linha gravada, já com o id. */
    fun inserir(tabela: String, campos: JSONObject, sessao: Sessao): JSONObject {
        val resposta = pedir(
            "/rest/v1/$tabela", "POST", campos.put("user_id", sessao.userId), sessao.accessToken,
            mapOf("Prefer" to "return=representation"),
        )
        return JSONArray(resposta).getJSONObject(0)
    }

    fun inserirVarios(tabela: String, linhas: List<JSONObject>, sessao: Sessao) {
        if (linhas.isEmpty()) return
        val corpo = JSONArray()
        linhas.forEach { corpo.put(it.put("user_id", sessao.userId)) }
        pedir("/rest/v1/$tabela", "POST", corpo, sessao.accessToken, mapOf("Prefer" to "return=minimal"))
    }

    fun atualizar(tabela: String, id: String, campos: JSONObject, sessao: Sessao) {
        pedir(
            "/rest/v1/$tabela?" + consulta("id" to "eq.$id", "user_id" to "eq." + sessao.userId),
            "PATCH", campos, sessao.accessToken, mapOf("Prefer" to "return=minimal"),
        )
    }

    fun excluir(tabela: String, sessao: Sessao, vararg filtros: Pair<String, String>) {
        pedir(
            "/rest/v1/$tabela?" + consulta(*filtros, "user_id" to "eq." + sessao.userId),
            "DELETE", null, sessao.accessToken, mapOf("Prefer" to "return=minimal"),
        )
    }

    /** Grava ou troca a linha que já existe com a mesma [conflito] (ex.: "user_id"). */
    fun gravarOuTrocar(tabela: String, campos: JSONObject, conflito: String, sessao: Sessao) {
        pedir(
            "/rest/v1/$tabela?on_conflict=$conflito", "POST", campos.put("user_id", sessao.userId),
            sessao.accessToken, mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
        )
    }

    // ---- Documentos (bucket) e leitura por IA (Worker do site) ----

    private fun urlArquivo(caminho: String) =
        base + "/storage/v1/object/" + Config.BUCKET_DOCUMENTOS + "/" + caminho.split("/").joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }

    fun caminhoNovoDocumento(nome: String, sessao: Sessao): String {
        val seguro = nome.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return sessao.userId + "/" + System.currentTimeMillis() + "-" + seguro
    }

    fun enviarArquivo(caminho: String, dados: ByteArray, sessao: Sessao) {
        val requisicao = Request.Builder().url(urlArquivo(caminho))
            .header("apikey", chave).header("Authorization", "Bearer " + sessao.accessToken)
            .post(dados.toRequestBody("application/pdf".toMediaType())).build()
        executar(requisicao, cliente)
    }

    fun baixarArquivo(caminho: String, sessao: Sessao): ByteArray {
        val requisicao = Request.Builder().url(urlArquivo(caminho))
            .header("apikey", chave).header("Authorization", "Bearer " + sessao.accessToken).build()
        try {
            cliente.newCall(requisicao).execute().use { r ->
                if (!r.isSuccessful) throw ErroServidor("O arquivo não foi encontrado no servidor.")
                return r.body?.bytes() ?: ByteArray(0)
            }
        } catch (e: IOException) {
            throw SemConexao(e.message.orEmpty())
        }
    }

    /** Como o site antes de enviar um PDF: o Worker diz se a conta pode. */
    fun conferirAcessoDocumentos(sessao: Sessao) {
        val requisicao = Request.Builder().url(Config.URL_WORKER + "/api/checar-acesso-documentos")
            .header("Authorization", "Bearer " + sessao.accessToken)
            .header("User-Agent", "ContrachequeAndroid/" + BuildConfig.VERSION_NAME)
            .post("".toRequestBody()).build()
        try {
            cliente.newCall(requisicao).execute().use { r ->
                if (!r.isSuccessful) {
                    val msg = runCatching { JSONObject(r.body?.string().orEmpty()).optString("error") }
                        .getOrDefault("")
                    throw ErroServidor(msg.ifBlank { "Sua conta não pode enviar documentos." })
                }
            }
        } catch (e: IOException) {
            throw SemConexao(e.message.orEmpty())
        }
    }

    /** Depois de uma leitura bem-sucedida; falhar aqui não atrapalha. */
    fun contarUsoIa(sessao: Sessao) {
        runCatching {
            val requisicao = Request.Builder().url(Config.URL_WORKER + "/api/incrementar-ai-calls")
                .header("Authorization", "Bearer " + sessao.accessToken)
                .header("User-Agent", "ContrachequeAndroid/" + BuildConfig.VERSION_NAME)
                .post("".toRequestBody()).build()
            cliente.newCall(requisicao).execute().close()
        }
    }

    /** POST de JSON a uma rota do Worker; devolve o JSON de resposta (com "error" se falhou). */
    private fun chamarWorker(url: String, corpo: JSONObject, sessao: Sessao): JSONObject {
        val tipo = "application/json; charset=utf-8".toMediaType()
        val requisicao = Request.Builder().url(url)
            .header("Authorization", "Bearer " + sessao.accessToken)
            .header("User-Agent", "ContrachequeAndroid/" + BuildConfig.VERSION_NAME)
            .post(corpo.toString().toRequestBody(tipo)).build()
        try {
            clienteIa.newCall(requisicao).execute().use { r ->
                val texto = r.body?.string().orEmpty()
                val json = runCatching { JSONObject(texto) }.getOrNull()
                    ?: JSONObject().put("error", "O servidor respondeu ${r.code}.")
                if (!r.isSuccessful && !json.has("error")) json.put("error", "O servidor respondeu ${r.code}.")
                return json
            }
        } catch (e: IOException) {
            throw SemConexao(e.message.orEmpty())
        }
    }

    /** Lê o PDF com a IA do Worker. Levanta [ErroLeituraIa] com a mensagem do servidor. */
    fun lerContracheque(pdf: ByteArray, sessao: Sessao): JSONObject {
        val b64 = android.util.Base64.encodeToString(pdf, android.util.Base64.NO_WRAP)
        val resposta = chamarWorker(Config.URL_LEITURA_IA, JSONObject().put("arquivoBase64", b64), sessao)
        resposta.optString("error").takeIf { it.isNotBlank() }?.let { throw ErroLeituraIa(it) }
        return resposta
    }

    /** Busca de tabela oficial ou salário mínimo: o Worker consulta a web com a IA. */
    fun buscarNaWeb(rota: String, corpo: JSONObject, sessao: Sessao): JSONObject {
        val resposta = chamarWorker(Config.URL_WORKER + rota, corpo, sessao)
        resposta.optString("error").takeIf { it.isNotBlank() }?.let { throw ErroLeituraIa(it) }
        contarUsoIa(sessao)
        return resposta
    }

    // ---- Controle Financeiro (mesmo projeto Supabase) ----

    /** Categorias e bancos já cadastrados no Controle Financeiro. */
    fun listasFinanceiro(sessao: Sessao): Pair<List<String>, List<String>> {
        val linhas = JSONArray(
            pedir(
                "/rest/v1/financeiro_opcoes_listas?" + consulta(
                    "select" to "campo,valor", "campo" to "in.(categoria,banco)",
                    "limit" to Config.TAMANHO_PAGINA.toString(),
                ),
                token = sessao.accessToken,
            )
        ).objetos()
        fun pegar(campo: String) = linhas.filter { it.getString("campo") == campo }
            .map { it.getString("valor") }.toSortedSet(String.CASE_INSENSITIVE_ORDER).toList()
        return pegar("categoria") to pegar("banco")
    }

    fun excluirLancamentoFinanceiro(id: Long, sessao: Sessao) =
        excluir("financeiro_lancamentos", sessao, "id" to "eq.$id")

    /** Cria o lançamento e depois os itens. Se só os itens falharem, levanta [ErroItensFinanceiro]. */
    fun criarLancamentoFinanceiro(lancamento: JSONObject, itens: List<JSONObject>, sessao: Sessao): Long {
        val criado = inserir("financeiro_lancamentos", lancamento, sessao)
        val novo = criado.getLong("id")
        try {
            itens.forEachIndexed { n, i -> i.put("lancamento_id", novo).put("ordem", n) }
            inserirVarios("financeiro_itens_lancamento", itens, sessao)
        } catch (e: ErroServidor) {
            throw ErroItensFinanceiro(novo, e.message.orEmpty())
        } catch (e: SemConexao) {
            throw ErroItensFinanceiro(novo, e.message.orEmpty())
        }
        return novo
    }

    /** Sugestões para os próximos lançamentos; falhar aqui não atrapalha. */
    fun registrarOpcoesFinanceiro(opcoes: List<Pair<String, String>>, sessao: Sessao) {
        for ((campo, valor) in opcoes) {
            runCatching {
                gravarOuTrocar(
                    "financeiro_opcoes_listas", JSONObject().put("campo", campo).put("valor", valor),
                    "user_id,campo,valor", sessao,
                )
            }
        }
    }

    private fun sessaoDe(texto: String): Sessao {
        val o = JSONObject(texto)
        val usuario = o.getJSONObject("user")
        return Sessao(
            accessToken = o.getString("access_token"),
            refreshToken = o.getString("refresh_token"),
            expiraEm = System.currentTimeMillis() / 1000 + o.optLong("expires_in", 3600),
            userId = usuario.getString("id"),
            email = usuario.optString("email", ""),
        )
    }

    private fun consulta(vararg pares: Pair<String, String>) =
        pares.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }

    private fun executar(requisicao: Request, http: OkHttpClient): String {
        try {
            http.newCall(requisicao).execute().use { resposta ->
                val texto = resposta.body?.string().orEmpty()
                if (resposta.isSuccessful) return texto
                val codigo = resposta.code
                val caminho = requisicao.url.encodedPath
                // Só isto derruba a sessão; outro erro não pode tirar a pessoa da conta.
                if (codigo == 401 || (codigo == 400 && caminho.startsWith("/auth/v1/"))) {
                    throw SessaoExpirada(texto.take(300))
                }
                throw ErroServidor("O servidor respondeu $codigo.", codigo)
            }
        } catch (e: IOException) {
            throw SemConexao(e.message.orEmpty())
        }
    }

    private fun pedir(
        caminho: String,
        metodo: String = "GET",
        corpo: Any? = null,
        token: String? = null,
        cabecalhos: Map<String, String> = emptyMap(),
    ): String {
        val requisicao = Request.Builder()
            .url(base + caminho)
            .header("apikey", chave)
            .header("User-Agent", "ContrachequeAndroid/" + BuildConfig.VERSION_NAME)
            .apply {
                if (token != null) header("Authorization", "Bearer $token")
                cabecalhos.forEach { (k, v) -> header(k, v) }
                val tipo = "application/json; charset=utf-8".toMediaType()
                method(metodo, corpo?.toString()?.toRequestBody(tipo))
            }
            .build()
        return executar(requisicao, cliente)
    }

    private companion object {
        const val TEMPO_REDE = 30L
        const val TEMPO_IA = 180L
    }
}
