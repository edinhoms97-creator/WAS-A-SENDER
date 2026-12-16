# WAS A SENDER — camada de interface (identidade do index.html)

Este repositório aplica a identidade visual aprovada sobre o pacote já testado do
aplicativo (`WAS-A-SENDER-MENSAGENS`) dentro do GitHub Actions, sem reconstruir o
programa e sem tocar no que já funciona.

## O que é aplicado (`windows/build-ui.ps1`)

1. **HelpDocs/Dashboard.html** (a página que o aplicativo já exibe) recebe:
   - `windows/ui/was-ui.css` — paleta, cartões, chips, modais, tabelas e avisos;
   - `windows/ui/was-ui.js` — cabeçalho da tela, quatro seções reais, zoom,
     telas de **Configurações** e **Suporte**, janela de **Contas/Navegador**,
     destaque da seção visível e delegação dos cliques dos cartões;
   - `windows/ui/support-qr.png` — QR Code real de `https://wa.me/5511977888609`
     (gerado e verificado por leitura automática), copiado para
     `HelpDocs/images/was-ui/`.
   - Os **20 cartões originais** são movidos (nunca copiados) e mantêm `id`,
     `data-id`, textos traduzidos e as ações reais de cada ferramenta.

2. **Apresentação do Windows** (`windows/DarkGreenTheme.cs`) passa a usar as cores
   do index.html (`#0C1210`, `#151F1B`, `#1F2E28`, `#1C5F45`, `#3AA77C`, `#E8EEEB`),
   cartões com cantos arredondados, grades escuras e botões verdes. Nenhum dado,
   mensagem, anexo, campanha ou ação é alterado.

3. **Ponte real com o aplicativo** (`windows/WasUi.cs`): `WasVisual.WasUi.Bootstrap`
   é injetado no ponto de entrada e `Attach` no `Form1_Load`. A ponte COM
   (`window.external`) executa comandos verdadeiros:

   | Comando | Efeito real |
   | --- | --- |
   | `status` | versão, executável, sistema, .NET, licença, janelas e erros da interface |
   | `clipboard.copy` | área de transferência do Windows |
   | `open.url` | abre apenas `http`/`https` no navegador padrão |
   | `folder.pick` | `FolderBrowserDialog` real |
   | `settings.load` / `settings.save` | `%LOCALAPPDATA%\WAS A SENDER\ui-settings.json` |
   | `log.export` | `SaveFileDialog` + log de diagnóstico real |
   | `cache.clear` | remove apenas o cache da própria interface e informa o tamanho |
   | `window.focus` | traz para frente a janela real do navegador integrado |

   O `Bootstrap` também ativa o modo IE11 do `WebBrowser` legado, necessário para
   a página renderizar a identidade aprovada.

## O que permanece intacto

- Lote de chaves e licenciamento (`Keygen.exe`, `WasLicensing.dll`): hash conferido
  byte a byte ao final do build.
- Chromium/navegador integrado: o tema o ignora por completo (nada de skin, zoom ou
  injeção de script nas janelas de navegador).
- `SALVAR` / `ABRIR` de mensagens e anexos (`WasSavedMessages.dll`): hash conferido
  e teste funcional executado em toda compilação.
- Dados oficiais de suporte: `5511977888609`, `smartmacro77@gmail.com` e o QR Code.

## Etapas automatizadas (`.github/workflows/windows-ui.yml`)

1. `windows/build-ui.ps1` — aplica a interface.
2. `windows/test-ui.ps1` — testa a ponte (status, configurações, log, clipboard,
   validação de URL), o tema (cores, cantos, dados preservados, navegador intocado)
   e a página real no `WebBrowser` (20 cartões, 20 ações `data-id`, quatro seções,
   ícones, zoom, Suporte, Configurações, janela de Contas, clique do cartão
   disparando a ação original).
3. `windows/test-tools-dashboard.ps1` — grade original de 4 × 5.
4. `windows/test-saved-messages.ps1` — mensagens e anexos.
5. `windows/test-release.ps1` — licença, ativação e janela principal.
6. `windows/inspect-app.ps1` — estrutura real (`inspection.json`), capturas da
   página (`dashboard-padrao/`, `dashboard-ie11/`) e do aplicativo
   (`app-shots/`), publicadas no ramo em `windows/reference/`.

## Uso

O aplicativo é o pacote `WAS-A-SENDER-INTERFACE.zip` gerado pelo fluxo. O Keygen
continua sendo o do lote privado do cliente; envie apenas a pasta `WAS A SENDER`.

## Pré-visualização local

`windows/ui/preview/dashboard-fixture.html` reproduz a estrutura da página original
(20 cartões, quatro seções) e carrega o CSS/JS reais. Servindo a raiz do repositório
(`python3 -m http.server`), a página mostra a identidade aprovada; os dados aparecem
como “pré-visualização” porque ali não existe o aplicativo Windows por trás.

## Evidências da última execução aprovada

Todas as etapas ficaram verdes no fluxo `WAS A SENDER - interface aprovada`
(artefato `WAS-A-SENDER-INTERFACE`):

- `windows/reference/testes-ui.txt` — resultado dos testes de ponte, tema e página.
- `windows/reference/app/inspection.json` — árvore real de controles, abas e campos.
- `windows/reference/app/app-shots/` — aplicativo real em execução
  (`00-janela-principal`, `secao-01` Envio Chat, `secao-02` Envio Grupos,
  `secao-03` Ferramentas com a nova tela).
- `windows/reference/app/dashboard-ie11/` — a página real no motor legado:
  `topo` (Ferramentas), `configuracoes` e `suporte`.
- `windows/reference/app/helpdocs/Dashboard.html` — página final já com a interface.

## Escopo desta etapa

- **Web (Ferramentas, Configurações, Suporte, Contas/Navegador, modais, log):**
  fidelidade total ao index.html, com ações reais pela ponte.
- **Windows nativo (Envio Chat, Envio Grupos, janelas de ferramentas e diálogos):**
  a identidade (paleta, cartões arredondados, grades escuras, botões verdes e tema
  escuro do MaterialSkin) é aplicada a todas as janelas abertas pelo aplicativo;
  o desenho interno dessas telas continua sendo o original, porque os controles,
  os grids e o fluxo de envio são os reais e não foram recriados.
