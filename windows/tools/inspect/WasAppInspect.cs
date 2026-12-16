using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

// Read-only inspection of the real WAS A SENDER window: control tree, field names,
// grid columns, tab pages and pixel screenshots of every tab. Nothing is modified.
public static class WasAppInspect {
    private static readonly Dictionary<Control, string> Fields = new Dictionary<Control, string>();
    private static readonly StringBuilder Json = new StringBuilder();
    private static readonly StringBuilder Report = new StringBuilder();

    [DllImport("user32.dll")] private static extern bool SetForegroundWindow(IntPtr handle);
    [DllImport("user32.dll")] private static extern bool ShowWindow(IntPtr handle, int command);
    [DllImport("user32.dll")] private static extern bool SetWindowPos(IntPtr handle, IntPtr after, int x, int y, int cx, int cy, uint flags);

    private static void Text(string value) {
        if (value == null) { Json.Append("null"); return; }
        Json.Append('"');
        foreach (char c in value) {
            if (c == '"' || c == '\\') Json.Append('\\').Append(c);
            else if (c == '\n') Json.Append("\\n");
            else if (c == '\r') Json.Append("\\r");
            else if (c == '\t') Json.Append("\\t");
            else if (c < 32) Json.Append("\\u").Append(((int)c).ToString("x4"));
            else Json.Append(c);
        }
        Json.Append('"');
    }

    private static string Key(string value) { return value == null ? "" : value.Replace("\r", " ").Replace("\n", " ").Trim(); }

    private static string FieldName(Control control) {
        string name;
        return Fields.TryGetValue(control, out name) ? name : "";
    }

    private static string PathOf(Control control) {
        var parts = new List<string>();
        for (var current = control; current != null && parts.Count < 6; current = current.Parent) parts.Add(current.Name);
        parts.Reverse();
        return string.Join(" > ", parts.ToArray());
    }

    private static void Walk(Control parent, int depth) {
        foreach (Control child in parent.Controls) {
            Json.Append("{\"depth\":").Append(depth);
            Json.Append(",\"field\":"); Text(FieldName(child));
            Json.Append(",\"name\":"); Text(child.Name);
            Json.Append(",\"type\":"); Text(child.GetType().FullName);
            Json.Append(",\"text\":"); Text(Key(child.Text).Length > 160 ? Key(child.Text).Substring(0, 160) : Key(child.Text));
            Json.Append(",\"parent\":"); Text(child.Parent == null ? "" : child.Parent.Name);
            Json.Append(",\"path\":"); Text(PathOf(child));
            Json.Append(",\"bounds\":").Append('"').Append(child.Bounds.X).Append(',').Append(child.Bounds.Y).Append(',').Append(child.Bounds.Width).Append(',').Append(child.Bounds.Height).Append('"');
            Json.Append(",\"anchor\":").Append('"').Append(child.Anchor).Append('"');
            Json.Append(",\"dock\":").Append('"').Append(child.Dock).Append('"');
            Json.Append(",\"visible\":").Append(child.Visible ? "true" : "false");
            Json.Append(",\"enabled\":").Append(child.Enabled ? "true" : "false");
            var grid = child as DataGridView;
            if (grid != null) {
                Json.Append(",\"columns\":[");
                for (int i = 0; i < grid.Columns.Count; i++) {
                    if (i > 0) Json.Append(',');
                    Json.Append("{\"index\":").Append(i).Append(",\"name\":");
                    Text(grid.Columns[i].Name);
                    Json.Append(",\"header\":");
                    Text(Key(grid.Columns[i].HeaderText));
                    Json.Append(",\"width\":").Append(grid.Columns[i].Width).Append('}');
                }
                Json.Append(']');
                Json.Append(",\"realRows\":").Append(grid.Rows.Count - (grid.AllowUserToAddRows ? 1 : 0));
            }
            Json.Append('}').Append('\n');
            Walk(child, depth + 1);
        }
    }

    private static IEnumerable<T> All<T>(Control root) where T : Control {
        foreach (Control child in root.Controls) {
            var match = child as T;
            if (match != null) yield return match;
            foreach (var nested in All<T>(child)) yield return nested;
        }
    }

    private static string Safe(string value) {
        var builder = new StringBuilder();
        foreach (char c in (value ?? "")) builder.Append(char.IsLetterOrDigit(c) ? c : '-');
        var text = builder.ToString().Trim('-');
        while (text.Contains("--")) text = text.Replace("--", "-");
        if (text.Length > 40) text = text.Substring(0, 40);
        return text.Length == 0 ? "tela" : text;
    }

    private static Bitmap Capture(Form form) {
        try {
            var bitmap = new Bitmap(form.Width, form.Height);
            using (var graphics = Graphics.FromImage(bitmap)) {
                try { graphics.CopyFromScreen(form.Location, new Point(0, 0), form.Size); }
                catch { form.DrawToBitmap(bitmap, new Rectangle(Point.Empty, form.Size)); }
            }
            return bitmap;
        } catch { return null; }
    }

    private static void Save(Bitmap bitmap, string path) {
        if (bitmap == null) { Report.AppendLine("captura indisponível: " + path); return; }
        using (bitmap) bitmap.Save(path, ImageFormat.Png);
        Report.AppendLine("captura: " + Path.GetFileName(path) + " " + bitmap.Width + "x" + bitmap.Height);
    }

    private static void Pump(int milliseconds) {
        var watch = Stopwatch.StartNew();
        while (watch.ElapsedMilliseconds < milliseconds) { Application.DoEvents(); System.Threading.Thread.Sleep(25); }
    }

    [STAThread]
    public static int Main(string[] args) {
        string exe = args[0];
        string outDir = args[1];
        Directory.CreateDirectory(outDir);
        var shots = Path.Combine(outDir, "shots");
        Directory.CreateDirectory(shots);
        // A watchdog keeps the inspection short even if an original dialog blocks Show().
        var watchdog = new System.Threading.Thread(delegate() {
            System.Threading.Thread.Sleep(150000);
            try { File.AppendAllText(Path.Combine(outDir, "run.txt"), "vigia: tempo esgotado\n"); } catch { }
            Console.WriteLine("vigia: tempo esgotado");
            Environment.Exit(3);
        });
        watchdog.IsBackground = true;
        watchdog.Start();
        Form form = null;
        try {
            var assembly = Assembly.LoadFrom(exe);
            var type = assembly.GetType("WASender.WaSenderForm", true);
            form = (Form)Activator.CreateInstance(type, new object[] { new string[0] });
            foreach (var field in type.GetFields(BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public)) {
                Control control = null;
                try { control = field.GetValue(form) as Control; } catch { }
                if (control != null && !Fields.ContainsKey(control)) Fields[control] = field.Name;
            }
            Json.Append("{\n\"exe\":"); Text(exe);
            Json.Append(",\n\"generatedAt\":"); Text(DateTime.Now.ToString("s"));
            Json.Append(",\n\"version\":"); Text(assembly.GetName().Version == null ? "" : assembly.GetName().Version.ToString());
            Json.Append(",\n\"form\":{\"type\":"); Text(type.FullName);
            Json.Append(",\"text\":"); Text(Key(form.Text));
            Json.Append(",\"size\":\"").Append(form.Width).Append('x').Append(form.Height).Append('"');
            Json.Append(",\"client\":\"").Append(form.ClientSize.Width).Append('x').Append(form.ClientSize.Height).Append('"');
            Json.Append(",\"backColor\":\"").Append(form.BackColor.ToArgb().ToString("x8")).Append('"');
            Json.Append(",\"font\":\"").Append(form.Font.ToString().Replace("\"", "")).Append('"');
            Json.Append('}');
            Json.Append(",\n\"fields\":[");
            bool first = true;
            foreach (var field in type.GetFields(BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public)) {
                object value = null;
                try { value = field.GetValue(form); } catch { }
                if (!first) Json.Append(',');
                first = false;
                Json.Append("\n{\"name\":"); Text(field.Name);
                Json.Append(",\"type\":"); Text(field.FieldType.FullName);
                Json.Append(",\"control\":").Append(value is Control ? "true" : "false");
                var control = value as Control;
                if (control != null) { Json.Append(",\"text\":"); Text(Key(control.Text)); }
                Json.Append('}');
            }
            Json.Append("],\n\"tree\":[\n");
            Walk(form, 1);
            Json.Append("],\n\"tabs\":[");
            first = true;
            foreach (var tab in All<TabControl>(form)) {
                if (!first) Json.Append(',');
                first = false;
                Json.Append("\n{\"control\":"); Text(tab.Name);
                Json.Append(",\"field\":"); Text(FieldName(tab));
                Json.Append(",\"pages\":[");
                for (int i = 0; i < tab.TabPages.Count; i++) {
                    if (i > 0) Json.Append(',');
                    Json.Append("{\"index\":").Append(i).Append(",\"name\":");
                    Text(tab.TabPages[i].Name);
                    Json.Append(",\"text\":");
                    Text(Key(tab.TabPages[i].Text));
                    Json.Append(",\"visible\":").Append(tab.TabPages[i].Visible ? "true" : "false").Append('}');
                }
                Json.Append("]}");
            }
            Json.Append("],\n\"types\":[");
            first = true;
            foreach (var candidate in assembly.GetTypes()) {
                if (!first) Json.Append(',');
                first = false;
                Json.Append("\n{\"name\":"); Text(candidate.FullName);
                Json.Append(",\"base\":"); Text(candidate.BaseType == null ? "" : candidate.BaseType.FullName);
                Json.Append(",\"methods\":[");
                var names = new List<string>();
                try {
                    foreach (var method in candidate.GetMethods(BindingFlags.Instance | BindingFlags.Static | BindingFlags.NonPublic | BindingFlags.Public | BindingFlags.DeclaredOnly)) names.Add(method.Name);
                } catch { }
                names.Sort(StringComparer.Ordinal);
                for (int i = 0; i < names.Count; i++) {
                    if (i > 0) Json.Append(',');
                    Text(names[i]);
                }
                Json.Append("]}");
            }
            Json.Append("]\n}\n");
            File.WriteAllText(Path.Combine(outDir, "inspection.json"), Json.ToString(), new UTF8Encoding(false));

            // Screenshots: one per tab page of every tab container, plus the initial window.
            form.StartPosition = FormStartPosition.Manual;
            form.Location = new Point(0, 0);
            if (form.WindowState == FormWindowState.Maximized) form.WindowState = FormWindowState.Normal;
            if (form.Width < 1200) form.Width = 1200;
            if (form.Height < 800) form.Height = 800;
            form.ShowInTaskbar = false;
            form.Show();
            SetWindowPos(form.Handle, IntPtr.Zero, 0, 0, form.Width, form.Height, 0x0040 | 0x0010);
            ShowWindow(form.Handle, 5);
            SetForegroundWindow(form.Handle);
            Pump(6000);
            Save(Capture(form), Path.Combine(shots, "00-janela-principal.png"));

            int index = 1;
            foreach (var tab in All<TabControl>(form)) {
                for (int i = 0; i < tab.TabPages.Count; i++) {
                    try {
                        tab.SelectedIndex = i;
                        Pump(1500);
                        var name = "tab-" + index.ToString("00") + "-" + Safe(tab.Name) + "-" + i + "-" + Safe(tab.TabPages[i].Text) + ".png";
                        Save(Capture(form), Path.Combine(shots, name));
                        Report.AppendLine("aba: " + tab.Name + "[" + i + "] " + Key(tab.TabPages[i].Text));
                        index++;
                    } catch (Exception error) { Report.AppendLine("falha na aba " + tab.Name + "[" + i + "]: " + error.Message); }
                }
            }
            if (form.WindowState == FormWindowState.Maximized) { }
        } catch (Exception error) {
            File.WriteAllText(Path.Combine(outDir, "error.txt"), error.ToString(), new UTF8Encoding(false));
            Report.AppendLine("erro: " + error.Message);
            Console.WriteLine(error.ToString());
            if (form != null) { try { form.Dispose(); } catch { } }
            File.WriteAllText(Path.Combine(outDir, "run.txt"), Report.ToString(), new UTF8Encoding(false));
            return 1;
        }
        try { form.Close(); form.Dispose(); } catch { }
        File.WriteAllText(Path.Combine(outDir, "run.txt"), Report.ToString(), new UTF8Encoding(false));
        Console.WriteLine(Report.ToString());
        return 0;
    }
}
