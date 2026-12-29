using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Drawing.Text;
using System.IO;
using System.Reflection;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using Microsoft.Win32;

namespace WasVisual {
    public static class DarkGreenTheme {
        private sealed class BtnState {
            public bool Hover;
            public bool Pressed;
            public bool IsPrimary;
            public bool IsSoftOlive;
        }

        private sealed class FormTrack {
            public bool Attached;
            public bool ActivationStyled;
            public bool FittedOnce;
            public DateTime LastStyleUtc;
        }

        private static readonly ConditionalWeakTable<Form, FormTrack> TrackedForms = new ConditionalWeakTable<Form, FormTrack>();
        private static readonly ConditionalWeakTable<Control, BtnState> HookedButtons = new ConditionalWeakTable<Control, BtnState>();
        private static readonly ConditionalWeakTable<Control, object> HookedControls = new ConditionalWeakTable<Control, object>();
        private static readonly WasDarkMenuRenderer MenuRenderer = new WasDarkMenuRenderer();

        private static bool _bootstrapped;
        private static bool _materialPatched;
        private static bool _inIdle;
        private static DateTime _lastIdleSweep = DateTime.MinValue;
        private static readonly HashSet<string> PrimaryKeywords = new HashSet<string>(StringComparer.OrdinalIgnoreCase) {
            "iniciar", "start", "salvar", "save", "executar", "run",
            "escanear", "qr", "ativar", "activate", "confirmar", "ok", "agendar", "schedule",
            "gerar", "generate", "buscar", "search", "enviar", "send",
            "concluir", "finish", "próximo", "next", "validar", "validate",
            "entrar", "join"
        };

        private static readonly string[] SecondaryTokens = new string[] {
            "limpar", "pausar", "parar", "atualizar", "atualizações", "sobre", "bloqueio",
            "baixar", "desativar", "excluir", "remover", "cancelar", "fechar", "sair",
            "voltar", "anterior", "clear", "pause", "stop", "update", "about", "block",
            "download", "deactivate", "delete", "remove", "cancel", "close", "exit", "back"
        };

        private static readonly Dictionary<string, string> PtBrExactMap = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase) {
            { "Never", "Sem expiração" },
            { "MainForm", "Extrator de Redes Sociais" },
            { "Not Initialised", "Não inicializado" },
            { "Not Started", "Não iniciado" },
            { "Page Scroll Delay", "Atraso de rolagem da página" },
            { "IsBusiness", "Conta comercial" },
            { "SesionName", "Sessão" },
            { "IsDefault", "Principal" },
            { "Settings", "Configurações" },
            { "GroupID", "ID do Grupo" },
            { "CanSend", "Pode enviar" },
            { "ChatName", "Contato / Grupo" },
            { "Media", "Mídia" },
            { "Start Now", "Iniciar agora" },
            { "Add File", "Adicionar arquivo" },
            { "Add Poll", "Nova enquete" },
            { "Upload excel", "Carregar Excel" },
            { "Download Sample Excel", "Baixar exemplo" },
            { "Click to Initiate", "Escanear QR Code" },
            { "BusinessExtractor", "Extrator de Perfis Comerciais" },
            { "GmExtractorForm", "Extrator do Google Maps" },
            { "GMapExtractor", "Extrator do Google Maps" },
            { "GoogleCSVGenerator", "Gerador de CSV Google" },
            { "GrabGroupActiveMembers", "Extrair Membros Ativos" },
            { "GrabChatList", "Extrair Lista de Conversas" },
            { "GrabGroupLinks", "Links de Grupos na Web" },
            { "GetGroupMember", "Extrair Membros de Grupos" },
            { "ContactGrabber", "Extrair Lista de Contatos" },
            { "GetPollResults", "Relatório de Enquetes" },
            { "GroupFinder", "Localizador de Grupos" },
            { "GroupGenerator", "Gerador de Grupos em Massa" },
            { "GroupLinkVerify", "Verificador de Links de Grupo" },
            { "GroupMemberAdder", "Adicionar Membros em Massa" },
            { "GroupsJoiner", "Entrar em Grupos Automaticamente" },
            { "NumberFilter", "Filtro de Números" },
            { "QuickFilter", "Filtro Rápido" },
            { "WebScrapper", "Extrator de E-mail e Telefone" },
            { "ManageAccounts", "Gerenciar Contas" },
            { "AccountSettings", "Configurações da Conta" },
            { "GeneralSettings", "Configurações Gerais" },
            { "AllSchedules", "Agendamentos de Envio" },
            { "ScheduleSingle", "Agendar Campanha" },
            { "SingleLauncher", "Iniciar Envio Individual" },
            { "GroupLauncher", "Iniciar Envio em Grupos" },
            { "RunSingle", "Executar Envio Individual" },
            { "RunGroup", "Executar Envio em Grupos" },
            { "RunWarmer", "Executar Aquecedor" },
            { "RunGroupWarmer", "Executar Aquecedor em Grupo" },
            { "AddAccount", "Adicionar Conta" },
            { "AddCaption", "Adicionar Legenda" },
            { "AddKeyMarker", "Adicionar Marcador Chave" },
            { "KeyMarker", "Marcadores Chave" },
            { "AddLocation", "Anexar Localização" },
            { "AddPoll", "Adicionar Enquete" },
            { "AttachContact", "Anexar Contato" },
            { "BlockList", "Bloqueios" },
            { "BuiltInVariable", "Variável Integrada" },
            { "ChooseGroup", "Escolher Grupo" },
            { "CountryCodeInput", "Código do País" },
            { "FriendlyNumbers", "Números Amigáveis" },
            { "GenerateNumbers", "Gerar Números" },
            { "GenerateRandomNames", "Gerar Nomes Aleatórios" },
            { "PasteNumber", "Colar Números" },
            { "SelectLabel", "Selecionar Etiqueta" },
            { "InfoWindow", "Informações" },
            { "InputDialog", "Pesquisar" },
            { "No", "Nº" },
            { "Close", "Fechar" },
            { "Cancel", "Cancelar" },
            { "Delete", "Excluir" },
            { "Save", "Salvar" },
            { "Clear", "Limpar" },
            { "Stop", "Parar" },
            { "Pause", "Pausar" },
            { "Status", "Status" },
            { "Log", "Registros" },
            { "Result", "Resultado" },
            { "Export", "Exportar" },
            { "Export Excel", "Exportar Excel" },
            { "Export Numbers Only", "Exportar apenas números" },
            { "Export All", "Exp. tudo" },
            { "Export Available", "Exportar válidos" },
            { "Import numbers", "Importar números" },
            { "Delay Settings", "Configurações de Atraso" },
            { "Total Found :", "Total encontrado:" },
            { "Note :", "Nota:" },
            { "Note", "Nota" },
            { "Mark as Default Account", "Definir como conta principal" },
            { "Add Country Code", "Adicionar código do país" },
            { "Copy Paste Numbers", "Copiar e colar números" },
            { "Remove Duplicates", "Remover duplicados" },
            { "Delete All Rows", "Limpar todas as linhas" },
            { "Add Caption", "Adicionar legenda" },
            { "to", "a" },
            { "Wait", "Pausa" },
            { "Verão", "Resumo" },
            { "Perto", "Fechar" },
            { "Procurador", "Proxy" },
            { "Porto", "Porta" }
        };

        public const string DarkPollHtmlPrefix =
            "<!DOCTYPE html><html><head><meta charset='utf-8'><meta http-equiv='x-ua-compatible' content='ie=edge'>" +
            "<style>html,body{margin:0;padding:4px 6px;background:#17171a;color:#f4f4f5;font-family:'Segoe UI',Arial,sans-serif;font-size:11px;overflow:auto;" +
            "scrollbar-base-color:#17171a;scrollbar-face-color:#2f2f36;scrollbar-track-color:#17171a;scrollbar-arrow-color:#a1a1aa;}" +
            "button{background:#26262b;color:#f4f4f5;border:1px solid #3f3f46;border-radius:8px;padding:4px 10px;margin:2px 4px;font-size:11px;cursor:pointer;}" +
            "button:hover{background:#323239;border-color:#63636e;color:#ffffff;}</style></head><body>";

        public const string DarkPollButtonStyle =
            "background:#26262b;color:#f4f4f5;border:1px solid #3f3f46;border-radius:8px;padding:4px 10px;font-size:11px;font-family:Segoe UI,Arial,sans-serif;cursor:pointer;";

        public static void Bootstrap() {
            if (_bootstrapped) return;
            _bootstrapped = true;
            try { EnableIE11Emulation(); } catch { }
            try { PatchMaterialSkinManager(); } catch { }
            try { PatchStoragePollHtml(); } catch { }
            try { Application.Idle += OnApplicationIdle; } catch { }
        }

        public static void Attach(Form form) {
            Bootstrap();
            if (form == null || form.IsDisposed) return;
            if (IsBrowserWindow(form)) return;
            FormTrack track = TrackedForms.GetOrCreateValue(form);
            if (!track.Attached) {
                track.Attached = true;
                form.Shown += delegate {
                    try { ApplyInternal(form); } catch { }
                };
            }
            if (IsMainSenderForm(form)) {
                try { WasShellLayout.Attach(form); } catch { }
            }
            ApplyInternal(form);
        }

        public static void Apply(Form form) {
            Bootstrap();
            ApplyInternal(form);
        }

        private static void OnApplicationIdle(object sender, EventArgs e) {
            if (_inIdle) return;
            DateTime now = DateTime.UtcNow;
            bool throttleElapsed = (now - _lastIdleSweep).TotalMilliseconds >= 220;
            if (!throttleElapsed) {
                try {
                    FormCollection quick = Application.OpenForms;
                    bool needsImmediate = false;
                    for (int i = 0; i < quick.Count; i++) {
                        Form qf = quick[i];
                        if (qf != null && !qf.IsDisposed && IsActivationDialog(qf) && !TrackedForms.GetOrCreateValue(qf).ActivationStyled) {
                            needsImmediate = true;
                            break;
                        }
                    }
                    if (!needsImmediate) return;
                } catch { return; }
            }
            _lastIdleSweep = now;
            _inIdle = true;
            try {
                FormCollection open = Application.OpenForms;
                for (int i = 0; i < open.Count; i++) {
                    Form f = null;
                    try { f = open[i]; } catch { continue; }
                    if (f == null || f.IsDisposed || IsBrowserWindow(f)) continue;
                    FormTrack tr = TrackedForms.GetOrCreateValue(f);
                    if (!tr.Attached || (now - tr.LastStyleUtc).TotalSeconds > 2.5) {
                        bool isNew = !tr.Attached;
                        tr.Attached = true;
                        tr.LastStyleUtc = now;
                        if (isNew && !IsMainSenderForm(f)) {
                            try {
                                Form captured = f;
                                captured.Shown += delegate { try { ApplyInternal(captured); } catch { } };
                            } catch { }
                        }
                        try { ApplyInternal(f); } catch { }
                    }
                }
            } catch { }
            finally { _inIdle = false; }
        }

        private static void EnableIE11Emulation() {
            string exeName = Path.GetFileName(Application.ExecutablePath);
            string[] names = new string[] { exeName, "WAS A SENDER.exe", "DiasSender.exe" };
            using (RegistryKey key = Registry.CurrentUser.CreateSubKey(
                @"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_BROWSER_EMULATION")) {
                if (key != null) {
                    foreach (string n in names) {
                        if (!string.IsNullOrEmpty(n)) key.SetValue(n, 11001, RegistryValueKind.DWord);
                    }
                }
            }
            using (RegistryKey key = Registry.CurrentUser.CreateSubKey(
                @"Software\Microsoft\Internet Explorer\Main\FeatureControl\FEATURE_GPU_RENDERING")) {
                if (key != null) {
                    foreach (string n in names) {
                        if (!string.IsNullOrEmpty(n)) key.SetValue(n, 1, RegistryValueKind.DWord);
                    }
                }
            }
        }

        private static Type FindLoadedType(string fullName) {
            Assembly[] asms = AppDomain.CurrentDomain.GetAssemblies();
            for (int i = 0; i < asms.Length; i++) {
                Type t = asms[i].GetType(fullName, false);
                if (t != null) return t;
            }
            return null;
        }

        private static void PatchStoragePollHtml() {
            Type storage = FindLoadedType("WASender.Storage");
            if (storage == null) return;
            BindingFlags bf = BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic;
            FieldInfo fHtml = storage.GetField("DocumentHtmlString", bf);
            if (fHtml != null && fHtml.FieldType == typeof(string)) {
                fHtml.SetValue(null, DarkPollHtmlPrefix);
            }
            FieldInfo fBtn = storage.GetField("DocumentButtonStypeStrig", bf);
            if (fBtn != null && fBtn.FieldType == typeof(string)) {
                fBtn.SetValue(null, DarkPollButtonStyle);
            }
        }

        internal static void PatchMaterialSkinManager() {
            Type msmType = FindLoadedType("MaterialSkin.MaterialSkinManager");
            if (msmType == null) return;
            PropertyInfo instProp = msmType.GetProperty("Instance", BindingFlags.Static | BindingFlags.Public);
            if (instProp == null) return;
            object msm = instProp.GetValue(null, null);
            if (msm == null) return;

            BindingFlags sbf = BindingFlags.Static | BindingFlags.NonPublic | BindingFlags.Public;

            if (!_materialPatched) {
                _materialPatched = true;
                SetColorAndBrush(msmType, sbf, "BACKDROP_DARK", WasPalette.BgCanvas);
                SetColorAndBrush(msmType, sbf, "BACKGROUND_DARK", WasPalette.BgSidebar);
                SetColorAndBrush(msmType, sbf, "BACKGROUND_ALTERNATIVE_DARK", WasPalette.BgElevated);
                SetColorAndBrush(msmType, sbf, "BACKGROUND_HOVER_DARK", Color.FromArgb(24, 255, 255, 255));
                SetColorAndBrush(msmType, sbf, "BACKGROUND_FOCUS_DARK", Color.FromArgb(40, 255, 255, 255));
                SetColorAndBrush(msmType, sbf, "BACKGROUND_DISABLED_DARK", WasPalette.BgCard);
                SetColorAndBrush(msmType, sbf, "EXPANSIONPANEL_FOCUS_DARK", WasPalette.BgElevated);
                SetStaticField(msmType, sbf, "CARD_BLACK", WasPalette.BgCard);

                // Em MaterialSkin.2, Theme.DARK consome TEXT_*_LIGHT e DIVIDERS_LIGHT
                SetColorAndBrush(msmType, sbf, "TEXT_HIGH_EMPHASIS_LIGHT", WasPalette.TextPrimary);
                SetColorAndBrush(msmType, sbf, "TEXT_HIGH_EMPHASIS_LIGHT_NOALPHA", WasPalette.TextPrimary);
                SetColorAndBrush(msmType, sbf, "TEXT_MEDIUM_EMPHASIS_LIGHT", WasPalette.TextSecondary);
                SetColorAndBrush(msmType, sbf, "TEXT_DISABLED_OR_HINT_LIGHT", WasPalette.TextMuted);
                SetColorAndBrush(msmType, sbf, "DIVIDERS_LIGHT", WasPalette.GrayDark);
                SetColorAndBrush(msmType, sbf, "DIVIDERS_ALTERNATIVE_LIGHT", WasPalette.GrayMid);
                SetColorAndBrush(msmType, sbf, "CHECKBOX_OFF_DARK", WasPalette.TextMuted);
                SetStaticField(msmType, sbf, "SWITCH_OFF_THUMB_DARK", WasPalette.TextSecondary);
                SetStaticField(msmType, sbf, "SWITCH_OFF_TRACK_DARK", WasPalette.GrayMid);
            }

            // Garante Theme = DARK (1)
            PropertyInfo themeProp = msmType.GetProperty("Theme", BindingFlags.Instance | BindingFlags.Public);
            if (themeProp != null) {
                object darkVal = Enum.ToObject(themeProp.PropertyType, 1);
                object cur = themeProp.GetValue(msm, null);
                if (cur == null || !cur.Equals(darkVal)) {
                    themeProp.SetValue(msm, darkVal, null);
                }
            }

            // Define ColorScheme: Primary zinc #1e1e22, DarkPrimary #17171a, LightPrimary #2b2b30, Accent prata #8f8f98
            Type csType = FindLoadedType("MaterialSkin.ColorScheme");
            Type tsType = FindLoadedType("MaterialSkin.TextShade");
            PropertyInfo csProp = msmType.GetProperty("ColorScheme", BindingFlags.Instance | BindingFlags.Public);
            if (csType != null && tsType != null && csProp != null) {
                ConstructorInfo ctor = csType.GetConstructor(new Type[] {
                    typeof(Color), typeof(Color), typeof(Color), typeof(Color), tsType
                });
                if (ctor != null) {
                    object whiteShade = Enum.Parse(tsType, "WHITE");
                    object current = csProp.GetValue(msm, null);
                    bool needsSet = true;
                    if (current != null) {
                        FieldInfo pf = csType.GetField("PrimaryColor");
                        FieldInfo af = csType.GetField("AccentColor");
                        if (pf != null && af != null) {
                            Color pc = (Color)pf.GetValue(current);
                            Color ac = (Color)af.GetValue(current);
                            if (pc.ToArgb() == WasPalette.BgCard.ToArgb() && ac.ToArgb() == WasPalette.SilverTop.ToArgb()) {
                                needsSet = false;
                            }
                        }
                    }
                    if (needsSet) {
                        object scheme = ctor.Invoke(new object[] {
                            WasPalette.BgCard,
                            WasPalette.BgSidebar,
                            WasPalette.GrayDark,
                            WasPalette.SilverTop,
                            whiteShade
                        });
                        csProp.SetValue(msm, scheme, null);
                    }
                }
            }
        }

        private static void SetColorAndBrush(Type t, BindingFlags bf, string name, Color c) {
            SetStaticField(t, bf, name, c);
            SetStaticField(t, bf, name + "_BRUSH", new SolidBrush(c));
        }

        private static void SetStaticField(Type t, BindingFlags bf, string name, object val) {
            FieldInfo f = t.GetField(name, bf);
            if (f != null && val != null && f.FieldType.IsAssignableFrom(val.GetType())) {
                try { f.SetValue(null, val); } catch { }
            }
        }

        internal static bool IsPortugueseActive() {
            try {
                Type strings = FindLoadedType("WASender.Strings");
                if (strings == null) return true;
                FieldInfo f = strings.GetField("selectedLanguage", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
                if (f == null) return true;
                string v = f.GetValue(null) as string;
                if (string.IsNullOrEmpty(v)) return true;
                return v.IndexOf("Portug", StringComparison.OrdinalIgnoreCase) >= 0;
            } catch {
                return true;
            }
        }

        private static bool IsMainSenderForm(Form form) {
            return form != null && form.GetType().FullName == "WASender.WaSenderForm";
        }

        internal static bool IsBrowserWindow(Control c) {
            if (c == null) return false;
            Type t = c.GetType();
            while (t != null) {
                string fn = t.FullName ?? "";
                if (fn == "WASender.Browser" || fn == "WASender.WaSenderBrowser") return true;
                t = t.BaseType;
            }
            return false;
        }

        internal static bool IsExcludedControl(Control c) {
            if (c == null) return true;
            if (IsBrowserWindow(c)) return true;
            Type t = c.GetType();
            while (t != null) {
                string fn = t.FullName ?? "";
                if (fn.StartsWith("CefSharp.", StringComparison.Ordinal) ||
                    fn.StartsWith("Microsoft.Web.WebView2.", StringComparison.Ordinal) ||
                    fn == "WASender.MainUC") {
                    return true;
                }
                t = t.BaseType;
            }
            return false;
        }

        private static bool IsCustomShellControl(Control c) {
            if (c == null) return false;
            string ns = c.GetType().Namespace;
            return ns == "WasVisual";
        }

        private static bool IsMaterialForm(Form f) {
            Type t = f.GetType();
            while (t != null) {
                if (t.FullName == "MaterialSkin.Controls.MaterialForm") return true;
                t = t.BaseType;
            }
            return false;
        }

        private static void ApplyInternal(Form form) {
            if (form == null || form.IsDisposed || IsBrowserWindow(form)) return;
            if (string.Equals(form.Tag as string, "was-custom-dialog", StringComparison.Ordinal)) return;
            if (IsActivationDialog(form)) {
                FormTrack actTr = TrackedForms.GetOrCreateValue(form);
                if (!actTr.ActivationStyled) {
                    StyleActivationDialog(form, actTr);
                }
                actTr.Attached = true;
                actTr.LastStyleUtc = DateTime.UtcNow;
                return;
            }
            PatchMaterialSkinManager();

            bool isMain = IsMainSenderForm(form);
            bool isPt = IsPortugueseActive();
            bool isMat = IsMaterialForm(form);

            try {
                if (form.BackColor.ToArgb() != WasPalette.BgCanvas.ToArgb()) {
                    form.BackColor = WasPalette.BgCanvas;
                }
                form.ForeColor = WasPalette.TextPrimary;
            } catch { }

            if (isPt && !isMain) {
                TranslateControlText(form);
            }

            if (isMat && !isMain) {
                HookInternalMaterialFormPaint(form);
            } else if (!isMat && !isMain) {
                // Ex: Warmer (AeroWizard), LicenseGate dialog, Alert
                WasPalette.EnableDoubleBuffer(form);
                TryEnableDarkTitleBar(form);
                if (form.GetType().FullName == "WASender.Alerts.Alert") {
                    form.BackColor = WasPalette.BgCard;
                }
            }

            HookDynamicChildren(form);
            StyleControlChildren(form, isPt);
            if (form.ContextMenuStrip != null) StyleToolStrip(form.ContextMenuStrip, isPt);

            // Mantém diasBrandingPanel discreto/oculto no header legado do WaSenderForm
            if (isMain) {
                Control[] db = form.Controls.Find("diasBrandingPanel", false);
                for (int i = 0; i < db.Length; i++) {
                    if (db[i].Visible) db[i].Visible = false;
                }
                WasShellLayout.RefreshDynamic(form);
            } else {
                AvoidInternalLabelOverlaps(form);
                if (isMat) {
                    EnsureInternalFormFits(form);
                }
            }
        }

        private static void EnsureInternalFormFits(Form form) {
            if (form == null || form.IsDisposed || form.WindowState != FormWindowState.Normal) return;
            if (!form.Visible || !form.IsHandleCreated) return;
            FormTrack track = TrackedForms.GetOrCreateValue(form);
            if (track.FittedOnce) return;
            track.FittedOnce = true;
            try {
                int maxR = 0;
                int maxB = 0;
                foreach (Control c in form.Controls) {
                    if (!c.Visible || c.Name == "wasHeaderAccent") continue;
                    if (c.Dock != DockStyle.None) continue;
                    string tn = c.GetType().Name;
                    if (tn.IndexOf("Drawer", StringComparison.OrdinalIgnoreCase) >= 0) continue;
                    // Controles ancorados à direita/base acompanham o redimensionamento; não expandem o formulário
                    if ((c.Anchor & AnchorStyles.Right) == 0 && c.Right > maxR) maxR = c.Right;
                    if ((c.Anchor & AnchorStyles.Bottom) == 0 && c.Bottom > maxB) maxB = c.Bottom;
                }
                int curW = form.ClientSize.Width;
                int curH = form.ClientSize.Height;
                if (curW <= 0 || curH <= 0) return;
                Rectangle wa = Screen.FromControl(form).WorkingArea;
                int needW = maxR > curW + 2 ? maxR + 12 : curW;
                int needH = maxB > curH + 2 ? maxB + 12 : curH;
                int maxW = Math.Max(curW, Math.Min(curW + 180, wa.Width - 24));
                int maxH = Math.Max(curH, Math.Min(curH + 180, wa.Height - 24));
                int targetW = Math.Min(needW, maxW);
                int targetH = Math.Min(needH, maxH);
                if (targetW > curW || targetH > curH) {
                    int chromeW = Math.Max(0, form.Width - curW);
                    int chromeH = Math.Max(0, form.Height - curH);
                    if (form.MaximumSize.Width > 0 && form.MaximumSize.Width < targetW + chromeW) {
                        form.MaximumSize = new Size(targetW + chromeW, form.MaximumSize.Height);
                    }
                    if (form.MaximumSize.Height > 0 && form.MaximumSize.Height < targetH + chromeH) {
                        form.MaximumSize = new Size(form.MaximumSize.Width, targetH + chromeH);
                    }
                    form.ClientSize = new Size(targetW, targetH);
                    if (form.Left + form.Width > wa.Right) {
                        form.Left = Math.Max(wa.Left + 4, wa.Right - form.Width - 4);
                    }
                    if (form.Top + form.Height > wa.Bottom) {
                        form.Top = Math.Max(wa.Top + 4, wa.Bottom - form.Height - 4);
                    }
                }
                if (needW > targetW + 6 || needH > targetH + 6) {
                    form.AutoScroll = true;
                }
            } catch { }
        }

        private static readonly ConditionalWeakTable<Control, object> NudgedControls = new ConditionalWeakTable<Control, object>();

        private static void AvoidInternalLabelOverlaps(Control root) {
            if (root == null || root.IsDisposed || IsExcludedControl(root)) return;
            for (int i = 0; i < root.Controls.Count; i++) {
                Control c = root.Controls[i];
                if (!c.Visible || IsExcludedControl(c)) continue;
                Label lbl = c as Label;
                if (lbl != null && !string.IsNullOrEmpty(lbl.Text) && lbl.Dock == DockStyle.None) {
                    object seen;
                    if (!NudgedControls.TryGetValue(lbl, out seen)) {
                        for (int j = 0; j < root.Controls.Count; j++) {
                            if (i == j) continue;
                            Control sib = root.Controls[j];
                            if (!sib.Visible || sib.Dock != DockStyle.None) continue;
                            string sfn = sib.GetType().FullName ?? "";
                            bool isInput = (sib is ComboBox) || (sib is TextBoxBase) || (sib is NumericUpDown) ||
                                sfn.StartsWith("MaterialSkin.Controls.MaterialComboBox", StringComparison.Ordinal) ||
                                sfn.StartsWith("MaterialSkin.Controls.MaterialTextBox", StringComparison.Ordinal);
                            if (!isInput) continue;
                            if (sib.Left <= lbl.Left + 8) continue;
                            bool sameRow = lbl.Top < sib.Bottom - 2 && lbl.Bottom > sib.Top + 2;
                            if (!sameRow) continue;
                            int textW = lbl.AutoSize ? lbl.Width : TextRenderer.MeasureText(lbl.Text, lbl.Font).Width + 2;
                            int overlap = (lbl.Left + textW) - (sib.Left - 6);
                            if (overlap > 0 && overlap <= 32 && sib.Width > 120) {
                                int shift = overlap;
                                sib.Left += shift;
                                sib.Width -= shift;
                                NudgedControls.Add(lbl, new object());
                                break;
                            }
                        }
                    }
                }
                if (c.HasChildren) AvoidInternalLabelOverlaps(c);
            }
        }

        private static void HookInternalMaterialFormPaint(Form form) {
            object dummy;
            if (HookedControls.TryGetValue(form, out dummy)) return;
            HookedControls.Add(form, new object());
            WasPalette.EnableDoubleBuffer(form);
            try {
                int headerBottom = 63;
                PropertyInfo sp = form.GetType().GetProperty("FormStyle");
                if (sp != null) {
                    int sv = Convert.ToInt32(sp.GetValue(form, null));
                    if (sv == 0) headerBottom = 0;
                    else if (sv == 1) headerBottom = 24;
                    else if (sv == 2) headerBottom = 63;
                    else if (sv == 3) headerBottom = 71;
                    else if (sv == 4) headerBottom = 79;
                    else if (sv == 5) headerBottom = 87;
                }
                if (headerBottom >= 24 && form.Controls.Find("wasHeaderAccent", false).Length == 0) {
                    Panel line = new Panel();
                    line.Name = "wasHeaderAccent";
                    line.BackColor = WasPalette.Olive;
                    line.Bounds = new Rectangle(0, headerBottom, form.ClientSize.Width, 2);
                    line.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
                    form.Controls.Add(line);
                    line.BringToFront();
                }
            } catch { }
        }

        private static void HookDynamicChildren(Control parent) {
            object dummy;
            if (HookedControls.TryGetValue(parent, out dummy)) return;
            HookedControls.Add(parent, new object());
            parent.ControlAdded += delegate(object s, ControlEventArgs e) {
                try {
                    if (e != null && e.Control != null && !e.Control.IsDisposed) {
                        StyleSingleControl(e.Control, IsPortugueseActive());
                        StyleControlChildren(e.Control, IsPortugueseActive());
                    }
                } catch { }
            };
        }

        internal static void StyleControlChildren(Control parent, bool isPt) {
            if (parent == null || parent.IsDisposed) return;
            for (int i = 0; i < parent.Controls.Count; i++) {
                Control ch = null;
                try { ch = parent.Controls[i]; } catch { continue; }
                if (ch == null || ch.IsDisposed || IsExcludedControl(ch)) continue;
                StyleSingleControl(ch, isPt);
                if (!IsCustomShellControl(ch)) {
                    StyleControlChildren(ch, isPt);
                } else {
                    // Ainda estiliza filhos nativos embutidos dentro de um RoundedCardPanel do shell
                    StyleControlChildren(ch, isPt);
                }
            }
        }

        internal static void StyleSingleControl(Control c, bool isPt) {
            if (c == null || c.IsDisposed || IsExcludedControl(c)) return;
            if (IsCustomShellControl(c)) {
                HookDynamicChildren(c);
                return;
            }

            if (c.ContextMenuStrip != null) StyleToolStrip(c.ContextMenuStrip, isPt);

            // WebBrowser: mantém webBrowser11 (Dashboard.html) e navegadores externos (SocialMediaExtractor) intactos;
            // escurece apenas strips de enquetes/botões em groupBox/AddMessage/ButtonHolder e documentos about:blank.
            WebBrowser wb = c as WebBrowser;
            if (wb != null) {
                if (string.Equals(wb.Name, "webBrowser11", StringComparison.OrdinalIgnoreCase)) return;
                Form owner = wb.FindForm();
                string ownerName = owner != null ? owner.GetType().Name : "";
                if (ownerName == "SocialMediaExtractor") return;
                if (ownerName == "WaSenderForm" || ownerName == "AddMessage" || ownerName == "ButtonHolder") {
                    StylePollWebBrowser(wb, true);
                } else if (ownerName == "GetPollResults" || ownerName == "InfoWindow") {
                    StylePollWebBrowser(wb, false);
                }
                return;
            }

            string typeName = c.GetType().FullName ?? "";
            string shortName = c.GetType().Name;

            if (typeName == "MaterialSkin.Controls.MaterialButton") {
                StyleMaterialButton(c, isPt);
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialCard") {
                StyleMaterialCard(c);
                HookDynamicChildren(c);
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialMultiLineTextBox2" ||
                typeName == "MaterialSkin.Controls.MaterialTextBox" ||
                typeName == "MaterialSkin.Controls.MaterialTextBox2" ||
                typeName == "MaterialSkin.Controls.MaterialMaskedTextBox") {
                StyleMaterialTextBox(c, isPt);
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialComboBox") {
                c.BackColor = WasPalette.BgInput;
                c.ForeColor = WasPalette.TextPrimary;
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialCheckbox" ||
                typeName == "MaterialSkin.Controls.MaterialRadioButton" ||
                typeName == "MaterialSkin.Controls.MaterialSwitch") {
                c.ForeColor = WasPalette.TextPrimary;
                if (isPt) TranslateControlText(c);
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialTabControl") {
                c.BackColor = WasPalette.BgCard;
                HookDynamicChildren(c);
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialTabSelector") {
                c.BackColor = WasPalette.BgElevated;
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialListView") {
                c.BackColor = WasPalette.BgInput;
                c.ForeColor = WasPalette.TextPrimary;
                ListView lv = c as ListView;
                if (lv != null && isPt) {
                    foreach (ColumnHeader col in lv.Columns) TranslateColumnHeader(col);
                }
                return;
            }
            if (typeName == "MaterialSkin.Controls.MaterialLabel") {
                c.ForeColor = WasPalette.TextPrimary;
                if (isPt) TranslateControlText(c);
                return;
            }
            if (typeName == "AeroWizard.StepWizardControl" || typeName == "AeroWizard.WizardControl" ||
                typeName == "AeroWizard.WizardPage" || typeName == "AeroWizard.WizardPageContainer") {
                c.BackColor = WasPalette.BgCard;
                c.ForeColor = WasPalette.TextPrimary;
                if (typeName == "AeroWizard.StepWizardControl" || typeName == "AeroWizard.WizardControl") {
                    StyleAeroWizard(c);
                }
                if (isPt) TranslateControlText(c);
                HookDynamicChildren(c);
                return;
            }

            DataGridView dgv = c as DataGridView;
            if (dgv != null) {
                StyleDataGridView(dgv, isPt);
                return;
            }

            GroupBox gb = c as GroupBox;
            if (gb != null) {
                StyleGroupBox(gb, isPt);
                HookDynamicChildren(gb);
                return;
            }

            TabPage tp = c as TabPage;
            if (tp != null) {
                tp.UseVisualStyleBackColor = false;
                tp.BackColor = (tp.Name == "tabPage1" || tp.Name == "tabPage2" || tp.Name == "Tools")
                    ? WasPalette.BgCanvas
                    : WasPalette.BgCard;
                tp.ForeColor = WasPalette.TextPrimary;
                if (isPt) TranslateControlText(tp);
                HookDynamicChildren(tp);
                return;
            }

            TabControl tc = c as TabControl;
            if (tc != null) {
                tc.BackColor = WasPalette.BgCard;
                HookDynamicChildren(tc);
                return;
            }

            Button btn = c as Button;
            if (btn != null) {
                StyleStandardButton(btn, isPt);
                return;
            }

            TextBoxBase tb = c as TextBoxBase;
            if (tb != null) {
                if (tb.Parent is SearchPillBox) {
                    tb.BackColor = WasPalette.BgPill;
                    return;
                }
                string parentType = tb.Parent != null ? (tb.Parent.GetType().FullName ?? "") : "";
                bool insideMat = parentType.StartsWith("MaterialSkin.Controls.Material", StringComparison.Ordinal) &&
                    parentType.IndexOf("TextBox", StringComparison.Ordinal) >= 0;
                tb.BackColor = WasPalette.BgInput;
                tb.ForeColor = WasPalette.TextPrimary;
                if (!insideMat && tb.BorderStyle != BorderStyle.None) {
                    tb.BorderStyle = BorderStyle.FixedSingle;
                    AttachDarkTextBorder(tb);
                }
                return;
            }

            ComboBox cb = c as ComboBox;
            if (cb != null) {
                cb.BackColor = WasPalette.BgInput;
                cb.ForeColor = WasPalette.TextPrimary;
                cb.FlatStyle = FlatStyle.Flat;
                return;
            }

            ListBox lb = c as ListBox;
            if (lb != null) {
                if (lb.DrawMode == DrawMode.OwnerDrawFixed) return;
                lb.BackColor = WasPalette.BgInput;
                lb.ForeColor = WasPalette.TextPrimary;
                lb.BorderStyle = BorderStyle.FixedSingle;
                return;
            }

            ListView lvStd = c as ListView;
            if (lvStd != null) {
                lvStd.BackColor = WasPalette.BgInput;
                lvStd.ForeColor = WasPalette.TextPrimary;
                lvStd.BorderStyle = BorderStyle.FixedSingle;
                if (isPt) {
                    foreach (ColumnHeader col in lvStd.Columns) TranslateColumnHeader(col);
                }
                return;
            }

            DateTimePicker dtp = c as DateTimePicker;
            if (dtp != null) {
                dtp.CalendarMonthBackground = WasPalette.BgCard;
                dtp.CalendarForeColor = WasPalette.TextPrimary;
                dtp.CalendarTitleBackColor = WasPalette.OliveDeep;
                dtp.CalendarTitleForeColor = WasPalette.TextPrimary;
                return;
            }

            LinkLabel ll = c as LinkLabel;
            if (ll != null) {
                ll.LinkColor = WasPalette.OliveText;
                ll.ActiveLinkColor = WasPalette.TextPrimary;
                ll.VisitedLinkColor = WasPalette.Olive;
                ll.BackColor = Color.Transparent;
                if (isPt) TranslateControlText(ll);
                return;
            }

            Label lbl = c as Label;
            if (lbl != null) {
                if (lbl.Name != "diasBrandingPanel") {
                    lbl.ForeColor = IsMutedLabel(lbl) ? WasPalette.TextSecondary : WasPalette.TextPrimary;
                    if (lbl.Parent is GroupBox || lbl.Parent is Panel || lbl.Parent is TabPage || lbl.Parent is Form) {
                        lbl.BackColor = Color.Transparent;
                    }
                    if (isPt) TranslateControlText(lbl);
                }
                return;
            }

            CheckBox chk = c as CheckBox;
            if (chk != null) {
                chk.ForeColor = WasPalette.TextPrimary;
                chk.BackColor = Color.Transparent;
                if (isPt) TranslateControlText(chk);
                return;
            }

            RadioButton rb = c as RadioButton;
            if (rb != null) {
                rb.ForeColor = WasPalette.TextPrimary;
                rb.BackColor = Color.Transparent;
                if (isPt) TranslateControlText(rb);
                return;
            }

            PictureBox pic = c as PictureBox;
            if (pic != null) {
                if (pic.Name == "pictureBox1" && IsInsideMainForm(pic)) {
                    pic.BackColor = WasPalette.BgCanvas;
                } else {
                    pic.BackColor = Color.Transparent;
                }
                RecolorMintStepBadge(pic);
                return;
            }

            ToolStrip ts = c as ToolStrip;
            if (ts != null) {
                StyleToolStrip(ts, isPt);
                return;
            }

            UserControl uc = c as UserControl;
            if (uc != null) {
                if (uc.BackColor != Color.Transparent) {
                    uc.BackColor = WasPalette.BgCanvas;
                }
                uc.ForeColor = WasPalette.TextPrimary;
                HookDynamicChildren(uc);
                return;
            }

            Panel pnl = c as Panel;
            if (pnl != null) {
                if (pnl.Name == "diasBrandingPanel" || pnl.Name == "wasHeaderAccent") return;
                if (shortName == "TableLayoutPanel" || shortName == "FlowLayoutPanel" || shortName == "Panel") {
                    if (pnl.BackColor != Color.Transparent) {
                        Color pbg = pnl.Parent != null ? pnl.Parent.BackColor : WasPalette.BgCanvas;
                        if (pbg == Color.Transparent) pbg = WasPalette.BgCard;
                        if (pnl.BackColor.GetBrightness() > 0.4f || pnl.BackColor == SystemColors.Control ||
                            pnl.BackColor == Color.White || (pnl.BackColor.R > 35 && pnl.BackColor.G > 45)) {
                            pnl.BackColor = pbg;
                        }
                    }
                    pnl.ForeColor = WasPalette.TextPrimary;
                }
                HookDynamicChildren(pnl);
            }
        }

        private static bool IsMutedLabel(Label lbl) {
            string t = (lbl.Text ?? "").Trim();
            if (t.StartsWith("Nota", StringComparison.OrdinalIgnoreCase) ||
                t.StartsWith("Observação", StringComparison.OrdinalIgnoreCase) ||
                t.StartsWith("1)") || t.StartsWith("2)") || t.StartsWith("3)")) {
                return true;
            }
            return false;
        }

        private static bool IsInsideMainForm(Control c) {
            if (c == null) return false;
            Form f = c.FindForm();
            return f != null && IsMainSenderForm(f);
        }

        private static bool LooksPrimary(Control c) {
            string name = (c.Name ?? "").ToLowerInvariant();
            bool inMain = IsInsideMainForm(c);
            if (name == "btnstart" || name == "btnstartgroup" || name == "btninitwa" ||
                name == "btnsave" || name == "btnok" || name == "btnactivate" ||
                name == "wassalvarmodelo") {
                return true;
            }
            if (name == "wasabrirmodelo" ||
                (inMain && (name == "materialbutton1" || name == "materialbutton2" || name.StartsWith("btnaddfile") ||
                 name == "materialbutton4" || name == "materialbutton5" || name == "materialbutton6" ||
                 name == "materialbutton7" || name == "materialbutton8" ||
                 name.StartsWith("materialbutton1") || name.StartsWith("materialbutton2") || name == "materialbutton30")) ||
                name.Contains("cancel") || name.Contains("close") || name.Contains("stop") ||
                name.Contains("clear") || name.Contains("delete") || name.Contains("remove")) {
                return false;
            }
            string txt = (c.Text ?? "").Replace("&", "").Trim();
            if (txt.Length == 0 || txt == "?") return false;
            string low = txt.ToLowerInvariant();
            for (int i = 0; i < SecondaryTokens.Length; i++) {
                if (low.IndexOf(SecondaryTokens[i], StringComparison.Ordinal) >= 0) return false;
            }
            string[] words = txt.Split(new char[] { ' ', '\t', '\r', '\n', ':', '(', ')' }, StringSplitOptions.RemoveEmptyEntries);
            if (words.Length > 0 && PrimaryKeywords.Contains(words[0])) return true;
            return false;
        }

        private static bool LooksSoftOlive(Control c) {
            string name = (c.Name ?? "").ToLowerInvariant();
            if (name == "wassalvarmodelo") return true;
            if (!IsInsideMainForm(c)) return false;
            return name.StartsWith("btnaddfile") ||
                   name == "materialbutton4" || name == "materialbutton5" ||
                   name == "materialbutton6" || name == "materialbutton7" || name == "materialbutton8";
        }

        private static void StyleMaterialButton(Control btn, bool isPt) {
            // Preserva SALVAR / ABRIR exatos (test-saved-ui)
            if (isPt && btn.Name != "wasSalvarModelo" && btn.Name != "wasAbrirModelo") {
                TranslateControlText(btn);
            }
            try {
                Type t = btn.GetType();
                PropertyInfo pShadow = t.GetProperty("DrawShadows");
                if (pShadow != null) pShadow.SetValue(btn, false, null);
                PropertyInfo pAccent = t.GetProperty("UseAccentColor");
                if (pAccent != null) pAccent.SetValue(btn, LooksPrimary(btn) && !LooksSoftOlive(btn), null);
                PropertyInfo pType = t.GetProperty("Type");
                if (pType != null) pType.SetValue(btn, Enum.ToObject(pType.PropertyType, 2), null);
            } catch { }

            BtnState state;
            bool isNew = !HookedButtons.TryGetValue(btn, out state);
            if (isNew) {
                state = new BtnState();
                HookedButtons.Add(btn, state);
                btn.Cursor = Cursors.Hand;
                btn.MouseEnter += delegate { state.Hover = true; btn.Invalidate(); };
                btn.MouseLeave += delegate { state.Hover = false; state.Pressed = false; btn.Invalidate(); };
                btn.MouseDown += delegate(object s, MouseEventArgs e) { if (e.Button == MouseButtons.Left) { state.Pressed = true; btn.Invalidate(); } };
                btn.MouseUp += delegate { state.Pressed = false; btn.Invalidate(); };
                btn.Paint += OnMaterialButtonPaint;
            }
            bool newPrimary = LooksPrimary(btn);
            bool newSoft = LooksSoftOlive(btn);
            bool changed = isNew || state.IsPrimary != newPrimary || state.IsSoftOlive != newSoft;
            state.IsPrimary = newPrimary;
            state.IsSoftOlive = newSoft;
            HookPrimaryMaterialButton(btn, state);
            if (changed) btn.Invalidate();
        }

        private static void OnMaterialButtonPaint(object sender, PaintEventArgs e) {
            Control btn = sender as Control;
            if (btn == null || btn.IsDisposed || btn.Width < 12 || btn.Height < 12) return;
            BtnState st;
            if (!HookedButtons.TryGetValue(btn, out st)) return;

            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.None;
            g.PixelOffsetMode = PixelOffsetMode.Default;
            g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

            Color outer = btn.Parent != null ? btn.Parent.BackColor : WasPalette.BgCard;
            if (outer == Color.Transparent) {
                outer = (btn.Parent is GroupBox) ? WasPalette.BgCardInner : WasPalette.BgCard;
            }
            using (SolidBrush bg = new SolidBrush(outer)) {
                g.FillRectangle(bg, -1, -1, btn.Width + 2, btn.Height + 2);
            }
            g.SmoothingMode = SmoothingMode.AntiAlias;

            Rectangle rect = new Rectangle(0, 0, btn.Width - 1, btn.Height - 1);
            int radius = Math.Min(8, Math.Max(4, btn.Height / 2));
            Color fg;
            using (GraphicsPath path = WasPalette.RoundedRect(rect, radius)) {
                if (!btn.Enabled) {
                    using (SolidBrush sb = new SolidBrush(WasPalette.BgPill)) g.FillPath(sb, path);
                    using (Pen pen = new Pen(WasPalette.GrayDark, 1f)) g.DrawPath(pen, path);
                    fg = WasPalette.TextMuted;
                } else if (st.IsSoftOlive) {
                    WasPalette.FillSecondaryGradient(g, path, rect, st.Hover, st.Pressed, true);
                    using (Pen pen = new Pen(st.Hover ? WasPalette.BorderFocus : WasPalette.BorderStrong, 1f)) g.DrawPath(pen, path);
                    fg = st.Hover ? Color.White : WasPalette.TextPrimary;
                } else if (st.IsPrimary) {
                    WasPalette.FillPrimaryGradient(g, path, rect, st.Hover, st.Pressed);
                    using (Pen pen = new Pen(st.Hover ? WasPalette.AccentBorderHover : WasPalette.AccentBorder, 1f)) g.DrawPath(pen, path);
                    fg = WasPalette.OnAccent;
                } else {
                    WasPalette.FillSecondaryGradient(g, path, rect, st.Hover, st.Pressed, false);
                    using (Pen pen = new Pen(st.Hover ? WasPalette.BorderStrong : WasPalette.BorderCard, 1f)) g.DrawPath(pen, path);
                    fg = st.Hover ? Color.White : WasPalette.OliveText;
                }
            }

            string text = btn.Text ?? "";
            float fontSize = btn.Height <= 30 ? 8.2f : (btn.Width < 90 ? 8.3f : 8.8f);
            FontStyle fs = (st.IsPrimary || btn.Name == "wasSalvarModelo" || btn.Name == "wasAbrirModelo") ? FontStyle.Bold : FontStyle.Regular;
            using (Font f = WasPalette.FontUI(fontSize, fs)) {
                Rectangle tr = new Rectangle(8, 0, Math.Max(4, btn.Width - 16), btn.Height);
                TextRenderer.DrawText(g, text, f, tr, fg,
                    TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
            }
        }

        private static void StyleStandardButton(Button btn, bool isPt) {
            if (isPt && btn.Name != "wasSalvarModelo" && btn.Name != "wasAbrirModelo") {
                TranslateControlText(btn);
            }
            bool primary = LooksPrimary(btn);
            btn.UseVisualStyleBackColor = false;
            btn.FlatStyle = FlatStyle.Flat;
            btn.FlatAppearance.BorderSize = 1;
            btn.FlatAppearance.BorderColor = primary ? WasPalette.AccentBorder : WasPalette.BorderCard;
            btn.FlatAppearance.MouseOverBackColor = primary ? WasPalette.OliveHover : WasPalette.SoftAccentHover;
            btn.FlatAppearance.MouseDownBackColor = primary ? WasPalette.OliveMid : WasPalette.BgPillActive;
            btn.BackColor = primary ? WasPalette.Olive : WasPalette.BgBtnSec;
            btn.ForeColor = primary ? WasPalette.OnAccent : WasPalette.OliveText;
            btn.Cursor = Cursors.Hand;
        }

        private static void StyleMaterialCard(Control card) {
            object dummy;
            if (HookedControls.TryGetValue(card, out dummy)) return;
            HookedControls.Add(card, new object());
            card.BackColor = WasPalette.BgCard;
            card.Paint += delegate(object s, PaintEventArgs e) {
                Control c = s as Control;
                if (c == null || c.IsDisposed) return;
                e.Graphics.SmoothingMode = SmoothingMode.None;
                e.Graphics.PixelOffsetMode = PixelOffsetMode.Default;
                Rectangle r = new Rectangle(0, 0, c.Width - 1, c.Height - 1);
                using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawRectangle(p, r);
                }
            };
        }

        private static void StyleMaterialTextBox(Control tb, bool isPt) {
            try {
                Type t = tb.GetType();
                if (isPt) {
                    PropertyInfo hp = t.GetProperty("Hint");
                    if (hp != null && hp.CanWrite) {
                        string h = hp.GetValue(tb, null) as string;
                        string mapped = TranslateString(h);
                        if (mapped != null && mapped != h) hp.SetValue(tb, mapped, null);
                    }
                }
                FieldInfo inner = t.GetField("baseTextBox", BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
                if (inner != null) {
                    Control baseTb = inner.GetValue(tb) as Control;
                    if (baseTb != null) {
                        baseTb.BackColor = WasPalette.BgInput;
                        baseTb.ForeColor = WasPalette.TextPrimary;
                    }
                }
                PropertyInfo ua = t.GetProperty("UseAccent");
                if (ua != null && ua.CanWrite) ua.SetValue(tb, true, null);
            } catch { }
            if (tb.Name == "txtMsgOne" || tb.Name == "txtMsgTwo" || tb.Name == "txtMsgThree" ||
                tb.Name == "txtMsgFour" || tb.Name == "txtMsgFive" || tb.Name == "txtMsgOneGroup" ||
                tb.Name == "txtMsgTwoGroup" || tb.Name == "txtMsgTHreeGroup" ||
                tb.Name == "txtMsgFourGroup" || tb.Name == "txtMsgFiveGroup") {
                try { tb.ForeColor = WasPalette.TextPrimary; } catch { }
            }
        }

        private static void StyleGroupBox(GroupBox gb, bool isPt) {
            if (isPt) TranslateControlText(gb);
            bool isAttachHost = string.Equals(gb.Tag as string, "was-attach-host", StringComparison.Ordinal);
            gb.BackColor = isAttachHost ? WasPalette.BgCard : WasPalette.BgCardInner;
            gb.ForeColor = WasPalette.TextSecondary;
            if (gb.FlatStyle != FlatStyle.Flat) gb.FlatStyle = FlatStyle.Flat;
            object dummy;
            if (HookedControls.TryGetValue(gb, out dummy)) return;
            HookedControls.Add(gb, new object());
            WasPalette.EnableDoubleBuffer(gb);
            gb.Resize += delegate { if (!gb.IsDisposed) gb.Invalidate(); };
            gb.Paint += delegate(object s, PaintEventArgs e) {
                GroupBox box = s as GroupBox;
                if (box == null || box.IsDisposed) return;
                Graphics g = e.Graphics;
                g.SmoothingMode = SmoothingMode.None;
                g.PixelOffsetMode = PixelOffsetMode.Default;
                g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
                if (string.Equals(box.Tag as string, "was-attach-host", StringComparison.Ordinal)) {
                    using (SolidBrush cb = new SolidBrush(WasPalette.BgCard)) g.FillRectangle(cb, -1, -1, box.Width + 2, box.Height + 2);
                    for (int i = 0; i < box.Controls.Count; i++) {
                        DataGridView dgvChild = box.Controls[i] as DataGridView;
                        if (dgvChild != null && dgvChild.Visible) {
                            Rectangle gr = new Rectangle(dgvChild.Left - 1, dgvChild.Top - 1, dgvChild.Width + 1, dgvChild.Height + 1);
                            using (Pen gp = new Pen(WasPalette.GrayDark, 1f)) g.DrawRectangle(gp, gr);
                        }
                    }
                    return;
                }
                Color outer = box.Parent != null ? box.Parent.BackColor : WasPalette.BgCard;
                if (outer == Color.Transparent) outer = WasPalette.BgCard;
                using (SolidBrush ob = new SolidBrush(outer)) g.FillRectangle(ob, -1, -1, box.Width + 2, box.Height + 2);
                g.SmoothingMode = SmoothingMode.AntiAlias;

                Rectangle rect = new Rectangle(0, 0, box.Width - 1, box.Height - 1);
                using (GraphicsPath path = WasPalette.RoundedRect(rect, 9)) {
                    using (SolidBrush fb = new SolidBrush(WasPalette.BgCardInner)) g.FillPath(fb, path);
                    using (Pen pen = new Pen(WasPalette.GrayDark, 1f)) g.DrawPath(pen, path);
                }
                string title = (box.Text ?? "").Trim();
                if (title.Length > 0) {
                    using (Font f = WasPalette.FontUI(8.4f, FontStyle.Bold)) {
                        TextRenderer.DrawText(g, title, f, new Rectangle(12, 6, Math.Max(40, box.Width - 120), 18),
                            WasPalette.TextSoft, TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
                    }
                }
            };
        }

        internal static void StyleDataGridView(DataGridView dgv, bool isPt) {
            WasPalette.EnableDoubleBuffer(dgv);
            dgv.EnableHeadersVisualStyles = false;
            dgv.BorderStyle = BorderStyle.None;
            dgv.BackgroundColor = WasPalette.BgInput;
            dgv.GridColor = ColorTranslator.FromHtml("#242429");
            dgv.CellBorderStyle = DataGridViewCellBorderStyle.Single;
            dgv.ColumnHeadersBorderStyle = DataGridViewHeaderBorderStyle.Single;
            dgv.ColumnHeadersHeightSizeMode = DataGridViewColumnHeadersHeightSizeMode.DisableResizing;
            dgv.ColumnHeadersHeight = 32;
            dgv.RowTemplate.Height = 28;

            dgv.ColumnHeadersDefaultCellStyle.BackColor = WasPalette.BgTableHead;
            dgv.ColumnHeadersDefaultCellStyle.ForeColor = WasPalette.TextSoft;
            dgv.ColumnHeadersDefaultCellStyle.SelectionBackColor = WasPalette.BgTableHead;
            dgv.ColumnHeadersDefaultCellStyle.SelectionForeColor = WasPalette.TextSoft;
            dgv.ColumnHeadersDefaultCellStyle.Font = WasPalette.FontUI(dgv.Columns.Count >= 6 ? 7.8f : 8.2f, FontStyle.Bold);
            dgv.ColumnHeadersDefaultCellStyle.Padding = new Padding(dgv.Columns.Count >= 6 ? 3 : 6, 0, dgv.Columns.Count >= 6 ? 3 : 6, 0);

            dgv.DefaultCellStyle.BackColor = WasPalette.BgInput;
            dgv.DefaultCellStyle.ForeColor = WasPalette.OliveText;
            dgv.DefaultCellStyle.SelectionBackColor = WasPalette.BgPillActive;
            dgv.DefaultCellStyle.SelectionForeColor = WasPalette.TextPrimary;
            dgv.DefaultCellStyle.Font = WasPalette.FontUI(8.6f, FontStyle.Regular);
            dgv.DefaultCellStyle.Padding = new Padding(6, 0, 6, 0);

            dgv.AlternatingRowsDefaultCellStyle.BackColor = WasPalette.BgAltRow;
            dgv.AlternatingRowsDefaultCellStyle.ForeColor = WasPalette.OliveText;
            dgv.AlternatingRowsDefaultCellStyle.SelectionBackColor = WasPalette.BgPillActive;
            dgv.AlternatingRowsDefaultCellStyle.SelectionForeColor = WasPalette.TextPrimary;

            dgv.RowHeadersDefaultCellStyle.BackColor = WasPalette.BgElevated;
            dgv.RowHeadersDefaultCellStyle.ForeColor = WasPalette.TextMuted;
            dgv.RowHeadersDefaultCellStyle.SelectionBackColor = WasPalette.OliveDeep;
            dgv.RowHeadersBorderStyle = DataGridViewHeaderBorderStyle.Single;
            if (dgv.RowHeadersVisible && dgv.RowHeadersWidth > 26) dgv.RowHeadersWidth = 24;

            for (int i = 0; i < dgv.Columns.Count; i++) {
                DataGridViewColumn col = dgv.Columns[i];
                if (isPt) {
                    string rawH = (col.HeaderText ?? "").Trim();
                    string mapped = string.Equals(rawH, "Settings", StringComparison.OrdinalIgnoreCase) ||
                                    string.Equals(rawH, "Configurações", StringComparison.OrdinalIgnoreCase)
                        ? "Config."
                        : (string.Equals(rawH, "Schedule Date", StringComparison.OrdinalIgnoreCase) ||
                           string.Equals(rawH, "Data do agendamento", StringComparison.OrdinalIgnoreCase)
                            ? "Data"
                            : TranslateString(col.HeaderText));
                    if (mapped != null && mapped != col.HeaderText) col.HeaderText = mapped;
                }
                DataGridViewButtonColumn bcol = col as DataGridViewButtonColumn;
                if (bcol != null) {
                    bcol.FlatStyle = FlatStyle.Flat;
                    bcol.DefaultCellStyle.BackColor = WasPalette.OliveDeep;
                    bcol.DefaultCellStyle.ForeColor = WasPalette.TextPrimary;
                    bcol.DefaultCellStyle.SelectionBackColor = WasPalette.Olive;
                    bcol.DefaultCellStyle.SelectionForeColor = WasPalette.OnAccent;
                }
            }
            if (dgv.Columns.Count >= 1 && dgv.Columns.Count <= 9 && dgv.AutoSizeColumnsMode == DataGridViewAutoSizeColumnsMode.None) {
                int visCount = 0;
                for (int i = 0; i < dgv.Columns.Count; i++) {
                    if (dgv.Columns[i].Visible) visCount++;
                }
                int avail = dgv.ClientSize.Width - (dgv.RowHeadersVisible ? dgv.RowHeadersWidth : 0) - 2;
                if (visCount >= 1 && visCount <= 9 && avail >= Math.Max(120, visCount * 52)) {
                    try { dgv.AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill; } catch { }
                }
            }
        }

        internal static void StyleToolStrip(ToolStrip ts, bool isPt) {
            if (ts == null || ts.IsDisposed) return;
            try {
                ts.Renderer = MenuRenderer;
                ts.BackColor = WasPalette.BgCard;
                ts.ForeColor = WasPalette.TextPrimary;
                foreach (ToolStripItem item in ts.Items) {
                    item.ForeColor = WasPalette.TextSecondary;
                    item.BackColor = WasPalette.BgCard;
                    if (isPt) {
                        string mapped = TranslateString(item.Text);
                        if (mapped != null && mapped != item.Text) item.Text = mapped;
                    }
                    ToolStripDropDownItem ddi = item as ToolStripDropDownItem;
                    if (ddi != null && ddi.HasDropDownItems) {
                        StyleToolStrip(ddi.DropDown, isPt);
                    }
                }
            } catch { }
        }

        private static void StylePollWebBrowser(WebBrowser wb, bool setEmptyPlaceholder) {
            object dummy;
            if (HookedControls.TryGetValue(wb, out dummy)) return;
            HookedControls.Add(wb, new object());
            try {
                wb.ScriptErrorsSuppressed = true;
                wb.IsWebBrowserContextMenuEnabled = false;
                wb.WebBrowserShortcutsEnabled = false;
                wb.DocumentCompleted += delegate { InjectDarkCssIntoBrowser(wb); };
                if (setEmptyPlaceholder && (wb.Document == null || string.IsNullOrEmpty(wb.DocumentText) ||
                    wb.Url == null || wb.Url.AbsoluteUri == "about:blank")) {
                    wb.DocumentText = DarkPollHtmlPrefix +
                        "<span style='color:#71717a;font-size:10.5px;'>Nenhuma enquete adicionada nesta aba.</span></body></html>";
                } else {
                    InjectDarkCssIntoBrowser(wb);
                }
            } catch { }
        }

        private static void InjectDarkCssIntoBrowser(WebBrowser wb) {
            try {
                if (wb == null || wb.IsDisposed || wb.Document == null || wb.Document.Body == null) return;
                wb.Document.Body.Style = "margin:0;padding:4px 6px;background-color:#17171a;color:#f4f4f5;font-family:Segoe UI,Arial,sans-serif;";
                HtmlElement head = wb.Document.GetElementsByTagName("head").Count > 0
                    ? wb.Document.GetElementsByTagName("head")[0]
                    : null;
                if (head != null && wb.Document.GetElementById("wasDarkPollCss") == null) {
                    HtmlElement st = wb.Document.CreateElement("style");
                    st.Id = "wasDarkPollCss";
                    st.SetAttribute("type", "text/css");
                    string css = "html,body{background:#17171a!important;color:#f4f4f5!important;margin:0;padding:4px 6px;}" +
                        "button{background:#26262b!important;color:#f4f4f5!important;border:1px solid #3f3f46!important;border-radius:8px!important;padding:4px 10px!important;font-size:11px!important;}" +
                        "table,tr,td,th{background:#131316!important;color:#f4f4f5!important;border-color:#2b2b30!important;}";
                    try {
                        object dom = st.DomElement;
                        object sheet = dom.GetType().InvokeMember("styleSheet", BindingFlags.GetProperty, null, dom, null);
                        if (sheet != null) {
                            sheet.GetType().InvokeMember("cssText", BindingFlags.SetProperty, null, sheet, new object[] { css });
                        } else {
                            st.InnerText = css;
                        }
                    } catch {
                        try { st.InnerText = css; } catch { }
                    }
                    head.AppendChild(st);
                }
            } catch { }
        }

        private static void TranslateColumnHeader(ColumnHeader col) {
            string m = TranslateString(col.Text);
            if (m != null && m != col.Text) col.Text = m;
        }

        private static void TranslateControlText(Control c) {
            if (c == null || c is TextBoxBase) return;
            string cur = c.Text;
            if (string.IsNullOrEmpty(cur)) return;
            string mapped = TranslateString(cur);
            if (mapped != null && mapped != cur) {
                try { c.Text = mapped; } catch { }
            }
        }

        internal static string TranslateString(string input) {
            if (string.IsNullOrWhiteSpace(input)) return input;
            string trimmed = input.Trim();
            string mapped;
            if (PtBrExactMap.TryGetValue(trimmed, out mapped)) return mapped;
            if (trimmed.IndexOf("plataforma", StringComparison.OrdinalIgnoreCase) >= 0) {
                string r = trimmed;
                r = ReplaceCI(r, "do plataforma", "do WhatsApp");
                r = ReplaceCI(r, "no plataforma", "no WhatsApp");
                r = ReplaceCI(r, "da plataforma", "do WhatsApp");
                r = ReplaceCI(r, "de plataforma", "do WhatsApp");
                r = ReplaceCI(r, "o plataforma", "o WhatsApp");
                r = ReplaceCI(r, "plataforma", "WhatsApp");
                return r;
            }
            return input;
        }

        private static string ReplaceCI(string src, string oldVal, string newVal) {
            int idx = src.IndexOf(oldVal, StringComparison.OrdinalIgnoreCase);
            if (idx < 0) return src;
            return src.Substring(0, idx) + newVal + ReplaceCI(src.Substring(idx + oldVal.Length), oldVal, newVal);
        }

        private static readonly ConditionalWeakTable<PictureBox, object> RecoloredBadges = new ConditionalWeakTable<PictureBox, object>();

        private static void RecolorMintStepBadge(PictureBox pic) {
            if (pic == null || pic.Image == null) return;
            object done;
            if (RecoloredBadges.TryGetValue(pic, out done)) return;
            RecoloredBadges.Add(pic, new object());
            Bitmap src = pic.Image as Bitmap;
            if (src == null) return;
            if (src.Width < 20 || src.Height < 20 || src.Width > 180 || src.Height > 180) return;
            int ratio = Math.Abs(src.Width - src.Height);
            if (ratio > Math.Max(src.Width, src.Height) / 3) return;
            try {
                int w = src.Width;
                int h = src.Height;
                int mintCount = 0;
                int opaqueCount = 0;
                using (Bitmap probe = new Bitmap(w, h, PixelFormat.Format32bppArgb)) {
                    using (Graphics g = Graphics.FromImage(probe)) {
                        g.DrawImage(src, 0, 0, w, h);
                    }
                    for (int y = 0; y < h; y += 2) {
                        for (int x = 0; x < w; x += 2) {
                            Color px = probe.GetPixel(x, y);
                            if (px.A < 80) continue;
                            opaqueCount++;
                            int mx = Math.Max(px.R, Math.Max(px.G, px.B));
                            int mn = Math.Min(px.R, Math.Min(px.G, px.B));
                            float sat = mx > 0 ? (float)(mx - mn) / mx : 0f;
                            if (sat > 0.22f && ((px.G > px.R + 18 && px.G >= px.B - 12) || (px.B > px.G + 20 && px.R > px.G + 10))) {
                                mintCount++;
                            }
                        }
                    }
                    if (opaqueCount == 0 || (mintCount * 100 / opaqueCount) < 12) return;
                    Bitmap dst = new Bitmap(w, h, PixelFormat.Format32bppArgb);
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            Color px = probe.GetPixel(x, y);
                            if (px.A == 0) {
                                dst.SetPixel(x, y, px);
                                continue;
                            }
                            int mx = Math.Max(px.R, Math.Max(px.G, px.B));
                            int mn = Math.Min(px.R, Math.Min(px.G, px.B));
                            float sat = mx > 0 ? (float)(mx - mn) / mx : 0f;
                            if (px.R < 16 && px.G < 16 && px.B < 16) {
                                dst.SetPixel(x, y, Color.FromArgb(0, 0, 0, 0));
                                continue;
                            }
                            if (sat > 0.14f && ((px.G > px.R + 10 && px.G >= px.B - 14) || (px.B > px.G + 14 && px.R > px.G + 6))) {
                                // Mistura proporcional entre texto escuro (dígitos anti-aliased) e cinza claro #c8caca
                                float t = Math.Min(1f, sat / 0.45f);
                                int cr = 0xc8, cg = 0xca, cb = 0xca;
                                int dr = 0x0d, dg = 0x0d, db = 0x0d;
                                int nr = (int)(dr + (cr - dr) * t);
                                int ng = (int)(dg + (cg - dg) * t);
                                int nb = (int)(db + (cb - db) * t);
                                float lum = (0.299f * px.R + 0.587f * px.G + 0.114f * px.B) / 255f;
                                if (lum < 0.35f) {
                                    float k = lum / 0.35f;
                                    nr = (int)(nr * k);
                                    ng = (int)(ng * k);
                                    nb = (int)(nb * k);
                                }
                                dst.SetPixel(x, y, Color.FromArgb(px.A,
                                    Math.Max(0, Math.Min(255, nr)),
                                    Math.Max(0, Math.Min(255, ng)),
                                    Math.Max(0, Math.Min(255, nb))));
                            } else if (sat <= 0.14f && mx > 60) {
                                // Dígito branco interno convertido para escuro para alto contraste sobre o círculo cinza claro
                                float wt = Math.Min(1f, (mx - 60) / 140f);
                                int v = (int)(200 + (13 - 200) * wt);
                                dst.SetPixel(x, y, Color.FromArgb(px.A, v, v, v));
                            } else {
                                int gval = (int)(0.299f * px.R + 0.587f * px.G + 0.114f * px.B);
                                dst.SetPixel(x, y, Color.FromArgb(px.A, gval, gval, gval));
                            }
                        }
                    }
                    pic.Image = dst;
                }
            } catch { }
        }

        private static bool _inActivationStyle;

        private static bool IsActivationDialog(Form form) {
            if (form == null || form.IsDisposed) return false;
            if (form.GetType() != typeof(Form)) return false;
            if (!string.Equals(form.Text, "Ativar WAS A SENDER", StringComparison.Ordinal)) return false;
            bool hasInput = false;
            bool hasActivate = false;
            bool hasCancel = false;
            for (int i = 0; i < form.Controls.Count; i++) {
                Control c = form.Controls[i];
                if (c is TextBox) hasInput = true;
                else if (c is Button) {
                    if (string.Equals(c.Text, "Ativar", StringComparison.Ordinal)) hasActivate = true;
                    else if (string.Equals(c.Text, "Cancelar", StringComparison.Ordinal)) hasCancel = true;
                }
            }
            return hasInput && hasActivate && hasCancel;
        }

        private static void StyleActivationDialog(Form form, FormTrack tr) {
            if (_inActivationStyle || form == null || form.IsDisposed || tr.ActivationStyled) return;
            _inActivationStyle = true;
            try {
                Label origLabel = null;
                TextBox origInput = null;
                Button origActivate = null;
                Button origCancel = null;
                for (int i = 0; i < form.Controls.Count; i++) {
                    Control c = form.Controls[i];
                    if (origLabel == null && c is Label) origLabel = (Label)c;
                    else if (origInput == null && c is TextBox) origInput = (TextBox)c;
                    else if (c is Button) {
                        if (origActivate == null && string.Equals(c.Text, "Ativar", StringComparison.Ordinal)) origActivate = (Button)c;
                        else if (origCancel == null && string.Equals(c.Text, "Cancelar", StringComparison.Ordinal)) origCancel = (Button)c;
                    }
                }
                if (origLabel == null || origInput == null || origActivate == null || origCancel == null) return;
                string activationPrompt = origLabel.Text ?? "";

                tr.ActivationStyled = true;

                // Mantém TextBox, Button("Ativar") e Button("Cancelar") como filhos diretos de form.Controls
                // para preservar 100% da lógica de WasLicensing.dll (bit a bit) e dos testes de ativação.
                form.SuspendLayout();
                form.AutoScaleMode = AutoScaleMode.None;
                form.FormBorderStyle = FormBorderStyle.FixedDialog;
                form.MaximizeBox = false;
                form.MinimizeBox = false;
                form.BackColor = WasPalette.BgCanvas;
                form.ForeColor = WasPalette.TextPrimary;
                WasPalette.EnableDoubleBuffer(form);
                TryEnableDarkTitleBar(form);

                const int cw = 640;
                const int ch = 318;
                form.ClientSize = new Size(cw, ch);
                try {
                    Rectangle wa = Screen.FromControl(form).WorkingArea;
                    int nx = wa.Left + Math.Max(0, (wa.Width - form.Width) / 2);
                    int ny = wa.Top + Math.Max(0, (wa.Height - form.Height) / 2);
                    form.Location = new Point(nx, ny);
                } catch { }

                origLabel.AutoSize = false;
                origLabel.UseMnemonic = false;
                origLabel.Text = "Digite sua chave de acesso:";
                origLabel.AccessibleDescription = activationPrompt;
                origLabel.BackColor = WasPalette.BgCard;
                origLabel.ForeColor = WasPalette.TextPrimary;
                origLabel.Bounds = new Rectangle(42, 108, 366, 22);
                origLabel.TextAlign = ContentAlignment.MiddleLeft;
                WasPalette.LockFont(origLabel, WasPalette.FontUI(9.4f, FontStyle.Bold));

                Rectangle inputBoxRect = new Rectangle(42, 158, 366, 40);
                origInput.BorderStyle = BorderStyle.None;
                origInput.BackColor = WasPalette.BgInput;
                origInput.ForeColor = WasPalette.TextPrimary;
                try {
                    origInput.Font = new Font("Consolas", 9.5f, FontStyle.Regular, GraphicsUnit.Point);
                } catch {
                    origInput.Font = WasPalette.FontUI(9.5f, FontStyle.Regular);
                }
                int ih = Math.Max(16, origInput.PreferredHeight);
                int iy = inputBoxRect.Y + (inputBoxRect.Height - ih) / 2;
                origInput.Bounds = new Rectangle(inputBoxRect.X + 12, iy, inputBoxRect.Width - 24, ih);
                origInput.TabIndex = 0;
                origInput.Enter += delegate { form.Invalidate(Rectangle.Inflate(inputBoxRect, 2, 2)); };
                origInput.Leave += delegate { form.Invalidate(Rectangle.Inflate(inputBoxRect, 2, 2)); };

                origActivate.Bounds = new Rectangle(42, 238, 178, 38);
                origActivate.TabIndex = 1;
                HookActivationButtonPaint(origActivate, true);

                origCancel.Bounds = new Rectangle(232, 238, 120, 38);
                origCancel.TabIndex = 2;
                HookActivationButtonPaint(origCancel, false);

                ToolTip tips = new ToolTip { InitialDelay = 250, ReshowDelay = 120, AutoPopDelay = 6000 };
                if (!String.IsNullOrWhiteSpace(activationPrompt) &&
                    !String.Equals(activationPrompt, origLabel.Text, StringComparison.Ordinal)) {
                    tips.SetToolTip(origLabel, activationPrompt);
                }
                form.Disposed += delegate { try { tips.Dispose(); } catch { } };

                QrCodePanel qrBox = new QrCodePanel {
                    Name = "wasActivationQrCode",
                    Modules = WasShellLayout.SupportQrModules,
                    CornerRadius = 10,
                    OuterBackColor = WasPalette.BgCard,
                    Bounds = new Rectangle(451, 126, 132, 132),
                    TabStop = false
                };
                qrBox.Click += delegate { WasShellLayout.OpenUrl(WasShellLayout.SupportUrl); };
                tips.SetToolTip(qrBox, "Escaneie ou clique para iniciar atendimento (wa.link/kaaa1v)");

                Label qrCaption = new Label {
                    Name = "wasActivationQrCaption",
                    Text = "Escaneie ou clique",
                    AutoSize = false,
                    UseMnemonic = false,
                    TextAlign = ContentAlignment.MiddleCenter,
                    BackColor = WasPalette.BgCard,
                    ForeColor = WasPalette.TextMuted,
                    Cursor = Cursors.Hand,
                    Bounds = new Rectangle(442, 263, 150, 18),
                    TabStop = false
                };
                WasPalette.LockFont(qrCaption, WasPalette.FontUI(7.8f, FontStyle.Regular));
                qrCaption.MouseEnter += delegate { qrCaption.ForeColor = WasPalette.TextPrimary; };
                qrCaption.MouseLeave += delegate { qrCaption.ForeColor = WasPalette.TextMuted; };
                qrCaption.Click += delegate { WasShellLayout.OpenUrl(WasShellLayout.SupportUrl); };
                tips.SetToolTip(qrCaption, "Abrir atendimento (wa.link/kaaa1v)");

                form.Controls.Add(qrBox);
                form.Controls.Add(qrCaption);

                form.MouseDown += delegate(object s, MouseEventArgs e) {
                    if (inputBoxRect.Contains(e.Location) && origInput != null && !origInput.IsDisposed) {
                        origInput.Focus();
                    }
                };

                form.Paint += delegate(object s, PaintEventArgs e) {
                    Graphics g = e.Graphics;
                    g.Clear(WasPalette.BgCanvas);
                    g.SmoothingMode = SmoothingMode.AntiAlias;
                    g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

                    Rectangle cardRect = new Rectangle(18, 18, cw - 36, ch - 36);
                    using (GraphicsPath cp = WasPalette.RoundedRect(cardRect, 12)) {
                        using (SolidBrush cb = new SolidBrush(WasPalette.BgCard)) g.FillPath(cb, cp);
                        GraphicsState hst = g.Save();
                        g.SetClip(cp);
                        using (Pen hi = new Pen(Color.FromArgb(12, 255, 255, 255), 1f)) {
                            g.DrawLine(hi, cardRect.Left + 1, cardRect.Top + 1, cardRect.Right - 1, cardRect.Top + 1);
                        }
                        g.Restore(hst);
                        using (Pen cpen = new Pen(WasPalette.BorderCard, 1f)) g.DrawPath(cpen, cp);
                    }

                    // Selo marca (prata escovado + avião de papel)
                    Rectangle logoRect = new Rectangle(42, 36, 36, 36);
                    using (GraphicsPath lp = WasPalette.RoundedRect(logoRect, 8)) {
                        WasPalette.FillPrimaryGradient(g, lp, logoRect, false, false);
                        using (Pen lpen = new Pen(WasPalette.AccentBorder, 1f)) g.DrawPath(lpen, lp);
                    }
                    WasIcons.Draw(g, WasIconKind.Send, new RectangleF(logoRect.X + 8, logoRect.Y + 8, 20, 20), Color.White, 1.8f);
                    TextFormatFlags cf = TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;
                    TextFormatFlags lf = TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;
                    using (Font ft = WasPalette.FontUI(11.0f, FontStyle.Bold)) {
                        TextRenderer.DrawText(g, "WAS A SENDER", ft, new Rectangle(88, 35, 340, 22), WasPalette.TextPrimary, lf);
                    }
                    using (Font fs = WasPalette.FontUI(8.0f, FontStyle.Regular)) {
                        TextRenderer.DrawText(g, "Ativação de licença  •  Acesso desktop", fs, new Rectangle(88, 56, 340, 17), WasPalette.TextMuted, lf);
                    }

                    // Pílula direita do cabeçalho
                    Rectangle pillRect = new Rectangle(484, 41, 114, 26);
                    using (GraphicsPath pp = WasPalette.RoundedRect(pillRect, 13)) {
                        using (SolidBrush pb = new SolidBrush(WasPalette.BgPillActive)) g.FillPath(pb, pp);
                        using (Pen ppen = new Pen(WasPalette.BorderStrong, 1f)) g.DrawPath(ppen, pp);
                    }
                    using (Font fp = WasPalette.FontUI(7.8f, FontStyle.Bold)) {
                        TextRenderer.DrawText(g, "Online / WAS1", fp, pillRect, WasPalette.OliveText, cf);
                    }

                    // Divisórias
                    using (Pen div = new Pen(WasPalette.GrayDark, 1f)) {
                        g.DrawLine(div, 42, 86, 598, 86);
                        g.DrawLine(div, 430, 104, 430, 280);
                    }

                    // Textos auxiliares da coluna esquerda
                    using (Font fh = WasPalette.FontUI(8.0f, FontStyle.Regular)) {
                        TextRenderer.DrawText(g, "Online: WAS-T7/M1/M3/M6/M12  •  legado: WAS1", fh, new Rectangle(42, 131, 366, 18), WasPalette.TextMuted, lf);
                    }
                    using (GraphicsPath ip = WasPalette.RoundedRect(inputBoxRect, 8)) {
                        using (SolidBrush ib = new SolidBrush(WasPalette.BgInput)) g.FillPath(ib, ip);
                        Color bcol = (origInput != null && !origInput.IsDisposed && origInput.Focused) ? WasPalette.Olive : WasPalette.GrayMid;
                        using (Pen ipen = new Pen(bcol, 1f)) g.DrawPath(ipen, ip);
                    }
                    using (Font fn = WasPalette.FontUI(7.6f, FontStyle.Regular)) {
                        TextRenderer.DrawText(g, "Online: Supabase por inicialização. WAS1 legado: DPAPI offline.", fn, new Rectangle(42, 205, 366, 17), WasPalette.TextMuted, lf);
                    }

                    // Título acima do QR Code
                    using (Font fq = WasPalette.FontUI(8.6f, FontStyle.Bold)) {
                        TextRenderer.DrawText(g, "Suporte / Chave", fq, new Rectangle(442, 102, 150, 20), WasPalette.OliveText, cf);
                    }
                };

                form.ResumeLayout(true);
                form.Invalidate(true);
            } finally {
                _inActivationStyle = false;
            }
        }

        private static void HookActivationButtonPaint(Button btn, bool isPrimary) {
            if (btn == null || btn.IsDisposed) return;
            BtnState st = HookedButtons.GetOrCreateValue(btn);
            st.IsPrimary = isPrimary;
            btn.Tag = "was-act-btn";
            btn.FlatStyle = FlatStyle.Flat;
            btn.FlatAppearance.BorderSize = 0;
            btn.FlatAppearance.BorderColor = WasPalette.BgCard;
            btn.FlatAppearance.MouseOverBackColor = WasPalette.BgCard;
            btn.FlatAppearance.MouseDownBackColor = WasPalette.BgCard;
            btn.BackColor = WasPalette.BgCard;
            btn.ForeColor = isPrimary ? WasPalette.OnAccent : WasPalette.OliveText;
            btn.Cursor = Cursors.Hand;
            btn.UseVisualStyleBackColor = false;
            try { btn.NotifyDefault(false); } catch { }
            WasPalette.EnableDoubleBuffer(btn);
            HookPrimaryMaterialButton(btn, st);

            btn.MouseEnter += delegate { st.Hover = true; btn.Invalidate(); };
            btn.MouseLeave += delegate { st.Hover = false; st.Pressed = false; btn.Invalidate(); };
            btn.MouseDown += delegate { st.Pressed = true; btn.Invalidate(); };
            btn.MouseUp += delegate { st.Pressed = false; btn.Invalidate(); };
            btn.GotFocus += delegate { btn.Invalidate(); };
            btn.LostFocus += delegate { btn.Invalidate(); };
            btn.Paint += delegate(object s, PaintEventArgs e) {
                Graphics g = e.Graphics;
                g.SmoothingMode = SmoothingMode.None;
                g.PixelOffsetMode = PixelOffsetMode.Default;
                g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
                using (SolidBrush bg = new SolidBrush(WasPalette.BgCard)) {
                    g.FillRectangle(bg, -1, -1, btn.Width + 2, btn.Height + 2);
                }
                g.SmoothingMode = SmoothingMode.AntiAlias;
                Rectangle rc = new Rectangle(0, 0, btn.Width - 1, btn.Height - 1);
                Color fg;
                using (GraphicsPath path = WasPalette.RoundedRect(rc, 8)) {
                    if (st.IsPrimary) {
                        if (!btn.Enabled) {
                            using (SolidBrush fb = new SolidBrush(WasPalette.BgPillActive)) g.FillPath(fb, path);
                            using (Pen bp = new Pen(WasPalette.GrayDark, 1f)) g.DrawPath(bp, path);
                            fg = WasPalette.TextMuted;
                        } else {
                            WasPalette.FillPrimaryGradient(g, path, rc, st.Hover, st.Pressed);
                            Color border = (btn.Focused || st.Hover) ? WasPalette.AccentBorderHover : WasPalette.AccentBorder;
                            using (Pen bp = new Pen(border, 1f)) g.DrawPath(bp, path);
                            fg = WasPalette.OnAccent;
                        }
                    } else {
                        WasPalette.FillSecondaryGradient(g, path, rc, st.Hover, st.Pressed, false);
                        Color border = btn.Focused ? WasPalette.BorderFocus : (st.Hover ? WasPalette.BorderStrong : WasPalette.BorderCard);
                        using (Pen bp = new Pen(border, 1f)) g.DrawPath(bp, path);
                        fg = st.Hover ? Color.White : WasPalette.OliveText;
                    }
                }
                string label = (btn.Text ?? "").Trim().ToUpper();
                using (Font f = WasPalette.FontUI(8.8f, FontStyle.Bold)) {
                    TextRenderer.DrawText(g, label, f, rc, fg,
                        TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
                }
            };
        }

        [DllImport("user32.dll")]
        private static extern IntPtr GetWindowDC(IntPtr hWnd);
        [DllImport("user32.dll")]
        private static extern int ReleaseDC(IntPtr hWnd, IntPtr hDC);
        [DllImport("user32.dll")]
        private static extern bool RedrawWindow(IntPtr hWnd, IntPtr lprcUpdate, IntPtr hrgnUpdate, uint flags);

        [DllImport("dwmapi.dll")]
        private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int attrValue, int attrSize);
        [DllImport("user32.dll")]
        private static extern IntPtr BeginPaint(IntPtr hWnd, out PAINTSTRUCT lpPaint);
        [DllImport("user32.dll")]
        private static extern bool EndPaint(IntPtr hWnd, ref PAINTSTRUCT lpPaint);

        [StructLayout(LayoutKind.Sequential)]
        private struct PAINTSTRUCT {
            public IntPtr hdc;
            public bool fErase;
            public int left, top, right, bottom;
            public bool fRestore;
            public bool fIncUpdate;
            [MarshalAs(UnmanagedType.ByValArray, SizeConst = 32)]
            public byte[] rgbReserved;
        }

        private static void TryEnableDarkTitleBar(Form form) {
            if (form == null || form.IsDisposed) return;
            Action apply = delegate {
                try {
                    if (!form.IsHandleCreated) return;
                    int val = 1;
                    DwmSetWindowAttribute(form.Handle, 20, ref val, 4);
                    DwmSetWindowAttribute(form.Handle, 19, ref val, 4);
                } catch { }
            };
            if (form.IsHandleCreated) apply();
            else form.HandleCreated += delegate { apply(); };
        }

        private sealed class DarkSolidBgWindow : NativeWindow {
            private readonly Control _ctrl;
            private readonly Color _bg;
            private readonly Color _bottomLine;
            private readonly int _bottomLineH;
            private readonly Color _topLine;
            private readonly bool _drawLabelText;
            private const int WM_PAINT = 0x000F;
            private const int WM_ERASEBKGND = 0x0014;
            private const int WM_PRINT = 0x0317;
            private const int WM_PRINTCLIENT = 0x0318;

            public DarkSolidBgWindow(Control ctrl, Color bg, Color topLine, Color bottomLine, int bottomLineH, bool drawLabelText) {
                _ctrl = ctrl;
                _bg = bg;
                _topLine = topLine;
                _bottomLine = bottomLine;
                _bottomLineH = bottomLineH;
                _drawLabelText = drawLabelText;
                if (ctrl.IsHandleCreated) AssignHandle(ctrl.Handle);
                ctrl.HandleCreated += delegate { try { AssignHandle(_ctrl.Handle); } catch { } };
                ctrl.HandleDestroyed += delegate { try { ReleaseHandle(); } catch { } };
                ctrl.Invalidate();
            }

            private void PaintSurface(Graphics g) {
                int w = _ctrl.ClientSize.Width;
                int h = _ctrl.ClientSize.Height;
                if (w <= 0 || h <= 0) return;
                using (SolidBrush sb = new SolidBrush(_bg)) {
                    g.FillRectangle(sb, 0, 0, w, h);
                }
                if (!_topLine.IsEmpty) {
                    using (Pen p = new Pen(_topLine, 1f)) g.DrawLine(p, 0, 0, w, 0);
                }
                if (!_bottomLine.IsEmpty && _bottomLineH > 0) {
                    using (SolidBrush lb = new SolidBrush(_bottomLine)) g.FillRectangle(lb, 0, h - _bottomLineH, w, _bottomLineH);
                }
                if (_drawLabelText) {
                    string txt = (_ctrl.Name == "backButton") ? "←" : (_ctrl.Text ?? "").Replace("&", "");
                    if (txt.Length > 0) {
                        Color fg = _ctrl.Enabled ? WasPalette.TextPrimary : WasPalette.TextMuted;
                        using (Font f = WasPalette.FontUI(Math.Max(9.0f, _ctrl.Font.SizeInPoints), _ctrl.Name == "headerLabel" ? FontStyle.Bold : FontStyle.Regular)) {
                            TextFormatFlags tf = (_ctrl.Name == "backButton")
                                ? (TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix)
                                : (TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
                            TextRenderer.DrawText(g, txt, f, new Rectangle(0, 0, w, h), fg, tf);
                        }
                    }
                }
            }

            protected override void WndProc(ref Message m) {
                if (_ctrl == null || _ctrl.IsDisposed) { base.WndProc(ref m); return; }
                if (m.Msg == WM_ERASEBKGND && m.WParam != IntPtr.Zero) {
                    try {
                        using (Graphics g = Graphics.FromHdc(m.WParam)) PaintSurface(g);
                    } catch { }
                    m.Result = (IntPtr)1;
                    return;
                }
                if (m.Msg == WM_PAINT) {
                    PAINTSTRUCT ps;
                    IntPtr hdc = BeginPaint(Handle, out ps);
                    if (hdc != IntPtr.Zero) {
                        try {
                            using (Graphics g = Graphics.FromHdc(hdc)) PaintSurface(g);
                        } catch { } finally {
                            EndPaint(Handle, ref ps);
                        }
                    }
                    return;
                }
                if ((m.Msg == WM_PRINT || m.Msg == WM_PRINTCLIENT) && m.WParam != IntPtr.Zero) {
                    try {
                        using (Graphics g = Graphics.FromHdc(m.WParam)) PaintSurface(g);
                    } catch { }
                    if (m.Msg == WM_PRINT) {
                        // Permite que PrintWindow continue pintando controles filhos (PRF_CHILDREN = 0x10)
                        long flags = m.LParam.ToInt64();
                        if ((flags & 0x10) != 0) {
                            m.LParam = new IntPtr(0x10);
                            base.WndProc(ref m);
                        }
                    }
                    return;
                }
                base.WndProc(ref m);
            }
        }

        private sealed class PrimaryMaterialButtonWindow : NativeWindow {
            private readonly Control _btn;
            private readonly BtnState _state;
            private readonly PropertyInfo _iconProp;
            private const int WM_PAINT = 0x000F;
            private const int WM_ERASEBKGND = 0x0014;
            private const int WM_PRINT = 0x0317;
            private const int WM_PRINTCLIENT = 0x0318;

            public PrimaryMaterialButtonWindow(Control btn, BtnState state) {
                _btn = btn;
                _state = state;
                _iconProp = btn.GetType().GetProperty("Icon", BindingFlags.Instance | BindingFlags.Public);
                if (btn.IsHandleCreated) AssignHandle(btn.Handle);
                btn.HandleCreated += delegate { try { AssignHandle(_btn.Handle); } catch { } };
                btn.HandleDestroyed += delegate { try { ReleaseHandle(); } catch { } };
                btn.EnabledChanged += delegate { try { _btn.Invalidate(); } catch { } };
                btn.TextChanged += delegate { try { _btn.Invalidate(); } catch { } };
            }

            private void PaintSurface(Graphics g) {
                int w = _btn.ClientSize.Width;
                int h = _btn.ClientSize.Height;
                if (w <= 0 || h <= 0) return;
                using (Bitmap bmp = new Bitmap(w, h, PixelFormat.Format24bppRgb))
                using (Graphics bg = Graphics.FromImage(bmp)) {
                    bool isActBtn = string.Equals(_btn.Tag as string, "was-act-btn", StringComparison.Ordinal);
                    Color outer = isActBtn ? WasPalette.BgCard : (_btn.Parent != null ? _btn.Parent.BackColor : WasPalette.BgCard);
                    if (outer == Color.Transparent) {
                        outer = (_btn.Parent is GroupBox) ? WasPalette.BgCardInner : WasPalette.BgCard;
                    }
                    // Limpa todo o bitmap antes do AntiAlias (evita fio preto de 1px em x=0/y=0)
                    bg.Clear(outer);
                    bg.SmoothingMode = SmoothingMode.AntiAlias;
                    bg.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

                    bool drawPrimary = _state.IsPrimary && !_state.IsSoftOlive;
                    Color fg;
                    int radius = Math.Min(8, Math.Max(4, h / 2));
                    Rectangle rect = new Rectangle(0, 0, w - 1, h - 1);
                    using (GraphicsPath path = WasPalette.RoundedRect(rect, radius)) {
                        if (!_btn.Enabled) {
                            using (SolidBrush fb = new SolidBrush(WasPalette.BgPill)) bg.FillPath(fb, path);
                            using (Pen bp = new Pen(WasPalette.GrayDark, 1f)) bg.DrawPath(bp, path);
                            fg = WasPalette.TextMuted;
                        } else if (drawPrimary) {
                            WasPalette.FillPrimaryGradient(bg, path, rect, _state.Hover, _state.Pressed);
                            Color border = (_state.Hover || (isActBtn && _btn.Focused)) ? WasPalette.AccentBorderHover : WasPalette.AccentBorder;
                            using (Pen bp = new Pen(border, 1f)) bg.DrawPath(bp, path);
                            fg = WasPalette.OnAccent;
                        } else if (_state.IsSoftOlive) {
                            WasPalette.FillSecondaryGradient(bg, path, rect, _state.Hover, _state.Pressed, true);
                            Color border = _state.Hover ? WasPalette.BorderFocus : WasPalette.BorderStrong;
                            using (Pen bp = new Pen(border, 1f)) bg.DrawPath(bp, path);
                            fg = _state.Hover ? Color.White : WasPalette.TextPrimary;
                        } else {
                            WasPalette.FillSecondaryGradient(bg, path, rect, _state.Hover, _state.Pressed, false);
                            Color border = _state.Hover ? WasPalette.BorderStrong : (isActBtn && _btn.Focused ? WasPalette.BorderFocus : WasPalette.BorderCard);
                            using (Pen bp = new Pen(border, 1f)) bg.DrawPath(bp, path);
                            fg = _state.Hover ? Color.White : WasPalette.OliveText;
                        }
                    }

                    string text = (_btn.Text ?? "").Replace("&", "").Trim().ToUpper();
                    Image icon = null;
                    if (_iconProp != null) {
                        try { icon = _iconProp.GetValue(_btn, null) as Image; } catch { }
                    }
                    int iconSize = (icon != null && h >= 18) ? Math.Min(16, Math.Max(13, h - 16)) : 0;
                    int iconGap = (icon != null && text.Length > 0) ? 7 : 0;
                    float fontSize = h <= 30 ? 8.1f : (w < 96 ? 8.1f : (drawPrimary ? 8.5f : 8.1f));
                    int textW = 0;
                    if (text.Length > 0) {
                        using (Font mfFont = WasPalette.FontUI(fontSize, FontStyle.Bold)) {
                            Size sz = TextRenderer.MeasureText(text, mfFont, new Size(Math.Max(w, 400), h),
                                TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix | TextFormatFlags.NoPadding);
                            textW = sz.Width;
                        }
                    }
                    int padX = 10;
                    int contentW = iconSize + iconGap + textW;
                    int startX = Math.Max(padX, (w - contentW) / 2);

                    if (icon != null && iconSize > 0) {
                        int ix = (text.Length == 0) ? (w - iconSize) / 2 : startX;
                        int iy = (h - iconSize) / 2;
                        float r = fg.R / 255f;
                        float gr = fg.G / 255f;
                        float b = fg.B / 255f;
                        ColorMatrix cm = new ColorMatrix(new float[][] {
                            new float[] { 0, 0, 0, 0, 0 },
                            new float[] { 0, 0, 0, 0, 0 },
                            new float[] { 0, 0, 0, 0, 0 },
                            new float[] { 0, 0, 0, 1, 0 },
                            new float[] { r, gr, b, 0, 1 }
                        });
                        using (ImageAttributes ia = new ImageAttributes()) {
                            ia.SetColorMatrix(cm, ColorMatrixFlag.Default, ColorAdjustType.Bitmap);
                            bg.InterpolationMode = InterpolationMode.HighQualityBicubic;
                            bg.DrawImage(icon, new Rectangle(ix, iy, iconSize, iconSize), 0, 0, icon.Width, icon.Height, GraphicsUnit.Pixel, ia);
                        }
                    }

                    g.DrawImageUnscaled(bmp, 0, 0);

                    if (text.Length > 0) {
                        using (Font f = WasPalette.FontUI(fontSize, FontStyle.Bold)) {
                            int tx = (iconSize > 0) ? (startX + iconSize + iconGap) : padX;
                            int twAvail = Math.Max(8, w - tx - padX);
                            Rectangle tr = new Rectangle(tx, 1, twAvail, Math.Max(4, h - 2));
                            TextFormatFlags tf = (iconSize > 0 ? TextFormatFlags.Left : TextFormatFlags.HorizontalCenter)
                                | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix | TextFormatFlags.NoPadding;
                            TextRenderer.DrawText(g, text, f, tr, fg, tf);
                        }
                    }
                }
            }

            protected override void WndProc(ref Message m) {
                if (_btn == null || _btn.IsDisposed || _state == null) {
                    base.WndProc(ref m);
                    return;
                }
                if (m.Msg == WM_ERASEBKGND) {
                    m.Result = (IntPtr)1;
                    return;
                }
                if (m.Msg == WM_PAINT) {
                    PAINTSTRUCT ps;
                    IntPtr hdc = BeginPaint(Handle, out ps);
                    if (hdc != IntPtr.Zero) {
                        try {
                            using (Graphics g = Graphics.FromHdc(hdc)) PaintSurface(g);
                        } catch { } finally {
                            EndPaint(Handle, ref ps);
                        }
                    }
                    return;
                }
                if ((m.Msg == WM_PRINT || m.Msg == WM_PRINTCLIENT) && m.WParam != IntPtr.Zero) {
                    try {
                        using (Graphics g = Graphics.FromHdc(m.WParam)) PaintSurface(g);
                    } catch { }
                    return;
                }
                base.WndProc(ref m);
            }
        }

        private static readonly ConditionalWeakTable<Control, PrimaryMaterialButtonWindow> PrimaryBtnHooks = new ConditionalWeakTable<Control, PrimaryMaterialButtonWindow>();

        private static void HookPrimaryMaterialButton(Control btn, BtnState state) {
            if (btn == null || btn.IsDisposed) return;
            PrimaryMaterialButtonWindow existing;
            if (!PrimaryBtnHooks.TryGetValue(btn, out existing)) {
                PrimaryBtnHooks.Add(btn, new PrimaryMaterialButtonWindow(btn, state));
            }
        }

        private static readonly ConditionalWeakTable<Control, DarkSolidBgWindow> WizardBgHooks = new ConditionalWeakTable<Control, DarkSolidBgWindow>();

        private static void HookSolidBg(Control c, Color bg, Color topLine, Color bottomLine, int bottomLineH, bool drawText) {
            if (c == null || c.IsDisposed) return;
            c.BackColor = bg;
            c.ForeColor = WasPalette.TextPrimary;
            try {
                PropertyInfo pg = c.GetType().GetProperty("SupportGlass");
                if (pg != null && pg.CanWrite) pg.SetValue(c, false, null);
                PropertyInfo pr = c.GetType().GetProperty("WatchFocus");
                if (pr != null && pr.CanWrite) pr.SetValue(c, false, null);
            } catch { }
            DarkSolidBgWindow h;
            if (!WizardBgHooks.TryGetValue(c, out h)) {
                WizardBgHooks.Add(c, new DarkSolidBgWindow(c, bg, topLine, bottomLine, bottomLineH, drawText));
            }
        }

        private static void StyleAeroWizard(Control wiz) {
            try {
                Type wt = wiz.GetType();
                PropertyInfo pStyle = wt.GetProperty("Style");
                if (pStyle != null && pStyle.PropertyType.IsEnum) {
                    foreach (string en in Enum.GetNames(pStyle.PropertyType)) {
                        if (en.IndexOf("Classic", StringComparison.OrdinalIgnoreCase) >= 0) {
                            pStyle.SetValue(wiz, Enum.Parse(pStyle.PropertyType, en), null);
                            break;
                        }
                    }
                }
                HookSolidBg(wiz, WasPalette.BgCard, Color.Empty, Color.Empty, 0, false);
                StyleAeroWizardTree(wiz);
            } catch { }
        }

        private static void StyleAeroWizardTree(Control parent) {
            for (int i = 0; i < parent.Controls.Count; i++) {
                Control ch = parent.Controls[i];
                if (ch is DataGridView || ch is Button || ch is TextBoxBase || ch is ListView) continue;
                string sn = ch.GetType().Name;
                string nm = (ch.Name ?? "").ToLowerInvariant();
                if (nm == "titlebar") {
                    HookSolidBg(ch, WasPalette.BgElevated, Color.Empty, WasPalette.Olive, 2, false);
                    StyleAeroWizardTree(ch);
                } else if (nm == "header") {
                    HookSolidBg(ch, WasPalette.BgCard, Color.Empty, WasPalette.GrayDark, 1, false);
                    StyleAeroWizardTree(ch);
                } else if (nm == "commandarea") {
                    HookSolidBg(ch, WasPalette.BgElevated, WasPalette.GrayDark, Color.Empty, 0, false);
                    StyleAeroWizardTree(ch);
                } else if (nm == "contentarea" || nm == "bodypanel" || nm == "commandareaborder" ||
                           sn == "ThemedTableLayoutPanel" || sn == "WizardPageContainer") {
                    HookSolidBg(ch, WasPalette.BgCard, Color.Empty, Color.Empty, 0, false);
                    StyleAeroWizardTree(ch);
                } else if (nm == "title" || nm == "headerlabel" || sn == "ThemedLabel") {
                    if (nm == "titleimage") {
                        ch.Visible = false;
                    } else {
                        ch.AutoSize = false;
                        if (ch.Parent != null && ch.Parent.ClientSize.Width > ch.Left + 80) {
                            ch.Width = Math.Max(ch.Width, Math.Min(480, ch.Parent.ClientSize.Width - ch.Left - 24));
                        } else {
                            ch.Width = Math.Max(ch.Width, 380);
                        }
                        Color bg = (ch.Parent != null && (ch.Parent.Name ?? "").Equals("titleBar", StringComparison.OrdinalIgnoreCase))
                            ? WasPalette.BgElevated : WasPalette.BgCard;
                        HookSolidBg(ch, bg, Color.Empty, Color.Empty, 0, true);
                    }
                } else if (sn == "ThemedImageButton" && nm == "backbutton") {
                    HookSolidBg(ch, WasPalette.BgElevated, Color.Empty, Color.Empty, 0, true);
                } else if (nm == "commandareabuttonflowlayout") {
                    HookSolidBg(ch, WasPalette.BgElevated, Color.Empty, Color.Empty, 0, false);
                    StyleAeroWizardTree(ch);
                } else if (ch.HasChildren && (ch is Panel || sn.IndexOf("Wizard", StringComparison.OrdinalIgnoreCase) >= 0)) {
                    StyleAeroWizardTree(ch);
                }
            }
        }

        private sealed class DarkBorderWindow : NativeWindow {
            private readonly TextBoxBase _tb;
            private const int WM_NCPAINT = 0x0085;
            private const int WM_PRINT = 0x0317;
            private const uint RDW_FRAME = 0x0400;
            private const uint RDW_INVALIDATE = 0x0001;
            private const uint RDW_UPDATENOW = 0x0100;

            public DarkBorderWindow(TextBoxBase tb) {
                _tb = tb;
                if (tb.IsHandleCreated) { AssignHandle(tb.Handle); Redraw(); }
                tb.HandleCreated += delegate { try { AssignHandle(_tb.Handle); Redraw(); } catch { } };
                tb.HandleDestroyed += delegate { try { ReleaseHandle(); } catch { } };
                tb.GotFocus += delegate { Redraw(); };
                tb.LostFocus += delegate { Redraw(); };
            }

            private void Redraw() {
                if (_tb != null && !_tb.IsDisposed && _tb.IsHandleCreated) {
                    RedrawWindow(_tb.Handle, IntPtr.Zero, IntPtr.Zero, RDW_FRAME | RDW_INVALIDATE | RDW_UPDATENOW);
                }
            }

            private void DrawBorder(IntPtr hdc) {
                if (hdc == IntPtr.Zero || _tb == null || _tb.IsDisposed) return;
                try {
                    using (Graphics g = Graphics.FromHdc(hdc)) {
                        g.SmoothingMode = SmoothingMode.None;
                        g.PixelOffsetMode = PixelOffsetMode.Default;
                        Color col = _tb.Focused ? WasPalette.Olive : WasPalette.GrayMid;
                        using (Pen p = new Pen(col, 1f)) {
                            g.DrawRectangle(p, 0, 0, _tb.Width - 1, _tb.Height - 1);
                        }
                    }
                } catch { }
            }

            protected override void WndProc(ref Message m) {
                base.WndProc(ref m);
                if (_tb == null || _tb.IsDisposed || _tb.BorderStyle != BorderStyle.FixedSingle) return;
                if (m.Msg == WM_NCPAINT) {
                    IntPtr hdc = GetWindowDC(_tb.Handle);
                    if (hdc != IntPtr.Zero) {
                        try { DrawBorder(hdc); } finally { ReleaseDC(_tb.Handle, hdc); }
                    }
                } else if (m.Msg == WM_PRINT && m.WParam != IntPtr.Zero) {
                    DrawBorder(m.WParam);
                }
            }
        }

        private static readonly ConditionalWeakTable<TextBoxBase, DarkBorderWindow> BorderHooks = new ConditionalWeakTable<TextBoxBase, DarkBorderWindow>();

        private static void AttachDarkTextBorder(TextBoxBase tb) {
            if (tb == null || tb.IsDisposed) return;
            DarkBorderWindow hook;
            if (!BorderHooks.TryGetValue(tb, out hook)) {
                BorderHooks.Add(tb, new DarkBorderWindow(tb));
            }
        }
    }
}
