$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Capturas QR::' + $_.Exception.Message); throw }

$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$keygen = Join-Path $env:RUNNER_TEMP 'was-release/GERADOR PRIVADO/Keygen.exe'
$outDir = Join-Path $env:GITHUB_WORKSPACE 'windows/_shots'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
Get-ChildItem -LiteralPath $outDir -ErrorAction SilentlyContinue | Remove-Item -Force -Recurse

$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
$src = Join-Path $env:RUNNER_TEMP 'CaptureQrShots.cs'
$exe = Join-Path $app 'CaptureQrShots.exe'
$cfg = Join-Path $app 'CaptureQrShots.exe.config'
$origCfg = Join-Path $app 'WAS A SENDER.exe.config'
$csc = "$env:WINDIR/Microsoft.NET/Framework/v4.0.30319/csc.exe"
$visualDll = Join-Path $app 'WasVisual.dll'
$licDll = Join-Path $app 'WasLicensing.dll'

# Helper para capturar janela externa pelo título (usado para o WAS A SENDER.exe real)
Add-Type -AssemblyName System.Drawing
Add-Type @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Text;
public static class WinCap {
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr hWnd);
  [DllImport("user32.dll", CharSet = CharSet.Auto)] public static extern int GetWindowText(IntPtr hWnd, StringBuilder lpString, int nMaxCount);
  [DllImport("user32.dll")] public static extern bool EnumWindows(EnumProc lpEnumFunc, IntPtr lParam);
  [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
  public delegate bool EnumProc(IntPtr hWnd, IntPtr lParam);
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
  public static IntPtr FindByPidAndTitle(int targetPid, string exactTitle) {
    IntPtr found = IntPtr.Zero;
    EnumWindows((h, l) => {
      if (!IsWindowVisible(h)) return true;
      uint p; GetWindowThreadProcessId(h, out p);
      if (targetPid > 0 && p != (uint)targetPid) return true;
      var sb = new StringBuilder(256);
      GetWindowText(h, sb, sb.Capacity);
      if (sb.ToString() == exactTitle) { found = h; return false; }
      return true;
    }, IntPtr.Zero);
    return found;
  }
  public static string SaveHwnd(IntPtr h, string path) {
    try { SetForegroundWindow(h); } catch {}
    RECT r;
    if (!GetWindowRect(h, out r)) return "NO_RECT";
    int w = Math.Max(50, r.Right - r.Left);
    int hgt = Math.Max(50, r.Bottom - r.Top);
    using (var bmp = new Bitmap(w, hgt, PixelFormat.Format32bppArgb)) {
      using (var g = Graphics.FromImage(bmp)) {
        IntPtr hdc = g.GetHdc();
        PrintWindow(h, hdc, 2);
        g.ReleaseHdc(hdc);
      }
      bmp.Save(path, ImageFormat.Png);
    }
    return w + "x" + hgt;
  }
}
'@ -ReferencedAssemblies System.Drawing

# 1. Teste real end-to-end: iniciar o executável WAS A SENDER.exe sem license.dat e capturar a tela de ativação
if (Test-Path -LiteralPath $settingsDir) { Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue }
$realExe = Join-Path $app 'WAS A SENDER.exe'
$realProc = Start-Process -FilePath $realExe -WorkingDirectory $app -PassThru
$logLines = New-Object System.Collections.Generic.List[string]
try {
  $foundHwnd = [IntPtr]::Zero
  for ($i = 0; $i -lt 80; $i++) {
    Start-Sleep -Milliseconds 250
    $realProc.Refresh()
    if ($realProc.HasExited) { $logLines.Add("REAL_EXE_EXITED rc=$($realProc.ExitCode)"); break }
    $h = [WinCap]::FindByPidAndTitle($realProc.Id, 'Ativar WAS A SENDER')
    if ($h -ne [IntPtr]::Zero) { $foundHwnd = $h; break }
  }
  if ($foundHwnd -ne [IntPtr]::Zero) {
    Start-Sleep -Milliseconds 800
    $dim = [WinCap]::SaveHwnd($foundHwnd, (Join-Path $outDir 'tela-ativacao-key.png'))
    $logLines.Add("REAL_ACTIVATION_SHOT $dim")
    Write-Host "::notice title=AtivacaoReal::Captura da tela real Ativar WAS A SENDER: $dim"
  } else {
    $logLines.Add("REAL_ACTIVATION_NOT_FOUND")
    Write-Host "::warning title=AtivacaoReal::Janela Ativar WAS A SENDER não encontrada no executável real."
  }
} finally {
  $realProc.Refresh()
  if (-not $realProc.HasExited) { try { Stop-Process -Id $realProc.Id -Force } catch {} }
}

# 2. Captura em processo: Bootstrap -> EnsureActivated (ativa com chave real) -> Suporte & .wasmsg (1440x860 e 1080x700)
if (Test-Path -LiteralPath $settingsDir) { Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue }

@'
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

public static class CaptureQrShots {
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

  private static StreamWriter _log;
  private static void Log(string s) {
    string line = DateTime.Now.ToString("HH:mm:ss.fff") + " " + s;
    Console.WriteLine(line);
    if (_log != null) { try { _log.WriteLine(line); _log.Flush(); } catch { } }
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
    } catch { }
  }
  private static void SaveShot(Form f, string path) {
    try { SetForegroundWindow(f.Handle); } catch { }
    f.Refresh();
    Pump(300);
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

  private static void ClickSidebar(Form main, string contains) {
    foreach (Control c in main.Controls) {
      if (c.Dock == DockStyle.Left) {
        foreach (Control nb in c.Controls) {
          if (nb.Text != null && nb.Text.IndexOf(contains, StringComparison.OrdinalIgnoreCase) >= 0) {
            var m = nb.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
            if (m != null) m.Invoke(nb, new object[] { EventArgs.Empty });
            return;
          }
        }
      }
    }
  }

  [STAThread]
  public static int Main(string[] args) {
    string outDir = args[0];
    string keygenPath = args[1];
    _log = new StreamWriter(Path.Combine(outDir, "capture.log"), true, Encoding.UTF8);
    var watchdog = new System.Threading.Timer(_ => { Log("WATCHDOG"); Environment.Exit(0); }, null, 90000, Timeout.Infinite);
    try {
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      TrySetResolution(1440, 900);

      // Ordem real do WAS A SENDER.exe: Bootstrap ANTES de EnsureActivated
      DarkGreenTheme.Bootstrap();
      Log("BOOT_OK");

      string key;
      var kgAsm = Assembly.Load(File.ReadAllBytes(keygenPath));
      using (var st = kgAsm.GetManifestResourceStream("WasKeygen.Keys"))
      using (var rd = new StreamReader(st)) key = rd.ReadLine();

      bool done = false;
      EventHandler onIdle = null;
      onIdle = delegate {
        if (done) return;
        foreach (Form f in Application.OpenForms) {
          if (f.Text != "Ativar WAS A SENDER" || !f.Visible) continue;
          done = true;
          Application.Idle -= onIdle;
          Pump(400);
          SaveShot(f, Path.Combine(outDir, "tela-ativacao-key-inproc.png"));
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
      Log("ACTIVATED_WITH_BOOTSTRAP=" + activated);

      var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
      var mainType = asm.GetType("WASender.WaSenderForm");
      Form main = (Form)Activator.CreateInstance(mainType, new object[] { new string[0] });
      main.StartPosition = FormStartPosition.Manual;
      main.Location = new Point(0, 0);
      main.Show();
      Pump(1800);
      main.WindowState = FormWindowState.Normal;
      main.Size = new Size(1440, 860);
      main.Location = new Point(0, 0);
      Pump(600);

      ClickSidebar(main, ".wasmsg");
      Pump(700);
      SaveShot(main, Path.Combine(outDir, "tela-suporte-wasmsg.png"));

      main.Size = new Size(1080, 700);
      main.Location = new Point(20, 20);
      Pump(600);
      SaveShot(main, Path.Combine(outDir, "tela-suporte-1080.png"));

      Log("ALL_DONE");
      try { main.Dispose(); } catch { }
      Environment.Exit(0);
    } catch (Exception ex) {
      Log("EX " + ex);
      Environment.Exit(2);
    } finally {
      watchdog.Dispose();
      try { _log.Dispose(); } catch { }
    }
    return 0;
  }
}
'@ | Set-Content -LiteralPath $src -Encoding utf8

[IO.File]::WriteAllLines((Join-Path $outDir 'capture.log'), $logLines, [Text.UTF8Encoding]::new($false))

$compiled = & $csc /nologo /utf8output /platform:x86 /target:exe /out:$exe `
  /reference:System.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll `
  /reference:$visualDll /reference:$licDll $src 2>&1
if ($LASTEXITCODE -ne 0) {
  $compiled | ForEach-Object { Write-Host ("::error title=Compilação QR Shots::$_") }
  throw 'Falha ao compilar CaptureQrShots.'
}

try {
  if (Test-Path -LiteralPath $origCfg) { Copy-Item -LiteralPath $origCfg -Destination $cfg -Force }
  $psi = New-Object System.Diagnostics.ProcessStartInfo
  $psi.FileName = $exe
  $psi.Arguments = "`"$outDir`" `"$keygen`""
  $psi.WorkingDirectory = $app
  $psi.UseShellExecute = $false
  $p = [System.Diagnostics.Process]::Start($psi)
  if (-not $p.WaitForExit(120000)) { try { $p.Kill() } catch {} }
  $pngs = @(Get-ChildItem -LiteralPath $outDir -Filter '*.png' -ErrorAction SilentlyContinue)
  Write-Host "::notice title=CapturasQR::Gerados $($pngs.Count) screenshots."
} finally {
  Remove-Item -LiteralPath $exe,$cfg -Force -ErrorAction SilentlyContinue
  Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue
}
