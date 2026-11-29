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

/** Chamadas ao Supabase, as mesmas que o programa Windows faz. Bloqueiam: chamar fora da thread principal. */
class SupabaseApi(
    private val base: String = Config.SUPABASE_URL,
    private val chave: String = Config.SUPABASE_KEY,
) {
    private val cliente = OkHttpClient.Builder()
        .connectTimeout(TEMPO_REDE, TimeUnit.SECONDS)
        .readTimeout(TEMPO_REDE, TimeUnit.SECONDS)
        .writeTimeout(TEMPO_REDE, TimeUnit.SECONDS)
        .build()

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

    private fun pedir(
        caminho: String,
        metodo: String = "GET",
        corpo: JSONObject? = null,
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
        try {
            cliente.newCall(requisicao).execute().use { resposta ->
                val texto = resposta.body?.string().orEmpty()
                if (resposta.isSuccessful) return texto
                val codigo = resposta.code
                // Só isto derruba a sessão; outro erro não pode tirar a pessoa da conta.
                if (codigo == 401 || (codigo == 400 && caminho.startsWith("/auth/v1/"))) {
                    throw SessaoExpirada(texto.take(300))
                }
                throw ErroServidor("O servidor respondeu $codigo.")
            }
        } catch (e: IOException) {
            throw SemConexao(e.message.orEmpty())
        }
    }

    private companion object {
        const val TEMPO_REDE = 30L
    }
}
