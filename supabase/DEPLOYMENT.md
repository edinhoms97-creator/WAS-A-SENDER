# Configurar e publicar a API de licenças

A API ainda não é considerada ativa até que o projeto Supabase do proprietário seja configurado e o workflow `Publicar API de licenças Supabase` conclua o teste real de ponta a ponta. O banco guarda `product_code` (`was` ou `macrodiv`) junto ao hash; a seleção de produto também escopa ativação e revogação.

## 1. Criar o projeto

Crie um projeto Supabase dedicado. Anote o **Project Ref**, a URL HTTPS (`https://<project-ref>.supabase.co`) e a chave pública anon/publishable. A URL e a chave pública podem ser usadas pelos aplicativos; o `service_role` e o token administrativo nunca podem ser entregues aos clientes.

## 2. Configurar GitHub Actions

No repositório GitHub, em **Settings → Secrets and variables → Actions**, cadastre:

### Repository secrets (sensíveis)

- `SUPABASE_ACCESS_TOKEN` — token de acesso para a CLI de implantação.
- `SUPABASE_PROJECT_REF` — Project Ref do projeto Supabase.
- `SUPABASE_DB_PASSWORD` — senha de banco usada apenas no link da CLI.
- `WAS_LICENSE_ADMIN_TOKEN` — segredo aleatório com pelo menos 32 caracteres. Use um gerenciador de senhas/gerador criptográfico; não reutilize a senha do banco. O workflow configura esse valor no Supabase como `LICENSE_ADMIN_TOKEN`.

### Repository variables (públicas)

- `WAS_LICENSE_SUPABASE_URL` — URL HTTPS do projeto, sem `/functions/v1`.
- `WAS_LICENSE_SUPABASE_ANON_KEY` — chave anon/publishable pública.

`SUPABASE_SERVICE_ROLE_KEY` é usada exclusivamente no backend Supabase; ela não deve ser criada como configuração de build nem colocada nos aplicativos. O Keygen Desktop lê URL/chave pública do `license-api.json` ou do ambiente; o Android recebe apenas essas duas variáveis públicas no build. O token administrativo é digitado pelo operador em tempo de execução para cada emissão/revogação, sem ser salvo no cliente.

Não envie os repository secrets no chat. O workflow os mascara e usa apenas em variáveis de ambiente.

## 3. Implantar e testar

Abra **Actions → Publicar API de licenças Supabase → Run workflow** na branch `arena/f7f0ef3b-was-a-sender`. O workflow aplica as migrações, atualiza o secret `LICENSE_ADMIN_TOKEN`, implanta as duas Edge Functions e executa um smoke test real de emissão, primeira ativação, validade exata, escopo entre produtos e revogação para `was` e `macrodiv` nos cinco planos (10 combinações; chaves e hashes não aparecem nos logs).

Se falhar, não distribua os aplicativos online. Corrija a configuração e rode o workflow novamente. A migração é idempotente; o endpoint administrativo não registra nem devolve chaves já emitidas.

## 4. Construir os downloads finais

Depois que o deploy e o smoke test passarem, rode `Actions → WAS A SENDER - visual grafite e cinza → Run workflow` com `publish_release=true`. As variáveis públicas são empacotadas em `license-api.json`; antes de publicar, cada edição repete o smoke test real dos cinco planos. Os padrões são as novas tags `visual-grafite-v2-online-license-v1` e `visual-cinza-v3-online-license-v1`; as tags/releases existentes `visual-grafite-v2` e `visual-cinza-v3` são protegidas. O workflow somente cria releases que ainda não existem e jamais usa `--clobber`/edita release anterior.

O Keygen atualizado é uma ferramenta privada. Antes de emitir ou revogar, selecione `was` (chaves `WAS-`) ou `macrodiv` (chaves `MCR-`); ambos aceitam `T7`, `M1`, `M3`, `M6` e `M12`. O produto escolhido é confirmado pelo backend e a revogação só procura dentro desse `product_code`. O fluxo legado `WAS1` offline permanece disponível. O Keygen pede o `WAS_LICENSE_ADMIN_TOKEN` em tempo de execução, sem persistir o valor. Para entregar no Dropbox sem publicar o binário em um artefato/release público, configure adicionalmente o secret `DROPBOX_ACCESS_TOKEN` com escopo `files.content.write`. Opcionalmente, defina a variável `DROPBOX_KEYGEN_FOLDER` para uma pasta já existente (padrão `/`). Depois rode **Actions → Entregar Keygen online no Dropbox privado**; o workflow compila e testa, executa o smoke test real de ambos os produtos e dos cinco planos, e só então envia o ZIP e o checksum para sua conta. Não cria link público nem imprime o token/chaves nos logs. Após o upload, o ZIP privado será salvo com o nome `WAS-A-SENDER-KEYGEN-ONLINE-MACRODIV-{run_id}.zip` na pasta escolhida, sem substituir versões anteriores. Não publique `Keygen.exe` no GitHub público. Nenhum fluxo de pagamento é incluído no app.
