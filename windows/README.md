# Integração Windows em desenvolvimento

`LicenseGate.cs` é uma implementação Windows Forms/.NET Framework de ativação offline de 30 dias. O manifesto de 2.000 hashes deve ser incorporado como recurso `WasLicensing.Manifest` no momento da compilação. As chaves precisam ser criadas em um local privado; não há lote de produção neste repositório.

Esta biblioteca ainda não foi integrada ao aplicativo original nem substitui sua autenticação. O estado é protegido pelo DPAPI do usuário Windows. Isso não impede clonagem, restauração do estado local, reutilização em outro computador ou manipulação do relógio: validação efetivamente confiável necessita servidor. Ainda é necessário testar em Windows antes de distribuir.
