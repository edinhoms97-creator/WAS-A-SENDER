using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

// Renders one HelpDocs page in the same legacy WebBrowser engine the application
// uses and saves screen captures (top, middle and bottom of the page).
public static class WasDashboardShot {
    [STAThread]
    public static int Main(string[] args) {
        string html = args[0];
        string outDir = args[1];
        bool emulated = args.Length > 2 && args[2] == "ie11";
        int width = args.Length > 3 ? int.Parse(args[3]) : 1200;
        int height = args.Length > 4 ? int.Parse(args[4]) : 760;
        Directory.CreateDirectory(outDir);
        string status = "modo: " + (emulated ? "IE11" : "padrão");
        try {
            if (emulated) {
                using (var key = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_BROWSER_EMULATION"))
                    key.SetValue(Path.GetFileName(Application.ExecutablePath), 11001, RegistryValueKind.DWord);
                using (var key = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_GPU_RENDERING"))
                    key.SetValue(Path.GetFileName(Application.ExecutablePath), 1, RegistryValueKind.DWord);
            }
            using (var form = new Form { Text = "Dashboard", ClientSize = new Size(width, height), StartPosition = FormStartPosition.Manual, Location = new Point(0, 0), ShowInTaskbar = false })
            using (var browser = new WebBrowser { Dock = DockStyle.Fill, ScriptErrorsSuppressed = false, AllowNavigation = true }) {
                form.Controls.Add(browser);
                form.Show();
                form.Activate();
                browser.Navigate(new Uri(new FileInfo(html).FullName));
                var watch = Stopwatch.StartNew();
                while (browser.ReadyState != WebBrowserReadyState.Complete && watch.ElapsedMilliseconds < 30000) { Application.DoEvents(); Thread.Sleep(40); }
                Pump(2500);
                int scrollHeight = 0, clientHeight = height;
                try {
                    var document = browser.Document;
                    if (document == null) { status += " documento nulo"; }
                    else {
                        scrollHeight = document.Body.ScrollRectangle.Height;
                        clientHeight = document.Body.ClientRectangle.Height;
                        status += " altura=" + scrollHeight + " janela=" + clientHeight;
                        var ready = document.InvokeScript("eval", new object[] { "String(!!window.__wasUiReady)" });
                        status += " interfacePronta=" + ready;
                        var chips = document.InvokeScript("eval", new object[] { "String((document.querySelectorAll('#wasChips .was-chip')||[]).length)" });
                        status += " secoes=" + chips;
                        var errors = document.InvokeScript("eval", new object[] { "String((window.__wasUiErrors||[]).join(' | '))" });
                        status += " errosJS=" + errors;
                    }
                } catch (Exception parse) { status += " metrica: " + parse.Message; }
                Capture(form, Path.Combine(outDir, "topo.png"));
                string[] names = { "meio.png", "fim.png" };
                for (int step = 0; step < 2; step++) {
                    try {
                        object[] offset = { (step + 1) * clientHeight };
                        browser.Document.InvokeScript("eval", new object[] { "(function(y){window.scrollTo(0,y)}(" + offset[0] + "))" });
                    } catch { }
                    Pump(1200);
                    Capture(form, Path.Combine(outDir, names[step]));
                }
                // Also review the new screens of the same page: Configurações and Suporte.
                try {
                    browser.Document.InvokeScript("eval", new object[] { "window.scrollTo(0,0)" });
                    Pump(400);
                    for (int view = 1; view <= 2; view++) {
                        string clicked = Convert.ToString(browser.Document.InvokeScript("eval", new object[] {
                            "(function(){var b=document.querySelectorAll('.was-hdr-actions button');if(b.length>" + view + "){b[" + view + "].click();return 'ok'}return 'sem botao'})()" }));
                        Pump(1600);
                        Capture(form, Path.Combine(outDir, view == 1 ? "configuracoes.png" : "suporte.png"));
                        status += " tela" + view + "=" + clicked;
                    }
                } catch (Exception view) { status += " telas: " + view.Message; }
                File.WriteAllText(Path.Combine(outDir, "render.txt"), status);
                form.Close();
            }
        } catch (Exception error) {
            File.WriteAllText(Path.Combine(outDir, "render.txt"), status + " | falha: " + error);
            return 1;
        }
        Console.WriteLine(status);
        return 0;
    }

    private static void Pump(int milliseconds) {
        var watch = Stopwatch.StartNew();
        while (watch.ElapsedMilliseconds < milliseconds) { Application.DoEvents(); Thread.Sleep(20); }
    }

    private static void Capture(Form form, string path) {
        try {
            using (var bitmap = new Bitmap(form.Width, form.Height)) {
                using (var graphics = Graphics.FromImage(bitmap)) graphics.CopyFromScreen(form.Location, Point.Empty, form.Size);
                bitmap.Save(path, ImageFormat.Png);
            }
        } catch (Exception error) {
            File.AppendAllText(Path.Combine(Path.GetDirectoryName(path), "render.txt"), " captura: " + error.Message);
        }
    }
}
