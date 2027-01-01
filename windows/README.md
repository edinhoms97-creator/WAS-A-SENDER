# Licenças WAS A SENDER (Windows)

`LicenseGate.cs` + `LicenseApiClient.cs` são compilados no `WasLicensing.dll` de cada build. O gate aceita:

- **Chaves legadas `WAS1-...`**: continuam funcionando sem Supabase por 30 dias, com estado protegido por DPAPI e os 2.000 hashes retirados do `WasLicensing.dll` original pareado com o lote. Estados locais v1 são lidos e migrados sem apagar a ativação.
- **Novas licenças online**: `T7` (7 dias), `M1` (1 mês), `M3` (3 meses), `M6` (6 meses) e `M12` (12 meses). O primeiro uso ativa no servidor e persiste o timestamp exato de expiração. O aplicativo consulta o Supabase em cada inicialização; indisponibilidade de rede, expiração ou revogação bloqueiam o uso até uma validação/renovação apropriada.

O formato online é diferente do legado e inclui o plano no prefixo. Exemplo **sintético, não é uma licença real**: `WAS-T7-ABCDE-FGHJK-MNPQR-STUVW` (`T7` identifica o plano; os 20 caracteres seguintes são o payload). Os hífens/espaços são separadores visuais removidos antes da validação; o prefixo do plano e os 20 caracteres precisam permanecer íntegros. `WAS1` usa outro formato, validado pelo fluxo local.

Se `license.dat` não puder ser descriptografado ou lido, o gate não apaga o original: ele o move para `license.dat.unreadable-<id>.bak` antes de solicitar uma chave WAS1. Preserve esse backup para suporte. Reativar uma chave WAS1 nessa condição inicia um novo prazo local de 30 dias; cancele e contate o suporte se for necessário preservar a data/validade anterior. DPAPI usa o usuário atual do Windows; execute o aplicativo com a mesma conta que ativou a licença. Uma falha do endpoint online não altera nem invalida uma licença WAS1 local. Se `license.dat` não existir, isso já representa estado local limpo; o app o cria depois de uma ativação bem-sucedida, não crie um arquivo vazio manualmente.

Para inspecionar uma instalação sem revelar chave, hash ou token e sem fazer chamadas de rede/escritas, execute no mesmo usuário do Windows:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\windows\diagnose-desktop-license.ps1 -AppDirectory "C:\caminho\WAS A SENDER"
```

O relatório mostra apenas presença/versão dos binários, se o parser reconhece T7, o Project Ref (não a chave pública) e o resultado de leitura DPAPI do estado atual.

O `Keygen.cs` preserva a emissão sequencial legada `WAS1` e permite selecionar `WAS A SENDER` (chaves `WAS-`) ou `MACRODIV` (chaves `MCR-`) antes de emitir ou revogar os planos `T7`, `M1`, `M3`, `M6` e `M12`. Ao emitir, o Keygen confere o `product_code` devolvido pelo Supabase e mostra produto, plano e validade; ao revogar, normaliza a chave e calcula SHA-256 localmente, enviando apenas o hash e o `product_code` selecionado. O operador autorizado informa o token administrativo em tempo de execução; ele não é salvo. Isso **não** significa executar o Keygen ou o Desktop como Administrador do Windows. A ativação no Desktop usa apenas a configuração pública em `license-api.json` e não requer esse token. Nenhuma credencial administrativa é embutida no cliente ou no executável.

A configuração/deploy real ainda exige projeto Supabase. Consulte [`../supabase/DEPLOYMENT.md`](../supabase/DEPLOYMENT.md); as releases finais são bloqueadas até a URL e a chave pública estarem configuradas. Os builds Windows aceitam chave anon JWT com `role=anon` ou `sb_publishable_` e recusam chaves `sb_secret_`/`service_role` antes de incluí-las em um pacote. Os testes de Windows validam compatibilidade legada e simulações locais da API; o workflow de deploy executa o smoke test real.

## Distribuição privada do Keygen online

O Keygen online é entregue separadamente ao administrador como `/KEYUNDER/WAS-A-SENDER-KEYGEN-ONLINE.zip` na pasta privada do Dropbox. Ele não é anexado como Artifact enquanto este repositório permanecer público e não substitui o Keygen WAS1 existente em `NOW`. O ZIP do cliente nunca contém o Keygen nem o token administrativo.
