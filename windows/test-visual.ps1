$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Teste do tema::' + $_.Exception.Message); throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$source = Join-Path $env:RUNNER_TEMP 'WasVisualTest.cs'
$exe = Join-Path $app 'WasVisualTest.exe'
$dll = Join-Path $app 'WasVisual.dll'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
@'
using System;
using System.Drawing;
using System.Reflection;
using System.Windows.Forms;
using WasVisual;
namespace CefSharp { public class FakeBrowser : Panel {} }
namespace CefSharp.WinForms {
  public class ChromiumWebBrowser : Panel {
    public string LastLoadedUrl;
    public void LoadUrl(string url) { LastLoadedUrl = url; }
  }
}
namespace AppBrowser { public class DerivedBrowser : CefSharp.FakeBrowser {} }
namespace Microsoft.Web.WebView2.WinForms { public class WebView2 : Panel {} }
namespace WASender {
  public class Browser : Form {
    public CefSharp.WinForms.ChromiumWebBrowser Chromium;
    public Panel LegacyRenderer;
    public Browser(bool useChromium) {
      if (useChromium) { Chromium = new CefSharp.WinForms.ChromiumWebBrowser(); Controls.Add(Chromium); }
      else { LegacyRenderer = new Panel(); Controls.Add(LegacyRenderer); }
    }
  }
  public class WaSenderBrowser : Form {}
  public class WaSenderForm : Form {
    private Button materialButton35;
    public bool UseChromiumBrowser = true;
    public Browser BrowserWindow;
    public WaSenderForm() {
      materialButton35 = new Button();
      materialButton35.Click += delegate {
        if (BrowserWindow == null || BrowserWindow.IsDisposed) {
          BrowserWindow = new Browser(UseChromiumBrowser);
          BrowserWindow.Show();
        }
      };
    }
  }
}
namespace Custom { public class BrowserSubclass : WASender.Browser { public BrowserSubclass() : base(false) {} } }
public static class WasVisualTest {
  [STAThread] public static int Main() {
    try { return Run(); }
    catch (Exception ex) { Console.WriteLine(ex.ToString()); return 99; }
  }
  private static bool InvokeGroupSearch(Form owner, string url) {
    Type shell = typeof(DarkGreenTheme).Assembly.GetType("WasVisual.WasShellLayout", true);
    MethodInfo route = shell.GetMethod("OpenGroupSearchInAppBrowser", BindingFlags.Static | BindingFlags.NonPublic);
    if (route == null) throw new InvalidOperationException("Roteador do Chromium do app não encontrado.");
    return (bool)route.Invoke(null, new object[] { owner, url });
  }
  private static int Run() {
    using (var form = new Form()) {
      var text = new TextBox { Text = "conteúdo preservado" };
      var grid = new DataGridView { AllowUserToAddRows = false };
      grid.Columns.Add("numero", "Número"); grid.Rows.Add("123");
      var button = new Button { Text = "Ação" }; bool clicked = false;
      button.Click += delegate { clicked = true; };
      var btnSave = new Button { Name = "wasSalvarModelo", Text = "SALVAR" };
      var btnOpen = new Button { Name = "wasAbrirModelo", Text = "ABRIR" };
      var btnClose = new Button { Text = "Close" };
      var browser = new AppBrowser.DerivedBrowser { BackColor = Color.Magenta };
      var webview = new Microsoft.Web.WebView2.WinForms.WebView2 { BackColor = Color.Magenta };
      form.Controls.Add(webview);
      var browserChild = new Label { ForeColor = Color.Blue }; browser.Controls.Add(browserChild);
      form.Controls.AddRange(new Control[] {text, grid, button, btnSave, btnOpen, btnClose, browser});
      DarkGreenTheme.Attach(form);
      DarkGreenTheme.Apply(form);
      if (form.BackColor.ToArgb() != ColorTranslator.FromHtml("#131316").ToArgb()) return 1;
      if (text.Text != "conteúdo preservado" || grid.Rows[0].Cells[0].Value.ToString() != "123") return 2;
      if (browser.BackColor != Color.Magenta || browserChild.ForeColor != Color.Blue || webview.BackColor != Color.Magenta) return 3;
      if (btnSave.Text != "SALVAR" || btnOpen.Text != "ABRIR") return 7;
      if (btnClose.Text != "Fechar") return 8;
      if (btnSave.BackColor.ToArgb() != ColorTranslator.FromHtml("#787881").ToArgb()) return 9;
      if (btnSave.ForeColor.ToArgb() != ColorTranslator.FromHtml("#ffffff").ToArgb()) return 10;
      using (var browserWindow = new Custom.BrowserSubclass { BackColor = Color.Magenta }) {
        var child = new Label { ForeColor = Color.Blue }; browserWindow.Controls.Add(child);
        DarkGreenTheme.Apply(browserWindow);
        if (browserWindow.BackColor != Color.Magenta || child.ForeColor != Color.Blue) return 6;
      }
      form.Show(); Application.DoEvents();
      button.PerformClick(); if (!clicked) return 4;
      var newLabel = new Label(); form.Controls.Add(newLabel);
      if (newLabel.ForeColor.ToArgb() != ColorTranslator.FromHtml("#f4f4f5").ToArgb()) return 5;
    }

    const string searchUrl = "https://www.google.com/search?q=site%3Awww.facebook.com%20Clube%20https%3A%2F%2Fchat.whatsapp.com&num=10&start=0";
    using (var appForm = new WASender.WaSenderForm()) {
      if (!InvokeGroupSearch(appForm, searchUrl) || appForm.BrowserWindow == null) return 19;
      if (appForm.BrowserWindow.Chromium == null || string.IsNullOrEmpty(appForm.BrowserWindow.Chromium.LastLoadedUrl) || !new Uri(appForm.BrowserWindow.Chromium.LastLoadedUrl).Equals(new Uri(searchUrl))) return 20;
      appForm.BrowserWindow.Close();
    }
    using (var legacyOnlyForm = new WASender.WaSenderForm()) {
      legacyOnlyForm.UseChromiumBrowser = false;
      if (InvokeGroupSearch(legacyOnlyForm, searchUrl) || legacyOnlyForm.BrowserWindow == null) return 21;
      if (legacyOnlyForm.BrowserWindow.Chromium != null || legacyOnlyForm.BrowserWindow.LegacyRenderer == null) return 22;
      legacyOnlyForm.BrowserWindow.Close();
    }
    using (var invalidSearchForm = new WASender.WaSenderForm()) {
      if (InvokeGroupSearch(invalidSearchForm, "https://example.com/search?q=site%3Afacebook%20https%3A%2F%2Fchat.whatsapp.com")) return 23;
      if (invalidSearchForm.BrowserWindow != null) return 24;
    }
    Console.WriteLine("PASS: busca pública roteada ao Chromium integrado; sem Chromium ou URL permitida, o app falha fechado sem navegador externo.");

    // Valida a tela de ativação (WasLicensing.LicenseGate) estilizada com QR Code preservando filhos diretos
    using (var actForm = new Form { Text = "Ativar WAS A SENDER", ClientSize = new Size(460, 150) }) {
      string activationPrompt = "Digite sua chave de acesso.\r\nWAS1 funciona offline; chaves online exigem internet.";
      var actLabel = new Label { Text = activationPrompt };
      var actInput = new TextBox { Text = "" };
      var actOk = new Button { Text = "Ativar" };
      var actCancel = new Button { Text = "Cancelar", DialogResult = DialogResult.Cancel };
      bool actClicked = false;
      actOk.Click += delegate { actClicked = true; };
      actForm.Controls.AddRange(new Control[] { actLabel, actInput, actOk, actCancel });
      DarkGreenTheme.Apply(actForm);
      actInput.Text = "WAS1-TESTE";
      DarkGreenTheme.Apply(actForm); // idempotência
      if (actForm.Text != "Ativar WAS A SENDER") return 11;
      if (actForm.BackColor.ToArgb() != ColorTranslator.FromHtml("#131316").ToArgb()) return 12;
      if (!actForm.Controls.Contains(actInput) || !actForm.Controls.Contains(actOk) || !actForm.Controls.Contains(actCancel)) return 13;
      if (actOk.Text != "Ativar" || actCancel.Text != "Cancelar") return 14;
      if (actInput.Text != "WAS1-TESTE") return 15;
      int qrCount = 0;
      foreach (Control c in actForm.Controls) {
        if (c.Name == "wasActivationQrCode") qrCount++;
      }
      if (qrCount != 1) return 16;
      actForm.Show(); Application.DoEvents();
      if (actLabel.Text != "Digite sua chave de acesso:" || actLabel.AccessibleDescription != activationPrompt) return 18;
      actOk.PerformClick();
      if (!actClicked) return 17;
      return 0;
    }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8
$compiled = & $csc /nologo /utf8output /target:exe /out:$exe /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:$dll $source 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação::$_") }; throw 'Falha na compilação do teste visual.' }
try {
  Push-Location $app
  try { $out = & $exe 2>&1; $code = $LASTEXITCODE } finally { Pop-Location }
  $out | ForEach-Object { Write-Host ("::notice title=WasVisualTest::$_") }
  if ($code -ne 0) { throw "Teste visual falhou com código $code." }
} finally { Remove-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue }
Write-Host '::notice title=Tema::Paleta zinc/grafite/prata escovado, dados, SALVAR/ABRIR e roteamento da pesquisa ao Chromium integrado (sem fallback ao IE) verificados.'
