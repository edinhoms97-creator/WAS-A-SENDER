$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Capturas Completas::' + $_.Exception.Message); throw }

$app = Join-Path $env:RUNNER_TEMP 'was-client/WAS A SENDER'
$keygen = Join-Path $env:RUNNER_TEMP 'was-keygen/Keygen.exe'
$outDir = Join-Path $env:GITHUB_WORKSPACE 'windows/_shots'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
Get-ChildItem -LiteralPath $outDir -ErrorAction SilentlyContinue | Remove-Item -Force -Recurse

# Estado limpo para garantir idioma Português padrão e captura da tela de ativação vazia
$settingsDir = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER'
if (Test-Path -LiteralPath $settingsDir) {
  Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue
}

$src = Join-Path $env:RUNNER_TEMP 'CaptureAllShots.cs'
$exe = Join-Path $app 'CaptureAllShots.exe'
$cfg = Join-Path $app 'CaptureAllShots.exe.config'
$origCfg = Join-Path $app 'WAS A SENDER.exe.config'
$csc = "$env:WINDIR/Microsoft.NET/Framework/v4.0.30319/csc.exe"
$visualDll = Join-Path $app 'WasVisual.dll'
$licDll = Join-Path $app 'WasLicensing.dll'

@'
using System;
using System.Collections;
using System.Collections.Generic;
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

public static class CaptureAllShots {
  [DllImport("user32.dll")]
  private static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
  [DllImport("user32.dll")]
  private static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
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
  [DllImport("user32.dll")]
  private static extern bool SetForegroundWindow(IntPtr hWnd);

  private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

  [StructLayout(LayoutKind.Sequential)]
  private struct RECT { public int Left, Top, Right, Bottom; }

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

  private static void TrySetResolution(int wantW, int wantH) {
    try {
      DEVMODE dm = new DEVMODE();
      dm.dmSize = (short)Marshal.SizeOf(typeof(DEVMODE));
      int bestW = 0, bestH = 0;
      DEVMODE best = dm;
      var modes = new HashSet<string>();
      for (int i = 0; EnumDisplaySettings(null, i, ref dm); i++) {
        if (dm.dmBitsPerPel == 32) {
          modes.Add(dm.dmPelsWidth + "x" + dm.dmPelsHeight);
          if (dm.dmPelsWidth == wantW && dm.dmPelsHeight == wantH) {
            bestW = wantW; bestH = wantH; best = dm; break;
          }
          if (dm.dmPelsWidth <= 1920 && dm.dmPelsHeight <= 1200) {
            if (dm.dmPelsWidth > bestW || (dm.dmPelsWidth == bestW && dm.dmPelsHeight > bestH)) {
              bestW = dm.dmPelsWidth; bestH = dm.dmPelsHeight; best = dm;
            }
          }
        }
      }
      Log("MODES=" + string.Join(",", modes));
      if (bestW > 1024) {
        int r = ChangeDisplaySettings(ref best, 0);
        Log("RES_CHANGE " + bestW + "x" + bestH + " rc=" + r);
      }
    } catch (Exception ex) { Log("RES_ERR " + ex.Message); }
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

  private static void CloseExtraForms(Form keep) {
    try {
      var list = new List<Form>();
      foreach (Form f in Application.OpenForms) {
        if (f != keep && !f.IsDisposed) list.Add(f);
      }
      foreach (var f in list) {
        try { f.Close(); } catch { }
        try { f.Dispose(); } catch { }
      }
    } catch { }
  }

  private static Bitmap CaptureFormBitmap(Form f) {
    RECT rc;
    int w = Math.Max(100, f.Width);
    int h = Math.Max(100, f.Height);
    if (GetWindowRect(f.Handle, out rc)) {
      w = Math.Max(w, rc.Right - rc.Left);
      h = Math.Max(h, rc.Bottom - rc.Top);
    }
    var bmp = new Bitmap(w, h, PixelFormat.Format32bppArgb);
    using (var g = Graphics.FromImage(bmp)) {
      IntPtr hdc = g.GetHdc();
      bool ok = PrintWindow(f.Handle, hdc, PW_RENDERFULLCONTENT);
      g.ReleaseHdc(hdc);
      if (!ok) f.DrawToBitmap(bmp, new Rectangle(0, 0, w, h));
    }
    return bmp;
  }

  private static bool IsMostlySolid(Bitmap bmp) {
    Color first = bmp.GetPixel(bmp.Width / 2, bmp.Height / 2);
    int stepX = Math.Max(1, bmp.Width / 20);
    int stepY = Math.Max(1, bmp.Height / 20);
    int diff = 0, total = 0;
    for (int y = 4; y < bmp.Height - 4; y += stepY) {
      for (int x = 4; x < bmp.Width - 4; x += stepX) {
        total++;
        if (bmp.GetPixel(x, y).ToArgb() != first.ToArgb()) diff++;
      }
    }
    return total > 0 && diff < Math.Max(3, total / 50);
  }

  private static void SaveShot(Form f, string path) {
    if (f == null || f.IsDisposed || !f.IsHandleCreated) {
      Log("SKIP_SHOT invalid " + Path.GetFileName(path));
      return;
    }
    try { SetForegroundWindow(f.Handle); } catch { }
    f.Refresh();
    Pump(260);
    using (var bmp = CaptureFormBitmap(f)) {
      bool solid = IsMostlySolid(bmp);
      bmp.Save(path, ImageFormat.Png);
      Log("SHOT " + Path.GetFileName(path) + " " + bmp.Width + "x" + bmp.Height + " solid=" + solid + " title=" + f.Text);
    }
  }

  private static object GetField(object obj, string name) {
    if (obj == null) return null;
    for (Type t = obj.GetType(); t != null; t = t.BaseType) {
      var f = t.GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
      if (f != null) return f.GetValue(obj);
    }
    return null;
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

  private static void CaptureToolsDashboard(Form main, string outDir) {
    ClickSidebar(main, "Ferramentas");
    Pump(3800);
    SaveShot(main, Path.Combine(outDir, "04-ferramentas-uteis-topo.png"));

    try {
      var wb = GetField(main, "webBrowser11") as WebBrowser;
      if (wb == null || wb.Document == null || wb.Document.Body == null || wb.Document.Window == null) {
        Log("TOOLS_NO_WB");
        return;
      }
      int docH = wb.Document.Body.ScrollRectangle.Height;
      try {
        object res = wb.Document.InvokeScript("eval", new object[] { "Math.max(document.documentElement ? document.documentElement.scrollHeight : 0, document.body ? document.body.scrollHeight : 0)" });
        if (res != null) {
          int eh = Convert.ToInt32(res);
          if (eh > docH) docH = eh;
        }
      } catch (Exception ex) { Log("TOOLS_EVAL_ERR " + ex.Message); }

      int viewH = Math.Max(100, wb.ClientSize.Height);
      int viewW = Math.Max(100, wb.ClientSize.Width);
      int maxY = Math.Max(0, docH - viewH);
      Log("TOOLS_METRICS docH=" + docH + " view=" + viewW + "x" + viewH + " maxY=" + maxY);

      if (maxY > 10) {
        // Parte inferior
        wb.Document.Window.ScrollTo(0, maxY);
        Pump(450);
        SaveShot(main, Path.Combine(outDir, "05-ferramentas-uteis-base.png"));

        // Print completo (stitched verticalmente)
        RECT winRc;
        GetWindowRect(main.Handle, out winRc);
        Point wbScreen = wb.PointToScreen(Point.Empty);
        int wbX = Math.Max(0, wbScreen.X - winRc.Left);
        int wbY = Math.Max(0, wbScreen.Y - winRc.Top);
        int totalH = main.Height + maxY;
        int contentW = Math.Max(100, viewW - SystemInformation.VerticalScrollBarWidth);

        wb.Document.Window.ScrollTo(0, 0);
        Pump(350);

        using (var first = CaptureFormBitmap(main))
        using (var tall = new Bitmap(first.Width, totalH, PixelFormat.Format32bppArgb))
        using (var g = Graphics.FromImage(tall)) {
          g.Clear(Color.FromArgb(5, 5, 5));
          // Estampa cabeçalho + barra lateral topo + primeira fatia do WebBrowser
          g.DrawImage(first, new Rectangle(0, 0, first.Width, wbY + viewH), new Rectangle(0, 0, first.Width, wbY + viewH), GraphicsUnit.Pixel);

          int step = Math.Max(120, viewH - 40);
          var ys = new List<int>();
          for (int y = step; y < maxY; y += step) ys.Add(y);
          ys.Add(maxY);

          foreach (int targetY in ys) {
            wb.Document.Window.ScrollTo(0, targetY);
            Pump(320);
            int actualY = targetY;
            try {
              object sy = wb.Document.InvokeScript("eval", new object[] { "window.pageYOffset || document.documentElement.scrollTop || document.body.scrollTop || 0" });
              if (sy != null) actualY = Convert.ToInt32(sy);
            } catch { }
            using (var slice = CaptureFormBitmap(main)) {
              int drawH = Math.Min(viewH, totalH - (wbY + actualY));
              if (drawH > 0) {
                g.DrawImage(slice, new Rectangle(wbX, wbY + actualY, contentW, drawH), new Rectangle(wbX, wbY, contentW, drawH), GraphicsUnit.Pixel);
              }
            }
          }
          // Estende a faixa vazia da barra lateral esquerda (420..440) até o rodapé e reposiciona o rodapé da sidebar
          int footerH = 135;
          int sideBlankY = Math.Min(420, Math.Max(wbY + 200, first.Height - footerH - 30));
          if (wbX > 0 && first.Height > footerH + sideBlankY + 20) {
            using (var strip = new Bitmap(wbX, 20, PixelFormat.Format32bppArgb)) {
              using (var sg = Graphics.FromImage(strip)) {
                sg.DrawImage(first, new Rectangle(0, 0, wbX, 20), new Rectangle(0, sideBlankY, wbX, 20), GraphicsUnit.Pixel);
              }
              for (int y = sideBlankY; y < totalH - footerH; y += 20) {
                int ch = Math.Min(20, (totalH - footerH) - y);
                g.DrawImage(strip, new Rectangle(0, y, wbX, ch), new Rectangle(0, 0, wbX, ch), GraphicsUnit.Pixel);
              }
            }
            g.DrawImage(first, new Rectangle(0, totalH - footerH, wbX, footerH), new Rectangle(0, first.Height - footerH, wbX, footerH), GraphicsUnit.Pixel);
          }
          // Limpa a faixa da barra de rolagem do WebBrowser no print completo
          if (viewW > contentW) {
            using (var sb = new SolidBrush(Color.FromArgb(5, 5, 5))) {
              g.FillRectangle(sb, wbX + contentW, wbY, viewW - contentW, docH);
            }
          }
          tall.Save(Path.Combine(outDir, "06-ferramentas-uteis-completo.png"), ImageFormat.Png);
          Log("SHOT 06-ferramentas-uteis-completo.png " + tall.Width + "x" + tall.Height + " solid=False title=Ferramentas Completo");
        }
        wb.Document.Window.ScrollTo(0, 0);
        Pump(200);
      }
    } catch (Exception ex) {
      Log("TOOLS_STITCH_ERR " + ex.GetType().Name + ": " + ex.Message);
    }
  }

  private static bool CaptureActivationAndActivate(string keygenPath, string outDir) {
    string key = null;
    try {
      var kgAsm = Assembly.Load(File.ReadAllBytes(keygenPath));
      using (var stream = kgAsm.GetManifestResourceStream("WasKeygen.Keys")) {
        if (stream == null) { Log("ACT_NO_KEY_RES"); return false; }
        using (var reader = new StreamReader(stream)) key = reader.ReadLine();
      }
    } catch (Exception ex) {
      Log("ACT_LOAD_KEY_ERR " + ex.Message);
      return false;
    }

    bool done = false;
    EventHandler onIdle = null;
    onIdle = delegate {
      if (done) return;
      foreach (Form form in Application.OpenForms) {
        if (form.Text != "Ativar WAS A SENDER" || !form.Visible) continue;
        TextBox input = null; Button button = null;
        foreach (Control c in form.Controls) {
          if (c is TextBox) input = (TextBox)c;
          if (c is Button && c.Text == "Ativar") button = (Button)c;
        }
        if (input != null && button != null) {
          done = true;
          Application.Idle -= onIdle;
          // Captura com o campo de chave VAZIO (nunca expõe chave real)
          input.Text = "";
          Pump(250);
          SaveShot(form, Path.Combine(outDir, "01-ativacao-licenca.png"));
          input.Text = key;
          button.PerformClick();
        }
        break;
      }
    };
    Application.Idle += onIdle;
    bool ok = LicenseGate.EnsureActivated() && done && LicenseGate.IsActive();
    Log("ACT_RESULT=" + ok);
    return ok;
  }

  private static Form TryInstantiate(Type t, Form main, object[] preferredArgs) {
    if (preferredArgs != null) {
      try { return (Form)Activator.CreateInstance(t, preferredArgs); } catch { }
    }
    var ctors = t.GetConstructors(BindingFlags.Public | BindingFlags.Instance);
    Array.Sort(ctors, (a, b) => a.GetParameters().Length.CompareTo(b.GetParameters().Length));
    foreach (var ctor in ctors) {
      for (int pass = 0; pass < 2; pass++) {
        try {
          var ps = ctor.GetParameters();
          var a = new object[ps.Length];
          bool ok = true;
          for (int i = 0; i < ps.Length; i++) {
            var pt = ps[i].ParameterType;
            if (preferredArgs != null && i < preferredArgs.Length && (preferredArgs[i] == null || pt.IsInstanceOfType(preferredArgs[i]))) {
              a[i] = preferredArgs[i];
            } else if (pt.IsInstanceOfType(main)) {
              a[i] = main;
            } else if (pt == typeof(string)) {
              a[i] = "";
            } else if (pt == typeof(string[])) {
              a[i] = new string[0];
            } else if (pt == typeof(bool)) {
              a[i] = false;
            } else if (pt.IsValueType) {
              a[i] = Activator.CreateInstance(pt);
            } else if (pass == 0) {
              a[i] = null;
            } else if (pt.IsGenericType && pt.GetGenericTypeDefinition() == typeof(List<>)) {
              a[i] = Activator.CreateInstance(pt);
            } else if (pt.GetConstructor(Type.EmptyTypes) != null && !typeof(Control).IsAssignableFrom(pt)) {
              try { a[i] = Activator.CreateInstance(pt); } catch { a[i] = null; }
            } else {
              a[i] = null;
            }
          }
          if (!ok) continue;
          return (Form)ctor.Invoke(a);
        } catch { }
      }
    }
    return null;
  }

  private static void CaptureTool(Assembly asm, Form main, string typeName, object[] ctorArgs, string outDir, string file, Action<Form, string> extra) {
    Form f = null;
    try {
      Log("OPEN_TOOL " + typeName);
      var t = asm.GetType(typeName, false);
      if (t == null) { Log("SKIP missing " + typeName); return; }
      f = TryInstantiate(t, main, ctorArgs);
      if (f == null) { Log("SKIP ctor_fail " + typeName); return; }
      f.StartPosition = FormStartPosition.Manual;
      f.Location = new Point(20, 20);
      f.Show();
      DarkGreenTheme.Apply(f);
      Pump(700);
      if (f.IsDisposed || !f.IsHandleCreated) { Log("SKIP closed " + typeName); return; }
      // Evita que janelas pequenas fiquem cortadas se o tema redimensionou
      if (extra != null) {
        extra(f, outDir);
      } else {
        SaveShot(f, Path.Combine(outDir, file));
      }
    } catch (Exception ex) {
      Log("ERR " + typeName + ": " + ex.GetType().Name + ": " + ex.Message);
    } finally {
      if (f != null) {
        try { f.Close(); } catch { }
        try { f.Dispose(); } catch { }
      }
      CloseExtraForms(main);
      if (main != null && !main.IsDisposed && !main.Visible) {
        try { main.Show(); } catch { }
      }
      Pump(120);
    }
  }

  private static T FindFirst<T>(Control root) where T : Control {
    if (root == null) return null;
    if (root is T) return (T)root;
    foreach (Control c in root.Controls) {
      T r = FindFirst<T>(c);
      if (r != null) return r;
    }
    return null;
  }

  private static void CaptureAllTabs(Form f, string outDir, string[] files) {
    var tc = FindFirst<TabControl>(f);
    if (tc == null || tc.TabPages.Count == 0) {
      SaveShot(f, Path.Combine(outDir, files[0]));
      return;
    }
    for (int i = 0; i < tc.TabPages.Count && i < files.Length; i++) {
      tc.SelectedIndex = i;
      DarkGreenTheme.Apply(f);
      Pump(400);
      SaveShot(f, Path.Combine(outDir, files[i]));
    }
  }

  private static void CaptureWarmerSteps(Form f, string outDir, string prefix, string label) {
    SaveShot(f, Path.Combine(outDir, prefix + "-" + label + "-passo-1.png"));
    try {
      var wiz = GetField(f, "stepWizardControl1");
      if (wiz == null) return;
      var pagesObj = wiz.GetType().GetProperty("Pages");
      var selProp = wiz.GetType().GetProperty("SelectedPage");
      if (pagesObj == null || selProp == null) return;
      var pages = pagesObj.GetValue(wiz, null) as IList;
      if (pages == null) return;
      Log("WARMER_PAGES count=" + pages.Count);
      for (int i = 1; i < pages.Count && i < 6; i++) {
        try {
          selProp.SetValue(wiz, pages[i], null);
          DarkGreenTheme.Apply(f);
          Pump(450);
          SaveShot(f, Path.Combine(outDir, prefix + "-" + label + "-passo-" + (i + 1) + ".png"));
        } catch (Exception ex) { Log("WARMER_STEP_ERR " + i + ": " + ex.Message); }
      }
    } catch (Exception ex) { Log("WARMER_ERR " + ex.Message); }
  }

  [STAThread]
  public static int Main(string[] args) {
    string outDir = args[0];
    string keygenPath = args[1];
    _log = new StreamWriter(Path.Combine(outDir, "capture.log"), false, Encoding.UTF8);
    Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
    Application.ThreadException += (s, e) => Log("THREAD_EX " + e.Exception.GetType().Name + ": " + e.Exception.Message);
    AppDomain.CurrentDomain.UnhandledException += (s, e) => Log("UNHANDLED_EX " + e.ExceptionObject);

    var dialogTimer = new System.Threading.Timer(_ => { try { CloseOwnDialogs(); } catch { } }, null, 1200, 450);
    var watchdog = new System.Threading.Timer(_ => { Log("WATCHDOG_EXIT"); Environment.Exit(0); }, null, 240000, Timeout.Infinite);

    try {
      Application.EnableVisualStyles();
      Application.SetCompatibleTextRenderingDefault(false);
      TrySetResolution(1920, 1080);
      using (var g = Graphics.FromHwnd(IntPtr.Zero)) {
        Log("SCREEN=" + Screen.PrimaryScreen.Bounds + " WA=" + Screen.PrimaryScreen.WorkingArea + " DPI=" + g.DpiX + "x" + g.DpiY + " BIT=" + (IntPtr.Size * 8));
      }

      // 1. Tela real de ativação (campo vazio) + ativação em seguida
      CaptureActivationAndActivate(keygenPath, outDir);

      // 2. Inicializa tema e janela principal
      DarkGreenTheme.Bootstrap();
      var asm = Assembly.LoadFrom(Path.Combine(Application.StartupPath, "WAS A SENDER.exe"));
      var mainType = asm.GetType("WASender.WaSenderForm");
      Form main = (Form)Activator.CreateInstance(mainType, new object[] { new string[0] });
      main.StartPosition = FormStartPosition.Manual;
      main.Location = new Point(0, 0);
      main.Show();
      Pump(1800);

      // Define tamanho amplo e equilibrado (1440x860 ou área útil disponível)
      var wa = Screen.PrimaryScreen.WorkingArea;
      int mw = Math.Min(1440, wa.Width);
      int mh = Math.Min(860, wa.Height);
      main.WindowState = FormWindowState.Normal;
      main.Size = new Size(mw, mh);
      main.Location = new Point(0, 0);
      Pump(900);

      // Telas principais
      SaveShot(main, Path.Combine(outDir, "02-envio-individual.png"));

      ClickSidebar(main, "Grupos");
      Pump(750);
      SaveShot(main, Path.Combine(outDir, "03-envio-grupos.png"));

      CaptureToolsDashboard(main, outDir);

      ClickSidebar(main, ".wasmsg");
      Pump(650);
      SaveShot(main, Path.Combine(outDir, "07-suporte-e-wasmsg.png"));

      // Contas & Configurações (menu lateral)
      CaptureTool(asm, main, "WASender.ManageAccounts", new object[0], outDir, "08-contas-e-proxies.png", null);
      CaptureTool(asm, main, "WASender.AddAccount", new object[] { null }, outDir, "09-adicionar-conta.png", null);
      CaptureTool(asm, main, "WASender.AccountSettings", new object[] { "" }, outDir, "10-configuracoes-conta-proxy.png", null);
      CaptureTool(asm, main, "WASender.GeneralSettings", new object[0], outDir, null, (f, dir) =>
        CaptureAllTabs(f, dir, new[] {
          "11-configuracoes-aba-geral.png",
          "12-configuracoes-aba-envio.png",
          "13-configuracoes-aba-google-maps.png"
        }));
      CaptureTool(asm, main, "WASender.BlockList", new object[0], outDir, "14-lista-de-bloqueios.png", null);
      CaptureTool(asm, main, "WASender.About", new object[] { null }, outDir, "15-sobre-a-licenca.png", null);

      // Todas as 20 ferramentas do catálogo
      // Extratores (1-5)
      CaptureTool(asm, main, "WASender.GetGroupMember", new object[] { main }, outDir, "16-ferramenta-01-extrair-membros-grupos.png", null);
      CaptureTool(asm, main, "WASender.ContactGrabber", new object[] { main }, outDir, "17-ferramenta-02-extrair-lista-contatos.png", null);
      CaptureTool(asm, main, "WASender.GrabGroupActiveMembers", new object[] { main }, outDir, "18-ferramenta-03-extrair-membros-ativos.png", null);
      CaptureTool(asm, main, "WASender.GrabChatList", new object[] { main }, outDir, "19-ferramenta-04-extrair-lista-conversas.png", null);
      CaptureTool(asm, main, "WASender.GetPollResults", new object[] { main }, outDir, "20-ferramenta-05-relatorio-enquetes.png", null);

      // Grupos (6-10)
      CaptureTool(asm, main, "WASender.GrabGroupLinks", new object[] { main }, outDir, "21-ferramenta-06-links-grupos-web.png", null);
      CaptureTool(asm, main, "WASender.GroupsJoiner", new object[] { main, null }, outDir, "22-ferramenta-07-entrar-grupos-auto.png", null);
      CaptureTool(asm, main, "WASender.GroupMemberAdder", new object[] { main }, outDir, "23-ferramenta-08-adicionar-membros-massa.png", null);
      CaptureTool(asm, main, "WASender.GroupFinder", new object[] { main }, outDir, "24-ferramenta-09-localizador-grupos.png", null);
      CaptureTool(asm, main, "WASender.GroupGenerator", new object[] { main }, outDir, "25-ferramenta-10-gerador-grupos-massa.png", null);

      // Automações e Filtros (11-15)
      CaptureTool(asm, main, "WaAutoReplyBot.WaAutoReplyForm", new object[] { main, false }, outDir, "26-ferramenta-11-bot-resposta-automatica.png", null);
      CaptureTool(asm, main, "WASender.NumberFilter", new object[] { main }, outDir, "27-ferramenta-12-filtro-de-numeros.png", null);
      CaptureTool(asm, main, "WASender.Warmer", new object[] { main, false }, outDir, null, (f, dir) =>
        CaptureWarmerSteps(f, dir, "28-ferramenta-13", "aquecedor-contas"));
      CaptureTool(asm, main, "WASender.Warmer", new object[] { main, true }, outDir, null, (f, dir) =>
        CaptureWarmerSteps(f, dir, "29-ferramenta-14", "aquecedor-grupos"));
      CaptureTool(asm, main, "WASender.GoogleCSVGenerator", new object[] { main }, outDir, "30-ferramenta-15-gerador-csv-google.png", null);

      // Geração de Leads (16-20)
      CaptureTool(asm, main, "WASender.GmExtractorForm", new object[] { main }, outDir, "31-ferramenta-16-extrator-google-maps.png", null);
      CaptureTool(asm, main, "WASender.WebScrapper", new object[] { main }, outDir, "32-ferramenta-17-extrator-email-telefone.png", null);
      CaptureTool(asm, main, "WASender.SocialMediaExtractor", new object[] { main }, outDir, "33-ferramenta-18-extrator-redes-sociais.png", null);
      CaptureTool(asm, main, "WASender.GroupLinkVerify", new object[] { main }, outDir, "34-ferramenta-19-verificador-links-grupo.png", null);
      CaptureTool(asm, main, "WASender.AllSchedules", new object[] { main }, outDir, "35-ferramenta-20-agendamentos-de-envio.png", null);

      // Subtelas e modais auxiliares
      CaptureTool(asm, main, "WaAutoReplyBot.AddRule", null, outDir, "36-modal-bot-adicionar-regra.png", null);
      CaptureTool(asm, main, "WaAutoReplyBot.AddMessage", null, outDir, "37-modal-bot-adicionar-mensagem.png", null);
      CaptureTool(asm, main, "WASender.AddPoll", null, outDir, "38-modal-adicionar-enquete.png", null);
      CaptureTool(asm, main, "WASender.AddCaption", null, outDir, "39-modal-adicionar-legenda.png", null);
      CaptureTool(asm, main, "WASender.AddLocation", null, outDir, "40-modal-anexar-localizacao.png", null);
      CaptureTool(asm, main, "WASender.AttachContact", null, outDir, "41-modal-anexar-contato.png", null);
      CaptureTool(asm, main, "WASender.KeyMarker", null, outDir, "42-modal-marcadores-chave.png", null);
      CaptureTool(asm, main, "WASender.AddKeyMarker", null, outDir, "43-modal-adicionar-marcador-chave.png", null);
      CaptureTool(asm, main, "WASender.BuiltInVariable", null, outDir, "44-modal-variaveis-integradas.png", null);
      CaptureTool(asm, main, "WASender.PasteNumber", null, outDir, "45-modal-colar-numeros.png", null);
      CaptureTool(asm, main, "WASender.GenerateNumbers", null, outDir, "46-modal-gerar-numeros.png", null);
      CaptureTool(asm, main, "WASender.CountryCodeInput", null, outDir, "47-modal-codigo-pais-ddi.png", null);
      CaptureTool(asm, main, "WASender.QuickFilter", null, outDir, "48-modal-filtro-rapido.png", null);
      CaptureTool(asm, main, "WASender.FriendlyNumbers", null, outDir, "49-modal-numeros-amigos.png", null);
      CaptureTool(asm, main, "WASender.GenerateRandomNames", null, outDir, "50-modal-gerar-nomes-aleatorios.png", null);
      CaptureTool(asm, main, "WASender.ChooseGroup", null, outDir, "51-modal-escolher-grupo.png", null);
      CaptureTool(asm, main, "WASender.SelectLabel", null, outDir, "52-modal-selecionar-etiqueta.png", null);
      CaptureTool(asm, main, "WASender.ScheduleSingle", null, outDir, "53-modal-agendar-envio.png", null);
      CaptureTool(asm, main, "WASender.SingleLauncher", null, outDir, "54-modal-iniciar-campanha-individual.png", null);
      CaptureTool(asm, main, "WASender.GroupLauncher", null, outDir, "55-modal-iniciar-campanha-grupos.png", null);
      CaptureTool(asm, main, "WASender.BusinessExtractor", null, outDir, "56-modal-extrator-business.png", null);
      CaptureTool(asm, main, "WASender.GMapExtractor", new object[] { main }, outDir, "57-modal-extrator-gmaps-classico.png", null);
      CaptureTool(asm, main, "WASender.AddButton", null, outDir, "58-modal-adicionar-botao.png", null);
      CaptureTool(asm, main, "WASender.ButtonHolder", null, outDir, "59-modal-botoes-mensagem.png", null);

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
}
'@ | Set-Content -LiteralPath $src -Encoding utf8

$compiled = & $csc /nologo /utf8output /platform:x86 /target:exe /out:$exe `
  /reference:System.dll /reference:System.Drawing.dll /reference:System.Windows.Forms.dll `
  /reference:$visualDll /reference:$licDll $src 2>&1
if ($LASTEXITCODE -ne 0) {
  $compiled | ForEach-Object { Write-Host ("::error title=Compilação Shots::$_") }
  throw 'Falha ao compilar CaptureAllShots.'
}

try {
  if (Test-Path -LiteralPath $origCfg) { Copy-Item -LiteralPath $origCfg -Destination $cfg -Force }
  $psi = New-Object System.Diagnostics.ProcessStartInfo
  $psi.FileName = $exe
  $psi.Arguments = "`"$outDir`" `"$keygen`""
  $psi.WorkingDirectory = $app
  $psi.UseShellExecute = $false
  $p = [System.Diagnostics.Process]::Start($psi)
  if (-not $p.WaitForExit(300000)) {
    Write-Host '::warning title=Capturas Completas::Timeout 300s atingido.'
    try { $p.Kill() } catch {}
  }
  $pngs = @(Get-ChildItem -LiteralPath $outDir -Filter '*.png' -ErrorAction SilentlyContinue | Sort-Object Name)
  Write-Host "::notice title=Capturas::Gerados $($pngs.Count) screenshots."
  if ($pngs.Count -eq 0) { throw 'Nenhum screenshot gerado.' }
} finally {
  Remove-Item -LiteralPath $exe,$cfg -Force -ErrorAction SilentlyContinue
  Remove-Item -LiteralPath $settingsDir -Recurse -Force -ErrorAction SilentlyContinue
}
