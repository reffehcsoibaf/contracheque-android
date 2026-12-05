package br.com.fabioscheffer.contracheque

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AtualizacaoTest {
    @Test
    fun tagComOuSemVViraNumero() {
        assertEquals("0.2.0", Versoes.doTag("v0.2.0"))
        assertEquals("1.0", Versoes.doTag("1.0"))
        assertNull(Versoes.doTag("android-v0.2.0"))
        assertNull(Versoes.doTag("vX"))
    }

    @Test
    fun comparaNumeroANumero() {
        assertTrue(Versoes.comparar("0.10.0", "0.9.0") > 0)
        assertTrue(Versoes.comparar("0.2.0", "0.2.1") < 0)
        assertEquals(0, Versoes.comparar("1.0", "1.0.0"))
    }

    private fun release(tag: String, apk: Boolean = true, rascunho: Boolean = false, digest: String = "") =
        """{"tag_name":"$tag","draft":$rascunho,"prerelease":false,"body":"Novidades","assets":[""" +
            (if (apk) """{"name":"app.apk","browser_download_url":"https://x/$tag.apk","size":1234,"digest":"$digest"}""" else "") +
            "]}"

    @Test
    fun escolheAMaisNovaComApkIgnorandoRascunhos() {
        val json = "[" + listOf(
            release("v0.1.0"), release("v0.3.0"), release("v0.4.0", rascunho = true), release("v0.5.0", apk = false),
        ).joinToString(",") + "]"
        val v = Versoes.maisNova(json)!!
        assertEquals("0.3.0", v.versao)
        assertEquals("https://x/v0.3.0.apk", v.urlApk)
        assertEquals(1234L, v.tamanho)
    }

    @Test
    fun guardaOSha256QuandoOGitHubInforma() {
        assertEquals("abc", Versoes.maisNova("[" + release("v1.0.0", digest = "sha256:abc") + "]")!!.sha256)
        assertEquals("", Versoes.maisNova("[" + release("v1.0.0") + "]")!!.sha256)
        assertNull(Versoes.maisNova("[]"))
    }
}
