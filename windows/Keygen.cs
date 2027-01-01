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

    public static class OnlineLicenseProducts {
        private static readonly string[] Codes = { "was", "macrodiv" };
        private static readonly string[] DisplayLabels = { "WAS A SENDER", "MACRODIV" };
        private static readonly string[] Prefixes = { "WAS-", "MCR-" };

        public static string[] Labels { get { return (string[])DisplayLabels.Clone(); } }
        public static string[] ProductCodes { get { return (string[])Codes.Clone(); } }

        public static string CodeAt(int selectedIndex) {
            if (selectedIndex < 0 || selectedIndex >= Codes.Length) throw new InvalidOperationException("Selecione um produto.");
            return Codes[selectedIndex];
        }

        public static bool IsSupported(string productCode) {
            return Array.IndexOf(Codes, productCode) >= 0;
        }

        public static string LabelForCode(string productCode) {
            int index = Array.IndexOf(Codes, productCode);
            if (index < 0) throw new InvalidOperationException("Selecione um produto válido.");
            return DisplayLabels[index];
        }

        public static string KeyPrefix(string productCode) {
            int index = Array.IndexOf(Codes, productCode);
            if (index < 0) throw new InvalidOperationException("Selecione um produto válido.");
            return Prefixes[index];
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

        public static string TermForCode(string planCode) {
            switch (planCode) {
                case "T7": return "7 dias";
                case "M1": return "1 mês";
                case "M3": return "3 meses";
                case "M6": return "6 meses";
                case "M12": return "12 meses";
                default: throw new InvalidOperationException("Selecione um plano válido.");
            }
        }

        // Keep the key parser product-scoped: the selected prefix plus a plan and 20 symbols
        // is authoritative, and an MCR key can never validate as a WAS key (or vice versa).
        public static bool IsValidIssuedKey(string key, string planCode) {
            return IsValidIssuedKey(key, planCode, "was");
        }

        public static bool IsValidIssuedKey(string key, string planCode, string productCode) {
            if (Array.IndexOf(Codes, planCode) < 0 || !OnlineLicenseProducts.IsSupported(productCode)) return false;
            // Keep WAS's existing rule that dashes/whitespace are visual separators only.
            return String.Equals(PlanCodeForKey(key, productCode), planCode, StringComparison.Ordinal);
        }

        public static string PlanCodeForKey(string key, string productCode) {
            if (String.IsNullOrWhiteSpace(key) || !OnlineLicenseProducts.IsSupported(productCode)) return null;
            string normalized = NormalizeKey(key);
            string prefix = OnlineLicenseProducts.KeyPrefix(productCode).Replace("-", "");
            const string alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
            foreach (string code in Codes) {
                string planPrefix = prefix + code;
                if (!normalized.StartsWith(planPrefix, StringComparison.Ordinal) ||
                    normalized.Length != planPrefix.Length + 20) continue;
                bool valid = true;
                for (int i = planPrefix.Length; i < normalized.Length; i++) {
                    if (alphabet.IndexOf(normalized[i]) < 0) { valid = false; break; }
                }
                if (valid) return code;
            }
            return null;
        }

        public static string NormalizeKey(string key) {
            if (key == null) return String.Empty;
            var normalized = new StringBuilder(key.Length);
            foreach (char value in key) {
                if (value == '-' || Char.IsWhiteSpace(value)) continue;
                normalized.Append(Char.ToUpperInvariant(value));
            }
            return normalized.ToString();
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

        private static string PromptLicenseKey(IWin32Window owner) {
            using (var prompt = new Form {
                Text = "Chave online para revogar",
                StartPosition = FormStartPosition.CenterParent,
                ClientSize = new Size(430, 170),
                FormBorderStyle = FormBorderStyle.FixedDialog,
                MaximizeBox = false,
                MinimizeBox = false,
                BackColor = Color.FromArgb(27, 27, 30),
                ForeColor = Color.White
            })
            using (var label = new Label {
                Text = "Cole a chave do produto selecionado. Ela será normalizada e hasheada localmente; o texto não será enviado ao Supabase.",
                Left = 18, Top = 14, Width = 394, Height = 42,
                ForeColor = Color.Gainsboro
            })
            using (var key = new TextBox {
                Left = 18, Top = 62, Width = 394, UseSystemPasswordChar = true, MaxLength = 96
            })
            using (var accept = new Button {
                Text = "Continuar", Left = 210, Top = 112, Width = 98, Height = 34,
                BackColor = Color.FromArgb(140, 140, 150), ForeColor = Color.White,
                FlatStyle = FlatStyle.Flat
            })
            using (var cancel = new Button {
                Text = "Cancelar", Left = 314, Top = 112, Width = 98, Height = 34,
                BackColor = Color.FromArgb(48, 48, 53), ForeColor = Color.White,
                FlatStyle = FlatStyle.Flat, DialogResult = DialogResult.Cancel
            }) {
                prompt.Controls.AddRange(new Control[] { label, key, accept, cancel });
                prompt.AcceptButton = accept;
                prompt.CancelButton = cancel;
                prompt.Shown += delegate { key.Focus(); };
                accept.Click += delegate {
                    if (!String.IsNullOrWhiteSpace(key.Text)) {
                        prompt.DialogResult = DialogResult.OK;
                        prompt.Close();
                    }
                };
                return prompt.ShowDialog(owner) == DialogResult.OK ? key.Text : null;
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
                    ClientSize = new Size(680, 246),
                    FormBorderStyle = FormBorderStyle.FixedDialog,
                    MaximizeBox = false,
                    MinimizeBox = true,
                    BackColor = Color.FromArgb(27, 27, 30),
                    ForeColor = Color.White
                }) {
                    var productLabel = new Label {
                        Text = "Produto:", Left = 18, Top = 18, Width = 58, Height = 22,
                        ForeColor = Color.Gainsboro
                    };
                    var products = new ComboBox {
                        Left = 80, Top = 14, Width = 240,
                        DropDownStyle = ComboBoxStyle.DropDownList,
                        BackColor = Color.FromArgb(48, 48, 53), ForeColor = Color.White
                    };
                    var planLabel = new Label {
                        Text = "Plano:", Left = 338, Top = 18, Width = 48, Height = 22,
                        ForeColor = Color.Gainsboro
                    };
                    var plans = new ComboBox {
                        Left = 390, Top = 14, Width = 272,
                        DropDownStyle = ComboBoxStyle.DropDownList,
                        BackColor = Color.FromArgb(48, 48, 53), ForeColor = Color.White
                    };
                    var output = new TextBox {
                        Left = 18, Top = 52, Width = 644, Height = 34, ReadOnly = true,
                        BackColor = Color.FromArgb(18, 18, 20), ForeColor = Color.White,
                        BorderStyle = BorderStyle.FixedSingle,
                        Font = new Font("Consolas", 10.0f, FontStyle.Regular)
                    };
                    var status = new Label {
                        Left = 18, Top = 96, Width = 644, Height = 58,
                        ForeColor = Color.LightGray,
                        Text = "Selecione o produto e o plano. A validade online começa na primeira ativação."
                    };
                    var generateOnline = new Button {
                        Left = 18, Top = 170, Width = 142, Height = 38, Text = "Emitir online"
                    };
                    var revokeOnline = new Button {
                        Left = 168, Top = 170, Width = 142, Height = 38, Text = "Revogar online"
                    };
                    var generateLegacy = new Button {
                        Left = 318, Top = 170, Width = 200, Height = 38,
                        Text = "Licença offline WAS1"
                    };
                    var copy = new Button {
                        Left = 526, Top = 170, Width = 136, Height = 38, Text = "Copiar chave"
                    };

                    products.Items.AddRange(OnlineLicenseProducts.Labels);
                    products.SelectedIndex = 0;
                    plans.Items.AddRange(OnlineLicensePlans.Labels);
                    plans.SelectedIndex = 0;
                    generateOnline.BackColor = Color.FromArgb(140, 140, 150);
                    generateOnline.ForeColor = Color.White;
                    generateOnline.FlatStyle = FlatStyle.Flat;
                    revokeOnline.BackColor = Color.FromArgb(48, 48, 53);
                    revokeOnline.ForeColor = Color.White;
                    revokeOnline.FlatStyle = FlatStyle.Flat;
                    generateLegacy.BackColor = Color.FromArgb(48, 48, 53);
                    generateLegacy.ForeColor = Color.White;
                    generateLegacy.FlatStyle = FlatStyle.Flat;
                    copy.BackColor = Color.FromArgb(48, 48, 53);
                    copy.ForeColor = Color.White;
                    copy.FlatStyle = FlatStyle.Flat;

                    EventHandler selectionChanged = delegate {
                        output.Clear();
                        string productCode = OnlineLicenseProducts.CodeAt(products.SelectedIndex);
                        string planCode = OnlineLicensePlans.CodeAt(plans.SelectedIndex);
                        status.ForeColor = Color.LightGray;
                        status.Text = "Produto " + OnlineLicenseProducts.LabelForCode(productCode)
                            + " · product_code=" + productCode + " · Plano " + planCode + " ("
                            + OnlineLicensePlans.TermForCode(planCode) + ").";
                    };
                    products.SelectedIndexChanged += selectionChanged;
                    plans.SelectedIndexChanged += selectionChanged;

                    generateOnline.Click += delegate {
                        generateOnline.Enabled = false;
                        try {
                            string selectedProduct = OnlineLicenseProducts.CodeAt(products.SelectedIndex);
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
                                selectedProduct,
                                selectedPlan,
                                adminToken
                            );
                            if (result == null || String.IsNullOrWhiteSpace(result.Key)) throw new InvalidOperationException("O servidor não retornou uma chave.");
                            if (!String.Equals(result.ProductCode, selectedProduct, StringComparison.Ordinal) ||
                                !String.Equals(result.PlanCode, selectedPlan, StringComparison.Ordinal) ||
                                !String.Equals(result.Status, "issued", StringComparison.Ordinal) ||
                                result.Key.IndexOfAny(new[] { '\r', '\n' }) >= 0 ||
                                !OnlineLicensePlans.IsValidIssuedKey(result.Key, selectedPlan, selectedProduct)) {
                                throw new InvalidOperationException("A resposta não corresponde ao produto e plano selecionados; confira a API de licenças.");
                            }
                            output.Text = result.Key;
                            output.SelectAll();
                            status.ForeColor = Color.LightGreen;
                            status.Text = "Licença emitida e registrada no Supabase · product_code="
                                + result.ProductCode + " · Plano " + result.PlanCode + " ("
                                + OnlineLicensePlans.TermForCode(result.PlanCode)
                                + ") · validade desde a primeira ativação online.";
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

                    revokeOnline.Click += delegate {
                        revokeOnline.Enabled = false;
                        try {
                            string selectedProduct = OnlineLicenseProducts.CodeAt(products.SelectedIndex);
                            string licenseKey = PromptLicenseKey(form);
                            if (String.IsNullOrWhiteSpace(licenseKey)) {
                                status.ForeColor = Color.LightGray;
                                status.Text = "Revogação online cancelada.";
                                return;
                            }
                            string selectedPlan = OnlineLicensePlans.PlanCodeForKey(licenseKey, selectedProduct);
                            if (selectedPlan == null) {
                                throw new InvalidOperationException("A chave não corresponde ao produto "
                                    + OnlineLicenseProducts.LabelForCode(selectedProduct)
                                    + " (product_code=" + selectedProduct + ") ou o formato é inválido.");
                            }
                            DialogResult confirm = MessageBox.Show(form,
                                "Revogar esta licença? A ação encerra o acesso online.\n\nproduct_code="
                                    + selectedProduct + " · Plano " + selectedPlan + " ("
                                    + OnlineLicensePlans.TermForCode(selectedPlan) + ")",
                                "Confirmar revogação", MessageBoxButtons.YesNo, MessageBoxIcon.Warning);
                            if (confirm != DialogResult.Yes) {
                                status.ForeColor = Color.LightGray;
                                status.Text = "Revogação cancelada.";
                                return;
                            }
                            string adminToken = PromptAdminToken(form);
                            if (adminToken != null) adminToken = adminToken.Trim();
                            if (String.IsNullOrWhiteSpace(adminToken)) {
                                status.ForeColor = Color.LightGray;
                                status.Text = "Revogação online cancelada.";
                                return;
                            }
                            if (adminToken.Length < 32) throw new InvalidOperationException("O token administrativo precisa ter pelo menos 32 caracteres.");
                            string keyHash = LicenseApiClient.HashNormalizedKey(licenseKey);
                            licenseKey = null;
                            LicenseRevokeResponse result = LicenseApiClient.RevokeLicense(
                                AppDomain.CurrentDomain.BaseDirectory, keyHash, selectedProduct, adminToken);
                            if (!String.Equals(result.ProductCode, selectedProduct, StringComparison.Ordinal)) {
                                throw new InvalidOperationException("O produto retornado pelo Supabase não corresponde à seleção.");
                            }
                            if (result.Ok && String.Equals(result.Status, "revoked", StringComparison.Ordinal)) {
                                status.ForeColor = Color.LightGreen;
                                status.Text = "Licença revogada no Supabase · product_code="
                                    + result.ProductCode + " · Plano " + selectedPlan + " ("
                                    + OnlineLicensePlans.TermForCode(selectedPlan) + ").";
                            } else {
                                status.ForeColor = Color.LightGray;
                                status.Text = "Nenhuma licença ativa para product_code="
                                    + result.ProductCode + " foi encontrada.";
                            }
                        } catch (WebException e) {
                            status.ForeColor = Color.Salmon;
                            status.Text = OnlineError(e);
                        } catch (Exception e) {
                            status.ForeColor = Color.Salmon;
                            status.Text = e.Message;
                        } finally {
                            revokeOnline.Enabled = true;
                        }
                    };

                    generateLegacy.Click += delegate {
                        try {
                            if (legacyStore == null) legacyStore = new KeyStore(legacyPath);
                            output.Text = legacyStore.Issue();
                            output.SelectAll();
                            status.ForeColor = Color.LightGray;
                            status.Text = "1 chave WAS1 offline • validade local por 30 dias a partir da ativação.";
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
                        productLabel, products, planLabel, plans, output, status,
                        generateOnline, revokeOnline, generateLegacy, copy
                    });
                    Application.Run(form);
                }
            } catch (Exception e) {
                MessageBox.Show(e.Message, "WAS A SENDER Keygen", MessageBoxButtons.OK, MessageBoxIcon.Error);
            }
        }
    }
}
