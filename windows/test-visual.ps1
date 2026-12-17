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
namespace AppBrowser { public class DerivedBrowser : CefSharp.FakeBrowser {} }
namespace Microsoft.Web.WebView2.WinForms { public class WebView2 : Panel {} }
namespace WASender { public class Browser : Form {} public class WaSenderBrowser : Form {} }
namespace Custom { public class BrowserSubclass : WASender.Browser {} }
public static class WasVisualTest {
  [STAThread] public static int Main() {
    Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
    Application.ThreadException += delegate(object s, System.Threading.ThreadExceptionEventArgs e) {
      Console.WriteLine("THREAD_EX: " + e.Exception); Console.Out.Flush();
    };
    AppDomain.CurrentDomain.UnhandledException += delegate(object s, UnhandledExceptionEventArgs e) {
      Console.WriteLine("UNHANDLED_EX: " + e.ExceptionObject); Console.Out.Flush();
    };
    AppDomain.CurrentDomain.FirstChanceException += delegate(object s, System.Runtime.ExceptionServices.FirstChanceExceptionEventArgs e) {
      Console.WriteLine("FIRST_CHANCE: " + e.Exception.GetType().FullName + ": " + e.Exception.Message); Console.Out.Flush();
    };
    try { return Run(); }
    catch (Exception ex) { Console.WriteLine(ex.ToString()); return 99; }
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
      if (form.BackColor.ToArgb() != ColorTranslator.FromHtml("#050505").ToArgb()) return 1;
      if (text.Text != "conteúdo preservado" || grid.Rows[0].Cells[0].Value.ToString() != "123") return 2;
      if (browser.BackColor != Color.Magenta || browserChild.ForeColor != Color.Blue || webview.BackColor != Color.Magenta) return 3;
      if (btnSave.Text != "SALVAR" || btnOpen.Text != "ABRIR") return 7;
      if (btnClose.Text != "Fechar") return 8;
      if (btnSave.BackColor.ToArgb() != ColorTranslator.FromHtml("#c8caca").ToArgb()) return 9;
      if (btnSave.ForeColor.ToArgb() != ColorTranslator.FromHtml("#0d0d0d").ToArgb()) return 10;
      using (var browserWindow = new Custom.BrowserSubclass { BackColor = Color.Magenta }) {
        var child = new Label { ForeColor = Color.Blue }; browserWindow.Controls.Add(child);
        DarkGreenTheme.Apply(browserWindow);
        if (browserWindow.BackColor != Color.Magenta || child.ForeColor != Color.Blue) return 6;
      }
      form.Show(); Application.DoEvents();
      button.PerformClick(); if (!clicked) return 4;
      var newLabel = new Label(); form.Controls.Add(newLabel);
      if (newLabel.ForeColor.ToArgb() != ColorTranslator.FromHtml("#f3f4f4").ToArgb()) return 5;
    }

    // Valida a tela de ativação (WasLicensing.LicenseGate) estilizada com QR Code preservando filhos diretos
    using (var actForm = new Form { Text = "Ativar WAS A SENDER", ClientSize = new Size(460, 150) }) {
      var actLabel = new Label { Text = "Digite sua chave de acesso:" };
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
      if (actForm.BackColor.ToArgb() != ColorTranslator.FromHtml("#050505").ToArgb()) return 12;
      if (!actForm.Controls.Contains(actInput) || !actForm.Controls.Contains(actOk) || !actForm.Controls.Contains(actCancel)) return 13;
      if (actOk.Text != "Ativar" || actCancel.Text != "Cancelar") return 14;
      if (actInput.Text != "WAS1-TESTE") return 15;
      int qrCount = 0;
      foreach (Control c in actForm.Controls) {
        if (c.Name == "wasActivationQrCode") qrCount++;
      }
      if (qrCount != 1) return 16;
      Console.WriteLine("STEP_BEFORE_SHOW"); Console.Out.Flush();
      actForm.Show();
      Console.WriteLine("STEP_AFTER_SHOW"); Console.Out.Flush();
      Application.DoEvents();
      Console.WriteLine("STEP_AFTER_DOEVENTS"); Console.Out.Flush();
      actOk.PerformClick();
      if (!actClicked) return 17;
      Console.WriteLine("STEP_OK"); Console.Out.Flush();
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
Write-Host '::notice title=Tema::Paleta preto/cinza escuro/cinza claro, contraste, dados, SALVAR/ABRIR, tradução PT-BR e exclusão do navegador verificados.'
