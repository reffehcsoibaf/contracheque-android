package br.com.fabioscheffer.contracheque

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val modelo: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) tratarRetorno(intent)
        val acoes = Acoes(
            entrar = ::abrirLogin,
            atualizar = modelo::carregar,
            sair = modelo::sair,
            abrirMes = modelo::abrirMes,
            voltar = modelo::voltar,
        )
        setContent {
            val estado by modelo.estado.collectAsStateWithLifecycle()
            TemaApp {
                Tela(estado = estado, versao = BuildConfig.VERSION_NAME, acoes = acoes)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        tratarRetorno(intent)
    }

    private fun abrirLogin() {
        val url = modelo.prepararLogin()
        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
    }

    /** O Android reabre o app aqui quando o Supabase devolve o login para o nosso endereço. */
    private fun tratarRetorno(intent: Intent?) {
        val dados = intent?.data ?: return
        if (dados.scheme == Config.ESQUEMA && dados.host == "login") {
            modelo.receberRetorno(dados)
            // Evita tratar o mesmo código de novo se a tela for recriada.
            intent.data = null
        }
    }
}
