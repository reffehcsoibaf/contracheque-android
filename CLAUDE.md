# Contracheque para Android

App nativo (Kotlin + Jetpack Compose) ligado ao mesmo Supabase do site e do programa Windows
(tabelas `contracheque_*`). Usado por cegos (TalkBack) e por quem enxerga, na mesma interface.
As regras de acessibilidade e de trabalho são as do app `controle-financeiro-android` (ver o CLAUDE.md
dele): estrutura antes do visual, 48 dp, nada só por gesto, sem modais, avisos em região ativa,
textos da tela sem falar de leitor de tela, tema e tamanho de letra do sistema.

## Regras do projeto

- Regras de cálculo iguais às do site e do Windows. A referência é `contracheque/regras.py` do
  repositório `contracheque` (ramo `windows`). Se uma mudar, muda nos três lugares. `Regras.kt` e
  `RegrasTest.kt` espelham `regras.py` e `testes/test_regras.py`.
- Saldo devedor (`categoria = saldo_devedor`) fica fora da base tributável (INSS/IRRF), mas entra no
  resumo do mês e na exportação, porque o oficial inclui esses itens.
- O que vai para o Controle Financeiro é o contracheque OFICIAL (itens somam o líquido); os
  lançamentos do mês servem para conferir os cálculos.
- Segurança na camada do banco (RLS), nunca só na interface. Credenciais nunca no código nem no git.
- Versão MAJOR.MINOR.PATCH, com CHANGELOG.md e número visível na tela.
- Ele testa cada mudança no celular, com o TalkBack, antes de seguir.

## Ferramentas

- JDK 17 e Android SDK em `C:\android`. Compilação por Gradle (`gradlew.bat`), sem Android Studio.
- Comandos para o Fábio rodar: `.bat` em `ferramentas\` que gravam a saída em `C:\logs`.
- Celular de teste: Poco X3 GT, Android 13. `adb install` por USB é bloqueado; usar
  `ferramentas\copiar_apk_para_celular.bat` e instalar tocando no arquivo.

## Login com Google

Endereço de retorno `br.com.fabioscheffer.contracheque://login`, que precisa estar nas Redirect URLs
do projeto Supabase `hubapp` (Authentication > URL Configuration).
