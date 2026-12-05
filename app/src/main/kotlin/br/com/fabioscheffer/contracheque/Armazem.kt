package br.com.fabioscheffer.contracheque

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Uma alteração feita no aparelho que ainda não chegou ao servidor. */
class Operacao(val seq: Long, val tabela: String, val tipo: String, val linha: JSONObject) {
    companion object {
        const val SALVAR = "salvar"
        const val EXCLUIR = "excluir"
    }
}

/**
 * A cópia dos dados no aparelho e a fila do que ainda falta enviar. Funciona sem internet:
 * toda alteração entra aqui primeiro e só depois vai ao servidor, na mesma ordem (como no programa Windows).
 * As tabelas são guardadas pelo nome curto, sem o prefixo "contracheque_".
 * Os dados ficam no armazenamento privado do app; a sessão é guardada cifrada à parte.
 */
class Armazem private constructor(private val arquivo: File) {
    private val trava = Any()
    private val tabelas = mutableMapOf<String, MutableList<JSONObject>>()
    private val fila = mutableListOf<Operacao>()
    private var proximo = 1L
    private var conta: String? = null
    private var atualizadoEm: String? = null

    init {
        lerDoDisco()
    }

    // ---- leitura ----

    fun tabelas(): Map<String, List<JSONObject>> = synchronized(trava) { tabelas.mapValues { it.value.toList() } }

    fun linha(tabela: String, id: String): JSONObject? = synchronized(trava) {
        tabelas[tabela]?.firstOrNull { it.optString("id") == id }?.let { JSONObject(it.toString()) }
    }

    fun filaPendente(): List<Operacao> = synchronized(trava) { fila.toList() }
    fun quantidadePendente(): Int = synchronized(trava) { fila.size }
    fun temDados(): Boolean = synchronized(trava) { atualizadoEm != null }
    fun atualizadoEm(): String? = synchronized(trava) { atualizadoEm }
    fun conta(): String? = synchronized(trava) { conta }

    // ---- escrita ----

    /** Chamar no login: se a conta mudou, a cópia e a fila da outra conta não servem. */
    fun usarConta(usuario: String) = synchronized(trava) {
        if (conta != null && conta != usuario) {
            tabelas.clear()
            fila.clear()
            atualizadoEm = null
        }
        conta = usuario
        gravarNoDisco()
    }

    /** Troca a cópia local de uma tabela pelo que veio do servidor. */
    fun substituir(tabela: String, linhas: List<JSONObject>) = synchronized(trava) {
        tabelas[tabela] = linhas.toMutableList()
        gravarNoDisco()
    }

    fun marcarAtualizado(quando: String) = synchronized(trava) {
        atualizadoEm = quando
        gravarNoDisco()
    }

    /**
     * Grava a linha no aparelho e a põe na fila. Sem id, cria uma linha nova com id gerado aqui.
     * Com id, junta os campos à linha que já existe. Devolve o id.
     */
    fun salvar(tabela: String, id: String?, campos: JSONObject): String = synchronized(trava) {
        val lista = tabelas.getOrPut(tabela) { mutableListOf() }
        val existente = id?.let { alvo -> lista.firstOrNull { it.optString("id") == alvo } }
        val linha = existente ?: JSONObject().put("id", id ?: UUID.randomUUID().toString()).also { conta?.let { u -> it.put("user_id", u) } }
        for (chave in campos.keys()) linha.put(chave, campos.get(chave))
        if (existente == null) lista.add(linha)
        enfileirar(tabela, Operacao.SALVAR, JSONObject(linha.toString()))
        gravarNoDisco()
        linha.getString("id")
    }

    fun excluir(tabela: String, id: String) = synchronized(trava) {
        val lista = tabelas[tabela] ?: return@synchronized
        val removida = lista.firstOrNull { it.optString("id") == id } ?: return@synchronized
        lista.remove(removida)
        enfileirar(tabela, Operacao.EXCLUIR, JSONObject().put("id", id))
        gravarNoDisco()
    }

    /** Exclui toda linha da tabela que cumpre o [criterio]. */
    fun excluirOnde(tabela: String, criterio: (JSONObject) -> Boolean) {
        val ids = synchronized(trava) { tabelas[tabela].orEmpty().filter(criterio).map { it.getString("id") } }
        ids.forEach { excluir(tabela, it) }
    }

    fun concluir(seq: Long) = synchronized(trava) {
        fila.removeAll { it.seq == seq }
        gravarNoDisco()
    }

    fun limpar() = synchronized(trava) {
        tabelas.clear()
        fila.clear()
        conta = null
        atualizadoEm = null
        arquivo.delete()
    }

    private fun enfileirar(tabela: String, tipo: String, linha: JSONObject) {
        fila.add(Operacao(proximo++, tabela, tipo, linha))
    }

    // ---- disco ----

    private fun gravarNoDisco() {
        val raiz = JSONObject()
            .put("conta", conta ?: JSONObject.NULL).put("atualizadoEm", atualizadoEm ?: JSONObject.NULL)
            .put("proximo", proximo)
        val t = JSONObject()
        for ((nome, linhas) in tabelas) t.put(nome, JSONArray(linhas.map { it }))
        raiz.put("tabelas", t)
        raiz.put(
            "fila",
            JSONArray(fila.map { JSONObject().put("seq", it.seq).put("tabela", it.tabela).put("tipo", it.tipo).put("linha", it.linha) }),
        )
        val temporario = File(arquivo.path + ".tmp")
        temporario.writeText(raiz.toString())
        if (!temporario.renameTo(arquivo)) {
            arquivo.delete()
            temporario.renameTo(arquivo)
        }
    }

    private fun lerDoDisco() {
        if (!arquivo.exists()) return
        try {
            val raiz = JSONObject(arquivo.readText())
            conta = raiz.optString("conta").takeIf { it.isNotEmpty() && !raiz.isNull("conta") }
            atualizadoEm = raiz.optString("atualizadoEm").takeIf { it.isNotEmpty() && !raiz.isNull("atualizadoEm") }
            proximo = raiz.optLong("proximo", 1L)
            val t = raiz.optJSONObject("tabelas")
            if (t != null) for (nome in t.keys()) tabelas[nome] = t.getJSONArray(nome).objetos().toMutableList()
            val f = raiz.optJSONArray("fila")
            if (f != null) for (o in f.objetos()) fila.add(Operacao(o.getLong("seq"), o.getString("tabela"), o.getString("tipo"), o.getJSONObject("linha")))
        } catch (e: Exception) {
            // Arquivo corrompido: começa do zero e baixa tudo de novo na próxima atualização.
            tabelas.clear()
            fila.clear()
            atualizadoEm = null
        }
    }

    companion object {
        @Volatile private var unico: Armazem? = null

        fun obter(contexto: Context): Armazem = unico ?: synchronized(this) {
            unico ?: Armazem(File(contexto.applicationContext.filesDir, "armazem.json")).also { unico = it }
        }

        /** Só para testes: um armazém em outra pasta. */
        fun em(arquivo: File) = Armazem(arquivo)
    }
}
