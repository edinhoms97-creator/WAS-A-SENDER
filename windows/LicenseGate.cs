using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Windows.Forms;

// Offline licensing has unavoidable limitations: local clock and state can be reset.
// This library must be embedded with the manifest generated for the same key batch.
namespace WasLicensing {
    public static class LicenseGate {
        private const int Days = 30;
        private static readonly object Sync = new object();
        private static readonly string DirectoryName = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
        private static readonly string StatePath = Path.Combine(DirectoryName, "license.dat");
        private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("WAS-A-SENDER-license-v1");
        private static HashSet<string> _hashes;

        private sealed class State {
            public string Hash;
            public DateTime StartUtc;
            public DateTime LastUtc;
            public HashSet<string> Used = new HashSet<string>(StringComparer.Ordinal);
        }

        private static string Normalize(string key) { return (key ?? "").Trim().ToUpperInvariant().Replace("-", "").Replace(" ", ""); }
        private static string Digest(string key) {
            using (var sha = SHA256.Create()) return BitConverter.ToString(sha.ComputeHash(Encoding.ASCII.GetBytes(Normalize(key)))).Replace("-", "").ToLowerInvariant();
        }
        private static HashSet<string> Hashes() {
            if (_hashes != null) return _hashes;
            using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("WasLicensing.Manifest")) {
                if (stream == null) throw new InvalidOperationException("Manifesto de licenças não encontrado.");
                using (var reader = new StreamReader(stream, Encoding.UTF8)) {
                    var result = new HashSet<string>(StringComparer.Ordinal);
                    string line;
                    while ((line = reader.ReadLine()) != null) {
                        line = line.Trim();
                        if (line.Length != 64 || line.Any(c => !(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f'))) throw new InvalidDataException("Manifesto inválido.");
                        if (!result.Add(line)) throw new InvalidDataException("Manifesto contém duplicatas.");
                    }
                    if (result.Count != 2000) throw new InvalidDataException("Manifesto incompleto.");
                    _hashes = result;
                    return result;
                }
            }
        }
        private static State Load() {
            if (!File.Exists(StatePath)) return new State();
            var bytes = ProtectedData.Unprotect(File.ReadAllBytes(StatePath), Entropy, DataProtectionScope.CurrentUser);
            using (var reader = new BinaryReader(new MemoryStream(bytes), Encoding.UTF8)) {
                if (reader.ReadInt32() != 1) throw new InvalidDataException("Versão de licença inválida.");
                var state = new State { Hash = reader.ReadString(), StartUtc = new DateTime(reader.ReadInt64(), DateTimeKind.Utc), LastUtc = new DateTime(reader.ReadInt64(), DateTimeKind.Utc) };
                int count = reader.ReadInt32();
                if (count < 0 || count > 2000) throw new InvalidDataException("Histórico de licença inválido.");
                for (int i = 0; i < count; i++) state.Used.Add(reader.ReadString());
                if (reader.BaseStream.Position != reader.BaseStream.Length) throw new InvalidDataException("Dados extras na licença.");
                return state;
            }
        }
        private static void Save(State state) {
            Directory.CreateDirectory(DirectoryName);
            byte[] bytes;
            using (var ms = new MemoryStream()) {
                using (var writer = new BinaryWriter(ms, Encoding.UTF8)) {
                    writer.Write(1); writer.Write(state.Hash ?? ""); writer.Write(state.StartUtc.Ticks); writer.Write(state.LastUtc.Ticks);
                    writer.Write(state.Used.Count); foreach (var hash in state.Used) writer.Write(hash);
                    writer.Flush(); bytes = ms.ToArray();
                }
            }
            bytes = ProtectedData.Protect(bytes, Entropy, DataProtectionScope.CurrentUser);
            string temp = StatePath + ".tmp";
            File.WriteAllBytes(temp, bytes);
            if (File.Exists(StatePath)) File.Replace(temp, StatePath, null); else File.Move(temp, StatePath);
        }
        private static bool Valid(State state, DateTime now) {
            return !String.IsNullOrEmpty(state.Hash) && Hashes().Contains(state.Hash) && state.Used.Contains(state.Hash)
                && state.StartUtc.Kind == DateTimeKind.Utc && state.LastUtc >= state.StartUtc
                && now >= state.LastUtc && now >= state.StartUtc && now < state.StartUtc.AddDays(Days);
        }
        public static bool IsActive() {
            lock (Sync) {
                try { var state = Load(); var now = DateTime.UtcNow; if (!Valid(state, now)) return false; state.LastUtc = now; Save(state); return true; }
                catch { return false; }
            }
        }
        public static bool EnsureActivated() {
            lock (Sync) {
                State state;
                try {
                    state = Load();
                    var now = DateTime.UtcNow;
                    if (Valid(state, now)) { state.LastUtc = now; Save(state); return true; }
                    if (!String.IsNullOrEmpty(state.Hash) && now < state.LastUtc) { MessageBox.Show("A data do sistema retrocedeu. Ajuste o relógio antes de continuar.", "WAS A SENDER"); return false; }
                } catch (Exception) { MessageBox.Show("Não foi possível ler a licença local.", "WAS A SENDER"); return false; }
                using (var form = new Form { Text = "Ativar WAS A SENDER", StartPosition = FormStartPosition.CenterScreen, ClientSize = new Size(460, 150), FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false })
                using (var label = new Label { Text = "Digite sua chave de acesso:", Left = 20, Top = 18, Width = 420 })
                using (var input = new TextBox { Left = 20, Top = 46, Width = 420 })
                using (var activate = new Button { Text = "Ativar", Left = 280, Top = 88, Width = 75, BackColor = Color.Black, ForeColor = Color.White, FlatStyle = FlatStyle.Flat })
                using (var cancel = new Button { Text = "Cancelar", Left = 365, Top = 88, Width = 75, DialogResult = DialogResult.Cancel }) {
                    form.Controls.AddRange(new Control[] { label, input, activate, cancel }); form.AcceptButton = activate; form.CancelButton = cancel;
                    activate.Click += (sender, args) => {
                        try {
                            string normalized = Normalize(input.Text);
                            if (normalized.Length != 36 || !normalized.StartsWith("WAS1", StringComparison.Ordinal) || normalized.Substring(4).Any(c => !(c >= '0' && c <= '9') && !(c >= 'A' && c <= 'F'))) throw new InvalidOperationException("Chave inválida.");
                            string hash = Digest(normalized);
                            if (!Hashes().Contains(hash)) throw new InvalidOperationException("Chave inválida.");
                            if (state.Used.Contains(hash)) throw new InvalidOperationException("Esta chave já foi utilizada neste computador.");
                            var now = DateTime.UtcNow; state.Hash = hash; state.StartUtc = now; state.LastUtc = now; state.Used.Add(hash); Save(state);
                            form.DialogResult = DialogResult.OK; form.Close();
                        } catch (Exception e) { MessageBox.Show(e.Message, "WAS A SENDER"); }
                    };
                    return form.ShowDialog() == DialogResult.OK;
                }
            }
        }
    }
}
