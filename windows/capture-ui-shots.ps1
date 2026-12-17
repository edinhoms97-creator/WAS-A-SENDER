$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Capturas UI::' + $_.Exception.Message); throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$outDir = Join-Path $env:GITHUB_WORKSPACE 'windows/_shots'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
Get-ChildItem -LiteralPath $outDir -Filter '*.png' -ErrorAction SilentlyContinue | Remove-Item -Force

# Garante config de idioma limpa para testar o padrão Português automático
$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
Get-ChildItem -Path $settingsDir -Filter '*GeneralSettings*' -Recurse -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue

$src = Join-Path $env:RUNNER_TEMP 'CaptureUiShots.cs'
$exe = Join-Path $app 'CaptureUiShots.exe'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$visualDll = Join-Path $app 'WasVisual.dll'

@'
using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;
using WasVisual;

public static class CaptureUiShots {
  [DllImport("user32.dll")]
  private static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
  private const uint PW_RENDERFULLCONTENT = 0x00000002;

  private static void Pump(int ms) {
    var sw = Stopwatch.StartNew();
    while (sw.ElapsedMilliseconds < ms) {
      Application.DoEvents();
      Thread.Sleep(20);
    }
  }

  private static void SaveShot(Form f, string path) {
    f.Refresh();
    Pump(350);
    int w = Math.Max(100, f.Width);
    int h = Math.Max(100, f.Height);
    using (var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb)) {
      using (var g = Graphics.FromImage(bmp)) {
        IntPtr hdc = g.GetHdc();
        bool ok = PrintWindow(f.Handle, hdc, PW_RENDERFULLCONTENT);
        g.ReleaseHdc(hdc);
        if (!ok) {
          f.DrawToBitmap(bmp, new Rectangle(0, 0, w, h));
        }
      }
      bmp.Save(path, ImageFormat.Png);
    }
    Console.WriteLine("SHOT " + Path.GetFileName(path) + " " + w + "x" + h + " title=" + f.Text);
  }

  private static object GetField(object obj, string name) {
    var f = obj.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
    return f != null ? f.GetValue(obj) : null;
  }

  [STAThread]
  public static int Main(string[] args) {
    string outDir = args[0];
    Application.EnableVisualStyles();
    Application.SetCompatibleTextRenderingDefault(false);
    DarkGreenTheme.Bootstrap();

    var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
    var strings = asm.GetType("WASender.Strings");
    if (strings != null) {
      var sf = strings.GetField("selectedLanguage", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
      Console.WriteLine("DEFAULT_LANG=" + (sf != null ? sf.GetValue(null) : "null"));
    }

    var mainType = asm.GetType("WASender.WaSenderForm");
    Form main = null;
    foreach (var ci in mainType.GetConstructors()) {
      var ps = ci.GetParameters();
      if (ps.Length == 0) { main = (Form)ci.Invoke(new object[0]); break; }
      if (ps.Length == 1 && ps[0].ParameterType == typeof(string)) { main = (Form)ci.Invoke(new object[] { "" }); break; }
    }
    if (main == null) {
      var ci = mainType.GetConstructors()[0];
      var ps = ci.GetParameters();
      var a = new object[ps.Length];
      for (int i = 0; i < ps.Length; i++) a[i] = ps[i].ParameterType == typeof(string) ? "" : (ps[i].ParameterType.IsValueType ? Activator.CreateInstance(ps[i].ParameterType) : null);
      main = (Form)ci.Invoke(a);
    }
    main.StartPosition = FormStartPosition.Manual;
    main.Location = new Point(0, 0);
    main.Show();
    Pump(1800);
    main.Size = new Size(1366, 800);
    main.Location = new Point(0, 0);
    Pump(900);

    // 01 Envio Individual
    SaveShot(main, Path.Combine(outDir, "01-envio-individual.png"));

    // 02 Envio em Grupos
    var tabMain = GetField(main, "tabMain") as TabControl;
    if (tabMain != null && tabMain.TabCount >= 2) {
      tabMain.SelectedIndex = 1;
      Pump(700);
      SaveShot(main, Path.Combine(outDir, "02-envio-grupos.png"));
    }

    // 03 Ferramentas Uteis (aguarda webBrowser11 + Task.Delay 1000ms)
    if (tabMain != null && tabMain.TabCount >= 3) {
      tabMain.SelectedIndex = 2;
      Pump(3200);
      SaveShot(main, Path.Combine(outDir, "03-ferramentas.png"));
    }

    // 04 Suporte & .wasmsg (clica no ultimo SidebarNavButton)
    foreach (Control c in main.Controls) {
      if (c.Dock == DockStyle.Left) {
        foreach (Control nb in c.Controls) {
          if (nb.Text != null && nb.Text.Contains(".wasmsg")) {
            var m = nb.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
            if (m != null) m.Invoke(nb, new object[] { EventArgs.Empty });
            break;
          }
        }
      }
    }
    Pump(600);
    SaveShot(main, Path.Combine(outDir, "04-suporte-wasmsg.png"));

    // 05 Responsivo 1080x700 em Envio Individual
    if (tabMain != null) tabMain.SelectedIndex = 0;
    foreach (Control c in main.Controls) {
      if (c.Dock == DockStyle.Left) {
        foreach (Control nb in c.Controls) {
          if (nb.Text == "Envio Individual") {
            var m = nb.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
            if (m != null) m.Invoke(nb, new object[] { EventArgs.Empty });
            break;
          }
        }
      }
    }
    main.Size = new Size(1080, 700);
    Pump(600);
    SaveShot(main, Path.Combine(outDir, "05-individual-1080.png"));

    // Telas internas representativas
    CaptureTool(asm, "WASender.GetGroupMember", new object[] { main }, outDir, "06-tool-membros.png");
    CaptureTool(asm, "WASender.NumberFilter", new object[] { main }, outDir, "07-tool-filtro.png");
    CaptureTool(asm, "WaAutoReplyBot.WaAutoReplyForm", new object[] { main, false }, outDir, "08-tool-bot.png");
    CaptureTool(asm, "WASender.AllSchedules", new object[] { main }, outDir, "09-tool-agendamentos.png");
    CaptureTool(asm, "WASender.ManageAccounts", new object[0], outDir, "10-tool-contas.png");
    CaptureTool(asm, "WASender.GeneralSettings", new object[0], outDir, "11-tool-config.png");
    CaptureTool(asm, "WASender.Warmer", new object[] { main, false }, outDir, "12-tool-aquecedor.png");
    CaptureTool(asm, "WASender.GroupsJoiner", new object[] { main, null }, outDir, "13-tool-grupos-joiner.png");

    try { main.Close(); } catch { }
    return 0;
  }

  private static void CaptureTool(Assembly asm, string typeName, object[] ctorArgs, string outDir, string file) {
    try {
      var t = asm.GetType(typeName, false);
      if (t == null) { Console.WriteLine("SKIP missing " + typeName); return; }
      Form f = null;
      try {
        f = (Form)Activator.CreateInstance(t, ctorArgs);
      } catch {
        var ctors = t.GetConstructors();
        if (ctors.Length > 0) {
          var ps = ctors[0].GetParameters();
          var a = new object[ps.Length];
          for (int i = 0; i < ps.Length; i++) {
            a[i] = i < ctorArgs.Length ? ctorArgs[i] : (ps[i].ParameterType.IsValueType ? Activator.CreateInstance(ps[i].ParameterType) : null);
          }
          f = (Form)ctors[0].Invoke(a);
        }
      }
      if (f == null) return;
      f.StartPosition = FormStartPosition.Manual;
      f.Location = new Point(20, 20);
      f.Show();
      DarkGreenTheme.Apply(f);
      Pump(900);
      SaveShot(f, Path.Combine(outDir, file));
      f.Dispose();
    } catch (Exception ex) {
      Console.WriteLine("ERR " + typeName + ": " + ex.Message);
    }
  }
}
'@ | Set-Content -LiteralPath $src -Encoding utf8

$compiled = & $csc /nologo /utf8output /target:exe /out:$exe `
  /reference:System.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll /reference:$visualDll $src 2>&1
if ($LASTEXITCODE -ne 0) {
  $compiled | ForEach-Object { Write-Host ("::error title=Compilação Shots::$_") }
  throw 'Falha ao compilar CaptureUiShots.'
}
try {
  Push-Location $app
  try {
    $lines = & $exe $outDir 2>&1
    $lines | ForEach-Object { Write-Host ("::notice title=Shot::$_") }
  } finally { Pop-Location }
} finally {
  Remove-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue
}
