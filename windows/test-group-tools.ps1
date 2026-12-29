$ErrorActionPreference = 'Stop'
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$dashboard = Join-Path $app 'HelpDocs/Dashboard.html'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$source = Join-Path $env:RUNNER_TEMP 'GroupToolsDashboardTest.cs'
$exe = Join-Path $app 'GroupToolsDashboardTest.exe'
$skin = ([string]$env:WAS_GROUP_TOOLS_SKIN).Trim().ToLowerInvariant()
if ([string]::IsNullOrWhiteSpace($skin)) { $skin = 'grafite-v2' }
$skinLabel = if ($skin -eq 'cinza-v3') { 'Cinza v3' } else { 'Grafite v2' }
if ($skin -notin @('grafite-v2','cinza-v3')) { throw "Skin de teste não suportada: $skin" }
if (!(Test-Path -LiteralPath $dashboard)) { throw 'Dashboard.html do build não encontrado.' }
$dashboardText = [IO.File]::ReadAllText($dashboard)
foreach ($scriptId in @('was-group-tools-core','was-group-tools-ui')) {
  if ($dashboardText.IndexOf('id="' + $scriptId + '"', [System.StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "Script integrado ausente no Dashboard ${skinLabel}: $scriptId" }
}
if ($dashboardText.IndexOf('data-was-skin="' + $skin + '"', [System.StringComparison]::OrdinalIgnoreCase) -lt 0) { throw "Dashboard sem o marcador da skin $skin." }

@'
using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Windows.Forms;
using Microsoft.Win32;

public static class GroupToolsDashboardTest {
  static object Eval(WebBrowser browser, string script) {
    return browser.Document.InvokeScript("eval", new object[] { script });
  }
  static string EvalText(WebBrowser browser, string script) {
    object result = Eval(browser, script);
    return result == null ? "" : result.ToString();
  }
  static int Fail(string message, int code) {
    Console.WriteLine("FAIL: " + message);
    return code;
  }
  [STAThread] public static int Main() {
    Registry.SetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_BROWSER_EMULATION", "GroupToolsDashboardTest.exe", 11001, RegistryValueKind.DWord);
    string dashboard = Path.Combine(Application.StartupPath, "HelpDocs", "Dashboard.html");
    using (var form = new Form { ClientSize = new Size(1280, 900), ShowInTaskbar = false })
    using (var browser = new WebBrowser { Dock = DockStyle.Fill, ScriptErrorsSuppressed = true, AllowWebBrowserDrop = false }) {
      form.Controls.Add(browser);
      form.Show();
      browser.Navigate(new Uri(dashboard));
      var timer = Stopwatch.StartNew();
      while (timer.ElapsedMilliseconds < 30000) {
        Application.DoEvents();
        if (browser.ReadyState == WebBrowserReadyState.Complete && browser.Document != null) {
          try {
            string mounted = EvalText(browser, "(window.WasGroupTools && document.getElementById('was-group-tools-module'))?'true':'false'");
            if (mounted == "true") break;
          } catch { }
        }
        System.Threading.Thread.Sleep(40);
      }
      if (browser.Document == null || browser.ReadyState != WebBrowserReadyState.Complete) return Fail("Dashboard não carregou.", 1);
      if (EvalText(browser, "(window.WasGroupTools && document.getElementById('was-group-tools-module'))?'true':'false'") != "true") {
        string diagnostic = EvalText(browser, "(function(){var ids=['was-group-tools-core','was-group-tools-ui'],p=[],i;for(i=0;i<ids.length;i++)p.push(ids[i]+'='+!!document.getElementById(ids[i]));return 'ready='+document.readyState+';core='+!!window.WasGroupToolsCore+';api='+!!window.WasGroupTools+';main='+!!document.querySelector('.mainsection')+';root='+!!document.getElementById('was-group-tools-module')+';scripts='+p.join(',')+';error='+(window.__wasGroupToolsError||'')})()");
        return Fail("Módulo de ferramentas não montou no WebBrowser. " + diagnostic, 2);
      }
      string cardCount = EvalText(browser, "document.querySelectorAll('#was-group-tools-module [data-wgt-tab]').length");
      if (cardCount != "5") return Fail("Quantidade de novas ferramentas inesperada: " + cardCount, 3);
      string titles = EvalText(browser, "(function(){var a=document.querySelectorAll('#was-group-tools-module .wgt-tool-title'),r=[];for(var i=0;i<a.length;i++)r.push(a[i].innerText||a[i].textContent);return r.join('|')})()");
      string[] expected = new string[] {
        "Coletor de Links de Grupos", "Validador de Convites", "Filtro por Nicho e DDI",
        "Gerenciador de Fila e Rotação", "Exportador para Disparo"
      };
      foreach (string item in expected) if (titles.IndexOf(item, StringComparison.Ordinal) < 0) return Fail("Título de ferramenta ausente: " + item, 4);
      string expectedSkin = Environment.GetEnvironmentVariable("WAS_GROUP_TOOLS_SKIN") ?? "grafite-v2";
      string skin = EvalText(browser, "document.getElementById('was-group-tools-module').getAttribute('data-skin')");
      if (skin != expectedSkin) return Fail("Skin do módulo inesperada: " + skin + "; esperada " + expectedSkin, 5);
      string expectedBadge = expectedSkin == "cinza-v3" ? "CINZA · DESKTOP v3" : "GRAFITE · DESKTOP v2";
      string badge = EvalText(browser, "document.querySelector('#was-group-tools-module .wgt-version-badge').textContent");
      if (badge != expectedBadge) return Fail("Rótulo da skin inesperado: " + badge + "; esperado " + expectedBadge, 5);
      string cardColor = EvalText(browser, "window.getComputedStyle(document.querySelector('#wgt-card-collector'),null).backgroundColor.replace(/ /g,'')");
      string expectedCardColor = expectedSkin == "cinza-v3" ? "rgb(200,202,202)" : "rgb(39,39,44)";
      if (cardColor != expectedCardColor) return Fail("Card não recebeu a paleta " + expectedSkin + " esperada: " + cardColor, 6);

      HtmlElement validatorTab = browser.Document.GetElementById("wgt-card-validator");
      validatorTab.InvokeMember("click");
      Application.DoEvents();
      string tabState = EvalText(browser, "document.getElementById('wgt-panel-validator').className.indexOf('is-active')>=0?'true':'false'");
      if (tabState != "true") return Fail("A navegação do painel Validador não respondeu ao clique.", 7);
      HtmlElement collectorTab = browser.Document.GetElementById("wgt-card-collector");
      collectorTab.InvokeMember("click");
      Application.DoEvents();

      string functional = EvalText(browser, @"(function(){
        var api=window.WasGroupTools,d=document;
        api.resetForTest();
        var clickAction=function(name){var a=d.querySelectorAll('[data-wgt-action]'),i;for(i=0;i<a.length;i++){if(a[i].getAttribute('data-wgt-action')===name){a[i].click();return true;}}return false;};
        var codeA='AAAAAAAAAAAAAAAAAAAAAA';
        d.getElementById('wgt-search-domain').value='www.facebook.com';
        d.getElementById('wgt-search-keyword').value='fotografia';
        var searchClicked=clickAction('make-search');
        var searchOK=searchClicked&&d.getElementById('wgt-search-link').href.indexOf('google.com/search?q=')>=0;
        d.getElementById('wgt-link-source').value='Google';
        d.getElementById('wgt-link-niche').value='Esportes';
        d.getElementById('wgt-collect-input').value='https://chat.whatsapp.com/'+codeA+'\nhttps://chat.whatsapp.com/'+codeA;
        var collectClicked=clickAction('collect-links');
        var linkState=api.getSnapshot().links;
        var collectorStatus=d.getElementById('wgt-collector-status').textContent;
        d.getElementById('wgt-card-validator').click();
        d.getElementById('wgt-validator-input').value='https://chat.whatsapp.com/'+codeA+'\nformato-ruim';
        var validateClicked=clickAction('validate-input');
        var validationText=d.getElementById('wgt-validation-results').textContent;
        var validationStatus=d.getElementById('wgt-validator-status').textContent;
        d.getElementById('wgt-card-filter').click();
        d.getElementById('wgt-import-format').value='csv';
        var csv='numero;nome;consentimento;nicho;ddi\r\n5511999999999;Ana;sim;Esportes;55\r\n5511888887777;Bia;sim;Esportes;55\r\n5511777776666;Caio;pendente;Esportes;55';
        d.getElementById('wgt-contact-import').value=csv;
        var importClicked=clickAction('import-contact-text');
        d.getElementById('wgt-filter-niche').value='Esportes';
        d.getElementById('wgt-filter-ddi').value='55';
        d.getElementById('wgt-only-consented').checked=true;
        var filterClicked=clickAction('apply-filters');
        var filtered=api.filterContacts({niche:'Esportes',ddi:'55',onlyConsented:true});
        var queueClicked=clickAction('queue-filtered');
        var queueBefore=api.getSnapshot().queue.length;
        d.getElementById('wgt-card-queue').click();
        d.getElementById('wgt-batch-size').value='1';
        var batchOneClicked=clickAction('next-batch');
        var firstBatch=d.getElementById('wgt-batch-output').value;
        var batchTwoClicked=clickAction('next-batch');
        var secondBatch=d.getElementById('wgt-batch-output').value;
        var exportedCsv=api.exportData('csv','queue');
        var exportedTxt=api.exportData('txt','queue');
        var exportedJson=api.exportData('json','queue');
        var completeClicked=clickAction('complete-batch');
        var queueAfter=api.getSnapshot().queue.length;
        var ok=searchOK&&collectClicked&&linkState.length===1&&linkState[0].niche==='Esportes'&&
          collectorStatus.indexOf('1 duplicado(s)')>=0&&collectorStatus.indexOf('não confirmada')>=0&&
          validateClicked&&validationText.indexOf('formato válido')>=0&&validationText.indexOf('formato inválido')>=0&&
          validationStatus.indexOf('Nenhuma consulta externa')>=0&&importClicked&&filterClicked&&filtered.length===2&&
          queueClicked&&queueBefore===2&&batchOneClicked&&batchTwoClicked&&firstBatch==='5511999999999'&&
          secondBatch==='5511888887777'&&firstBatch!==secondBatch&&exportedCsv.count===2&&
          exportedCsv.text.indexOf('numero')>=0&&exportedTxt.count===2&&exportedJson.count===2&&
          exportedJson.text.indexOf('was-backup')>=0&&completeClicked&&queueAfter===1;
        api.resetForTest();
        return JSON.stringify({ok:ok,links:linkState.length,filtered:filtered.length,queueBefore:queueBefore,csv:exportedCsv.count,txt:exportedTxt.count,json:exportedJson.count,queueAfter:queueAfter});
      })()");
      if (functional.IndexOf("\"ok\":true", StringComparison.Ordinal) < 0) return Fail("Fluxo funcional do módulo falhou: " + functional, 8);

      string jsonImport = EvalText(browser, @"(function(){var a=window.WasGroupTools;a.resetForTest();var data={contacts:[{number:'5511666665555',name:'JSON',consent:true}]};var r=a.importContactsText(JSON.stringify(data),'json');var s=a.getSnapshot();var ok=r.added===1&&s.contacts[0].name==='JSON';a.resetForTest();return ok?'ok':'fail'})()");
      if (jsonImport != "ok") return Fail("Importação de contato JSON falhou.", 9);
      Console.WriteLine("PASS: 5 cartões, skin " + expectedSkin + ", navegação, coleta/deduplicação, validação local, filtro DDI/nicho/opt-in, fila circular e exportação CSV/TXT/JSON.");
      return 0;
    }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8

$out = & $csc /nologo /target:exe /out:$exe /reference:System.Windows.Forms.dll /reference:System.Drawing.dll $source 2>&1
if ($LASTEXITCODE -ne 0) {
  $out | ForEach-Object { Write-Host ("::error title=Compilação do teste de ferramentas::$_") }
  throw 'Falha ao compilar o teste funcional das ferramentas de grupos.'
}
try {
  $report = & $exe 2>&1
  $code = $LASTEXITCODE
  $report | ForEach-Object { Write-Host ("::notice title=Ferramentas de grupos::$_") }
  if ($code -ne 0) { throw "Teste funcional das ferramentas falhou: $code." }
} finally {
  Remove-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue
}
Write-Host ("::notice title=Ferramentas de grupos::O módulo $skinLabel passou pelos testes reais do WebBrowser IE11.")
