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
      string[][] expected = new string[][] {
        new string[] {"Box_GetGroupMembers", "Box_ContactListGrabber", "Box_GrabActiveGroupMembers", "Box_GrabChatList", "Box_PollReport"},
        new string[] {"Box_GetWhatsAppGroupLinksfromweb", "Box_AutoGroupJoiner", "Box_BulkAddGroupMembers", "Box_GroupFinder", "Box_BulkGroupGenerator"},
        new string[] {"Box_WhatsAppAutoreplyBot", "Box_WhatsAppNumberFilter", "Box_WhatsAppWarmer", "Box_WhatsAppWarmerGroup", "Box_GoogleContactCSVGenerator"},
        new string[] {"Box_GoogleMagDataExtractor", "Box_WebsiteEmailMobileExtractor", "Box_SocialMediaExtractor", "Box_GroupLinkVerify", "Box_Scheduler"}
      };
      string[][] actions = new string[][] {
        new string[] {"GrabGroupMembers", "ContactListGrabber", "GrabActiveGroupMembers", "GrabChatList", "PollReport"},
        new string[] {"GetWhatsAppGroupLinksfromweb", "AutoGroupJoiner", "BulkAddGroupMembers", "GroupFinder", "BulkGroupGenerator"},
        new string[] {"WhatsAppAutoreplyBot", "WhatsAppNumberFilter", "WhatsAppWarmer", "WhatsAppWarmerGroup", "GoogleContactCSVGenerator"},
        new string[] {"GoogleMagDataExtractor", "WebsiteEmailMobileExtractor", "SocialMediaExtractor", "GroupLinkVerify", "Scheduler"}
      };
      var allCards = new List<HtmlElement>();
      foreach (HtmlElement e in browser.Document.GetElementsByTagName("div"))
        if (e.GetAttribute("className") == "card") allCards.Add(e);
      if (allCards.Count != 20) { Console.WriteLine("Cards encontrados: " + allCards.Count); return 2; }
      var brokenImages = browser.Document.InvokeScript("eval", new object[] {
        "(function(){var a=document.querySelectorAll('.mainsection .card img'),bad=[];for(var i=0;i<a.length;i++){if(!a[i].complete || !a[i].naturalWidth)bad.push(i+1)}return bad.join(',')})()"
      });
      if (brokenImages == null || brokenImages.ToString() != "") { Console.WriteLine("Imagens sem renderização: " + brokenImages); return 9; }
      int previousY = -1;
      for (int row = 0; row < expected.Length; row++) {
        int yFirst = -1, previousX = -1; HtmlElement rowParent = null;
        for (int col = 0; col < 5; col++) {
          HtmlElement box = browser.Document.GetElementById(expected[row][col]);
          if (box == null || box != allCards[row * 5 + col].Parent) { Console.WriteLine("Card ausente ou fora de ordem: " + expected[row][col]); return 3; }
          if (rowParent == null) rowParent = box.Parent;
          if (box.Parent != rowParent) { Console.WriteLine("Card fora da seção: " + box.Id); return 4; }
          var images = box.GetElementsByTagName("img");
          if (images.Count != 1 || !images[0].GetAttribute("src").Contains("/was-tools/t" + (row * 5 + col + 1) + ".png")) {
            Console.WriteLine("Ícone da referência não carregado: " + box.Id); return 8;
          }
          int count = 0;
          foreach (HtmlElement button in box.GetElementsByTagName("button")) {
            if (button.GetAttribute("data-id") == actions[row][col]) count++;
          }
          if (count != 1) { Console.WriteLine("Ação original ausente: " + box.Id); return 5; }
          int x = 0, y = 0; HtmlElement element = box;
          while (element != null) { x += element.OffsetRectangle.X; y += element.OffsetRectangle.Y; element = element.OffsetParent; }
          if (yFirst < 0) yFirst = y;
          if (Math.Abs(y - yFirst) > 3 || x <= previousX) { Console.WriteLine("Grade inválida na linha " + (row + 1) + ": " + box.Id + " x=" + x + " y=" + y); return 6; }
          previousX = x;
        }
        if (yFirst <= previousY) { Console.WriteLine("Seções sobrepostas: " + row); return 7; }
        previousY = yFirst;
      }
      var scaleInfo = browser.Document.InvokeScript("eval", new object[] {
        "(function(){var v=document.querySelector('.was-scale-val');return (document.documentElement.style.zoom||'')+'|'+(v?(v.innerText||v.textContent):'')})()"
      });
      if (scaleInfo == null || scaleInfo.ToString() != "0.95|95%") { Console.WriteLine("Escala padrão inesperada: " + scaleInfo); return 10; }
      Console.WriteLine("20 cards, 20 identificadores de ação originais, 4 linhas de 5 cards, escala padrão 95%.");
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
Write-Host '::notice title=Ferramentas::20 cards, identificadores originais e quatro linhas de cinco confirmados; as ações reais exigem teste funcional.'
