package br.com.fabioscheffer.contracheque

/** Mesmo Supabase do site e do programa Windows. A chave é a publicável (pública por desenho). */
object Config {
    const val SUPABASE_URL = "https://zlclakzjktpsbpfkltxa.supabase.co"
    const val SUPABASE_KEY = "sb_publishable_o5Rn3Qp_C3boiYCRqQ5Ykw_2sNd3KiQ"
    const val MODULO = "contracheque"

    /** Endereço para onde o Supabase devolve o login. Precisa estar na lista de Redirect URLs. */
    const val ESQUEMA = "br.com.fabioscheffer.contracheque"
    const val URL_RETORNO = "$ESQUEMA://login"

    /** O site que lê contracheques com IA (o mesmo do programa Windows). */
    const val URL_LEITURA_IA = "https://contracheque.fabioscheffer.workers.dev/api/ler-contracheque"
    const val BUCKET_DOCUMENTOS = "contracheque-documentos"
    const val REPOSITORIO_GITHUB = "reffehcsoibaf/contracheque"

    /** O servidor limita cada resposta; lemos de 1000 em 1000. */
    const val TAMANHO_PAGINA = 1000
}
