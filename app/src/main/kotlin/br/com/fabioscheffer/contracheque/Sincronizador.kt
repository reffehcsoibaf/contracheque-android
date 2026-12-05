package br.com.fabioscheffer.contracheque

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** As tabelas do servidor, com o nome curto (sem "contracheque_") e a coluna de ordenação. */
enum class Tab(val nome: String, val chave: String = "id") {
    SALARIO("salario_base"), PARAMETROS("parametros_calculo"), FAIXAS("tabelas_oficiais"),
    RUBRICAS("rubricas_catalogo"), LANCAMENTOS("lancamentos_mes"), DOCUMENTOS("documentos_oficiais"),
    ITENS("itens_oficiais"), CONFIRMADOS("meses_confirmados"), DIVERGENCIAS("divergencias"),
    CATEGORIAS("categoria_mapa"), EXPORTACAO("config_exportacao", "user_id"),
}

/** Leva a fila do aparelho ao servidor e traz as tabelas de volta. Usado pelo app e pelo envio em segundo plano. */
class Sincronizador(
    private val api: SupabaseApi, private val loja: SessaoStore, private val armazem: Armazem,
) {
    fun tokenValido(): Sessao {
        var sessao = loja.ler() ?: throw SessaoExpirada("sem sessão")
        if (sessao.expiraEm - System.currentTimeMillis() / 1000 < 60) {
            sessao = api.renovar(sessao.refreshToken)
            loja.salvar(sessao)
        }
        return sessao
    }

    /**
     * Envia as alterações pendentes, na ordem em que foram feitas. Sem conexão, para e mantém a fila
     * ([SemConexao]). Se o servidor recusar uma alteração (erro 4xx), ela sai da fila e o motivo volta na lista.
     */
    fun enviarFila(): List<String> = synchronized(TRAVA_ENVIO) {
        val recusas = mutableListOf<String>()
        val pendentes = armazem.filaPendente()
        if (pendentes.isEmpty()) return recusas
        val sessao = tokenValido()
        for (op in pendentes) {
            val tabela = "contracheque_" + op.tabela
            try {
                when (op.tipo) {
                    Operacao.SALVAR -> api.gravarOuTrocar(tabela, JSONObject(op.linha.toString()), "id", sessao)
                    Operacao.EXCLUIR -> api.excluir(tabela, sessao, "id" to "eq." + op.linha.getString("id"))
                }
            } catch (e: ErroServidor) {
                if (e.codigo in 400..499) recusas += "Uma alteração em ${op.tabela} foi recusada pelo servidor (${e.codigo})."
                else throw e
            }
            armazem.concluir(op.seq)
        }
        recusas
    }

    /** Lê do servidor as tabelas pedidas e troca a cópia do aparelho. Chamar com a fila já enviada. */
    fun baixar(quais: Set<Tab>, sessao: Sessao) {
        for (t in quais) armazem.substituir(t.nome, api.baixarTabela("contracheque_" + t.nome, t.chave, sessao))
        if (quais.size == Tab.entries.size) armazem.marcarAtualizado(java.time.Instant.now().toString())
    }

    private companion object {
        val TRAVA_ENVIO = Any()
    }
}

/** Envia a fila quando a internet volta, mesmo com o app fechado. */
class EnvioWorker(contexto: Context, parametros: WorkerParameters) : CoroutineWorker(contexto, parametros) {
    override suspend fun doWork(): Result {
        val armazem = Armazem.obter(applicationContext)
        if (armazem.quantidadePendente() == 0) return Result.success()
        val sinc = Sincronizador(SupabaseApi(), SessaoStore(applicationContext), armazem)
        return try {
            sinc.enviarFila()
            Result.success()
        } catch (e: SemConexao) {
            Result.retry()
        } catch (e: ErroServidor) {
            Result.retry()
        } catch (e: SessaoExpirada) {
            // Sem sessão não há como enviar; o app envia quando a pessoa entrar de novo.
            Result.success()
        }
    }

    companion object {
        fun agendar(contexto: Context) {
            val pedido = OneTimeWorkRequestBuilder<EnvioWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(contexto.applicationContext)
                .enqueueUniqueWork("envio-contracheque", ExistingWorkPolicy.REPLACE, pedido)
        }
    }
}
