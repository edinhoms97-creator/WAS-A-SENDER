$ErrorActionPreference = 'Stop'
# Every message is also stored so the result can be reviewed after the run.
$script:Lines = New-Object System.Collections.Generic.List[string]
$logFile = if ($env:GITHUB_WORKSPACE) { Join-Path $env:GITHUB_WORKSPACE 'windows/reference/testes-ui.txt' } else { Join-Path $env:TEMP 'testes-ui.txt' }
function Note([object]$text) {
  $script:Lines.Add([string]$text)
  Write-Host ([string]$text)
}
function Save-Log { try { New-Item -ItemType Directory -Path (Split-Path -Parent $logFile) -Force | Out-Null; Set-Content -LiteralPath $logFile -Value $script:Lines -Encoding utf8 } catch { } }
trap { Note ('::error title=Teste da interface::' + $_.Exception.Message); Save-Log; throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$dll = Join-Path $app 'WasVisual.dll'
if (!(Test-Path -LiteralPath $dll)) { throw 'WasVisual.dll não foi gerado.' }

# ---------------------------------------------------------------- ponte + tema
$bridgeTest = Join-Path $env:RUNNER_TEMP 'WasUiBridgeTest.cs'
$bridgeExe = Join-Path $app 'WasUiBridgeTest.exe'
@'
using System;
using System.Drawing;
using System.IO;
using System.Windows.Forms;
using WasVisual;
namespace CefSharp { public class FakeBrowser : Panel { } }
public static class WasUiBridgeTest {
  static int Fail(string message) { Console.WriteLine("::error title=Ponte::" + message); return 1; }
  [STAThread] public static int Main(string[] args) {
    string folder = args[0];
    Directory.CreateDirectory(folder);
    var bridge = new WasUiBridge(null, folder);
    string status = bridge.Invoke("status", "");
    if (status.IndexOf("\"ok\":true") < 0) return Fail("status sem ok");
    if (status.IndexOf("\"version\"") < 0) return Fail("status sem versão");
    if (status.IndexOf("\"license\"") < 0) return Fail("status sem licença");
    if (status.IndexOf("\"dataFolder\"") < 0) return Fail("status sem pasta de dados");
    string settings = "{\"folder\":\"C:\\\\Temp\\\\was\",\"includeSettingsInLog\":true}";
    if (bridge.Invoke("settings.save", settings).IndexOf("\"ok\":true") < 0) return Fail("não salvou configurações");
    string file = Path.Combine(folder, "ui-settings.json");
    if (!File.Exists(file)) return Fail("arquivo de configurações ausente");
    if (File.ReadAllText(file).IndexOf("C:\\\\Temp\\\\was") < 0) return Fail("conteúdo das configurações não confere");
    string loaded = bridge.Invoke("settings.load", "");
    if (loaded.IndexOf("\"ok\":true") < 0 || loaded.IndexOf("folder") < 0) return Fail("não carregou configurações");
    string log = Path.Combine(folder, "log.txt");
    bridge.ExportLogTo(log);
    string content = File.ReadAllText(log);
    if (content.IndexOf("WAS A SENDER - Log de diagnostico") < 0) return Fail("log sem cabeçalho");
    if (content.IndexOf("Licenca:") < 0) return Fail("log sem estado da licença");
    if (content.IndexOf("Janelas abertas:") < 0) return Fail("log sem janelas");
    if (content.IndexOf("Configuracoes do aplicativo:") < 0) return Fail("log sem configurações");
    if (bridge.Invoke("open.url", "javascript:alert(1)").IndexOf("\"ok\":false") < 0) return Fail("aceitou endereço inválido");
    if (bridge.Invoke("cache.clear", "").IndexOf("\"ok\":true") < 0) return Fail("não limpou o cache");
    if (bridge.Invoke("clipboard.copy", "5511977888609").IndexOf("\"ok\":true") < 0) return Fail("não copiou para a área de transferência");
    try { if (Clipboard.GetText() != "5511977888609") return Fail("área de transferência com conteúdo diferente"); } catch { }
    if (bridge.Invoke("comando.inexistente", "").IndexOf("\"ok\":false") < 0) return Fail("aceitou comando desconhecido");
    // tema
    using (var form = new Form()) {
      var text = new TextBox { Text = "conteúdo preservado" };
      var grid = new DataGridView { AllowUserToAddRows = false };
      grid.Columns.Add("numero", "Número"); grid.Rows.Add("123");
      var button = new Button { Text = "Ação" }; bool clicked = false; button.Click += delegate { clicked = true; };
      var panel = new Panel();
      var browser = new CefSharp.FakeBrowser { BackColor = Color.Magenta };
      var child = new Label { ForeColor = Color.Blue }; browser.Controls.Add(child);
      form.Controls.AddRange(new Control[] { text, grid, button, panel, browser });
      DarkGreenTheme.Attach(form); DarkGreenTheme.Apply(form);
      if (form.BackColor.ToArgb() != ColorTranslator.FromHtml("#0C1210").ToArgb()) return Fail("fundo da janela fora da paleta");
      if (panel.BackColor.ToArgb() != ColorTranslator.FromHtml("#151F1B").ToArgb()) return Fail("cartão fora da paleta");
      if (panel.Region == null) return Fail("cartão sem cantos arredondados");
      if (button.BackColor.ToArgb() != ColorTranslator.FromHtml("#1C5F45").ToArgb()) return Fail("botão fora da paleta");
      if (grid.ColumnHeadersDefaultCellStyle.BackColor.ToArgb() != ColorTranslator.FromHtml("#151D19").ToArgb()) return Fail("cabeçalho da grade fora da paleta");
      if (grid.DefaultCellStyle.BackColor.ToArgb() != ColorTranslator.FromHtml("#0E1411").ToArgb()) return Fail("célula da grade fora da paleta");
      if (text.Text != "conteúdo preservado" || grid.Rows[0].Cells[0].Value.ToString() != "123") return Fail("dados alterados pelo tema");
      if (browser.BackColor != Color.Magenta || child.ForeColor != Color.Blue) return Fail("navegador alterado pelo tema");
      form.Show(); Application.DoEvents(); button.PerformClick();
      if (!clicked) return Fail("ação do botão perdida");
      var newLabel = new Label(); form.Controls.Add(newLabel);
      if (newLabel.ForeColor.ToArgb() != ColorTranslator.FromHtml("#E8EEEB").ToArgb()) return Fail("controle novo sem paleta");
    }
    Console.WriteLine("::notice title=Ponte::comandos reais, log e tema aprovados");
    return 0;
  }
}
'@ | Set-Content -LiteralPath $bridgeTest -Encoding utf8
$compiled = & $csc /nologo /target:exe /out:$bridgeExe /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:$dll $bridgeTest 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação da ponte::$_") }; throw 'Falha ao compilar o teste da ponte.' }
try {
  Push-Location $app
  try { & $bridgeExe (Join-Path $env:RUNNER_TEMP 'was-ui-test') 2>&1 | ForEach-Object { Note $_ }; $code = $LASTEXITCODE } finally { Pop-Location }
  if ($code -ne 0) { throw "Teste da ponte falhou com código $code." }
} finally { Remove-Item -LiteralPath $bridgeExe -Force -ErrorAction SilentlyContinue; Save-Log }

# ---------------------------------------------------------------- página real
$pageTest = Join-Path $env:RUNNER_TEMP 'WasUiPageTest.cs'
$pageExe = Join-Path $app 'WasUiPageTest.exe'
@'
using System;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;
public static class WasUiPageTest {
  static int code;
  static void Check(bool condition, int failure, string message) { if (!condition && code == 0) { code = failure; Console.WriteLine("::error title=Página::" + message); } }
  static void Pump(int ms) { var w = Stopwatch.StartNew(); while (w.ElapsedMilliseconds < ms) { Application.DoEvents(); Thread.Sleep(20); } }
  static string Eval(WebBrowser browser, string script) {
    try { object value = browser.Document.InvokeScript("eval", new object[] { script }); return value == null ? "" : Convert.ToString(value); }
    catch (Exception error) { return "ERRO:" + error.Message; }
  }
  [STAThread] public static int Main(string[] args) {
    string page = args[0];
    try {
      using (var key = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_BROWSER_EMULATION"))
        key.SetValue(Path.GetFileName(Application.ExecutablePath), 11001, RegistryValueKind.DWord);
    } catch { }
    using (var form = new Form { ClientSize = new System.Drawing.Size(1280, 900) })
    using (var browser = new WebBrowser { Dock = DockStyle.Fill, ScriptErrorsSuppressed = true }) {
      form.Controls.Add(browser); form.Show();
      browser.Navigate(new Uri(page));
      var watch = Stopwatch.StartNew();
      while (browser.ReadyState != WebBrowserReadyState.Complete && watch.ElapsedMilliseconds < 30000) Pump(50);
      if (browser.Document == null) { Console.WriteLine("::error title=Página::dashboard não carregou"); return 1; }
      Pump(4000);
      string ready = Eval(browser, "String(window.__wasUiReady)");
      Check(ready == "true", 2, "camada de interface não inicializou (" + ready + ")");
      string errors = Eval(browser, "(window.__wasUiErrors||[]).join(' | ')");
      Check(errors == "", 3, "erros na interface: " + errors);
      Check(Eval(browser, "String(document.getElementById('wasRoot') != null)") == "true", 4, "contêiner da interface ausente");
      Check(Eval(browser, "document.querySelectorAll('.card').length") == "20", 5, "quantidade de cards diferente de 20");
      Check(Eval(browser, "document.querySelectorAll('.card button[data-id]').length") == "20", 6, "ações originais ausentes em algum card");
      string[] actions = {
        "GrabGroupMembers","ContactListGrabber","GrabActiveGroupMembers","GrabChatList","PollReport",
        "GetWhatsAppGroupLinksfromweb","AutoGroupJoiner","BulkAddGroupMembers","GroupFinder","BulkGroupGenerator",
        "WhatsAppAutoreplyBot","WhatsAppNumberFilter","WhatsAppWarmer","WhatsAppWarmerGroup","GoogleContactCSVGenerator",
        "GoogleMagDataExtractor","WebsiteEmailMobileExtractor","SocialMediaExtractor","GroupLinkVerify","Scheduler" };
      string found = Eval(browser, "(function(){var b=document.querySelectorAll('.card button[data-id]'),r=[];for(var i=0;i<b.length;i++)r.push(b[i].getAttribute('data-id'));return r.join(',');})()");
      Check(found == String.Join(",", actions), 7, "ordem das ações diferente: " + found);
      Check(Eval(browser, "document.querySelectorAll('#wasChips .was-chip').length") == "4", 8, "quatro seções não foram criadas");
      string chips = Eval(browser, "(function(){var c=document.querySelectorAll('#wasChips .was-chip'),r=[];for(var i=0;i<c.length;i++)r.push(c[i].textContent.replace(/\\s+/g,' ').replace(/^\\s+|\\s+$/g,''));return r.join('|');})()");
      string headings = Eval(browser, "(function(){var h=document.querySelectorAll('.mainsection h5[id^=\"txt_\"]'),r=[];for(var i=0;i<h.length;i++)r.push(h[i].textContent.replace(/\\s+/g,' ').replace(/^\\s+|\\s+$/g,''));return r.join('|');})()");
      Check(chips == headings && chips.Length > 0, 9, "chips não correspondem às seções reais: " + chips + " vs " + headings);
      string broken = Eval(browser, "(function(){var a=document.querySelectorAll('.card img'),r=[];for(var i=0;i<a.length;i++){if(!a[i].complete||!a[i].naturalWidth)r.push(i+1)}return r.join(',');})()");
      Check(broken == "", 10, "ícones sem renderização: " + broken);
      Check(Eval(browser, "(function(){var a=document.querySelectorAll('.card img'),n=0;for(var i=0;i<a.length;i++){if((a[i].getAttribute('src')||'').indexOf('/was-tools/t')>=0)n++}return String(n);})()") == "20", 11, "ícones da referência não aplicados");
      Check(Eval(browser, "String(document.querySelectorAll('[id]').length == (function(){var a=document.querySelectorAll('[id]'),s={},u=0;for(var i=0;i<a.length;i++){if(s[a[i].id])u++;s[a[i].id]=1}return a.length-u;})())") == "true", 12, "identificadores duplicados na página");
      // zoom
      Eval(browser, "(function(){var b=document.getElementById('wasZoomBar').getElementsByTagName('button');b[1].click();})()");
      Pump(300);
      Check(Eval(browser, "document.querySelector('.mainsection').style.zoom") == "1.1", 13, "zoom não aplicado");
      Check(Eval(browser, "document.getElementById('wasZoomValue').innerHTML") == "110%", 14, "indicador de zoom incorreto");
      Eval(browser, "(function(){var b=document.getElementById('wasZoomBar').getElementsByTagName('button');b[0].click();})()");
      Pump(200);
      // configurações
      Eval(browser, "(function(){document.querySelectorAll('.was-hdr-actions button')[1].click();})()");
      Pump(600);
      Check(Eval(browser, "String(document.getElementById('wasSettingsView').className.indexOf('was-current') >= 0)") == "true", 15, "tela de configurações não abriu");
      Check(Eval(browser, "String(document.getElementById('wasFolder') != null)") == "true", 16, "campo de pasta ausente");
      Check(Eval(browser, "String(document.querySelectorAll('#wasDiagTable tr').length >= 5)") == "true", 17, "diagnóstico vazio");
      // suporte
      Eval(browser, "(function(){document.querySelectorAll('.was-hdr-actions button')[2].click();})()");
      Pump(800);
      string support = Eval(browser, "document.getElementById('wasSupportView').textContent");
      Check(support.IndexOf("5511977888609") >= 0, 18, "número oficial ausente no suporte");
      Check(support.IndexOf("smartmacro77@gmail.com") >= 0, 19, "e-mail oficial ausente no suporte");
      Check(Eval(browser, "(function(){var i=document.querySelector('#wasSupportView .was-qr img');return i&&i.complete&&i.naturalWidth>0?'true':'false';})()") == "true", 20, "QR Code não renderizou");
      Check(Eval(browser, "String(document.getElementById('wasSupportPill').textContent.indexOf('Versao do software') >= 0 || document.getElementById('wasSupportPill').textContent.indexOf('Versão do software') >= 0)") == "true", 21, "diagnóstico do suporte ausente");
      // contas
      Eval(browser, "(function(){document.querySelectorAll('.was-hdr-actions button')[0].click();})()");
      Pump(400);
      Check(Eval(browser, "String(document.getElementById('wasBack').className.indexOf('was-open') >= 0)") == "true", 22, "janela de contas não abriu");
      Eval(browser, "(function(){var b=document.getElementById('wasBack').getElementsByTagName('button');for(var i=0;i<b.length;i++){if(b[i].className.indexOf('was-modal-close')>=0){b[i].click();break}}})()");
      Pump(200);
      Check(Eval(browser, "String(document.getElementById('wasBack').className.indexOf('was-open') < 0)") == "true", 23, "janela de contas não fechou");
      // clique no card dispara a ação real
      string hit = Eval(browser, "(function(){var box=document.getElementById('Box_GroupFinder');var b=box.getElementsByTagName('button')[0];window.__wasHit=0;b.click=function(){window.__wasHit++};box.click();return String(window.__wasHit);})()");
      Check(hit == "1", 24, "clique no card não disparou a ação real: " + hit);
      Check(code == 0, 99, "teste da página falhou");
      return code;
    }
  }
}
'@ | Set-Content -LiteralPath $pageTest -Encoding utf8
$compiled = & $csc /nologo /target:exe /out:$pageExe /reference:System.Windows.Forms.dll /reference:System.Drawing.dll $pageTest 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação da página::$_") }; throw 'Falha ao compilar o teste da página.' }
$dashboard = Join-Path $app 'HelpDocs/Dashboard.html'
Push-Location $app
try { & $pageExe $dashboard 2>&1 | ForEach-Object { Note $_ }; $pageCode = $LASTEXITCODE } finally { Pop-Location; Remove-Item -LiteralPath $pageExe -Force -ErrorAction SilentlyContinue }
if ($pageCode -ne 0) { throw "Teste da página falhou com código $pageCode." }
Note '::notice title=Interface::Ponte, tema, 20 ferramentas reais, seções, zoom, suporte e log verificados.'
Save-Log
