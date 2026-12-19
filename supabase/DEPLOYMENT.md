# Configurar e publicar a API de licenças

A API ainda não é considerada ativa até que o projeto Supabase do proprietário seja configurado e o workflow `Publicar API de licenças Supabase` conclua o teste real de ponta a ponta.

## 1. Criar o projeto

Crie um projeto Supabase dedicado. Anote o **Project Ref**, a URL HTTPS (`https://<project-ref>.supabase.co`) e a chave pública anon/publishable. A URL e a chave pública podem ser usadas pelos aplicativos; o `service_role` e o token administrativo nunca podem ser entregues aos clientes.

## 2. Configurar GitHub Actions

No repositório GitHub, em **Settings → Secrets and variables → Actions**, cadastre:

### Repository secrets (sensíveis)

- `SUPABASE_ACCESS_TOKEN` — token de acesso para a CLI de implantação.
- `SUPABASE_PROJECT_REF` — Project Ref do projeto Supabase.
- `SUPABASE_DB_PASSWORD` — senha de banco usada apenas no link da CLI.
- `WAS_LICENSE_ADMIN_TOKEN` — segredo aleatório com pelo menos 32 caracteres. Use um gerenciador de senhas/gerador criptográfico; não reutilize a senha do banco.

### Repository variables (públicas)

- `WAS_LICENSE_SUPABASE_URL` — URL HTTPS do projeto, sem `/functions/v1`.
- `WAS_LICENSE_SUPABASE_ANON_KEY` — chave anon/publishable pública.

Não envie os repository secrets no chat. O workflow os mascara e usa apenas em variáveis de ambiente.

## 3. Implantar e testar

Abra **Actions → Publicar API de licenças Supabase → Run workflow** na branch `arena/f7f0ef3b-was-a-sender`. O workflow aplica a migração, atualiza o secret `LICENSE_ADMIN_TOKEN`, implanta as duas Edge Functions e executa um smoke test real de emissão, primeira ativação, validade exata e revogação para os cinco planos (as chaves e hashes não aparecem nos logs).

Se falhar, não distribua os aplicativos online. Corrija a configuração e rode o workflow novamente. A migração é idempotente; o endpoint administrativo não registra nem devolve chaves já emitidas.

## 4. Construir os downloads finais

Depois que o deploy e o smoke test passarem, rode `Actions → WAS A SENDER - visual grafite e cinza → Run workflow` com `publish_release=true`. As variáveis públicas são empacotadas em `license-api.json`; antes de publicar, cada edição repete o smoke test real dos cinco planos. Os padrões são as novas tags `visual-grafite-v2-online-license-v1` e `visual-cinza-v3-online-license-v1`; as tags/releases existentes `visual-grafite-v2` e `visual-cinza-v3` são protegidas. O workflow somente cria releases que ainda não existem e jamais usa `--clobber`/edita release anterior.

O Keygen atualizado é uma ferramenta privada. Ele pede o `WAS_LICENSE_ADMIN_TOKEN` na execução e mantém também a emissão legada `WAS1` para compatibilidade. Para entregar no Dropbox sem publicar o binário em um artefato/release público, configure adicionalmente o secret `DROPBOX_ACCESS_TOKEN` com escopo `files.content.write`. Opcionalmente, defina a variável `DROPBOX_KEYGEN_FOLDER` para uma pasta já existente (padrão `/`). Depois rode **Actions → Entregar Keygen online no Dropbox privado**; o workflow compila e testa, executa o smoke test real dos cinco planos e só então envia o ZIP e o checksum para sua conta. Não cria link público nem imprime o token/chaves nos logs. Após o upload, o arquivo estará disponível como `WAS-A-SENDER-KEYGEN-ONLINE.zip` na pasta escolhida. Não publique `Keygen.exe` no GitHub público.
