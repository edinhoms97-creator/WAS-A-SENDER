$ErrorActionPreference = 'Stop'
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$source = Join-Path $env:RUNNER_TEMP 'ToolsDashboardTest.cs'
$exe = Join-Path $app 'ToolsDashboardTest.exe'
@'
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Windows.Forms;
public static class ToolsDashboardTest {
  [STAThread] public static int Main() {
    using (var form = new Form { ClientSize = new Size(1280, 900) })
    using (var browser = new WebBrowser { Dock = DockStyle.Fill, ScriptErrorsSuppressed = true }) {
      form.Controls.Add(browser); form.Show();
      browser.Navigate(new Uri(Path.Combine(Application.StartupPath, "HelpDocs", "Dashboard.html")));
      var timer = Stopwatch.StartNew();
      while (browser.ReadyState != WebBrowserReadyState.Complete && timer.ElapsedMilliseconds < 30000) {
        Application.DoEvents(); System.Threading.Thread.Sleep(50);
      }
      if (browser.Document == null || browser.ReadyState != WebBrowserReadyState.Complete) { Console.WriteLine("Dashboard não carregou."); return 1; }
      // Allow the browser to complete its final layout after the navigation event.
      var settle = Stopwatch.StartNew();
      while (settle.ElapsedMilliseconds < 1200) { Application.DoEvents(); System.Threading.Thread.Sleep(25); }
      var cards = new List<HtmlElement>(); var ids = new HashSet<string>();
      foreach (HtmlElement e in browser.Document.GetElementsByTagName("div"))
        if (e.GetAttribute("className") == "card") cards.Add(e);
      foreach (HtmlElement e in browser.Document.GetElementsByTagName("button")) {
        var id = e.GetAttribute("data-id"); if (!String.IsNullOrEmpty(id)) ids.Add(id);
      }
      Console.WriteLine("Cards: " + cards.Count + "; ações distintas: " + ids.Count);
      try {
        var mode = browser.Document.InvokeScript("eval", new object[] { "(function(){var e=document.getElementById('Box_GetGroupMembers'); var s=window.getComputedStyle ? window.getComputedStyle(e,null) : e.currentStyle; var p=e.parentNode; return 'mode='+document.documentMode+' width='+s.width+' max='+s.maxWidth+' flex='+s.msFlex+' basis='+s.msFlexPreferredSize+' parent='+p.clientWidth+' body='+document.body.clientWidth;})()" });
        Console.WriteLine("CSS " + mode);
      } catch (Exception ex) { Console.WriteLine("CSS debug " + ex.Message); }
      if (cards.Count != 20 || ids.Count != 20) return 2;
      // Validate actual IE WebBrowser layout, rather than inferring it from CSS.
      var firstRow = new List<int>(); var positions = new List<string>(); int top = -1;
      foreach (HtmlElement card in cards) {
        int x = 0, y = 0; HtmlElement element = card;
        while (element != null) { x += element.OffsetRectangle.X; y += element.OffsetRectangle.Y; element = element.OffsetParent; }
        positions.Add(card.Parent.Id + ":" + x + "," + y + "," + card.Parent.OffsetRectangle.Width);
        if (top < 0) top = y;
        if (Math.Abs(y - top) <= 3) firstRow.Add(x);
      }
      Console.WriteLine("Posições: " + String.Join(" | ", positions));
      firstRow.Sort();
      Console.WriteLine("Cards na primeira linha: " + firstRow.Count + "; posições: " + String.Join(",", firstRow));
      if (firstRow.Count != 5) return 3;
      for (int i = 1; i < firstRow.Count; i++) if (firstRow[i] <= firstRow[i-1] + 10) return 4;
      return 0;
    }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8
$out = & $csc /nologo /target:exe /out:$exe /reference:System.Windows.Forms.dll /reference:System.Drawing.dll $source 2>&1
if ($LASTEXITCODE -ne 0) { $out | ForEach-Object { Write-Host "::error::$_" }; throw 'Falha ao compilar teste do dashboard.' }
try {
  $report = & $exe 2>&1; $code = $LASTEXITCODE
  $report | ForEach-Object { Write-Host ("::notice title=Dashboard::$_") }
  if ($code -ne 0) { Write-Host "::error title=Dashboard::Teste falhou com código $code."; throw "Teste do dashboard falhou: $code." }
}
finally { Remove-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue }
Write-Host '::notice title=Ferramentas::Dashboard carregou com 20 ações e cinco cards na primeira linha; ações reais ainda exigem teste funcional.'
