package br.com.fabioscheffer.contracheque

class SemConexao(mensagem: String = "") : RuntimeException(mensagem)
class SessaoExpirada(mensagem: String = "") : RuntimeException(mensagem)
class AcessoNegado : RuntimeException()
class ErroServidor(mensagem: String) : RuntimeException(mensagem)
