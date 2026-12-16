using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;
using Microsoft.Win32;

namespace WasVisual {
    // Design tokens taken from the approved reference (index.html).
    public static class Palette {
        public static readonly Color Shell = ColorTranslator.FromHtml("#0C1210");
        public static readonly Color Base = ColorTranslator.FromHtml("#060A08");
        public static readonly Color Card = ColorTranslator.FromHtml("#151F1B");
        public static readonly Color CardDeep = ColorTranslator.FromHtml("#111916");
        public static readonly Color Input = ColorTranslator.FromHtml("#0E1411");
        public static readonly Color Border = ColorTranslator.FromHtml("#1F2E28");
        public static readonly Color BorderSoft = ColorTranslator.FromHtml("#26332D");
        public static readonly Color Accent = ColorTranslator.FromHtml("#1C5F45");
        public static readonly Color AccentBright = ColorTranslator.FromHtml("#237052");
        public static readonly Color AccentBorder = ColorTranslator.FromHtml("#3AA77C");
        public static readonly Color AccentSoft = ColorTranslator.FromHtml("#18443A");
        public static readonly Color Text = ColorTranslator.FromHtml("#E8EEEB");
        public static readonly Color Muted = ColorTranslator.FromHtml("#9AA8A2");
        public static readonly Color HeaderCell = ColorTranslator.FromHtml("#151D19");
        public static readonly Color GridLine = ColorTranslator.FromHtml("#1D2923");
    }

    public static class UiLog {
        private static readonly List<string> Entries = new List<string>();
        public static void Error(Exception error) {
            try {
                lock (Entries) {
                    if (Entries.Count > 200) Entries.RemoveAt(0);
                    Entries.Add(DateTime.Now.ToString("HH:mm:ss", CultureInfo.InvariantCulture) + " " + (error == null ? "erro" : error.GetType().Name + ": " + error.Message));
                }
            } catch { }
        }
        public static void Note(string message) {
            try {
                lock (Entries) {
                    if (Entries.Count > 200) Entries.RemoveAt(0);
                    Entries.Add(DateTime.Now.ToString("HH:mm:ss", CultureInfo.InvariantCulture) + " " + message);
                }
            } catch { }
        }
        public static string[] Snapshot() {
            lock (Entries) { return Entries.ToArray(); }
        }
    }

    internal static class Json {
        public static void Text(StringBuilder builder, string value) {
            if (value == null) { builder.Append("null"); return; }
            builder.Append('"');
            foreach (char c in value) {
                if (c == '"' || c == '\\') builder.Append('\\').Append(c);
                else if (c == '\n') builder.Append("\\n");
                else if (c == '\r') builder.Append("\\r");
                else if (c == '\t') builder.Append("\\t");
                else if (c < 32) builder.Append("\\u").Append(((int)c).ToString("x4", CultureInfo.InvariantCulture));
                else builder.Append(c);
            }
            builder.Append('"');
        }
        public static string Quote(string value) {
            var builder = new StringBuilder();
            Text(builder, value);
            return builder.ToString();
        }
    }

    // Executed once, before the first window is created, so the embedded page uses the
    // modern engine. Then it keeps every window on the approved palette.
    public static class WasUi {
        private static bool started;
        private static readonly object Sync = new object();

        public static void Bootstrap() {
            try {
                lock (Sync) {
                    if (started) return;
                    started = true;
                    EnableBrowserEmulation();
                    Application.Idle += HandleIdle;
                    UiLog.Note("Interface iniciada");
                }
            } catch (Exception error) { UiLog.Error(error); }
        }

        public static void Attach(Form main) {
            try { Bootstrap(); DarkGreenTheme.Attach(main); }
            catch (Exception error) { UiLog.Error(error); }
        }

        private static void EnableBrowserEmulation() {
            // The legacy WebBrowser control defaults to IE7 rendering; the approved
            // interface requires IE11. Only presentation is affected.
            string[] names = { "WAS A SENDER.exe", "DiasSender.exe" };
            try { names = new[] { Path.GetFileName(Application.ExecutablePath), "WAS A SENDER.exe", "DiasSender.exe" }; } catch { }
            foreach (string name in names) {
                if (String.IsNullOrEmpty(name)) continue;
                try {
                    using (RegistryKey key = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_BROWSER_EMULATION"))
                        if (key != null) key.SetValue(name, 11001, RegistryValueKind.DWord);
                    using (RegistryKey key = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_GPU_RENDERING"))
                        if (key != null) key.SetValue(name, 1, RegistryValueKind.DWord);
                } catch (Exception error) { UiLog.Error(error); }
            }
        }

        private static void HandleIdle(object sender, EventArgs e) {
            try {
                FormCollection forms = Application.OpenForms;
                foreach (Form form in forms) {
                    if (form == null || form.IsDisposed) continue;
                    DarkGreenTheme.Apply(form);
                    BindBrowsers(form);
                }
            } catch (InvalidOperationException) { } catch (Exception error) { UiLog.Error(error); }
        }

        private static void BindBrowsers(Control parent) {
            foreach (Control child in parent.Controls) {
                var browser = child as WebBrowser;
                if (browser != null && !(browser.ObjectForScripting is WasUiBridge)) {
                    try { browser.ObjectForScripting = new WasUiBridge(FindForm(parent)); UiLog.Note("Ponte de interface conectada"); }
                    catch (Exception error) { UiLog.Error(error); }
                }
                BindBrowsers(child);
            }
        }

        private static Form FindForm(Control control) {
            for (Control current = control; current != null; current = current.Parent) {
                var form = current as Form;
                if (form != null) return form;
            }
            return null;
        }
    }

    // Object exposed to the page as window.external. Every command reads or writes real
    // data of the running application; nothing is simulated.
    [ComVisible(true)]
    public sealed class WasUiBridge {
        private const string SettingsName = "ui-settings.json";
        private readonly Form host;
        private readonly string dataFolder;

        public WasUiBridge(Form host) : this(host, DefaultFolder()) { }

        public WasUiBridge(Form host, string dataFolder) {
            this.host = host;
            this.dataFolder = dataFolder;
        }

        public static string DefaultFolder() {
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
        }

        public string SettingsPath { get { return Path.Combine(dataFolder, SettingsName); } }

        public string Invoke(string command, string payload) {
            try {
                switch ((command ?? "").Trim().ToLowerInvariant()) {
                    case "status": return Status();
                    case "clipboard.copy": return Copy(payload);
                    case "open.url": return OpenUrl(payload);
                    case "open.datafolder": return OpenFolder(dataFolder);
                    case "open.folder": return OpenFolder(String.IsNullOrEmpty(payload) ? dataFolder : payload);
                    case "folder.pick": return PickFolder(payload);
                    case "settings.load": return LoadSettings();
                    case "settings.save": return SaveSettings(payload);
                    case "log.export": return ExportLog(payload);
                    case "cache.clear": return ClearCache();
                    case "window.focus": return FocusWindow(payload);
                    default: return Error("Comando desconhecido: " + command);
                }
            } catch (Exception error) {
                UiLog.Error(error);
                return Error(error.Message);
            }
        }

        private static string Error(string message) {
            return "{\"ok\":false,\"error\":" + Json.Quote(message) + "}";
        }

        private static string Ok(string extra) {
            return "{\"ok\":true" + (String.IsNullOrEmpty(extra) ? "" : "," + extra) + "}";
        }

        private string Status() {
            var builder = new StringBuilder();
            builder.Append("{\"ok\":true");
            builder.Append(",\"version\":").Append(Json.Quote(Version()));
            builder.Append(",\"exe\":").Append(Json.Quote(SafeExePath()));
            builder.Append(",\"os\":").Append(Json.Quote(OsName()));
            builder.Append(",\"dotnet\":").Append(Json.Quote(Environment.Version.ToString()));
            builder.Append(",\"dataFolder\":").Append(Json.Quote(dataFolder));
            builder.Append(",\"settingsPath\":").Append(Json.Quote(SettingsPath));
            builder.Append(",\"license\":").Append(Json.Quote(LicenseState()));
            builder.Append(",\"host\":").Append(Json.Quote(host == null ? "" : host.Text));
            builder.Append(",\"browsers\":[");
            List<Form> browsers = BrowserWindows();
            for (int i = 0; i < browsers.Count; i++) {
                if (i > 0) builder.Append(',');
                builder.Append("{\"title\":").Append(Json.Quote(SafeText(browsers[i])));
                builder.Append(",\"visible\":").Append(browsers[i].Visible ? "true" : "false");
                builder.Append(",\"process\":").Append(Json.Quote(SafeProcess()));
                builder.Append('}');
            }
            builder.Append("],\"forms\":[");
            FormCollection forms = Application.OpenForms;
            bool first = true;
            foreach (Form form in forms) {
                if (!first) builder.Append(',');
                first = false;
                builder.Append("{\"title\":").Append(Json.Quote(SafeText(form)));
                builder.Append(",\"type\":").Append(Json.Quote(form.GetType().FullName));
                builder.Append(",\"visible\":").Append(form.Visible ? "true" : "false").Append('}');
            }
            builder.Append("],\"errors\":[");
            string[] errors = UiLog.Snapshot();
            for (int i = 0; i < errors.Length; i++) {
                if (i > 0) builder.Append(',');
                builder.Append(Json.Quote(errors[i]));
            }
            builder.Append("]}");
            return builder.ToString();
        }

        private static string SafeText(Form form) {
            try { return form.Text; } catch { return ""; }
        }
        private static string SafeProcess() {
            try { return Process.GetCurrentProcess().Id.ToString(CultureInfo.InvariantCulture); } catch { return ""; }
        }
        private static string SafeExePath() {
            try { return Application.ExecutablePath; } catch { return ""; }
        }
        private static string Version() {
            try {
                var assembly = Assembly.GetEntryAssembly();
                if (assembly != null) {
                    string informational = null;
                    object[] attributes = assembly.GetCustomAttributes(typeof(AssemblyInformationalVersionAttribute), false);
                    if (attributes != null && attributes.Length > 0) informational = ((AssemblyInformationalVersionAttribute)attributes[0]).InformationalVersion;
                    if (!String.IsNullOrEmpty(informational)) return informational;
                    return assembly.GetName().Version.ToString();
                }
                return Application.ProductVersion;
            } catch { return ""; }
        }
        private static string OsName() {
            try { return Environment.OSVersion.VersionString.Replace("Microsoft Windows ", "Windows ") + (Environment.Is64BitOperatingSystem ? " 64 bits" : " 32 bits"); }
            catch { return Environment.OSVersion.VersionString; }
        }
        public static string LicenseState() {
            try {
                Type gate = null;
                foreach (Assembly assembly in AppDomain.CurrentDomain.GetAssemblies()) {
                    gate = assembly.GetType("WasLicensing.LicenseGate", false);
                    if (gate != null) break;
                }
                if (gate == null) {
                    string candidate = Path.Combine(Path.GetDirectoryName(SafeExePath()) ?? "", "WasLicensing.dll");
                    if (File.Exists(candidate)) gate = Assembly.LoadFrom(candidate).GetType("WasLicensing.LicenseGate", false);
                }
                if (gate == null) return "não informada";
                MethodInfo active = gate.GetMethod("IsActive", BindingFlags.Public | BindingFlags.Static, null, Type.EmptyTypes, null);
                if (active == null) return "não informada";
                object value = active.Invoke(null, null);
                return value is bool && (bool)value ? "Ativa" : "Inativa";
            } catch (Exception error) { UiLog.Error(error); return "não informada"; }
        }

        private static bool LooksLikeBrowser(Form form) {
            try {
                for (Type type = form.GetType(); type != null; type = type.BaseType) {
                    string name = type.FullName ?? "";
                    if (name.StartsWith("CefSharp.", StringComparison.Ordinal)) return true;
                    if (name == "WASender.Browser" || name == "WASender.WaSenderBrowser") return true;
                }
            } catch { }
            return false;
        }

        private List<Form> BrowserWindows() {
            var result = new List<Form>();
            try {
                FormCollection forms = Application.OpenForms;
                foreach (Form form in forms) {
                    if (form == host || form.IsDisposed) continue;
                    if (LooksLikeBrowser(form)) result.Add(form);
                }
            } catch (Exception error) { UiLog.Error(error); }
            return result;
        }

        private string FocusWindow(string payload) {
            int index;
            if (!Int32.TryParse((payload ?? "").Trim(), out index)) return Error("Janela inválida.");
            List<Form> browsers = BrowserWindows();
            if (index < 0 || index >= browsers.Count) return Error("A janela não está mais aberta.");
            Form target = browsers[index];
            return RunOnUi(delegate {
                try {
                    if (target.WindowState == FormWindowState.Minimized) target.WindowState = FormWindowState.Normal;
                    target.Show();
                    target.Activate();
                    target.BringToFront();
                    return Ok("\"title\":" + Json.Quote(SafeText(target)));
                } catch (Exception error) { return Error(error.Message); }
            });
        }

        private static string RunOnUi(Func<string> action) {
            Form owner = null;
            try { owner = Form.ActiveForm; } catch { }
            if (owner == null || !owner.InvokeRequired) return action();
            string result = null;
            owner.Invoke(new MethodInvoker(delegate { result = action(); }));
            return result;
        }

        private string Copy(string payload) {
            if (payload == null) payload = "";
            return RunOnUi(delegate {
                Clipboard.SetText(payload);
                return Ok("\"length\":" + payload.Length.ToString(CultureInfo.InvariantCulture));
            });
        }

        private string OpenUrl(string payload) {
            string url = (payload ?? "").Trim();
            if (url.Length == 0) return Error("Endereço vazio.");
            if (!(url.StartsWith("https://", StringComparison.OrdinalIgnoreCase) || url.StartsWith("http://", StringComparison.OrdinalIgnoreCase)))
                return Error("Somente endereços http e https são aceitos.");
            try {
                Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
                return Ok("\"url\":" + Json.Quote(url));
            } catch (Exception error) { UiLog.Error(error); return Error(error.Message); }
        }

        private static string OpenFolder(string folder) {
            try {
                if (String.IsNullOrEmpty(folder)) return Error("Pasta não informada.");
                Directory.CreateDirectory(folder);
                Process.Start(new ProcessStartInfo(folder) { UseShellExecute = true });
                return Ok("\"path\":" + Json.Quote(folder));
            } catch (Exception error) { UiLog.Error(error); return Error(error.Message); }
        }

        private string PickFolder(string payload) {
            return RunOnUi(delegate {
                using (var dialog = new FolderBrowserDialog()) {
                    dialog.Description = "Pasta padrão para relatórios, logs e anexos exportados";
                    dialog.ShowNewFolderButton = true;
                    if (!String.IsNullOrEmpty(payload) && Directory.Exists(payload)) dialog.SelectedPath = payload;
                    else if (!String.IsNullOrEmpty(dataFolder) && Directory.Exists(dataFolder)) dialog.SelectedPath = dataFolder;
                    if (dialog.ShowDialog(host) != DialogResult.OK) return Ok("\"path\":null");
                    return Ok("\"path\":" + Json.Quote(dialog.SelectedPath));
                }
            });
        }

        private string LoadSettings() {
            try {
                if (!File.Exists(SettingsPath)) return Ok("\"json\":null,\"path\":" + Json.Quote(SettingsPath));
                string json = File.ReadAllText(SettingsPath, Encoding.UTF8);
                if (json.Length > 512 * 1024) return Error("Arquivo de configurações grande demais.");
                return Ok("\"json\":" + Json.Quote(json) + ",\"path\":" + Json.Quote(SettingsPath));
            } catch (Exception error) { UiLog.Error(error); return Error(error.Message); }
        }

        private string SaveSettings(string payload) {
            try {
                if (String.IsNullOrEmpty(payload)) return Error("Nada para salvar.");
                if (payload.Length > 512 * 1024) return Error("Configurações grande demais.");
                Directory.CreateDirectory(dataFolder);
                string temp = SettingsPath + ".tmp";
                File.WriteAllText(temp, payload, new UTF8Encoding(false));
                if (File.Exists(SettingsPath)) File.Replace(temp, SettingsPath, null);
                else File.Move(temp, SettingsPath);
                return Ok("\"path\":" + Json.Quote(SettingsPath));
            } catch (Exception error) { UiLog.Error(error); return Error(error.Message); }
        }

        private string ClearCache() {
            try {
                string cache = Path.Combine(dataFolder, "ui-cache");
                long freed = 0;
                if (Directory.Exists(cache)) {
                    foreach (string file in Directory.GetFiles(cache, "*", SearchOption.AllDirectories)) {
                        try { freed += new FileInfo(file).Length; } catch { }
                    }
                    Directory.Delete(cache, true);
                }
                return Ok("\"freed\":" + Json.Quote(SizeText(freed)));
            } catch (Exception error) { UiLog.Error(error); return Error(error.Message); }
        }

        private static string SizeText(long bytes) {
            if (bytes > 1024L * 1024L) return (bytes / (1024.0 * 1024.0)).ToString("0.0", CultureInfo.InvariantCulture) + " MB";
            if (bytes > 1024L) return (bytes / 1024.0).ToString("0.0", CultureInfo.InvariantCulture) + " KB";
            return bytes.ToString(CultureInfo.InvariantCulture) + " B";
        }

        public string BuildLog(string payload) {
            var builder = new StringBuilder();
            builder.AppendLine("WAS A SENDER - Log de diagnostico");
            builder.AppendLine("Gerado em: " + DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss", CultureInfo.InvariantCulture));
            builder.AppendLine("Versao: " + Version());
            builder.AppendLine("Executavel: " + SafeExePath());
            builder.AppendLine("Sistema: " + OsName());
            builder.AppendLine("Runtime .NET: " + Environment.Version);
            builder.AppendLine("Licenca: " + LicenseState());
            builder.AppendLine("Pasta de dados: " + dataFolder);
            builder.AppendLine("Janela principal: " + (host == null ? "indisponivel" : SafeText(host)));
            builder.AppendLine();
            builder.AppendLine("Janelas abertas:");
            try {
                FormCollection forms = Application.OpenForms;
                foreach (Form form in forms) builder.AppendLine("  - " + SafeText(form) + " (" + ((form.Visible) ? "visivel" : "oculta") + ") " + form.GetType().FullName);
            } catch (Exception error) { builder.AppendLine("  falha: " + error.Message); }
            builder.AppendLine();
            builder.AppendLine("Navegadores integrados:");
            List<Form> browsers = BrowserWindows();
            if (browsers.Count == 0) builder.AppendLine("  nenhum localizado");
            foreach (Form form in browsers) builder.AppendLine("  - " + SafeText(form));
            builder.AppendLine();
            builder.AppendLine("Log da interface:");
            foreach (string entry in UiLog.Snapshot()) builder.AppendLine("  " + entry);
            builder.AppendLine();
            builder.AppendLine("Configuracoes do aplicativo:");
            try {
                builder.AppendLine(File.Exists(SettingsPath) ? File.ReadAllText(SettingsPath, Encoding.UTF8) : "  (arquivo ainda nao criado)");
            } catch (Exception error) { builder.AppendLine("  falha: " + error.Message); }
            builder.AppendLine();
            builder.AppendLine("Contexto enviado pela tela:");
            builder.AppendLine(String.IsNullOrEmpty(payload) ? "  (vazio)" : payload);
            return builder.ToString();
        }

        public string ExportLogTo(string path) {
            string content = BuildLog(null);
            string folder = Path.GetDirectoryName(path);
            if (!String.IsNullOrEmpty(folder)) Directory.CreateDirectory(folder);
            File.WriteAllText(path, content, new UTF8Encoding(false));
            return content;
        }

        private string ExportLog(string payload) {
            return RunOnUi(delegate {
                try {
                    string start = dataFolder;
                    try {
                        string settings = File.Exists(SettingsPath) ? File.ReadAllText(SettingsPath, Encoding.UTF8) : "";
                        int index = settings.IndexOf("\"folder\"", StringComparison.Ordinal);
                        if (index >= 0) {
                            int quote = settings.IndexOf(':');
                            int open = settings.IndexOf('"', index + 8);
                            int close = open >= 0 ? settings.IndexOf('"', open + 1) : -1;
                            if (quote >= 0 && close > open) {
                                string candidate = settings.Substring(open + 1, close - open - 1).Replace("\\\\", "\\");
                                if (candidate.Length > 2 && Directory.Exists(candidate)) start = candidate;
                            }
                        }
                    } catch (Exception error) { UiLog.Error(error); }
                    Directory.CreateDirectory(start);
                    using (var dialog = new SaveFileDialog {
                        Title = "Exportar log de diagnostico",
                        Filter = "Arquivo de texto (*.txt)|*.txt",
                        DefaultExt = "txt",
                        AddExtension = true,
                        OverwritePrompt = true,
                        InitialDirectory = start,
                        FileName = "was_a_sender_log_" + DateTime.Now.ToString("yyyyMMdd_HHmm", CultureInfo.InvariantCulture) + ".txt"
                    }) {
                        if (dialog.ShowDialog(host) != DialogResult.OK) return Ok("\"path\":null,\"canceled\":true");
                        string content = BuildLog(payload);
                        File.WriteAllText(dialog.FileName, content, new UTF8Encoding(false));
                        UiLog.Note("Log exportado para " + dialog.FileName);
                        return Ok("\"path\":" + Json.Quote(dialog.FileName) + ",\"bytes\":" + content.Length.ToString(CultureInfo.InvariantCulture));
                    }
                } catch (Exception error) { UiLog.Error(error); return Error(error.Message); }
            });
        }
    }
}
