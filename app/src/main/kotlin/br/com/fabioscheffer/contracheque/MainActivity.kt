package br.com.fabioscheffer.contracheque

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private val modelo: AppViewModel by viewModels()

    /** O mês para o qual o PDF está sendo escolhido (sobrevive à troca de aplicativo só enquanto a atividade vive). */
    private var mesDoPdf: String? = null

    private val seletorDePdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val mes = mesDoPdf
        if (uri != null && mes != null) lerEEnviar(uri, mes)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mesDoPdf = savedInstanceState?.getString("mesDoPdf")
        if (savedInstanceState == null) tratarRetorno(intent)
        val acoes = Acoes(
            modelo = modelo,
            entrar = ::abrirLogin,
            escolherPdf = { mes ->
                mesDoPdf = mes
                seletorDePdf.launch(arrayOf("application/pdf"))
            },
        )
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { modelo.arquivosParaAbrir.collect { abrirPdf(it) } }
                launch { modelo.apksParaInstalar.collect { instalarApk(it) } }
            }
        }
        setContent {
            val estado by modelo.estado.collectAsStateWithLifecycle()
            TemaApp {
                Tela(estado = estado, versao = BuildConfig.VERSION_NAME, acoes = acoes)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("mesDoPdf", mesDoPdf)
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

    private fun lerEEnviar(uri: Uri, mes: String) {
        lifecycleScope.launch {
            val lido = withContext(Dispatchers.IO) {
                runCatching {
                    val nome = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "contracheque.pdf"
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    if (bytes == null) null else nome to bytes
                }.getOrNull()
            }
            if (lido == null) modelo.avisarUso("Não foi possível ler o arquivo escolhido.")
            else modelo.enviarPdf(mes, lido.first, lido.second)
        }
    }

    /** Entrega o APK baixado ao instalador. Na primeira vez o Android pede para permitir instalar apps deste app. */
    private fun instalarApk(arquivo: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            modelo.avisarUso("Para instalar, permita que este app instale outros apps, volte e toque em Baixar e instalar de novo.")
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.arquivos", arquivo)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            modelo.avisarUso("Não foi possível abrir o instalador.")
        }
    }

    private fun abrirPdf(arquivo: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.arquivos", arquivo)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            modelo.avisarUso("Não há aplicativo para abrir PDF neste aparelho.")
        }
    }
}
