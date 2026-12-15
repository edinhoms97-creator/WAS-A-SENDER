using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Windows.Forms;

namespace WasKeygen {
    public sealed class KeyStore {
        private readonly string path;
        private readonly string[] keys;
        private readonly byte[] entropy = Encoding.UTF8.GetBytes("WAS-A-SENDER-keygen-v1");
        public KeyStore(string path) {
            this.path = path;
            using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("WasKeygen.Keys")) {
                if (stream == null) throw new InvalidDataException("Lote de chaves não encontrado.");
                using (var reader = new StreamReader(stream, Encoding.UTF8)) {
                    var list = new List<string>();
                    string line;
                    while ((line = reader.ReadLine()) != null) if (!String.IsNullOrWhiteSpace(line)) list.Add(line.Trim());
                    keys = list.ToArray();
                }
            }
            if (keys.Length != 2000 || new HashSet<string>(keys, StringComparer.Ordinal).Count != 2000) throw new InvalidDataException("Lote de chaves inválido.");
        }
        private HashSet<string> ReadUsed() {
            if (!File.Exists(path)) return new HashSet<string>(StringComparer.Ordinal);
            var data = ProtectedData.Unprotect(File.ReadAllBytes(path), entropy, DataProtectionScope.CurrentUser);
            var values = Encoding.UTF8.GetString(data).Split(new[] {'\n'}, StringSplitOptions.RemoveEmptyEntries);
            return new HashSet<string>(values, StringComparer.Ordinal);
        }
        private void WriteUsed(HashSet<string> used) {
            string folder = Path.GetDirectoryName(path);
            if (!String.IsNullOrEmpty(folder)) Directory.CreateDirectory(folder);
            var data = ProtectedData.Protect(Encoding.UTF8.GetBytes(String.Join("\n", used)), entropy, DataProtectionScope.CurrentUser);
            string temp = path + ".tmp";
            File.WriteAllBytes(temp, data);
            if (File.Exists(path)) File.Replace(temp, path, null); else File.Move(temp, path);
        }
        public string Issue() {
            using (var mutex = new System.Threading.Mutex(false, "Local\\WAS-A-SENDER-Keygen-v1")) {
                bool acquired = false;
                try {
                    try { acquired = mutex.WaitOne(TimeSpan.FromSeconds(10)); } catch (System.Threading.AbandonedMutexException) { acquired = true; }
                    if (!acquired) throw new InvalidOperationException("O gerador está em uso.");
                    var used = ReadUsed();
                    foreach (var key in keys) {
                        if (used.Add(key)) { WriteUsed(used); return key; }
                    }
                    throw new InvalidOperationException("Todas as chaves deste lote já foram emitidas.");
                } finally { if (acquired) mutex.ReleaseMutex(); }
            }
        }
    }
    internal static class Program {
        [STAThread] private static void Main() {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            try {
                var folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER Keygen");
                var store = new KeyStore(Path.Combine(folder, "issued.dat"));
                using (var form = new Form { Text = "WAS A SENDER - Gerador", StartPosition = FormStartPosition.CenterScreen, ClientSize = new Size(490, 160), FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false })
                using (var label = new Label { Text = "Gere uma chave para enviar ao cliente.", Left = 18, Top = 15, Width = 450 })
                using (var output = new TextBox { Left = 18, Top = 43, Width = 454, ReadOnly = true })
                using (var generate = new Button { Left = 225, Top = 85, Width = 115, Text = "Gerar chave", BackColor = Color.Black, ForeColor = Color.White, FlatStyle = FlatStyle.Flat })
                using (var copy = new Button { Left = 350, Top = 85, Width = 122, Text = "Copiar chave" }) {
                    generate.Click += (sender, args) => { try { output.Text = store.Issue(); } catch (Exception e) { MessageBox.Show(e.Message, "Gerador"); } };
                    copy.Click += (sender, args) => { if (!String.IsNullOrEmpty(output.Text)) Clipboard.SetText(output.Text); };
                    form.Controls.AddRange(new Control[] {label, output, generate, copy});
                    Application.Run(form);
                }
            } catch (Exception e) { MessageBox.Show(e.Message, "Gerador"); }
        }
    }
}
