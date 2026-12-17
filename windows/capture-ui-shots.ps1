$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Capturas UI::' + $_.Exception.Message); throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$outDir = Join-Path $env:GITHUB_WORKSPACE 'windows/_shots'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
Get-ChildItem -LiteralPath $outDir -ErrorAction SilentlyContinue | Remove-Item -Force

# Garante config de idioma limpa para testar o padrão Português automático
$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
Get-ChildItem -Path $settingsDir -Filter '*GeneralSettings*' -Recurse -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue

$src = Join-Path $env:RUNNER_TEMP 'CaptureUiShots.cs'
$exe = Join-Path $app 'CaptureUiShots.exe'
$cfg = Join-Path $app 'CaptureUiShots.exe.config'
$origCfg = Join-Path $app 'WAS A SENDER.exe.config'
$logFile = Join-Path $outDir 'capture.log'
$csc = "$env:WINDIR/Microsoft.NET/Framework/v4.0.30319/csc.exe"
$visualDll = Join-Path $app 'WasVisual.dll'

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
using WasVisual;

public static class CaptureUiShots {
  [DllImport("user32.dll")]
  private static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
  [DllImport("user32.dll")]
  private static extern IntPtr FindWindow(string lpClassName, string lpWindowName);
  [DllImport("user32.dll")]
  private static extern IntPtr SendMessage(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam);
  [DllImport("user32.dll")]
  private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);
  [DllImport("user32.dll")]
  private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);
  [DllImport("user32.dll", CharSet = CharSet.Auto)]
  private static extern int GetClassName(IntPtr hWnd, StringBuilder lpClassName, int nMaxCount);
  [DllImport("user32.dll", CharSet = CharSet.Auto)]
  private static extern int GetWindowText(IntPtr hWnd, StringBuilder lpString, int nMaxCount);
  [DllImport("user32.dll")]
  private static extern bool IsWindowVisible(IntPtr hWnd);
  [DllImport("user32.dll", CharSet = CharSet.Ansi)]
  private static extern bool EnumDisplaySettings(string lpszDeviceName, int iModeNum, ref DEVMODE lpDevMode);
  [DllImport("user32.dll", CharSet = CharSet.Ansi)]
  private static extern int ChangeDisplaySettings(ref DEVMODE lpDevMode, int dwFlags);
  private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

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

  private static void TrySetResolution(int wantW, int wantH) {
    try {
      DEVMODE dm = new DEVMODE();
      dm.dmSize = (short)Marshal.SizeOf(typeof(DEVMODE));
      int bestW = 0, bestH = 0;
      DEVMODE best = dm;
      for (int i = 0; EnumDisplaySettings(null, i, ref dm); i++) {
        if (dm.dmBitsPerPel == 32 && dm.dmPelsWidth >= bestW && dm.dmPelsWidth <= 1600 && dm.dmPelsHeight <= 1050) {
          if (dm.dmPelsWidth > bestW || (dm.dmPelsWidth == bestW && dm.dmPelsHeight > bestH)) {
            bestW = dm.dmPelsWidth; bestH = dm.dmPelsHeight; best = dm;
          }
          if (dm.dmPelsWidth == wantW && dm.dmPelsHeight == wantH) { best = dm; bestW = wantW; bestH = wantH; break; }
        }
      }
      if (bestW > 1024) {
        int r = ChangeDisplaySettings(ref best, 0);
        Log("RES_CHANGE " + bestW + "x" + bestH + " rc=" + r);
      }
    } catch (Exception ex) { Log("RES_ERR " + ex.Message); }
  }

  private static void DumpTree(Control c, int depth, int maxDepth) {
    if (c == null || depth > maxDepth) return;
    Log(new string(' ', depth * 2) + "TREE " + c.GetType().Name + " name=" + c.Name + " dock=" + c.Dock + " vis=" + c.Visible + " bg=" + c.BackColor + " fg=" + c.ForeColor + " b=" + c.Bounds + " txt=" + (c.Text ?? "").Replace("\r","").Replace("\n"," "));
    foreach (Control ch in c.Controls) DumpTree(ch, depth + 1, maxDepth);
  }

  private const uint PW_RENDERFULLCONTENT = 0x00000002;
  private const uint WM_CLOSE = 0x0010;
  private static StreamWriter _log;
  private static readonly object _logLock = new object();

  private static void Log(string msg) {
    lock (_logLock) {
      string line = DateTime.Now.ToString("HH:mm:ss.fff") + " " + msg;
      Console.WriteLine(line);
      if (_log != null) { try { _log.WriteLine(line); _log.Flush(); } catch { } }
    }
  }

  private static void Pump(int ms) {
    var sw = Stopwatch.StartNew();
    while (sw.ElapsedMilliseconds < ms) {
      Application.DoEvents();
      Thread.Sleep(20);
    }
  }

  private static void CloseOwnDialogs() {
    uint myPid = (uint)Process.GetCurrentProcess().Id;
    EnumWindows((hwnd, lParam) => {
      if (!IsWindowVisible(hwnd)) return true;
      uint pid;
      GetWindowThreadProcessId(hwnd, out pid);
      if (pid != myPid) return true;
      var cls = new StringBuilder(64);
      GetClassName(hwnd, cls, cls.Capacity);
      if (cls.ToString() == "#32770") {
        var txt = new StringBuilder(256);
        GetWindowText(hwnd, txt, txt.Capacity);
        Log("DISMISS_DIALOG title=" + txt);
        SendMessage(hwnd, WM_CLOSE, IntPtr.Zero, IntPtr.Zero);
      }
      return true;
    }, IntPtr.Zero);
  }

  private static void SaveShot(Form f, string path) {
    if (f == null || f.IsDisposed || !f.IsHandleCreated) {
      Log("SKIP_SHOT invalid " + Path.GetFileName(path));
      return;
    }
    f.Refresh();
    Pump(300);
    int w = Math.Max(100, f.Width);
    int h = Math.Max(100, f.Height);
    using (var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb)) {
      using (var g = Graphics.FromImage(bmp)) {
        IntPtr hdc = g.GetHdc();
        bool ok = PrintWindow(f.Handle, hdc, PW_RENDERFULLCONTENT);
        g.ReleaseHdc(hdc);
        if (!ok) f.DrawToBitmap(bmp, new Rectangle(0, 0, w, h));
      }
      bmp.Save(path, ImageFormat.Png);
    }
    Log("SHOT " + Path.GetFileName(path) + " " + w + "x" + h + " title=" + f.Text);
  }

  private static object GetField(object obj, string name) {
    var f = obj.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
    return f != null ? f.GetValue(obj) : null;
  }

  private static void ClickSidebar(Form main, string contains) {
    foreach (Control c in main.Controls) {
      if (c.Dock == DockStyle.Left) {
        foreach (Control nb in c.Controls) {
          if (nb.Text != null && nb.Text.IndexOf(contains, StringComparison.OrdinalIgnoreCase) >= 0) {
            var m = nb.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic);
            if (m != null) m.Invoke(nb, new object[] { EventArgs.Empty });
            Log("CLICK_SIDEBAR " + nb.Text);
            return;
          }
        }
      }
    }
    Log("MISS_SIDEBAR " + contains);
  }

  [STAThread]
  public static int Main(string[] args) {
    string outDir = args[0];
    _log = new StreamWriter(Path.Combine(outDir, "capture.log"), false, Encoding.UTF8);
    Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
    Application.ThreadException += (s, e) => Log("THREAD_EX " + e.Exception);
    AppDomain.CurrentDomain.UnhandledException += (s, e) => Log("UNHANDLED_EX " + e.ExceptionObject);

    var dialogTimer = new System.Threading.Timer(_ => { try { CloseOwnDialogs(); } catch { } }, null, 1500, 700);
    var watchdog = new System.Threading.Timer(_ => { Log("WATCHDOG_EXIT"); Environment.Exit(0); }, null, 65000, Timeout.Infinite);

    try {
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      TrySetResolution(1440, 900);
      using (var g = Graphics.FromHwnd(IntPtr.Zero)) {
        Log("SCREEN=" + Screen.PrimaryScreen.Bounds + " WA=" + Screen.PrimaryScreen.WorkingArea + " DPI=" + g.DpiX + "x" + g.DpiY + " BIT=" + (IntPtr.Size * 8));
      }
      DarkGreenTheme.Bootstrap();
      Log("BOOTSTRAP_OK");

      var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
      var strings = asm.GetType("WASender.Strings");
      if (strings != null) {
        var sf = strings.GetField("selectedLanguage", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
        Log("DEFAULT_LANG=" + (sf != null ? sf.GetValue(null) : "null"));
      }

      var mainType = asm.GetType("WASender.WaSenderForm");
      Form main = (Form)Activator.CreateInstance(mainType, new object[] { new string[0] });
      Log("MAIN_CREATED");
      main.StartPosition = FormStartPosition.Manual;
      main.Location = new Point(0, 0);
      main.Show();
      Log("MAIN_SHOWN");
      Pump(1800);
      main.Size = new Size(1366, 800);
      main.Location = new Point(0, 0);
      Pump(900);

      // Diagnóstico rápido da árvore de controles e botões
      int btnCount = 0;
      foreach (Control c in main.Controls) {
        Log("TOP_CTRL " + c.GetType().Name + " dock=" + c.Dock + " vis=" + c.Visible + " bounds=" + c.Bounds + " children=" + c.Controls.Count);
        btnCount += c.Controls.Count;
      }
      Log("TOP_CHILDREN_TOTAL=" + btnCount);

      SaveShot(main, Path.Combine(outDir, "01-envio-individual.png"));

      ClickSidebar(main, "Grupos");
      Pump(800);
      SaveShot(main, Path.Combine(outDir, "02-envio-grupos.png"));

      ClickSidebar(main, "Ferramentas");
      Pump(3500);
      SaveShot(main, Path.Combine(outDir, "03-ferramentas.png"));

      ClickSidebar(main, ".wasmsg");
      Pump(600);
      SaveShot(main, Path.Combine(outDir, "04-suporte-wasmsg.png"));

      main.WindowState = FormWindowState.Normal;
      main.Size = new Size(1080, 700);
      main.Location = new Point(20, 20);
      Pump(600);
      SaveShot(main, Path.Combine(outDir, "04b-suporte-1080.png"));

      ClickSidebar(main, "Individual");
      Pump(700);
      var tp3 = GetField(main, "tabPage3") as Control;
      if (tp3 != null) DumpTree(tp3, 0, 2);
      var tm = GetField(main, "tabMain") as TabControl;
      if (tm != null) Log("TABMAIN dr=" + tm.DisplayRectangle + " b=" + tm.Bounds);
      var mt2 = GetField(main, "materialTabControl2") as TabControl;
      if (mt2 != null) Log("MT2 dr=" + mt2.DisplayRectangle + " b=" + mt2.Bounds);
      SaveShot(main, Path.Combine(outDir, "05-individual-1080.png"));

      CaptureTool(asm, "WASender.GetGroupMember", new object[] { main }, outDir, "06-tool-membros.png");
      CaptureTool(asm, "WASender.NumberFilter", new object[] { main }, outDir, "07-tool-filtro.png");
      CaptureTool(asm, "WaAutoReplyBot.WaAutoReplyForm", new object[] { main, false }, outDir, "08-tool-bot.png");
      CaptureTool(asm, "WASender.AllSchedules", new object[] { main }, outDir, "09-tool-agendamentos.png");
      CaptureTool(asm, "WASender.ManageAccounts", new object[0], outDir, "10-tool-contas.png");
      CaptureTool(asm, "WASender.GeneralSettings", new object[0], outDir, "11-tool-config.png");
      CaptureTool(asm, "WASender.Warmer", new object[] { main, false }, outDir, "12-tool-aquecedor.png");
      CaptureTool(asm, "WASender.GroupsJoiner", new object[] { main, null }, outDir, "13-tool-grupos-joiner.png");

      Log("ALL_DONE");
      try { main.Dispose(); } catch { }
      Environment.Exit(0);
    } catch (Exception ex) {
      Log("MAIN_EX " + ex);
      Environment.Exit(2);
    } finally {
      dialogTimer.Dispose();
      watchdog.Dispose();
      try { _log.Dispose(); } catch { }
    }
    return 0;
  }

  private static void CaptureTool(Assembly asm, string typeName, object[] ctorArgs, string outDir, string file) {
    Form f = null;
    try {
      Log("OPEN_TOOL " + typeName);
      var t = asm.GetType(typeName, false);
      if (t == null) { Log("SKIP missing " + typeName); return; }
      try {
        f = (Form)Activator.CreateInstance(t, ctorArgs);
      } catch {
        var ctors = t.GetConstructors();
        if (ctors.Length > 0) {
          var ps = ctors[0].GetParameters();
          var a = new object[ps.Length];
          for (int i = 0; i < ps.Length; i++) {
            if (i < ctorArgs.Length && (ctorArgs[i] == null || ps[i].ParameterType.IsInstanceOfType(ctorArgs[i])))
              a[i] = ctorArgs[i];
            else if (ps[i].ParameterType == typeof(string)) a[i] = "";
            else if (ps[i].ParameterType == typeof(string[])) a[i] = new string[0];
            else a[i] = ps[i].ParameterType.IsValueType ? Activator.CreateInstance(ps[i].ParameterType) : null;
          }
          f = (Form)ctors[0].Invoke(a);
        }
      }
      if (f == null) { Log("SKIP null " + typeName); return; }
      Log("TOOL_PRE " + typeName + " size=" + f.Size + " min=" + f.MinimumSize + " max=" + f.MaximumSize);
      f.StartPosition = FormStartPosition.Manual;
      f.Location = new Point(20, 20);
      f.Show();
      DarkGreenTheme.Apply(f);
      Pump(850);
      Log("TOOL_POST " + typeName + " size=" + f.Size + " cs=" + f.ClientSize);
      if (typeName.EndsWith("Warmer")) DumpTree(f, 0, 4);
      SaveShot(f, Path.Combine(outDir, file));
    } catch (Exception ex) {
      Log("ERR " + typeName + ": " + ex.GetType().Name + ": " + ex.Message);
    } finally {
      if (f != null) { try { f.Dispose(); } catch { } }
    }
  }
}
'@ | Set-Content -LiteralPath $src -Encoding utf8

$compiled = & $csc /nologo /utf8output /platform:x86 /target:exe /out:$exe `
  /reference:System.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll /reference:$visualDll $src 2>&1
if ($LASTEXITCODE -ne 0) {
  $compiled | ForEach-Object { Write-Host ("::error title=Compilação Shots::$_") }
  throw 'Falha ao compilar CaptureUiShots.'
}
try {
  if (Test-Path -LiteralPath $origCfg) { Copy-Item -LiteralPath $origCfg -Destination $cfg -Force }
  $psi = New-Object System.Diagnostics.ProcessStartInfo
  $psi.FileName = $exe
  $psi.Arguments = "`"$outDir`""
  $psi.WorkingDirectory = $app
  $psi.UseShellExecute = $false
  $p = [System.Diagnostics.Process]::Start($psi)
  if (-not $p.WaitForExit(90000)) {
    Write-Host '::warning title=Capturas UI::Timeout 90s atingido, encerrando CaptureUiShots.'
    try { $p.Kill() } catch {}
  }
  $pngs = @(Get-ChildItem -LiteralPath $outDir -Filter '*.png' -ErrorAction SilentlyContinue)
  Write-Host "::notice title=Capturas::Gerados $($pngs.Count) screenshots."
  if ($pngs.Count -eq 0) { throw 'Nenhum screenshot gerado.' }
} finally {
  Remove-Item -LiteralPath $exe,$cfg -Force -ErrorAction SilentlyContinue
}
