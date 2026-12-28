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
            "T7 · 7 dias", "M1 · 1 mês", "M3 · 3 meses", "M6 · 6 meses", "M12 · 12 meses"
        };

        public static string[] Labels {
            get { return (string[])DisplayLabels.Clone(); }
        }

        public static string CodeAt(int selectedIndex) {
            if (selectedIndex < 0 || selectedIndex >= Codes.Length) throw new InvalidOperationException("Selecione um plano.");
            return Codes[selectedIndex];
        }

        // Keep the Keygen contract identical to LicenseGate: separators are cosmetic;
        // the selected WAS plan prefix plus 20 unambiguous payload characters are authoritative.
        public static bool IsValidIssuedKey(string key, string planCode) {
            if (String.IsNullOrWhiteSpace(key) || Array.IndexOf(Codes, planCode) < 0) return false;
            var normalized = new StringBuilder(key.Length);
            foreach (char value in key) {
                if (value == '-' || Char.IsWhiteSpace(value)) continue;
                normalized.Append(Char.ToUpperInvariant(value));
            }
            string valueWithoutSeparators = normalized.ToString();
            string prefix = "WAS" + planCode;
            if (!valueWithoutSeparators.StartsWith(prefix, StringComparison.Ordinal) ||
                valueWithoutSeparators.Length != prefix.Length + 20) return false;
            const string alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
            for (int i = prefix.Length; i < valueWithoutSeparators.Length; i++) {
                if (alphabet.IndexOf(valueWithoutSeparators[i]) < 0) return false;
            }
            return true;
        }
    }

    internal static class Program {
        private static string PromptAdminToken(IWin32Window owner) {
            using (var prompt = new Form {
                Text = "Token administrativo",
                StartPosition = FormStartPosition.CenterParent,
                ClientSize = new Size(410, 142),
                FormBorderStyle = FormBorderStyle.FixedDialog,
                MaximizeBox = false,
                MinimizeBox = false,
                BackColor = Color.FromArgb(27, 27, 30),
                ForeColor = Color.White
            })
            using (var label = new Label { Text = "Informe o token administrativo do Supabase:", Left = 18, Top = 16, Width = 374, Height = 22, ForeColor = Color.Gainsboro })
            using (var token = new TextBox { Left = 18, Top = 44, Width = 374, UseSystemPasswordChar = true })
            using (var accept = new Button { Text = "Continuar", Left = 202, Top = 88, Width = 92, Height = 32, BackColor = Color.FromArgb(140, 140, 150), ForeColor = Color.White, FlatStyle = FlatStyle.Flat })
            using (var cancel = new Button { Text = "Cancelar", Left = 302, Top = 88, Width = 90, Height = 32, BackColor = Color.FromArgb(48, 48, 53), ForeColor = Color.White, FlatStyle = FlatStyle.Flat, DialogResult = DialogResult.Cancel }) {
                prompt.Controls.AddRange(new Control[] { label, token, accept, cancel });
                prompt.AcceptButton = accept;
                prompt.CancelButton = cancel;
                prompt.Shown += delegate { token.Focus(); };
                accept.Click += delegate {
                    if (!String.IsNullOrWhiteSpace(token.Text)) {
                        prompt.DialogResult = DialogResult.OK;
                        prompt.Close();
                    }
                };
                return prompt.ShowDialog(owner) == DialogResult.OK ? token.Text : null;
            }
        }

        private static string OnlineError(WebException error) {
            var response = error.Response as HttpWebResponse;
            if (response != null) {
                HttpStatusCode code = response.StatusCode;
                response.Close();
                if (code == HttpStatusCode.Unauthorized || code == HttpStatusCode.Forbidden)
                    return "Token administrativo recusado pelo Supabase.";
                if (code == HttpStatusCode.NotFound)
                    return "URL da função de licenças não encontrada. Confira a URL do projeto Supabase.";
                if (code == HttpStatusCode.BadRequest)
                    return "Plano ou solicitação recusados pelo serviço de licenças.";
                return "Supabase respondeu HTTP " + ((int)code).ToString() + ". Confira o serviço e a URL configurada.";
            }
            switch (error.Status) {
                case WebExceptionStatus.NameResolutionFailure:
                case WebExceptionStatus.ProxyNameResolutionFailure:
                    return "Não foi possível localizar o Supabase. Confira a URL e a conexão com a internet.";
                case WebExceptionStatus.ConnectFailure:
                case WebExceptionStatus.Timeout:
                case WebExceptionStatus.ReceiveFailure:
                case WebExceptionStatus.SendFailure:
                    return "Falha de conexão com o Supabase. Verifique a internet e tente novamente.";
                case WebExceptionStatus.TrustFailure:
                case WebExceptionStatus.SecureChannelFailure:
                    return "Falha na conexão segura com o Supabase. Confira a data do dispositivo e a URL configurada.";
                default:
                    return "Falha ao comunicar com o Supabase. Confira a URL e a conexão com a internet.";
            }
        }

        [STAThread] private static void Main() {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            try {
                string folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER Keygen");
                string legacyPath = Path.Combine(folder, "issued.dat");
                KeyStore legacyStore = null;
                using (var form = new Form {
                    Text = "WAS A SENDER — Gerador de licenças",
                    StartPosition = FormStartPosition.CenterScreen,
                    ClientSize = new Size(590, 210),
                    FormBorderStyle = FormBorderStyle.FixedDialog,
                    MaximizeBox = false,
                    MinimizeBox = true,
                    BackColor = Color.FromArgb(27, 27, 30),
                    ForeColor = Color.White
                })
                using (var planLabel = new Label { Text = "Plano online:", Left = 18, Top = 18, Width = 110, Height = 22, ForeColor = Color.Gainsboro })
                using (var plans = new ComboBox { Left = 130, Top = 14, Width = 220, DropDownStyle = ComboBoxStyle.DropDownList })
                using (var output = new TextBox { Left = 18, Top = 54, Width = 554, Height = 32, ReadOnly = true, Font = new Font("Consolas", 10.0f, FontStyle.Regular) })
                using (var status = new Label { Left = 18, Top = 98, Width = 554, Height = 38, ForeColor = Color.LightGray, Text = "T7: validade de 7 dias a partir da primeira ativação online." })
                using (var generateOnline = new Button { Left = 18, Top = 154, Width = 160, Height = 34, Text = "Licença online" })
                using (var generateLegacy = new Button { Left = 188, Top = 154, Width = 210, Height = 34, Text = "Licença offline (1 mês)" })
                using (var copy = new Button { Left = 408, Top = 154, Width = 164, Height = 34, Text = "Copiar chave" }) {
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
                    generateOnline.Click += delegate {
                        generateOnline.Enabled = false;
                        try {
                            string selectedPlan = OnlineLicensePlans.CodeAt(plans.SelectedIndex);
                            string adminToken = PromptAdminToken(form);
                            if (adminToken != null) adminToken = adminToken.Trim();
                            if (String.IsNullOrWhiteSpace(adminToken)) {
                                status.ForeColor = Color.LightGray;
                                status.Text = "Emissão online cancelada.";
                                return;
                            }
                            if (adminToken.Length < 32) throw new InvalidOperationException("O token administrativo precisa ter pelo menos 32 caracteres.");
                            output.Clear();
                            LicenseIssueResponse result = LicenseApiClient.Generate(
                                AppDomain.CurrentDomain.BaseDirectory,
                                selectedPlan,
                                adminToken
                            );
                            if (result == null || String.IsNullOrWhiteSpace(result.Key)) throw new InvalidOperationException("O servidor não retornou uma chave.");
                            if (!String.Equals(result.PlanCode, selectedPlan, StringComparison.Ordinal) ||
                                result.Key.IndexOfAny(new[] { '\r', '\n' }) >= 0 ||
                                !OnlineLicensePlans.IsValidIssuedKey(result.Key, selectedPlan)) {
                                throw new InvalidOperationException("O formato da chave retornada não corresponde ao plano selecionado; confira a resposta do serviço de licenças.");
                            }
                            output.Text = result.Key;
                            output.SelectAll();
                            status.ForeColor = Color.LightGreen;
                            status.Text = "1 licença online • " + selectedPlan + " • pronta para ativação.";
                        } catch (WebException e) {
                            status.ForeColor = Color.Salmon;
                            status.Text = OnlineError(e);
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
                            status.Text = "1 chave WAS1 offline • 30 dias a partir da ativação.";
                        } catch (Exception e) {
                            status.ForeColor = Color.Salmon;
                            status.Text = e.Message;
                        }
                    };

                    copy.Click += delegate {
                        if (String.IsNullOrEmpty(output.Text)) {
                            status.ForeColor = Color.LightGray;
                            status.Text = "Não há chave para copiar.";
                            return;
                        }
                        try {
                            Clipboard.SetText(output.Text);
                            status.ForeColor = Color.LightGreen;
                            status.Text = "Chave copiada para a área de transferência.";
                        } catch (Exception) {
                            status.ForeColor = Color.Salmon;
                            status.Text = "Não foi possível acessar a área de transferência.";
                        }
                    };

                    form.Controls.AddRange(new Control[] {
                        planLabel, plans, output, status, generateOnline, generateLegacy, copy
                    });
                    Application.Run(form);
                }
            } catch (Exception e) {
                MessageBox.Show(e.Message, "WAS A SENDER Keygen", MessageBoxButtons.OK, MessageBoxIcon.Error);
            }
        }
    }
}
