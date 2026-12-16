using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Text;
using System.Threading;
using System.Windows.Forms;
using System.Runtime.InteropServices;

// Starts the real application and captures its windows (main screen and each section)
// so the presentation can be reviewed from evidence. Read-only.
public static class WasAppShots {
    [StructLayout(LayoutKind.Sequential)] private struct RECT { public int Left, Top, Right, Bottom; }
    private delegate bool EnumProc(IntPtr handle, IntPtr state);
    [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr handle, out RECT rect);
    [DllImport("user32.dll")] private static extern bool SetForegroundWindow(IntPtr handle);
    [DllImport("user32.dll")] private static extern bool ShowWindow(IntPtr handle, int command);
    [DllImport("user32.dll")] private static extern bool MoveWindow(IntPtr handle, int x, int y, int width, int height, bool repaint);
    [DllImport("user32.dll")] private static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] private static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] private static extern void mouse_event(uint flags, uint dx, uint dy, uint data, IntPtr extra);
    [DllImport("user32.dll")] private static extern bool EnumWindows(EnumProc callback, IntPtr state);
    [DllImport("user32.dll")] private static extern uint GetWindowThreadProcessId(IntPtr handle, out uint processId);
    [DllImport("user32.dll")] private static extern bool IsWindowVisible(IntPtr handle);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] private static extern int GetWindowText(IntPtr handle, StringBuilder text, int count);

    [STAThread]
    public static int Main(string[] args) {
        string exe = args[0];
        string outDir = args[1];
        int tabs = args.Length > 2 ? int.Parse(args[2]) : 3;
        Directory.CreateDirectory(outDir);
        var log = new StringBuilder();
        try { SetProcessDPIAware(); } catch { }
        Process process = null;
        int code = 0;
        try {
            process = Process.Start(new ProcessStartInfo(exe) { WorkingDirectory = Path.GetDirectoryName(exe), UseShellExecute = true });
            IntPtr handle = IntPtr.Zero;
            RECT rect = new RECT();
            var watch = Stopwatch.StartNew();
            while (watch.ElapsedMilliseconds < 90000) {
                Thread.Sleep(700);
                if (process == null || process.HasExited) { log.AppendLine("processo encerrou durante a espera"); code = 1; break; }
                handle = FindWindow(process.Id, log);
                if (handle == IntPtr.Zero) continue;
                if (!GetWindowRect(handle, out rect)) continue;
                if (rect.Right - rect.Left < 300 || rect.Bottom - rect.Top < 200) continue;
                break;
            }
            if (handle == IntPtr.Zero) { log.AppendLine("janela principal não localizada"); code = 1; }
            else {
                int width = Math.Min(rect.Right - rect.Left, 1330);
                int height = Math.Min(rect.Bottom - rect.Top, Screen.PrimaryScreen.WorkingArea.Height);
                MoveWindow(handle, 0, 0, width, height, true);
                ShowWindow(handle, 9);
                SetForegroundWindow(handle);
                Thread.Sleep(5000);
                Capture(handle, Path.Combine(outDir, "00-janela-principal.png"), log);
                // The original window keeps its sections on a vertical rail on the left.
                for (int i = 0; i < tabs; i++) {
                    try {
                        if (!GetWindowRect(handle, out rect)) throw new InvalidOperationException("sem retângulo para clicar");
                        SetForegroundWindow(handle);
                        Thread.Sleep(500);
                        int railX = rect.Left + 31;
                        int railY = rect.Top + 91 + (46 * i);
                        SetCursorPos(railX, railY);
                        Thread.Sleep(200);
                        mouse_event(0x0002, 0, 0, 0, IntPtr.Zero);
                        mouse_event(0x0004, 0, 0, 0, IntPtr.Zero);
                        Thread.Sleep(3500);
                        Capture(handle, Path.Combine(outDir, "secao-" + (i + 1).ToString("00") + ".png"), log);
                        log.AppendLine("clique na seção " + (i + 1) + " em " + railX + "," + railY);
                    } catch (Exception error) { log.AppendLine("falha na seção " + (i + 1) + ": " + error.Message); }
                }
            }
        } catch (Exception error) {
            log.AppendLine("falha: " + error.Message);
            code = 1;
        } finally {
            try { if (process != null && !process.HasExited) { process.CloseMainWindow(); Thread.Sleep(1500); } } catch { }
            try { if (process != null && !process.HasExited) process.Kill(); } catch { }
        }
        File.WriteAllText(Path.Combine(outDir, "captura.txt"), log.ToString(), new UTF8Encoding(false));
        Console.WriteLine(log.ToString());
        return code;
    }

    private static IntPtr FindWindow(int processId, StringBuilder log) {
        IntPtr found = IntPtr.Zero;
        int bestArea = 0;
        EnumWindows(delegate(IntPtr handle, IntPtr state) {
            uint owner;
            GetWindowThreadProcessId(handle, out owner);
            if (owner != (uint)processId) return true;
            if (!IsWindowVisible(handle)) return true;
            RECT current;
            if (!GetWindowRect(handle, out current)) return true;
            int area = (current.Right - current.Left) * (current.Bottom - current.Top);
            if (area <= bestArea) return true;
            var title = new StringBuilder(256);
            GetWindowText(handle, title, title.Capacity);
            if (title.Length == 0) return true;
            bestArea = area;
            found = handle;
            return true;
        }, IntPtr.Zero);
        return found;
    }

    private static void Capture(IntPtr handle, string path, StringBuilder log) {
        try {
            RECT rect;
            if (!GetWindowRect(handle, out rect)) { log.AppendLine("sem retângulo: " + path); return; }
            int width = rect.Right - rect.Left;
            int height = rect.Bottom - rect.Top;
            if (width <= 0 || height <= 0) { log.AppendLine("janela sem área: " + path); return; }
            using (var bitmap = new Bitmap(width, height))
            using (var graphics = Graphics.FromImage(bitmap)) {
                graphics.CopyFromScreen(rect.Left, rect.Top, 0, 0, new Size(width, height));
                bitmap.Save(path, ImageFormat.Png);
            }
            log.AppendLine("captura: " + Path.GetFileName(path) + " " + width + "x" + height);
        } catch (Exception error) { log.AppendLine("falha ao capturar " + path + ": " + error.Message); }
    }
}
