package br.com.fabioscheffer.contracheque

class SemConexao(mensagem: String = "") : RuntimeException(mensagem)
class SessaoExpirada(mensagem: String = "") : RuntimeException(mensagem)
class AcessoNegado : RuntimeException()
class ErroServidor(mensagem: String, val codigo: Int = 0) : RuntimeException(mensagem)
class ErroLeituraIa(mensagem: String) : RuntimeException(mensagem)
class ErroItensFinanceiro(val lancamentoId: Long, motivo: String) : RuntimeException(motivo)

/** Lançamentos de mês confirmado são recusados, como no site e no Windows. */
class MesConfirmado(val mes: String) : RuntimeException(mes)

/** Mensagem pronta para a pessoa (campo faltando, valor inválido...). */
class ErroDeUso(mensagem: String) : RuntimeException(mensagem)
