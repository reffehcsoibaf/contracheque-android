# Contracheque para Android

Mesmo Supabase do site e do programa Windows. Ver `CLAUDE.md`.

Compilar e instalar: `ferramentas\instalar_no_celular.bat` (roda os testes, compila, instala e abre).
Preparar o computador: `ferramentas\instalar_ferramentas.bat` e `ferramentas\verificar.bat`.

Login com Google: registrar `br.com.fabioscheffer.contracheque://login` nas Redirect URLs do Supabase.

## Como o app guarda os dados

- `Armazem`: cópia das tabelas no aparelho (`armazem.json`, armazenamento privado do app) e a fila
  de alterações que ainda não foram ao servidor. Toda alteração entra aqui primeiro.
- `Sincronizador`: envia a fila na ordem (gravar = upsert pelo id; excluir = delete pelo id) e baixa as
  tabelas. Recusa do servidor (erro 4xx) tira a alteração da fila e avisa; falta de conexão mantém a fila.
- `EnvioWorker` (WorkManager): envia a fila quando a internet volta, mesmo com o app fechado.
- Conflitos: vale a última alteração enviada (o mesmo do programa Windows).
- Atualização do app: Releases do repositório `reffehcsoibaf/contracheque-android` (tag `vX.Y.Z` com o APK anexado).
  O repositório precisa ser público para o app achar as versões.
