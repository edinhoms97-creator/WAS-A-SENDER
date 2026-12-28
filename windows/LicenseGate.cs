using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Net;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Windows.Forms;
using WasLicenseApi;

// Local 30-day WAS1 keys remain supported for backward compatibility.
// New plan keys are checked against the Supabase Edge Function on every application start.
namespace WasLicensing {
    public static class LicenseGate {
        private const int LegacyDays = 30;
        private static readonly object Sync = new object();
        private static readonly string DirectoryName = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
        private static readonly string StatePath = Path.Combine(DirectoryName, "license.dat");
        private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("WAS-A-SENDER-license-v1");
        private static HashSet<string> _hashes;
        private static bool _onlineValidatedThisProcess;
        private static DateTime _onlineServerNowUtc;
        private static DateTime _onlineExpiresUtc;
        private static Stopwatch _onlineClock;

        private sealed class State {
            public string Hash;
            public DateTime StartUtc;
            public DateTime LastUtc;
            public DateTime ExpiresUtc;
            public HashSet<string> Used = new HashSet<string>(StringComparer.Ordinal);
            public bool Online;
            public string PlanCode = "L30";
            public string Status = "inactive";
        }

        private static string Normalize(string key) {
            string value = key ?? "";
            StringBuilder normalized = new StringBuilder(value.Length);
            for (int i = 0; i < value.Length; i++) {
                char c = value[i];
                if (c == '-' || Char.IsWhiteSpace(c)) continue;
                normalized.Append(Char.ToUpperInvariant(c));
            }
            return normalized.ToString();
        }

        private static string Digest(string key) {
            using (var sha = SHA256.Create()) {
                return BitConverter.ToString(sha.ComputeHash(Encoding.ASCII.GetBytes(Normalize(key)))).Replace("-", "").ToLowerInvariant();
            }
        }

        private static HashSet<string> Hashes() {
            if (_hashes != null) return _hashes;
            using (var stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("WasLicensing.Manifest")) {
                if (stream == null) throw new InvalidOperationException("Manifesto legado de licenças não encontrado.");
                using (var reader = new StreamReader(stream, Encoding.UTF8)) {
                    var result = new HashSet<string>(StringComparer.Ordinal);
                    string line;
                    while ((line = reader.ReadLine()) != null) {
                        line = line.Trim();
                        if (line.Length != 64 || line.Any(c => !(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f'))) {
                            throw new InvalidDataException("Manifesto legado inválido.");
                        }
                        if (!result.Add(line)) throw new InvalidDataException("Manifesto legado contém duplicatas.");
                    }
                    if (result.Count != 2000) throw new InvalidDataException("Manifesto legado incompleto.");
                    _hashes = result;
                    return result;
                }
            }
        }

        private static DateTime ReadUtc(BinaryReader reader) {
            long ticks = reader.ReadInt64();
            if (ticks < DateTime.MinValue.Ticks || ticks > DateTime.MaxValue.Ticks) throw new InvalidDataException("Data de licença inválida.");
            return new DateTime(ticks, DateTimeKind.Utc);
        }

        private static State Load() {
            if (!File.Exists(StatePath)) return new State();
            byte[] protectedBytes = File.ReadAllBytes(StatePath);
            byte[] bytes = ProtectedData.Unprotect(protectedBytes, Entropy, DataProtectionScope.CurrentUser);
            using (var reader = new BinaryReader(new MemoryStream(bytes), Encoding.UTF8)) {
                int version = reader.ReadInt32();
                State state;
                if (version == 1) {
                    // Migration path for every previously issued local activation.
                    state = new State {
                        Hash = reader.ReadString(),
                        StartUtc = ReadUtc(reader),
                        LastUtc = ReadUtc(reader),
                        Online = false,
                        PlanCode = "L30",
                        Status = "active"
                    };
                    int count = reader.ReadInt32();
                    if (count < 0 || count > 2000) throw new InvalidDataException("Histórico legado inválido.");
                    for (int i = 0; i < count; i++) state.Used.Add(reader.ReadString());
                    state.ExpiresUtc = state.StartUtc.AddDays(LegacyDays);
                } else if (version == 2) {
                    state = new State {
                        Hash = reader.ReadString(),
                        StartUtc = ReadUtc(reader),
                        LastUtc = ReadUtc(reader),
                        ExpiresUtc = ReadUtc(reader),
                        Online = reader.ReadBoolean(),
                        PlanCode = reader.ReadString(),
                        Status = reader.ReadString()
                    };
                    int count = reader.ReadInt32();
                    if (count < 0 || count > 2000) throw new InvalidDataException("Histórico de licença inválido.");
                    for (int i = 0; i < count; i++) state.Used.Add(reader.ReadString());
                } else {
                    throw new InvalidDataException("Versão de licença inválida.");
                }
                if (reader.BaseStream.Position != reader.BaseStream.Length) throw new InvalidDataException("Dados extras na licença.");
                if (state.Hash == null) state.Hash = "";
                if (state.PlanCode == null) state.PlanCode = "L30";
                if (state.Status == null) state.Status = "inactive";
                return state;
            }
        }

        private static string PreserveUnreadableState() {
            if (!File.Exists(StatePath)) return null;
            string recoveryPath = StatePath + ".unreadable-" + Guid.NewGuid().ToString("N") + ".bak";
            File.Move(StatePath, recoveryPath);
            return recoveryPath;
        }

        private static void Save(State state) {
            Directory.CreateDirectory(DirectoryName);
            byte[] bytes;
            using (var ms = new MemoryStream()) {
                using (var writer = new BinaryWriter(ms, Encoding.UTF8)) {
                    writer.Write(2);
                    writer.Write(state.Hash ?? "");
                    writer.Write(state.StartUtc.Ticks);
                    writer.Write(state.LastUtc.Ticks);
                    writer.Write(state.ExpiresUtc.Ticks);
                    writer.Write(state.Online);
                    writer.Write(state.PlanCode ?? "L30");
                    writer.Write(state.Status ?? "inactive");
                    writer.Write(state.Used.Count);
                    foreach (var hash in state.Used) writer.Write(hash);
                    writer.Flush();
                    bytes = ms.ToArray();
                }
            }
            bytes = ProtectedData.Protect(bytes, Entropy, DataProtectionScope.CurrentUser);
            string temp = StatePath + ".tmp";
            File.WriteAllBytes(temp, bytes);
            if (File.Exists(StatePath)) File.Replace(temp, StatePath, null); else File.Move(temp, StatePath);
        }

        private static bool ValidLegacy(State state, DateTime now) {
            return state != null && !state.Online && !String.IsNullOrEmpty(state.Hash)
                && Hashes().Contains(state.Hash) && state.Used.Contains(state.Hash)
                && state.StartUtc.Kind == DateTimeKind.Utc && state.LastUtc.Kind == DateTimeKind.Utc
                && state.LastUtc >= state.StartUtc && now >= state.LastUtc && now >= state.StartUtc
                && now < state.StartUtc.AddDays(LegacyDays);
        }

        private static string PlanFromKey(string normalized) {
            // Match the longer M12 prefix before M1, which would otherwise consume M12 keys.
            string[] codes = new string[] { "M12", "T7", "M1", "M3", "M6" };
            for (int i = 0; i < codes.Length; i++) {
                string prefix = "WAS" + codes[i];
                if (!normalized.StartsWith(prefix, StringComparison.Ordinal)) continue;
                if (normalized.Length != prefix.Length + 20) return null;
                string payload = normalized.Substring(prefix.Length);
                if (payload.Any(c => !((c >= 'A' && c <= 'Z') || (c >= '2' && c <= '9')) || c == 'I' || c == 'O')) return null;
                return codes[i];
            }
            return null;
        }

        private static bool HasTrustedActiveResponse(LicenseCheckResponse response) {
            return response != null && response.Valid &&
                String.Equals(response.Status, "active", StringComparison.OrdinalIgnoreCase) &&
                response.ActivatedUtc != DateTime.MinValue && response.ExpiresUtc != DateTime.MinValue &&
                response.ServerNowUtc != DateTime.MinValue &&
                response.ActivatedUtc <= response.ServerNowUtc && response.ServerNowUtc < response.ExpiresUtc &&
                response.ExpiresUtc > response.ActivatedUtc;
        }

        private static void SetOnlineSession(LicenseCheckResponse response) {
            if (!HasTrustedActiveResponse(response)) {
                _onlineValidatedThisProcess = false;
                _onlineClock = null;
                return;
            }
            _onlineServerNowUtc = response.ServerNowUtc;
            _onlineExpiresUtc = response.ExpiresUtc;
            _onlineClock = Stopwatch.StartNew();
            _onlineValidatedThisProcess = true;
        }

        private static bool ValidateOnlineState(State state, out LicenseCheckResponse response, out string message) {
            response = null;
            message = "";
            try {
                response = LicenseApiClient.Validate(AppDomain.CurrentDomain.BaseDirectory, state.Hash, state.PlanCode);
                if (response == null) throw new InvalidOperationException("Resposta inválida do serviço de licenças.");
                if (!response.Valid) {
                    _onlineValidatedThisProcess = false;
                    state.Status = response.Status ?? "invalid";
                    if (response.ActivatedUtc != DateTime.MinValue) state.StartUtc = response.ActivatedUtc;
                    if (response.ExpiresUtc != DateTime.MinValue) state.ExpiresUtc = response.ExpiresUtc;
                    if (response.IssuedUtc != DateTime.MinValue) state.LastUtc = response.IssuedUtc;
                    Save(state);
                    message = StatusMessage(response.Status);
                    return false;
                }
                if (!String.Equals(response.PlanCode, state.PlanCode, StringComparison.Ordinal)) {
                    _onlineValidatedThisProcess = false;
                    message = "O plano desta licença não corresponde ao registro online.";
                    return false;
                }
                if (!HasTrustedActiveResponse(response)) {
                    _onlineValidatedThisProcess = false;
                    message = "O servidor retornou dados incompletos para esta licença.";
                    return false;
                }
                state.Online = true;
                state.Status = "active";
                state.StartUtc = response.ActivatedUtc;
                state.ExpiresUtc = response.ExpiresUtc;
                state.LastUtc = response.ServerNowUtc;
                Save(state);
                SetOnlineSession(response);
                return _onlineValidatedThisProcess;
            } catch (Exception) {
                _onlineValidatedThisProcess = false;
                message = "Não foi possível validar a licença online. Conecte-se à internet e tente novamente.";
                return false;
            }
        }

        private static string StatusMessage(string status) {
            if (String.Equals(status, "expired", StringComparison.OrdinalIgnoreCase)) return "Esta licença expirou. Informe uma nova chave válida.";
            if (String.Equals(status, "revoked", StringComparison.OrdinalIgnoreCase)) return "Esta licença foi revogada. Entre em contato com o suporte.";
            if (String.Equals(status, "not_found", StringComparison.OrdinalIgnoreCase)) return "Chave não encontrada no serviço online. Confira a digitação ou fale com o suporte.";
            return "A chave não foi aceita pelo serviço online. Confira a digitação ou fale com o suporte.";
        }

        public static bool IsActive() {
            lock (Sync) {
                try {
                    var state = Load();
                    if (state.Online) {
                        if (!_onlineValidatedThisProcess || _onlineClock == null) return false;
                        DateTime serverTime = _onlineServerNowUtc.Add(_onlineClock.Elapsed);
                        return String.Equals(state.Status, "active", StringComparison.Ordinal) && serverTime < _onlineExpiresUtc;
                    }
                    var now = DateTime.UtcNow;
                    if (!ValidLegacy(state, now)) return false;
                    state.LastUtc = now;
                    state.Status = "active";
                    Save(state);
                    return true;
                } catch { return false; }
            }
        }

        public static bool RefreshOnlineStatus() {
            lock (Sync) {
                try {
                    State state = Load();
                    if (!state.Online || String.IsNullOrEmpty(state.Hash)) return ValidLegacy(state, DateTime.UtcNow);
                    LicenseCheckResponse response;
                    string message;
                    return ValidateOnlineState(state, out response, out message);
                } catch {
                    _onlineValidatedThisProcess = false;
                    return false;
                }
            }
        }

        public static bool EnsureActivated() {
            lock (Sync) {
                State state;
                string activationHint = "";
                try {
                    state = Load();
                } catch (Exception readError) {
                    try {
                        string recoveryPath = PreserveUnreadableState();
                        state = new State();
                        if (!String.IsNullOrEmpty(recoveryPath)) {
                            activationHint = "Falha ao ler o estado local (" + readError.GetType().Name + "). Cópia preservada como "
                                + Path.GetFileName(recoveryPath) + ". Reativar WAS1 inicia novo prazo de 30 dias; para manter a validade anterior, cancele e contate o suporte.";
                        }
                    } catch (Exception recoveryError) {
                        MessageBox.Show(
                            "Não foi possível recuperar o estado local (" + readError.GetType().Name
                                + "; " + recoveryError.GetType().Name + "). O arquivo original foi mantido."
                                + Environment.NewLine + "Contate o suporte antes de apagar license.dat.",
                            "WAS A SENDER", MessageBoxButtons.OK, MessageBoxIcon.Error);
                        return false;
                    }
                }

                try {
                    var now = DateTime.UtcNow;
                    if (state.Online && !String.IsNullOrEmpty(state.Hash)) {
                        LicenseCheckResponse check;
                        string onlineMessage;
                        if (ValidateOnlineState(state, out check, out onlineMessage)) return true;
                        if (onlineMessage.StartsWith("Não foi possível", StringComparison.Ordinal)) {
                            activationHint = "A licença online salva não pôde ser confirmada. Insira uma chave WAS1 local já emitida para usar offline; chaves online continuam exigindo internet.";
                        } else {
                            MessageBox.Show(onlineMessage, "WAS A SENDER", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                            activationHint = "A licença anterior não foi aceita. Insira outra chave válida.";
                        }
                    } else {
                        if (ValidLegacy(state, now)) { state.LastUtc = now; Save(state); return true; }
                        if (!String.IsNullOrEmpty(state.Hash) && !state.Online && now < state.LastUtc) {
                            MessageBox.Show("A data do sistema retrocedeu. Ajuste o relógio antes de continuar.", "WAS A SENDER");
                            return false;
                        }
                    }
                } catch (Exception validationError) {
                    MessageBox.Show(
                        "Não foi possível validar o estado local (" + validationError.GetType().Name + "). "
                            + "Confira se o WasLicensing.dll contém o manifesto WAS1 e se a pasta LocalAppData permite gravação.",
                        "WAS A SENDER", MessageBoxButtons.OK, MessageBoxIcon.Error);
                    return false;
                }

                string prompt = String.IsNullOrEmpty(activationHint)
                    ? "Digite sua chave de acesso.\r\nWAS1 funciona offline; chaves online exigem internet."
                    : activationHint + "\r\nDigite uma chave de acesso válida.";
                using (var form = new Form { Text = "Ativar WAS A SENDER", StartPosition = FormStartPosition.CenterScreen,
                    ClientSize = new Size(500, 210), FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false })
                using (var label = new Label { Text = prompt, Left = 20, Top = 14, Width = 460, Height = 84, AutoSize = false })
                using (var input = new TextBox { Left = 20, Top = 106, Width = 460 })
                using (var activate = new Button { Text = "Ativar", Left = 320, Top = 156, Width = 75, BackColor = Color.Black, ForeColor = Color.White, FlatStyle = FlatStyle.Flat })
                using (var cancel = new Button { Text = "Cancelar", Left = 405, Top = 156, Width = 75, DialogResult = DialogResult.Cancel }) {
                    form.Controls.AddRange(new Control[] { label, input, activate, cancel });
                    form.AcceptButton = activate;
                    form.CancelButton = cancel;
                    activate.Click += (sender, args) => {
                        try {
                            string normalized = Normalize(input.Text);
                            if (normalized.Length == 36 && normalized.StartsWith("WAS1", StringComparison.Ordinal)
                                    && !normalized.Substring(4).Any(c => !(c >= '0' && c <= '9') && !(c >= 'A' && c <= 'F'))) {
                                string hash = Digest(normalized);
                                if (!Hashes().Contains(hash)) throw new InvalidOperationException("Chave inválida.");
                                if (state.Used.Contains(hash)) throw new InvalidOperationException("Esta chave já foi utilizada neste computador.");
                                var now = DateTime.UtcNow;
                                state.Hash = hash;
                                state.StartUtc = now;
                                state.LastUtc = now;
                                state.ExpiresUtc = now.AddDays(LegacyDays);
                                state.Online = false;
                                state.PlanCode = "L30";
                                state.Status = "active";
                                state.Used.Add(hash);
                                Save(state);
                                _onlineValidatedThisProcess = false;
                                form.DialogResult = DialogResult.OK;
                                form.Close();
                                return;
                            }

                            string planCode = PlanFromKey(normalized);
                            if (planCode == null) throw new InvalidOperationException("Formato de chave inválido.");
                            string onlineHash = Digest(normalized);
                            LicenseCheckResponse response = LicenseApiClient.Validate(AppDomain.CurrentDomain.BaseDirectory, onlineHash, planCode);
                            if (response == null || !response.Valid) throw new InvalidOperationException(StatusMessage(response == null ? "invalid" : response.Status));
                            if (!String.Equals(response.PlanCode, planCode, StringComparison.Ordinal) || !HasTrustedActiveResponse(response)) {
                                throw new InvalidOperationException("O servidor retornou dados inválidos para esta licença.");
                            }
                            state.Hash = onlineHash;
                            state.StartUtc = response.ActivatedUtc;
                            state.LastUtc = response.ServerNowUtc;
                            state.ExpiresUtc = response.ExpiresUtc;
                            state.Online = true;
                            state.PlanCode = planCode;
                            state.Status = "active";
                            Save(state);
                            SetOnlineSession(response);
                            if (!_onlineValidatedThisProcess) throw new InvalidOperationException("Não foi possível iniciar a sessão online da licença.");
                            form.DialogResult = DialogResult.OK;
                            form.Close();
                        } catch (WebException) {
                            MessageBox.Show("Não foi possível validar a chave online. Verifique a conexão com a internet e tente novamente.", "WAS A SENDER", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                        } catch (Exception e) {
                            MessageBox.Show(e.Message, "WAS A SENDER", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                        }
                    };
                    return form.ShowDialog() == DialogResult.OK;
                }
            }
        }

        private static DateTime CurrentOnlineServerTime() {
            if (!_onlineValidatedThisProcess || _onlineClock == null) return DateTime.MinValue;
            try { return _onlineServerNowUtc.Add(_onlineClock.Elapsed); } catch { return DateTime.MinValue; }
        }

        // Reflected by the existing "Licença & Data" panel; methods expose metadata only, never the key.
        public static string CurrentPlanCode() {
            lock (Sync) { try { return Load().PlanCode ?? ""; } catch { return ""; } }
        }
        public static string CurrentStatus() {
            lock (Sync) { try { return Load().Status ?? "inactive"; } catch { return "inactive"; } }
        }
        public static DateTime CurrentStartUtc() {
            lock (Sync) { try { return Load().StartUtc; } catch { return DateTime.MinValue; } }
        }
        public static DateTime CurrentExpiresUtc() {
            lock (Sync) {
                try {
                    State state = Load();
                    if (state.Online) return state.ExpiresUtc;
                    return state.StartUtc == DateTime.MinValue ? DateTime.MinValue : state.StartUtc.AddDays(LegacyDays);
                } catch { return DateTime.MinValue; }
            }
        }
        public static bool IsOnlineLicense() {
            lock (Sync) { try { return Load().Online; } catch { return false; } }
        }
        public static DateTime CurrentServerUtc() {
            lock (Sync) { return CurrentOnlineServerTime(); }
        }
    }
}
