$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Capturas Skin::' + $_.Exception.Message); throw }

$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$keygen = Join-Path $env:RUNNER_TEMP 'was-release/GERADOR PRIVADO/Keygen.exe'
$outDir = Join-Path $env:GITHUB_WORKSPACE 'windows/_shots'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
Get-ChildItem -LiteralPath $outDir -ErrorAction SilentlyContinue | Remove-Item -Force -Recurse

$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
$src = Join-Path $env:RUNNER_TEMP 'CaptureSkinShots.cs'
$exe = Join-Path $app 'CaptureSkinShots.exe'
$cfg = Join-Path $app 'CaptureSkinShots.exe.config'
$origCfg = Join-Path $app 'WAS A SENDER.exe.config'
$csc = "$env:WINDIR/Microsoft.NET/Framework/v4.0.30319/csc.exe"
$visualDll = Join-Path $app 'WasVisual.dll'
$licDll = Join-Path $app 'WasLicensing.dll'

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

public static class CaptureSkinShots {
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
      Rectangle wa = Screen.PrimaryScreen.WorkingArea;
      Log("RES_FALLBACK_WA=" + wa.Width + "x" + wa.Height);
    } catch { }
  }
  private static void SaveShot(Form f, string path) {
    try { SetForegroundWindow(f.Handle); } catch { }
    f.Refresh();
    Pump(350);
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

  private static bool ClickSidebarRec(Control parent, string exactOrContains) {
    foreach (Control c in parent.Controls) {
      if (c.GetType().Name == "SidebarNavButton" && c.Text != null &&
          c.Text.IndexOf(exactOrContains, StringComparison.OrdinalIgnoreCase) >= 0) {
        var m = c.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
        if (m != null) { m.Invoke(c, new object[] { EventArgs.Empty }); return true; }
      }
      if (c.HasChildren && ClickSidebarRec(c, exactOrContains)) return true;
    }
    return false;
  }

  [STAThread]
  public static int Main(string[] args) {
    string outDir = args[0];
    string keygenPath = args[1];
    _log = new StreamWriter(Path.Combine(outDir, "capture.log"), false, Encoding.UTF8);
    var watchdog = new System.Threading.Timer(_ => { Log("WATCHDOG"); Environment.Exit(0); }, null, 110000, Timeout.Infinite);
    try {
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      TrySetResolution(1600, 900);
      Rectangle wa0 = Screen.PrimaryScreen.WorkingArea;
      Log("WORK_AREA=" + wa0.Width + "x" + wa0.Height);

      DarkGreenTheme.Bootstrap();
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
          Pump(450);
          SaveShot(f, Path.Combine(outDir, "tela-ativacao-key.png"));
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

      var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
      var mainType = asm.GetType("WASender.WaSenderForm");
      Form main = (Form)Activator.CreateInstance(mainType, new object[] { new string[0] });
      main.Show();
      Pump(2200);
      Log("INITIAL_SIZE=" + main.Size.Width + "x" + main.Size.Height + " LOC=" + main.Location.X + "," + main.Location.Y + " STATE=" + main.WindowState);
      SaveShot(main, Path.Combine(outDir, "tela-envio-chat.png"));

      ClickSidebarRec(main, "Grupos");
      Pump(700);
      SaveShot(main, Path.Combine(outDir, "tela-envio-grupos.png"));

      ClickSidebarRec(main, "Ferramentas");
      Pump(2500);
      SaveShot(main, Path.Combine(outDir, "tela-ferramentas.png"));

      ClickSidebarRec(main, "Suporte");
      Pump(700);
      SaveShot(main, Path.Combine(outDir, "tela-suporte-wasmsg.png"));

      // Abre o modal "Licenca & Data" clicando no indicador "30 dias ativado" da topbar, testa data e captura
      Control[] licBtns = main.Controls.Find("wasLicenseTagBtn", true);
      if (licBtns.Length > 0) {
        bool modalHandled = false;
        EventHandler onLicIdle = null;
        onLicIdle = delegate {
          if (modalHandled) return;
          foreach (Form of in Application.OpenForms) {
            if (of != main && of.Visible && of.Text != null && of.Text.IndexOf("WAS A SENDER") >= 0 &&
                string.Equals(of.Tag as string, "was-custom-dialog", StringComparison.Ordinal)) {
              modalHandled = true;
              Application.Idle -= onLicIdle;
              Pump(450);
              SaveShot(of, Path.Combine(outDir, "tela-licenca-data.png"));
              // Testa aplicacao de data manual e persistencia em ui-prefs.json
              TextBox dtBox = null;
              Control applyBtn = null;
              foreach (Control cc in of.Controls) {
                foreach (Control sc in cc.Controls) {
                  foreach (Control tc in sc.Controls) {
                    if (tc is TextBox && ((TextBox)tc).MaxLength == 10) dtBox = (TextBox)tc;
                  }
                  if (sc.Text == "Aplicar data") applyBtn = sc;
                }
              }
              if (dtBox != null && applyBtn != null) {
                dtBox.Text = "25/12/2026";
                var mc = applyBtn.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
                if (mc != null) mc.Invoke(applyBtn, new object[] { EventArgs.Empty });
                Pump(250);
                string prefsPath = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER", "ui-prefs.json");
                string prefsTxt = File.Exists(prefsPath) ? File.ReadAllText(prefsPath).Replace("\r", "").Replace("\n", " ") : "MISSING";
                Log("DATE_PREFS=" + prefsTxt);
                SaveShot(of, Path.Combine(outDir, "tela-licenca-data-atualizada.png"));
              }
              of.Close();
              break;
            }
          }
        };
        Application.Idle += onLicIdle;
        var clickM = licBtns[0].GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
        Log("LIC_TAG_TEXT=" + licBtns[0].Text);
        if (clickM != null) clickM.Invoke(licBtns[0], new object[] { EventArgs.Empty });
        Pump(400);
        SaveShot(main, Path.Combine(outDir, "tela-pos-data.png"));
      }

      // Verifica 1024x680 (mínimo)
      main.Size = new Size(1024, 680);
      main.Location = new Point(20, 20);
      ClickSidebarRec(main, "Envio Chat");
      Pump(600);
      SaveShot(main, Path.Combine(outDir, "tela-envio-chat-1024.png"));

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

$compiled = & $csc /nologo /utf8output /platform:x86 /target:exe /out:$exe `
  /reference:System.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll `
  /reference:$visualDll /reference:$licDll $src 2>&1
if ($LASTEXITCODE -ne 0) {
  $compiled | ForEach-Object { Write-Host ("::error title=Compilacao Skin Shots::$_") }
  throw 'Falha ao compilar CaptureSkinShots.'
}

try {
  if (Test-Path -LiteralPath $origCfg) { Copy-Item -LiteralPath $origCfg -Destination $cfg -Force }
  $psi = New-Object System.Diagnostics.ProcessStartInfo
  $psi.FileName = $exe
  $psi.Arguments = "`"$outDir`" `"$keygen`""
  $psi.WorkingDirectory = $app
  $psi.UseShellExecute = $false
  $proc = [System.Diagnostics.Process]::Start($psi)
  if (-not $proc.WaitForExit(140000)) { try { $proc.Kill() } catch {} }
  if (Test-Path -LiteralPath (Join-Path $outDir 'capture.log')) {
    Get-Content -LiteralPath (Join-Path $outDir 'capture.log') | ForEach-Object { Write-Host "::notice title=SkinShotLog::$_" }
  }
  $pngs = @(Get-ChildItem -LiteralPath $outDir -Filter '*.png' -ErrorAction SilentlyContinue)
  Write-Host "::notice title=CapturasSkin::Gerados $($pngs.Count) screenshots."
} finally {
  Remove-Item -LiteralPath $exe,$cfg -Force -ErrorAction SilentlyContinue
  Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue
}
