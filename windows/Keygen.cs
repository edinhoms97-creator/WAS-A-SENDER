using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Net;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Windows.Forms;
using WasLicenseApi;

namespace WasKeygen {
    public sealed class KeyStore {
        private readonly string path;
        private readonly string[] keys;
        private readonly byte[] entropy = Encoding.UTF8.GetBytes("WAS-A-SENDER-keygen-v1");

        public KeyStore(string path) {
            this.path = path;
            using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("WasKeygen.Keys")) {
                if (stream == null) throw new InvalidDataException("Lote legado de chaves não encontrado.");
                using (var reader = new StreamReader(stream, Encoding.UTF8)) {
                    var list = new List<string>();
                    string line;
                    while ((line = reader.ReadLine()) != null) if (!String.IsNullOrWhiteSpace(line)) list.Add(line.Trim());
                    keys = list.ToArray();
                }
            }
            if (keys.Length != 2000 || new HashSet<string>(keys, StringComparer.Ordinal).Count != 2000) {
                throw new InvalidDataException("Lote legado de chaves inválido.");
            }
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
                    try { acquired = mutex.WaitOne(TimeSpan.FromSeconds(10)); }
                    catch (System.Threading.AbandonedMutexException) { acquired = true; }
                    if (!acquired) throw new InvalidOperationException("O gerador está em uso.");
                    var used = ReadUsed();
                    foreach (var key in keys) {
                        if (used.Add(key)) { WriteUsed(used); return key; }
                    }
                    throw new InvalidOperationException("Todas as chaves legadas deste lote já foram emitidas.");
                } finally { if (acquired) mutex.ReleaseMutex(); }
            }
        }
    }

    public static class OnlineLicensePlans {
        private static readonly string[] Codes = { "T7", "M1", "M3", "M6", "M12" };
        private static readonly string[] DisplayLabels = {
            "Teste", "1 mês (M1)", "3 meses (M3)", "6 meses (M6)", "12 meses (M12)"
        };

        public static string[] Labels {
            get { return (string[])DisplayLabels.Clone(); }
        }

        public static string CodeAt(int selectedIndex) {
            if (selectedIndex < 0 || selectedIndex >= Codes.Length) throw new InvalidOperationException("Selecione um plano.");
            return Codes[selectedIndex];
        }
    }

    internal static class Program {

        [STAThread] private static void Main() {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            try {
                string folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER Keygen");
                string legacyPath = Path.Combine(folder, "issued.dat");
                KeyStore legacyStore = null;
                using (var form = new Form {
                    Text = "WAS A SENDER — Keygen Online",
                    StartPosition = FormStartPosition.CenterScreen,
                    ClientSize = new Size(590, 304),
                    FormBorderStyle = FormBorderStyle.FixedDialog,
                    MaximizeBox = false,
                    MinimizeBox = true,
                    BackColor = Color.FromArgb(27, 27, 30),
                    ForeColor = Color.White
                })
                using (var title = new Label { Text = "Geração de licenças", Left = 18, Top = 14, Width = 520, Height = 22, ForeColor = Color.White })
                using (var planLabel = new Label { Text = "Plano online:", Left = 18, Top = 48, Width = 110, Height = 22, ForeColor = Color.Gainsboro })
                using (var plans = new ComboBox { Left = 130, Top = 44, Width = 220, DropDownStyle = ComboBoxStyle.DropDownList })
                using (var tokenLabel = new Label { Text = "Token administrativo:", Left = 18, Top = 82, Width = 155, Height = 22, ForeColor = Color.Gainsboro })
                using (var token = new TextBox { Left = 178, Top = 78, Width = 390, UseSystemPasswordChar = true })
                using (var output = new TextBox { Left = 18, Top = 124, Width = 550, ReadOnly = true, Font = new Font("Consolas", 10.0f, FontStyle.Regular) })
                using (var status = new Label { Left = 18, Top = 154, Width = 550, Height = 36, ForeColor = Color.LightGray, Text = "O prazo do plano online começa na primeira ativação no aplicativo." })
                using (var generateOnline = new Button { Left = 18, Top = 204, Width = 184, Height = 34, Text = "Gerar licença online" })
                using (var copy = new Button { Left = 212, Top = 204, Width = 132, Height = 34, Text = "Copiar licença" })
                using (var generateLegacy = new Button { Left = 358, Top = 204, Width = 210, Height = 34, Text = "Gerar chave legada (30 dias)" })
                using (var footer = new Label { Left = 18, Top = 254, Width = 550, Height = 36, ForeColor = Color.Gray, Text = "Chaves online ficam registradas no Supabase. WAS1 legado permanece offline e compatível." }) {
                    plans.Items.AddRange(OnlineLicensePlans.Labels);
                    plans.SelectedIndex = 0;
                    generateOnline.BackColor = Color.FromArgb(140, 140, 150);
                    generateOnline.ForeColor = Color.White;
                    generateOnline.FlatStyle = FlatStyle.Flat;
                    generateLegacy.BackColor = Color.FromArgb(48, 48, 53);
                    generateLegacy.ForeColor = Color.White;
                    generateLegacy.FlatStyle = FlatStyle.Flat;
                    copy.BackColor = Color.FromArgb(48, 48, 53);
                    copy.ForeColor = Color.White;
                    copy.FlatStyle = FlatStyle.Flat;
                    title.Font = new Font("Segoe UI", 11.0f, FontStyle.Bold);
                    footer.Font = new Font("Segoe UI", 8.0f, FontStyle.Regular);

                    generateOnline.Click += delegate {
                        generateOnline.Enabled = false;
                        try {
                            string selectedPlan = OnlineLicensePlans.CodeAt(plans.SelectedIndex);
                            LicenseIssueResponse result = LicenseApiClient.Generate(
                                AppDomain.CurrentDomain.BaseDirectory,
                                selectedPlan,
                                token.Text
                            );
                            if (result == null || String.IsNullOrWhiteSpace(result.Key)) throw new InvalidOperationException("O servidor não retornou uma chave.");
                            if (!String.Equals(result.PlanCode, selectedPlan, StringComparison.Ordinal) ||
                                !result.Key.StartsWith("WAS-" + selectedPlan + "-", StringComparison.Ordinal) ||
                                result.Key.IndexOfAny(new[] { '\r', '\n' }) >= 0) {
                                throw new InvalidOperationException("O servidor retornou uma chave diferente do plano selecionado.");
                            }
                            output.Text = result.Key;
                            output.SelectAll();
                            string issued = result.IssuedUtc == DateTime.MinValue ? "" : " • " + result.IssuedUtc.ToLocalTime().ToString("dd/MM HH:mm");
                            status.ForeColor = Color.LightGreen;
                            status.Text = "1 chave online • " + selectedPlan + " • pronta para ativar" + issued;
                        } catch (WebException) {
                            status.ForeColor = Color.Salmon;
                            status.Text = "Falha ao conectar ao serviço. Verifique a URL, a internet e tente novamente.";
                        } catch (Exception e) {
                            status.ForeColor = Color.Salmon;
                            status.Text = e.Message;
                        } finally {
                            generateOnline.Enabled = true;
                        }
                    };

                    generateLegacy.Click += delegate {
                        try {
                            if (legacyStore == null) legacyStore = new KeyStore(legacyPath);
                            output.Text = legacyStore.Issue();
                            output.SelectAll();
                            status.ForeColor = Color.LightGray;
                            status.Text = "Chave WAS1 legada • 30 dias a partir da ativação • validação offline local.";
                        } catch (Exception e) {
                            status.ForeColor = Color.Salmon;
                            status.Text = e.Message;
                        }
                    };

                    copy.Click += delegate {
                        if (!String.IsNullOrEmpty(output.Text)) Clipboard.SetText(output.Text);
                    };

                    form.Controls.AddRange(new Control[] {
                        title, planLabel, plans, tokenLabel, token, output, status,
                        generateOnline, copy, generateLegacy, footer
                    });
                    Application.Run(form);
                }
            } catch (Exception e) {
                MessageBox.Show(e.Message, "WAS A SENDER Keygen", MessageBoxButtons.OK, MessageBoxIcon.Error);
            }
        }
    }
}
