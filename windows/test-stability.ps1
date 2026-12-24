param(
    [string]$ShotsDir = ""
)
$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Teste de estabilidade e pintura::' + $_.Exception.Message); throw }

$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$keygen = Join-Path $env:RUNNER_TEMP 'was-release/GERADOR PRIVADO/Keygen.exe'
$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
$src = Join-Path $env:RUNNER_TEMP 'WasStabilityTest.cs'
$exe = Join-Path $app 'WasStabilityTest.exe'
$cfg = Join-Path $app 'WasStabilityTest.exe.config'
$origCfg = Join-Path $app 'WAS A SENDER.exe.config'
$csc = "$env:WINDIR/Microsoft.NET/Framework/v4.0.30319/csc.exe"
$visualDll = Join-Path $app 'WasVisual.dll'
$licDll = Join-Path $app 'WasLicensing.dll'

if (-not [string]::IsNullOrWhiteSpace($ShotsDir)) {
    New-Item -ItemType Directory -Path $ShotsDir -Force | Out-Null
    Get-ChildItem -LiteralPath $ShotsDir -ErrorAction SilentlyContinue | Remove-Item -Force -Recurse
}
if (Test-Path -LiteralPath $settingsDir) { Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue }

$code = @'
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using WasLicensing;
using WasVisual;

public static class WasStabilityTest {
  [DllImport("user32.dll")] private static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
  [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
  [DllImport("user32.dll", CharSet = CharSet.Ansi)] private static extern bool EnumDisplaySettings(string d, int i, ref DEVMODE dm);
  [DllImport("user32.dll", CharSet = CharSet.Ansi)] private static extern int ChangeDisplaySettings(ref DEVMODE dm, int f);
  [DllImport("user32.dll")] private static extern bool SetForegroundWindow(IntPtr hWnd);
  private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);
  [DllImport("user32.dll")] private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);
  [DllImport("user32.dll")] private static extern bool IsWindowVisible(IntPtr hWnd);
  [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);
  [DllImport("user32.dll", CharSet = CharSet.Auto)] private static extern int GetClassName(IntPtr hWnd, StringBuilder lpClassName, int nMaxCount);
  [DllImport("user32.dll")] private static extern bool PostMessage(IntPtr hWnd, uint Msg, IntPtr wParam, IntPtr lParam);
  private const uint WM_CLOSE = 0x0010;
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

  private static string _shotsDir;
  private static StreamWriter _log;
  private static readonly List<string> _failures = new List<string>();
  private static MethodInfo _miIdle;
  private static FieldInfo _fiLastIdle;
  private static FieldInfo _fiTracked;

  private static void Log(string s) {
    string line = DateTime.Now.ToString("HH:mm:ss.fff") + " " + s;
    Console.WriteLine(line);
    if (_log != null) { lock (_log) { try { _log.WriteLine(line); _log.Flush(); } catch { } } }
  }
  private static void CloseOwnDialogs() {
    uint myPid = (uint)Process.GetCurrentProcess().Id;
    EnumWindows((hwnd, lp) => {
      if (!IsWindowVisible(hwnd)) return true;
      uint pid;
      GetWindowThreadProcessId(hwnd, out pid);
      if (pid != myPid) return true;
      var cls = new StringBuilder(64);
      GetClassName(hwnd, cls, cls.Capacity);
      if (cls.ToString() == "#32770") {
        Log("DISMISS_NATIVE_DIALOG");
        PostMessage(hwnd, WM_CLOSE, IntPtr.Zero, IntPtr.Zero);
      }
      return true;
    }, IntPtr.Zero);
  }
  private static void CloseExtraForms(Form keep) {
    try {
      var list = new List<Form>();
      foreach (Form f in Application.OpenForms) if (f != keep && !f.IsDisposed) list.Add(f);
      foreach (Form f in list) { try { f.Close(); } catch { } try { f.Dispose(); } catch { } }
    } catch { }
  }
  private static void Fail(string s) {
    _failures.Add(s);
    Log("FAIL: " + s);
  }
  private static void Pump(int ms) {
    var sw = Stopwatch.StartNew();
    while (sw.ElapsedMilliseconds < ms) { Application.DoEvents(); Thread.Sleep(15); }
  }
  private static void ForceIdleSweep(Form f) {
    try {
      if (_fiLastIdle != null) _fiLastIdle.SetValue(null, DateTime.MinValue);
      if (_fiTracked != null && f != null) {
        object tbl = _fiTracked.GetValue(null);
        if (tbl != null) {
          var mi = tbl.GetType().GetMethod("TryGetValue");
          object[] args = new object[] { f, null };
          if ((bool)mi.Invoke(tbl, args) && args[1] != null) {
            var fl = args[1].GetType().GetField("LastStyleUtc");
            if (fl != null) fl.SetValue(args[1], DateTime.UtcNow.AddSeconds(-10));
          }
        }
      }
      if (_miIdle != null) _miIdle.Invoke(null, new object[] { null, EventArgs.Empty });
      Application.DoEvents();
    } catch (Exception ex) {
      Log("IDLE_ERR " + ex.Message);
    }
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
  private static Bitmap CaptureForm(Form f) {
    try { SetForegroundWindow(f.Handle); } catch { }
    f.Refresh();
    Pump(250);
    RECT r;
    int w = Math.Max(80, f.Width), h = Math.Max(80, f.Height);
    if (GetWindowRect(f.Handle, out r)) { w = Math.Max(w, r.Right - r.Left); h = Math.Max(h, r.Bottom - r.Top); }
    var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb);
    using (var g = Graphics.FromImage(bmp)) {
      IntPtr hdc = g.GetHdc();
      bool ok = PrintWindow(f.Handle, hdc, 2);
      g.ReleaseHdc(hdc);
      if (!ok) f.DrawToBitmap(bmp, new Rectangle(0, 0, w, h));
    }
    return bmp;
  }
  private static void SaveBmp(Bitmap bmp, string name) {
    if (string.IsNullOrEmpty(_shotsDir)) return;
    bmp.Save(Path.Combine(_shotsDir, name), ImageFormat.Png);
    Log("SHOT " + name + " " + bmp.Width + "x" + bmp.Height);
  }
  private static void SaveCrop3x(Bitmap full, Rectangle rect, string name) {
    if (string.IsNullOrEmpty(_shotsDir)) return;
    Rectangle r = Rectangle.Intersect(rect, new Rectangle(0, 0, full.Width, full.Height));
    if (r.Width < 10 || r.Height < 10) return;
    using (var zoomed = new Bitmap(r.Width * 3, r.Height * 3, PixelFormat.Format32bppArgb))
    using (var g = Graphics.FromImage(zoomed)) {
      g.InterpolationMode = InterpolationMode.NearestNeighbor;
      g.PixelOffsetMode = PixelOffsetMode.Half;
      g.DrawImage(full, new Rectangle(0, 0, zoomed.Width, zoomed.Height), r, GraphicsUnit.Pixel);
      SaveBmp(zoomed, name);
    }
  }
  private static Point ControlInForm(Form f, Control c) {
    Point screen = c.PointToScreen(Point.Empty);
    RECT r;
    if (GetWindowRect(f.Handle, out r)) return new Point(screen.X - r.Left, screen.Y - r.Top);
    return new Point(screen.X - f.Left, screen.Y - f.Top);
  }
  private static int ColorDist(Color a, Color b) {
    return Math.Max(Math.Abs(a.R - b.R), Math.Max(Math.Abs(a.G - b.G), Math.Abs(a.B - b.B)));
  }
  private static string Hex(Color c) { return string.Format("#{0:x2}{1:x2}{2:x2}", c.R, c.G, c.B); }

  private static Form CreateForm(Assembly asm, string typeName, params object[] args) {
    try {
      Type t = asm.GetType(typeName, false);
      if (t == null) { Log("SKIP_TYPE " + typeName); return null; }
      return (Form)Activator.CreateInstance(t, args);
    } catch (Exception ex) {
      Log("SKIP_CTOR " + typeName + ": " + (ex.InnerException != null ? ex.InnerException.Message : ex.Message));
      return null;
    }
  }

  private static void CheckFormStability(string label, Form main, Form child, bool realWait, string shotName) {
    if (child == null || child.IsDisposed) return;
    Size m0 = main.Size;
    try {
      if (!child.Visible) child.Show();
      Pump(350);
      if (child.IsDisposed || !child.IsHandleCreated) { Log("SKIP_CLOSED " + label); return; }
      ForceIdleSweep(child);
      Pump(150);
      Size c0 = child.Size;
      Size cs0 = child.ClientSize;
      for (int k = 1; k <= 5; k++) {
        ForceIdleSweep(child);
      }
      Size cAfterForced = child.Size;
      Size cAfterReal = cAfterForced;
      if (realWait) {
        var sw = Stopwatch.StartNew();
        while (sw.ElapsedMilliseconds < 3200) {
          Application.DoEvents();
          if (_miIdle != null) { try { _miIdle.Invoke(null, new object[] { null, EventArgs.Empty }); } catch { } }
          Thread.Sleep(40);
        }
        cAfterReal = child.Size;
      }
      Size m1 = main.Size;
      Log(string.Format("STAB {0}: init={1}x{2} (client {3}x{4}) forced5={5}x{6} real={7}x{8} main={9}x{10}->{11}x{12}",
        label, c0.Width, c0.Height, cs0.Width, cs0.Height,
        cAfterForced.Width, cAfterForced.Height,
        cAfterReal.Width, cAfterReal.Height,
        m0.Width, m0.Height, m1.Width, m1.Height));
      if (c0 != cAfterForced || c0 != cAfterReal) {
        Fail(string.Format("{0} mudou de tamanho apos Idle: {1}x{2} -> {3}x{4} -> {5}x{6}",
          label, c0.Width, c0.Height, cAfterForced.Width, cAfterForced.Height, cAfterReal.Width, cAfterReal.Height));
      }
      if (m0 != m1) {
        Fail(string.Format("Main form mudou ao abrir {0}: {1}x{2} -> {3}x{4}", label, m0.Width, m0.Height, m1.Width, m1.Height));
      }
      if (!string.IsNullOrEmpty(shotName)) {
        using (var bmp = CaptureForm(child)) SaveBmp(bmp, shotName);
      }
    } catch (Exception ex) {
      Log("ERR_TOOL " + label + ": " + ex.Message);
    } finally {
      try { child.Close(); } catch { }
      try { child.Dispose(); } catch { }
      CloseExtraForms(main);
      if (!main.IsDisposed && !main.Visible) { try { main.Show(); } catch { } }
      Pump(120);
    }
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
    _shotsDir = (args.Length > 0 && args[0] != "NONE") ? args[0] : "";
    string keygenPath = args.Length > 1 ? args[1] : "";
    if (!string.IsNullOrEmpty(_shotsDir)) {
      _log = new StreamWriter(Path.Combine(_shotsDir, "stability.log"), false, Encoding.UTF8);
    }
    var watchdog = new System.Threading.Timer(_ => { Console.WriteLine("WATCHDOG"); Environment.Exit(124); }, null, 140000, Timeout.Infinite);
    var dlgTimer = new System.Threading.Timer(_ => { try { CloseOwnDialogs(); } catch { } }, null, 1200, 450);
    try {
      Directory.SetCurrentDirectory(Application.StartupPath);
      Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
      Application.ThreadException += (s, e) => Log("THREAD_EX " + e.Exception.Message);
      AppDomain.CurrentDomain.UnhandledException += (s, e) => Log("UNHANDLED_EX " + e.ExceptionObject);
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      TrySetResolution(1600, 900);

      _miIdle = typeof(DarkGreenTheme).GetMethod("OnApplicationIdle", BindingFlags.Static | BindingFlags.NonPublic);
      _fiLastIdle = typeof(DarkGreenTheme).GetField("_lastIdleSweep", BindingFlags.Static | BindingFlags.NonPublic);
      _fiTracked = typeof(DarkGreenTheme).GetField("TrackedForms", BindingFlags.Static | BindingFlags.NonPublic);

      DarkGreenTheme.Bootstrap();
      string key;
      var kgAsm = Assembly.Load(File.ReadAllBytes(keygenPath));
      using (var st = kgAsm.GetManifestResourceStream("WasKeygen.Keys"))
      using (var rd = new StreamReader(st)) key = rd.ReadLine();

      bool actDone = false;
      EventHandler onActIdle = null;
      onActIdle = delegate {
        if (actDone) return;
        foreach (Form f in Application.OpenForms) {
          if (f.Text != "Ativar WAS A SENDER" || !f.Visible) continue;
          actDone = true;
          Application.Idle -= onActIdle;
          Pump(400);
          TextBox tb = null; Button btn = null;
          foreach (Control c in f.Controls) {
            if (c is TextBox) tb = (TextBox)c;
            if (c is Button && c.Text == "Ativar") btn = (Button)c;
          }
          using (var bmp = CaptureForm(f)) {
            SaveBmp(bmp, "tela-ativacao.png");
            if (btn != null) {
              Point ap = ControlInForm(f, btn);
              SaveCrop3x(bmp, new Rectangle(ap.X - 12, ap.Y - 12, btn.Width + 24, btn.Height + 24), "crop-ativar.png");
              Color pCorner = bmp.GetPixel(ap.X, ap.Y);
              Color pCard = bmp.GetPixel(Math.Max(0, ap.X - 6), ap.Y);
              Log("ACT_CORNER at=" + ap.X + "," + ap.Y + " px=" + Hex(pCorner) + " card=" + Hex(pCard));
              if (ColorDist(pCorner, pCard) > 12) Fail("ATIVAR canto divergente: " + Hex(pCorner) + " vs " + Hex(pCard));
            }
          }
          if (tb != null && btn != null) { tb.Text = key; btn.PerformClick(); }
          break;
        }
      };
      Application.Idle += onActIdle;
      bool activated = LicenseGate.EnsureActivated() && LicenseGate.IsActive();
      Log("ACTIVATED=" + activated);
      if (!activated) Fail("Licenca nao ativada");

      var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
      var mainType = asm.GetType("WASender.WaSenderForm");
      Form main = (Form)Activator.CreateInstance(mainType, new object[] { new string[0] });
      main.Show();
      Pump(2200);
      ForceIdleSweep(main);
      Pump(300);
      Log("MAIN_INIT=" + main.Size.Width + "x" + main.Size.Height + " STATE=" + main.WindowState);

      using (var bmp = CaptureForm(main)) {
        SaveBmp(bmp, "tela-envio.png");
        Control[] gbs = main.Controls.Find("groupBox11", true);
        if (gbs.Length > 0 && gbs[0].Visible) {
          Control gb = gbs[0];
          Point pt = ControlInForm(main, gb);
          SaveCrop3x(bmp, new Rectangle(pt.X - 14, pt.Y - 14, Math.Min(gb.Width + 28, 380), gb.Height + 28), "crop-enquetes.png");
          Color outerRef = bmp.GetPixel(Math.Max(0, pt.X - 4), Math.Min(bmp.Height - 1, pt.Y + gb.Height - 2));
          Color bl = bmp.GetPixel(pt.X, pt.Y + gb.Height - 2);
          Color bl2 = bmp.GetPixel(pt.X, pt.Y + gb.Height - 4);
          Color tl = bmp.GetPixel(pt.X, pt.Y);
          Log(string.Format("GB11_CORNERS outer={0} bl={1} bl2={2} tl={3}", Hex(outerRef), Hex(bl), Hex(bl2), Hex(tl)));
          if (ColorDist(bl, outerRef) > 10 || ColorDist(bl2, outerRef) > 10 || ColorDist(tl, outerRef) > 10) {
            Fail(string.Format("Enquetes borda externa (x=0) com artefato: outer={0} bl={1} bl2={2} tl={3}", Hex(outerRef), Hex(bl), Hex(bl2), Hex(tl)));
          }
          // Check + ENQUETE button (first MaterialButton inside groupBox11)
          foreach (Control ch in gb.Controls) {
            if (ch.GetType().Name == "MaterialButton" && ch.Visible) {
              Point bp = ControlInForm(main, ch);
              Color b00 = bmp.GetPixel(bp.X, bp.Y);
              Color bMid = bmp.GetPixel(bp.X, bp.Y + ch.Height / 2);
              Color gbBg = bmp.GetPixel(Math.Max(0, bp.X - 4), bp.Y + ch.Height / 2);
              Log(string.Format("POLL_BTN name={0} b00={1} bMid={2} gbBg={3}", ch.Name, Hex(b00), Hex(bMid), Hex(gbBg)));
              if (ColorDist(b00, gbBg) > 12) {
                Fail(string.Format("Botao +ENQUETE canto (0,0) com artefato: b00={0} gbBg={1}", Hex(b00), Hex(gbBg)));
              }
              break;
            }
          }
          foreach (Control ch in gb.Controls) {
            if (ch is WebBrowser && ch.Visible && ch.Width > 20 && ch.Height > 12) {
              Point wp = ControlInForm(main, ch);
              Color wBg = bmp.GetPixel(Math.Min(bmp.Width - 1, wp.X + ch.Width - 6), Math.Min(bmp.Height - 1, wp.Y + ch.Height - 4));
              Color gbBg2 = bmp.GetPixel(Math.Min(bmp.Width - 1, pt.X + 4), Math.Min(bmp.Height - 1, pt.Y + gb.Height - 4));
              Log(string.Format("POLL_WB name={0} wBg={1} gbBg={2}", ch.Name, Hex(wBg), Hex(gbBg2)));
            }
          }
        }
        Control[] ags = main.Controls.Find("groupBox1", true);
        if (ags.Length > 0 && ags[0].Visible) {
          Control ag = ags[0];
          Point pt = ControlInForm(main, ag);
          SaveCrop3x(bmp, new Rectangle(pt.X - 14, pt.Y + Math.Max(0, ag.Height - 100), Math.Min(ag.Width + 28, 300), Math.Min(ag.Height + 28, 128)), "crop-anexos.png");
          Color outerRef = bmp.GetPixel(Math.Max(0, pt.X - 4), Math.Min(bmp.Height - 1, pt.Y + ag.Height - 2));
          Color bl = bmp.GetPixel(pt.X, pt.Y + ag.Height - 2);
          Log(string.Format("GB1_CORNER outer={0} bl={1}", Hex(outerRef), Hex(bl)));
          if (ColorDist(bl, outerRef) > 10) {
            Fail(string.Format("Anexos borda externa (x=0) com artefato: outer={0} bl={1}", Hex(outerRef), Hex(bl)));
          }
        }
      }

      // Check Licenca & Data modal if present (grafite)
      Control[] licBtns = main.Controls.Find("wasLicenseTagBtn", true);
      if (licBtns.Length > 0) {
        bool mDone = false;
        EventHandler onLic = null;
        onLic = delegate {
          if (mDone) return;
          foreach (Form of in Application.OpenForms) {
            if (of != main && of.Visible && string.Equals(of.Tag as string, "was-custom-dialog", StringComparison.Ordinal)) {
              mDone = true;
              Application.Idle -= onLic;
              Pump(350);
              using (var bmp = CaptureForm(of)) {
                SaveBmp(bmp, "tela-licenca.png");
                SaveCrop3x(bmp, new Rectangle(20, 80, 120, 80), "crop-licenca.png");
              }
              of.Close();
              break;
            }
          }
        };
        Application.Idle += onLic;
        licBtns[0].GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic).Invoke(licBtns[0], new object[] { EventArgs.Empty });
        Pump(300);
      }

      // Test "Adicionar" (importNumbersToolStripMenuItem) - can be modal or modeless
      var miAdd = mainType.GetField("importNumbersToolStripMenuItem", BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
      if (miAdd != null) {
        ToolStripMenuItem item = miAdd.GetValue(main) as ToolStripMenuItem;
        if (item != null) {
          bool addDone = false;
          EventHandler onAdd = null;
          onAdd = delegate {
            if (addDone) return;
            foreach (Form of in Application.OpenForms) {
              if (of != main && of.Visible) {
                addDone = true;
                Application.Idle -= onAdd;
                CheckFormStability("Adicionar_" + of.GetType().Name, main, of, true, "tool-adicionar.png");
                break;
              }
            }
          };
          Application.Idle += onAdd;
          try { item.PerformClick(); } catch (Exception ex) { Log("ADD_ERR " + ex.Message); }
          Pump(400);
          Application.Idle -= onAdd;
          if (!addDone) {
            foreach (Form of in Application.OpenForms) {
              if (of != main && of.Visible) {
                addDone = true;
                CheckFormStability("Adicionar_" + of.GetType().Name, main, of, true, "tool-adicionar.png");
                break;
              }
            }
          }
          if (!addDone) Log("WARN Adicionar dialog did not open");
        }
      }

      // Also verify legacy topbar buttons (materialButton34/35/31, etc.) cannot resurface over the topbar
      string[] legacyNames = new string[] { "materialButton34", "materialButton35", "materialButton31", "comboBox1", "chkDarkMode", "diasBrandingPanel" };
      foreach (string ln in legacyNames) {
        var fi = mainType.GetField(ln, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
        Control lc = fi != null ? fi.GetValue(main) as Control : null;
        if (lc == null) {
          Control[] arr = main.Controls.Find(ln, false);
          if (arr.Length > 0) lc = arr[0];
        }
        if (lc != null) {
          try {
            lc.Visible = true;
            lc.Location = new Point(650, 8);
            lc.BringToFront();
            Application.DoEvents();
          } catch { }
          if (lc.Visible || lc.Left > -10000) {
            Fail(string.Format("Controle legado {0} reapareceu: Visible={1} Loc={2},{3}", ln, lc.Visible, lc.Left, lc.Top));
          } else {
            Log("LEGACY_LOCKED " + ln + " Visible=False Loc=" + lc.Left + "," + lc.Top);
          }
        }
      }
      var stray = new Button { Name = "wasStrayTest", Text = "STRAY", Bounds = new Rectangle(720, 8, 90, 32) };
      main.Controls.Add(stray);
      Application.DoEvents();
      if (stray.Visible || stray.Left > -10000) {
        Fail(string.Format("Controle dinamico avulso reapareceu: Visible={0} Loc={1},{2}", stray.Visible, stray.Left, stray.Top));
      } else {
        Log("STRAY_LOCKED Visible=False Loc=" + stray.Left + "," + stray.Top);
      }
      main.Controls.Remove(stray);
      stray.Dispose();
      using (var bmpTop = CaptureForm(main)) {
        SaveCrop3x(bmpTop, new Rectangle(Math.Max(0, main.Width / 2 - 40), 0, Math.Min(420, main.Width / 2), 62), "crop-topbar.png");
      }

      // Test real tool forms across Idle sweeps
      var tools = new Tuple<string, object[], bool, string>[] {
        Tuple.Create("WASender.GetGroupMember", new object[] { main }, true, "tool-getgroupmember.png"),
        Tuple.Create("WASender.NumberFilter", new object[] { main }, true, "tool-numberfilter.png"),
        Tuple.Create("WASender.GroupFinder", new object[] { main }, false, "tool-groupfinder.png"),
        Tuple.Create("WASender.ContactGrabber", new object[] { main }, false, "tool-contactgrabber.png"),
        Tuple.Create("WASender.GroupMemberAdder", new object[] { main }, false, ""),
        Tuple.Create("WASender.GrabGroupLinks", new object[] { main }, false, ""),
        Tuple.Create("WASender.GrabGroupActiveMembers", new object[] { main }, false, ""),
        Tuple.Create("WASender.GrabChatList", new object[] { main }, false, ""),
        Tuple.Create("WASender.GroupGenerator", new object[] { main }, false, ""),
        Tuple.Create("WASender.GoogleCSVGenerator", new object[] { main }, false, ""),
        Tuple.Create("WASender.WebScrapper", new object[] { main }, false, ""),
        Tuple.Create("WASender.GetPollResults", new object[] { main }, false, ""),
        Tuple.Create("WASender.GroupLinkVerify", new object[] { main }, false, ""),
        Tuple.Create("WASender.AllSchedules", new object[] { main }, false, "tool-allschedules.png"),
        Tuple.Create("WASender.GmExtractorForm", new object[] { main }, false, ""),
        Tuple.Create("WASender.GeneralSettings", new object[] { }, false, ""),
      };
      int checkedTools = 0;
      foreach (var t in tools) {
        Log("TRY_TOOL " + t.Item1);
        Form tf = CreateForm(asm, t.Item1, t.Item2);
        if (tf != null) {
          checkedTools++;
          CheckFormStability(t.Item1.Replace("WASender.", ""), main, tf, t.Item3, t.Item4);
        }
      }
      Log("CHECKED_TOOLS=" + checkedTools);
      if (checkedTools < 8) Fail("Poucas ferramentas testadas: " + checkedTools);

      try { main.Close(); } catch { }
      dlgTimer.Dispose();
      watchdog.Dispose();
      if (_failures.Count > 0) {
        Log("SUMMARY_FAIL count=" + _failures.Count);
        foreach (var fl in _failures) Console.WriteLine("::error title=Estabilidade::" + fl);
        return 1;
      }
      Log("SUMMARY_OK checkedTools=" + checkedTools);
      Console.WriteLine("::notice title=EstabilidadeOK::checkedTools=" + checkedTools);
      return 0;
    } catch (Exception ex) {
      Log("FATAL " + ex.ToString());
      Console.WriteLine("::error title=EstabilidadeFatal::" + ex.Message);
      return 2;
    } finally {
      if (_log != null) { try { _log.Dispose(); } catch { } }
    }
  }
}
'@

Set-Content -LiteralPath $src -Value $code -Encoding utf8
$refs = @(
    '/r:System.dll',
    '/r:System.Core.dll',
    '/r:System.Drawing.dll',
    '/r:System.Windows.Forms.dll',
    '/r:System.Web.Extensions.dll',
    "/r:$visualDll",
    "/r:$licDll"
)
try {
    if (Test-Path -LiteralPath $origCfg) { Copy-Item -LiteralPath $origCfg -Destination $cfg -Force }
    & $csc /nologo /platform:x86 /target:exe "/out:$exe" @refs $src
    if ($LASTEXITCODE -ne 0) { throw "Falha ao compilar WasStabilityTest.cs (exit=$LASTEXITCODE)" }
    $shotArg = if ([string]::IsNullOrWhiteSpace($ShotsDir)) { 'NONE' } else { $ShotsDir }
    Push-Location -LiteralPath $app
    try {
        & $exe $shotArg $keygen
        $rc = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($rc -ne 0) { throw "WasStabilityTest falhou (exit=$rc)" }
} finally {
    Remove-Item -LiteralPath $exe, $cfg, $src -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $settingsDir 'license.dat') -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $settingsDir 'ui-prefs.json') -Force -ErrorAction SilentlyContinue
}
