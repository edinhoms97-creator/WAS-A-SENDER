# Licenciamento online do WAS A SENDER

O código usa Supabase Edge Functions + Postgres. O banco guarda somente o SHA-256 normalizado de cada chave, o plano, o status e timestamps. A chave em texto puro só é devolvida uma vez ao Keygen no momento da emissão.

## Planos e validade

| Código | Prefixo | Duração |
| --- | --- | --- |
| `T7` | `WAS-T7-` | 7 dias corridos |
| `M1` | `WAS-M1-` | 1 mês de calendário |
| `M3` | `WAS-M3-` | 3 meses de calendário |
| `M6` | `WAS-M6-` | 6 meses de calendário |
| `M12` | `WAS-M12-` | 12 meses de calendário |

A geração grava a licença com `status=issued`. O prazo e `expires_at` começam na primeira ativação online, quando uma transação no Postgres define `activated_at`, calcula a expiração pelo plano e passa o status a `active`. Validações posteriores atualizam o status para `expired`; a ação administrativa `revoke` muda para `revoked`.

## Segurança e compatibilidade

- `public.licenses` tem RLS habilitado e não concede acesso a `anon` ou `authenticated`; as Edge Functions usam a chave `service_role` somente no servidor.
- O endpoint `license-check` recebe o hash e o código do plano, não a chave em texto puro. O cliente falha fechado sem internet, conforme a política escolhida.
- `license-admin` exige `x-license-admin-token` com pelo menos 32 caracteres aleatórios. Esse segredo é inserido como secret do Supabase e digitado pelo administrador no Keygen; não é compilado no executável, no aplicativo ou neste repositório.
- Os prefixos e os planos não são segredos. A anon/publishable key do Supabase no arquivo `license-api.json` é pública; as tabelas não ficam expostas.
- Chaves antigas `WAS1-...` e o `WAS Keygen` Android continuam usando o validador local de 30 dias. A atualização do `WasLicensing.dll` migra o formato local anterior sem apagar o estado existente.
- Não compartilhe nem publique o Keygen atualizado. O pacote do cliente continua sem `Keygen.exe`, chaves, `license.dat` ou credenciais administrativas.

## Configuração de implantação

Consulte [`DEPLOYMENT.md`](DEPLOYMENT.md). A implantação real requer um projeto Supabase e os secrets/variables listados nesse documento. Não cole tokens ou senhas no chat ou no código-fonte.
