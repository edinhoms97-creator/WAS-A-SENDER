param(
    [Parameter(Mandatory=$true)][string]$AppDir,
    [Parameter(Mandatory=$true)][string]$KeygenPath,
    [Parameter(Mandatory=$true)][string]$OutDir
)
$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Capturas Grafite v2::' + $_.Exception.Message); throw }

New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
Get-ChildItem -LiteralPath $OutDir -ErrorAction SilentlyContinue | Remove-Item -Force -Recurse

$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
$src = Join-Path $env:RUNNER_TEMP 'CaptureGrafitePrints.cs'
$exe = Join-Path $AppDir 'CaptureGrafitePrints.exe'
$cfg = Join-Path $AppDir 'CaptureGrafitePrints.exe.config'
$origCfg = Join-Path $AppDir 'WAS A SENDER.exe.config'
$csc = "$env:WINDIR/Microsoft.NET/Framework/v4.0.30319/csc.exe"
$visualDll = Join-Path $AppDir 'WasVisual.dll'
$licDll = Join-Path $AppDir 'WasLicensing.dll'

if (Test-Path -LiteralPath $settingsDir) { Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue }

$code = @'
using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using WasLicensing;
using WasVisual;

public static class CaptureGrafitePrints {
  [DllImport("user32.dll")] private static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
  [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
  [DllImport("user32.dll", CharSet = CharSet.Ansi)] private static extern bool EnumDisplaySettings(string d, int i, ref DEVMODE dm);
  [DllImport("user32.dll", CharSet = CharSet.Ansi)] private static extern int ChangeDisplaySettings(ref DEVMODE dm, int f);
  [DllImport("user32.dll")] private static extern bool SetForegroundWindow(IntPtr hWnd);
  [StructLayout(LayoutKind.Sequential)] private struct RECT { public int Left, Top, Right, Bottom; }
  [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Ansi)]
  private struct DEVMODE {
    [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string dmDeviceName;
    public short dmSpecVersion, dmDriverVersion, dmSize, dmDriverExtra;
    public int dmFields, dmPositionX, dmPositionY, dmDisplayOrientation, dmDisplayFixedOutput;
    public short dmColor, dmDuplex, dmYResolution, dmTTOption, dmCollate;
    [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string dmFormName;
    public short dmLogPixels;
    public int dmBitsPerPel, dmPelsWidth, dmPelsHeight, dmDisplayFlags, dmDisplayFrequency;
    public int dmICMMethod, dmICMIntent, dmMediaType, dmDitherType, dmReserved1, dmReserved2, dmPanningWidth, dmPanningHeight;
  }

  private static void Log(string s) {
    Console.WriteLine(DateTime.Now.ToString("HH:mm:ss.fff") + " " + s);
  }
  private static void Pump(int ms) {
    var sw = Stopwatch.StartNew();
    while (sw.ElapsedMilliseconds < ms) { Application.DoEvents(); Thread.Sleep(20); }
  }
  private static void TrySetResolution(int wantW, int wantH) {
    try {
      DEVMODE dm = new DEVMODE();
      dm.dmSize = (short)Marshal.SizeOf(typeof(DEVMODE));
      for (int i = 0; EnumDisplaySettings(null, i, ref dm); i++) {
        if (dm.dmBitsPerPel == 32 && dm.dmPelsWidth == wantW && dm.dmPelsHeight == wantH) {
          int r = ChangeDisplaySettings(ref dm, 0);
          Log("RES " + wantW + "x" + wantH + " rc=" + r);
          return;
        }
      }
      Rectangle wa = Screen.PrimaryScreen.WorkingArea;
      Log("RES_FALLBACK_WA=" + wa.Width + "x" + wa.Height);
    } catch { }
  }
  private static void SaveShot(Form f, string path) {
    try { SetForegroundWindow(f.Handle); } catch { }
    f.Refresh();
    Pump(450);
    RECT r;
    int w = Math.Max(100, f.Width), h = Math.Max(100, f.Height);
    if (GetWindowRect(f.Handle, out r)) { w = Math.Max(w, r.Right - r.Left); h = Math.Max(h, r.Bottom - r.Top); }
    using (var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb)) {
      using (var g = Graphics.FromImage(bmp)) {
        IntPtr hdc = g.GetHdc();
        bool ok = PrintWindow(f.Handle, hdc, 2);
        g.ReleaseHdc(hdc);
        if (!ok) f.DrawToBitmap(bmp, new Rectangle(0, 0, w, h));
      }
      bmp.Save(path, ImageFormat.Png);
    }
    Log("SHOT " + Path.GetFileName(path) + " " + w + "x" + h);
  }
  private static bool ClickSidebar(Control parent, string contains) {
    foreach (Control c in parent.Controls) {
      if (c.GetType().Name == "SidebarNavButton" && c.Text != null &&
          c.Text.IndexOf(contains, StringComparison.OrdinalIgnoreCase) >= 0) {
        var m = c.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
        if (m != null) { m.Invoke(c, new object[] { EventArgs.Empty }); return true; }
      }
      if (c.HasChildren && ClickSidebar(c, contains)) return true;
    }
    return false;
  }

  [STAThread]
  public static int Main(string[] args) {
    string outDir = args[0];
    string keygenPath = args[1];
    var watchdog = new System.Threading.Timer(_ => { Log("WATCHDOG"); Environment.Exit(124); }, null, 110000, Timeout.Infinite);
    try {
      Directory.SetCurrentDirectory(Application.StartupPath);
      Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
      Application.ThreadException += (s, e) => Log("THREAD_EX " + e.Exception.Message);
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      TrySetResolution(1600, 900);

      DarkGreenTheme.Bootstrap();
      string key;
      var kgAsm = Assembly.Load(File.ReadAllBytes(keygenPath));
      using (var st = kgAsm.GetManifestResourceStream("WasKeygen.Keys"))
      using (var rd = new StreamReader(st)) key = rd.ReadLine();

      // 1. Tela de ativacao (campo vazio, antes de inserir a chave)
      bool actDone = false;
      EventHandler onIdle = null;
      onIdle = delegate {
        if (actDone) return;
        foreach (Form f in Application.OpenForms) {
          if (f.Text != "Ativar WAS A SENDER" || !f.Visible) continue;
          actDone = true;
          Application.Idle -= onIdle;
          Pump(450);
          SaveShot(f, Path.Combine(outDir, "01-tela-ativacao.png"));
          TextBox tb = null; Button btn = null;
          foreach (Control c in f.Controls) {
            if (c is TextBox) tb = (TextBox)c;
            if (c is Button && c.Text == "Ativar") btn = (Button)c;
          }
          if (tb != null && btn != null) { tb.Text = key; btn.PerformClick(); }
          break;
        }
      };
      Application.Idle += onIdle;
      bool activated = LicenseGate.EnsureActivated() && LicenseGate.IsActive();
      Log("ACTIVATED=" + activated);
      if (!activated) return 10;

      var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
      var mainType = asm.GetType("WASender.WaSenderForm");
      Form main = (Form)Activator.CreateInstance(mainType, new object[] { new string[0] });
      main.Show();
      Pump(2500);
      var miIdle = typeof(DarkGreenTheme).GetMethod("OnApplicationIdle", BindingFlags.Static | BindingFlags.NonPublic);
      if (miIdle != null) { try { miIdle.Invoke(null, new object[] { null, EventArgs.Empty }); } catch { } }
      Pump(400);
      Log("MAIN_SIZE=" + main.Size.Width + "x" + main.Size.Height + " STATE=" + main.WindowState);

      // 2. Envio de mensagem (Envio Chat)
      SaveShot(main, Path.Combine(outDir, "02-envio-mensagem.png"));

      // 3. Envio para grupos
      if (!ClickSidebar(main, "Grupos")) return 11;
      Pump(1000);
      SaveShot(main, Path.Combine(outDir, "03-envio-grupos.png"));

      // 4. Ferramentas
      if (!ClickSidebar(main, "Ferramentas")) return 12;
      Pump(3500);
      SaveShot(main, Path.Combine(outDir, "04-ferramentas.png"));

      // 5. Suporte
      if (!ClickSidebar(main, "Suporte")) return 13;
      Pump(1000);
      SaveShot(main, Path.Combine(outDir, "05-suporte.png"));

      Log("ALL_5_DONE");
      watchdog.Dispose();
      try { main.Dispose(); } catch { }
      Environment.Exit(0);
      return 0;
    } catch (Exception ex) {
      Log("FATAL " + ex.ToString());
      watchdog.Dispose();
      return 2;
    }
  }
}
'@

Set-Content -LiteralPath $src -Value $code -Encoding utf8
try {
    if (Test-Path -LiteralPath $origCfg) { Copy-Item -LiteralPath $origCfg -Destination $cfg -Force }
    & $csc /nologo /utf8output /platform:x86 /target:exe "/out:$exe" `
        /r:System.dll /r:System.Drawing.dll /r:System.Windows.Forms.dll "/r:$visualDll" "/r:$licDll" $src
    if ($LASTEXITCODE -ne 0) { throw "Falha ao compilar CaptureGrafitePrints.cs (exit=$LASTEXITCODE)" }
    Push-Location -LiteralPath $AppDir
    try {
        & $exe $OutDir $KeygenPath
        $rc = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($rc -ne 0) { throw "CaptureGrafitePrints falhou (exit=$rc)" }
    $pngs = @(Get-ChildItem -LiteralPath $OutDir -Filter '*.png' | Sort-Object Name)
    if ($pngs.Count -ne 5) { throw "Esperados 5 PNGs, encontrados $($pngs.Count)" }
    Write-Host "::notice title=PrintsOK::Gerados 5 PNGs: $(($pngs | ForEach-Object { $_.Name }) -join ', ')"
} finally {
    Remove-Item -LiteralPath $exe, $cfg, $src -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue
}
