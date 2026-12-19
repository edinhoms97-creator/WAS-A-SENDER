# Licenças WAS A SENDER (Windows)

`LicenseGate.cs` + `LicenseApiClient.cs` são compilados no `WasLicensing.dll` de cada build. O gate aceita:

- **Chaves legadas `WAS1-...`**: continuam funcionando offline por 30 dias, com estado protegido por DPAPI e os 2.000 hashes retirados do `WasLicensing.dll` original pareado com o lote. Estados locais v1 são lidos e migrados sem apagar a ativação.
- **Novas licenças online**: `T7` (7 dias), `M1` (1 mês), `M3` (3 meses), `M6` (6 meses) e `M12` (12 meses). O primeiro uso ativa no servidor e persiste o timestamp exato de expiração. O aplicativo consulta o Supabase em cada inicialização; indisponibilidade de rede, expiração ou revogação bloqueiam o uso até uma validação/renovação apropriada.

O `Keygen.cs` preserva a emissão sequencial das chaves legadas e acrescenta emissão online dos cinco planos. Para emissão online, o administrador digita um token guardado apenas em memória; não há credenciais administrativas no cliente ou no executável. A configuração pública de URL e anon key fica ao lado do executável em `license-api.json`.

A configuração/deploy real ainda exige projeto Supabase. Consulte [`../supabase/DEPLOYMENT.md`](../supabase/DEPLOYMENT.md); as releases finais são bloqueadas até a URL e a chave pública estarem configuradas. Os testes de Windows validam compatibilidade legada e simulações locais da API; o workflow de deploy executa o smoke test real.
