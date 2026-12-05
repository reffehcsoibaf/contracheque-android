package br.com.fabioscheffer.contracheque

/** Os mesmos rótulos do programa Windows (`resumos.py`). */
object Rotulos {
    val CATEGORIAS = listOf(
        "salario_base" to "Salário-base", "inss" to "INSS", "irrf" to "IRRF",
        "decimo_terceiro" to "13º salário", "ferias" to "Férias", "adiantamento" to "Adiantamento",
        "adicional_insalubridade" to "Adicional de insalubridade",
        "adicional_tempo_servico" to "Adicional por tempo de serviço",
        "atestado_afastamento" to "Atestado / afastamento", "bonificacao" to "Bonificação / PPR",
        "reembolso" to "Reembolso", "plano_saude" to "Plano de saúde",
        "vale_refeicao_alimentacao" to "Vale-refeição / alimentação",
        "mensalidade_associativa" to "Mensalidade sindical / associativa",
        "emprestimo_consignado" to "Empréstimo consignado", "falta_atraso" to "Falta / atraso",
        "saldo_devedor" to "Saldo devedor", "outros_proventos" to "Outros proventos",
        "outros_descontos" to "Outros descontos",
    )

    val UNIDADES = listOf(
        "valor_fixo_evento" to "Valor fixo por evento (ex.: 1 refeição = R$ X)",
        "salario_por_dia" to "Salário-base ÷ dias do mês (ex.: 1 falta)",
        "salario_por_hora" to "Salário-base ÷ carga horária mensal (ex.: 1 hora de atraso)",
        "sem_calculo" to "Só registrar data/quantidade, sem calcular valor (ex.: atestado médico)",
    )

    val UNIDADE_CURTA = mapOf(
        "valor_fixo_evento" to "Valor fixo/evento", "salario_por_dia" to "Salário ÷ dia",
        "salario_por_hora" to "Salário ÷ hora", "sem_calculo" to "Sem cálculo automático",
    )

    val TIPOS_TABELA = listOf("INSS" to "INSS", "IRRF" to "IRRF")
    val TIPOS_RUBRICA = listOf("provento" to "Provento", "desconto" to "Desconto")

    fun categoria(chave: String?) = CATEGORIAS.firstOrNull { it.first == chave }?.second ?: (chave ?: "")
}
