using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;

// Starts the real application and captures its windows (main screen and each tab) so
// the presentation can be reviewed from evidence. Read-only: nothing is changed.
public static class WasAppShots {
    [StructLayout(LayoutKind.Sequential)] private struct RECT { public int Left, Top, Right, Bottom; }
    [DllImport("user32.dll")] private static extern bool GetWindowRect(IntPtr handle, out RECT rect);
    [DllImport("user32.dll")] private static extern bool SetForegroundWindow(IntPtr handle);
    [DllImport("user32.dll")] private static extern bool ShowWindow(IntPtr handle, int command);
    [DllImport("user32.dll")] private static extern bool MoveWindow(IntPtr handle, int x, int y, int width, int height, bool repaint);
    [DllImport("user32.dll")] private static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] private static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] private static extern void mouse_event(uint flags, uint dx, uint dy, uint data, IntPtr extra);

    [STAThread]
    public static int Main(string[] args) {
        string exe = args[0];
        string outDir = args[1];
        int tabs = args.Length > 2 ? int.Parse(args[2]) : 3;
        Directory.CreateDirectory(outDir);
        var log = new StringBuilder();
        try { SetProcessDPIAware(); } catch { }
        Process process = null;
        try {
            process = Process.Start(new ProcessStartInfo(exe) { WorkingDirectory = Path.GetDirectoryName(exe), UseShellExecute = true });
            IntPtr handle = IntPtr.Zero;
            var watch = Stopwatch.StartNew();
            while (watch.ElapsedMilliseconds < 60000) {
                Thread.Sleep(500);
                if (process == null || process.HasExited) { log.AppendLine("processo encerrou durante a espera"); break; }
                process.Refresh();
                if (process.MainWindowHandle != IntPtr.Zero) { handle = process.MainWindowHandle; break; }
            }
            if (handle == IntPtr.Zero) { log.AppendLine("janela principal não localizada"); }
            else {
                ShowWindow(handle, 3); // maximize so anchors lay the real layout out
                Thread.Sleep(1500);
                ShowWindow(handle, 9); // restore, then place at the top-left of the screen
                RECT rect;
                GetWindowRect(handle, out rect);
                int width = Math.Min(rect.Right - rect.Left, 1330);
                int height = Math.Min(rect.Bottom - rect.Top, Screen.PrimaryScreen.WorkingArea.Height);
                MoveWindow(handle, 0, 0, width, height, true);
                SetForegroundWindow(handle);
                Thread.Sleep(4000);
                Capture(handle, Path.Combine(outDir, "00-janela-principal.png"), log);
                // The original window keeps its sections on a vertical rail on the left.
                for (int i = 0; i < tabs; i++) {
                    try {
                        SetForegroundWindow(handle);
                        Thread.Sleep(400);
                        GetWindowRect(handle, out rect);
                        int railX = rect.Left + 31;
                        int railY = rect.Top + 91 + (46 * i);
                        SetCursorPos(railX, railY);
                        Thread.Sleep(150);
                        mouse_event(0x0002, 0, 0, 0, IntPtr.Zero);
                        mouse_event(0x0004, 0, 0, 0, IntPtr.Zero);
                        Thread.Sleep(3000);
                        Capture(handle, Path.Combine(outDir, "aba-" + (i + 1).ToString("00") + ".png"), log);
                        log.AppendLine("clique na seção " + (i + 1) + " em " + railX + "," + railY);
                    } catch (Exception error) { log.AppendLine("falha na aba " + (i + 1) + ": " + error.Message); }
                }
            }
        } catch (Exception error) {
            log.AppendLine("falha: " + error.Message);
            File.WriteAllText(Path.Combine(outDir, "captura.txt"), log.ToString(), new UTF8Encoding(false));
            return 1;
        } finally {
            try { if (process != null && !process.HasExited) { process.CloseMainWindow(); Thread.Sleep(1500); } } catch { }
            try { if (process != null && !process.HasExited) process.Kill(); } catch { }
        }
        File.WriteAllText(Path.Combine(outDir, "captura.txt"), log.ToString(), new UTF8Encoding(false));
        Console.WriteLine(log.ToString());
        return 0;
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
