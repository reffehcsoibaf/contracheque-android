# Mudanças

## 0.3.0 (14/12/2026)
- Dias trabalhados automáticos: ao lançar ou excluir atestado ou férias, o lançamento de Salário do mês é recalculado sozinho (30 dias menos atestados e férias; valor = salário ÷ 30 × dias).
- Meses confirmados continuam somente leitura, sem recálculo.

## 0.2.0 (05/12/2026)
- Lançamentos do mês: criar, editar e excluir, com o cálculo automático do valor das rubricas recorrentes.
- Confirmar e reabrir o mês (mês confirmado protege os lançamentos).
- Configurações: salário-base, valores por evento, parâmetros, rubricas, categorias no Financeiro e
  tabelas oficiais de INSS e IRRF. Busca de tabela e de salário mínimo com IA, com revisão antes de salvar.
- Contracheque oficial: enviar o PDF, leitura pela IA, revisão dos itens, confirmar, ler de novo,
  abrir o PDF e excluir o documento.
- Exportar o contracheque confirmado para o Controle Financeiro (lançamento pago com um item por linha).
- Funciona sem internet: os dados ficam guardados no aparelho e as alterações entram numa fila que
  é enviada sozinha quando a conexão volta (também com o app fechado). Só envio de PDF, leitura por IA,
  exportação e busca na web precisam de internet na hora.
- Atualização do app pelo GitHub (tela Atualizar o app).
- Guia de uso dentro do app.

## 0.1.0
- Base do app: login com Google, leitura dos dados do Supabase, regras de cálculo (as mesmas do
  Windows), lista de meses e tela do mês com resumo, conferência e contracheque oficial.
