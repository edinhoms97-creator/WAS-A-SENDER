using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Globalization;
using System.IO;
using System.Reflection;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows.Forms;

namespace WasVisual {
    internal static class WasShellLayout {
        [DllImport("user32.dll")]
        private static extern bool ReleaseCapture();

        [DllImport("user32.dll")]
        private static extern IntPtr SendMessage(IntPtr hWnd, int msg, int wParam, int lParam);

        private const int WM_NCLBUTTONDOWN = 0xA1;
        private const int HTCAPTION = 0x2;

        private sealed class SearchEntry {
            public string Title;
            public string Subtitle;
            public string Keywords;
            public Action Execute;
        }

        private sealed class SenderTabState {
            public bool IsGroup;
            public TabPage HostPage;
            public RoundedCardPanel LeftCard;
            public RoundedCardPanel MsgCard;
            public RoundedCardPanel AttachCard;
            public RoundedCardPanel DelayCard;
            public RoundedCardPanel FormatBar;
            public Label CountBadge;
            public OlivePillButton BtnUpload;
            public OlivePillButton BtnSample;
            public OlivePillButton BtnAddContacts;
            public Panel GridWrap;
            public DataGridView Grid;
            public OlivePillButton[] MsgTabs = new OlivePillButton[5];
            public TabControl MsgTabControl;
            public Panel MsgTabClip;
            public TabPage[] MsgPages = new TabPage[5];
            public Control[] MsgBoxes = new Control[5];
            public Panel[] MsgBoxFrames = new Panel[5];
            public GroupBox[] AttachGroups = new GroupBox[5];
            public DataGridView[] AttachGrids = new DataGridView[5];
            public Control[] AttachAddBtns = new Control[5];
            public GroupBox[] PollGroups = new GroupBox[5];
            public Control[] PollAddBtns = new Control[5];
            public WebBrowser[] PollBrowsers = new WebBrowser[5];
            public WebBrowser[] PollBrowsersAlt = new WebBrowser[5];
            public Control DelayChk1;
            public Control DelayChk2;
            public Control[] DelayInputs = new Control[5];
            public Panel[] DelayInputFrames = new Panel[5];
            public Label[] DelayLabels = new Label[7];
            public Control BtnClear;
            public Control BtnStart;
            public OlivePillButton BtnSchedule;
            public List<Control> LeftUtilBtns = new List<Control>();
            public List<Control> FormatBtns = new List<Control>();
            public Label LeftTitle;
            public Label MsgTitle;
            public Label AttachTitle;
            public Label DelayTitle;
            public int MsgTabLineY;
        }

        private sealed class ShellState {
            public Form Form;
            public Panel BodyPanel;
            public Panel Sidebar;
            public Panel BrandPanel;
            public SidebarNavButton[] NavButtons = new SidebarNavButton[6];
            public Label VersionLabel;
            public Panel MainCol;
            public Panel Topbar;
            public int TopDividerX;
            public OlivePillButton BtnBrowser;
            public OlivePillButton BtnTopAccounts;
            public OlivePillButton BtnTopTools;
            public OlivePillButton BtnLang;
            public OlivePillButton BtnLicenseTag;
            public CircleIconButton BtnMin;
            public CircleIconButton BtnMax;
            public CircleIconButton BtnClose;
            public Panel Subbar;
            public Label ScreenTitle;
            public Label ScreenSubtitle;
            public OlivePillButton[] PillTabs = new OlivePillButton[4];
            public int ActiveSectionPill;
            public Timer PulseTimer;
            public RoundedCardPanel PulsedCard;
            public SearchPillBox SearchBox;
            public Panel SearchDropdown;
            public ListBox SearchList;
            public List<SearchEntry> SearchEntries = new List<SearchEntry>();
            public Panel Workspace;
            public Panel TabClip;
            public TabControl TabMain;
            public Panel SupportPanel;
            public OlivePillButton SupportLicenseBadge;
            public SenderTabState Individual;
            public SenderTabState Groups;
            public int ActiveView; // 0=individual, 1=grupos, 2=ferramentas, 3=suporte
            public ToolTip Tips = new ToolTip();
            public ComboBox RealLangCombo;
            public bool UseCustomRefDate;
            public DateTime CustomRefDate = DateTime.Now.Date;
            public DateTime LastLicCheckUtc = DateTime.MinValue;
            public bool CachedLicActive;
            public bool CachedHasStart;
            public DateTime CachedStartUtc;
            public bool CachedLicenseOnline;
            public string CachedPlanCode = "L30";
            public string CachedLicenseStatus = "inactive";
            public DateTime CachedExpiresUtc;
            public string FallbackVersion = "";
            public bool Built;
        }

        private sealed class PendingGroupSearchNavigation {
            public Timer Timer;
            public string Url;
            public int Attempts;
        }

        private static readonly ConditionalWeakTable<Form, ShellState> Shells = new ConditionalWeakTable<Form, ShellState>();
        private static readonly ConditionalWeakTable<Control, object> ParkedLegacy = new ConditionalWeakTable<Control, object>();
        private static readonly ConditionalWeakTable<Form, PendingGroupSearchNavigation> PendingGroupSearches = new ConditionalWeakTable<Form, PendingGroupSearchNavigation>();
        private static readonly string[] LegacyTopNames = new string[] {
            "lblSection", "label1", "comboBox1", "chkDarkMode",
            "materialButton31", "materialButton34", "materialButton35", "diasBrandingPanel"
        };

        private static void ParkLegacyControl(Control c) {
            if (c == null || c.IsDisposed) return;
            try {
                if (c.Dock != DockStyle.None) c.Dock = DockStyle.None;
                if (c.Anchor != (AnchorStyles.Top | AnchorStyles.Left)) c.Anchor = AnchorStyles.Top | AnchorStyles.Left;
                c.TabStop = false;
                if (c.Left > -10000 || c.Top > -10000) c.Location = new Point(-20000, -20000);
                if (c.Visible) c.Visible = false;
                object dummy;
                if (!ParkedLegacy.TryGetValue(c, out dummy)) {
                    ParkedLegacy.Add(c, new object());
                    c.VisibleChanged += delegate {
                        try { if (!c.IsDisposed && c.Visible) c.Visible = false; } catch { }
                    };
                    c.LocationChanged += delegate {
                        try {
                            if (!c.IsDisposed && (c.Left > -10000 || c.Top > -10000)) {
                                c.Location = new Point(-20000, -20000);
                            }
                        } catch { }
                    };
                    c.DockChanged += delegate {
                        try { if (!c.IsDisposed && c.Dock != DockStyle.None) c.Dock = DockStyle.None; } catch { }
                    };
                }
            } catch { }
        }

        private static void HideLegacyTopControls(ShellState st) {
            if (st == null || st.Form == null || st.Form.IsDisposed) return;
            Form f = st.Form;
            for (int i = 0; i < LegacyTopNames.Length; i++) {
                ParkLegacyControl(Field<Control>(f, LegacyTopNames[i]));
                try {
                    Control[] found = f.Controls.Find(LegacyTopNames[i], false);
                    for (int j = 0; j < found.Length; j++) ParkLegacyControl(found[j]);
                } catch { }
            }
            if (st.Topbar != null && st.BodyPanel != null) {
                Control[] snapshot = new Control[f.Controls.Count];
                f.Controls.CopyTo(snapshot, 0);
                for (int i = 0; i < snapshot.Length; i++) {
                    Control ch = snapshot[i];
                    if (ch == null || ch == st.Topbar || ch == st.BodyPanel || ch == st.TabMain) continue;
                    ParkLegacyControl(ch);
                    try {
                        if (f.Controls.Contains(ch)) f.Controls.SetChildIndex(ch, f.Controls.Count - 1);
                    } catch { }
                }
            }
        }

        public static void Attach(Form form) {
            if (form == null || form.IsDisposed) return;
            ShellState st = Shells.GetOrCreateValue(form);
            if (st.Built) {
                RefreshDynamic(form);
                return;
            }
            st.Built = true;
            st.Form = form;
            LoadUiPrefs(st);
            form.SuspendLayout();
            try {
                form.MinimumSize = new Size(1024, 680);
                BuildShell(st);
                WireEvents(st);
                SwitchView(st, 0);
                WasPalette.LockFontTree(form);
                LayoutAll(st);
            } finally {
                form.ResumeLayout(true);
            }
            // Aplica tamanho exato (1360x820) uma única vez após Shown (evita conflito com MaterialForm.OnLoad)
            bool boundsApplied = false;
            form.Shown += delegate {
                try {
                    LayoutAll(st);
                    RefreshDynamic(form);
                    if (!boundsApplied) {
                        boundsApplied = true;
                        form.BeginInvoke((MethodInvoker)delegate {
                            try {
                                AdjustInitialWindowBounds(form);
                                LayoutAll(st);
                                RefreshDynamic(form);
                            } catch { }
                        });
                    }
                } catch { }
            };
        }

        public static void RefreshDynamic(Form form) {
            if (form == null || form.IsDisposed) return;
            ShellState st;
            if (!Shells.TryGetValue(form, out st) || !st.Built) return;
            try {
                UpdateLicenseChip(st);
                UpdateCounts(st.Individual);
                UpdateCounts(st.Groups);
                UpdateTabDots(st.Individual);
                UpdateTabDots(st.Groups);
                UpdateLangLabel(st);
                HideLegacyTopControls(st);
                if (st.BtnMax != null) {
                    st.BtnMax.Icon = form.WindowState == FormWindowState.Maximized ? WasIconKind.Restore : WasIconKind.Maximize;
                    st.BtnMax.Invalidate();
                }
            } catch { }
        }

        private static T Field<T>(Form form, string name) where T : class {
            FieldInfo f = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
            if (f == null) return null;
            return f.GetValue(form) as T;
        }

        private static void SetProp(object obj, string name, object value) {
            if (obj == null) return;
            try {
                PropertyInfo p = obj.GetType().GetProperty(name, BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                if (p != null && p.CanWrite) {
                    if (p.PropertyType.IsEnum && value is int) {
                        p.SetValue(obj, Enum.ToObject(p.PropertyType, (int)value), null);
                    } else {
                        p.SetValue(obj, value, null);
                    }
                }
            } catch { }
        }

        private static void TriggerClick(Control c) {
            if (c == null || c.IsDisposed) return;
            try {
                if (!c.Enabled) return;
                MethodInfo m = c.GetType().GetMethod("OnClick", BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public,
                    null, new Type[] { typeof(EventArgs) }, null);
                if (m != null) {
                    m.Invoke(c, new object[] { EventArgs.Empty });
                } else if (c is Button) {
                    ((Button)c).PerformClick();
                }
            } catch { }
        }

        private static void TriggerMenuItem(Form form, string fieldName) {
            ToolStripMenuItem item = Field<ToolStripMenuItem>(form, fieldName);
            if (item != null && item.Enabled) {
                try { item.PerformClick(); } catch { }
            }
        }

        private static void AdjustInitialWindowBounds(Form form) {
            try {
                form.MinimumSize = new Size(1024, 680);
                Rectangle wa = Screen.FromControl(form).WorkingArea;
                if (wa.Width < 300 || wa.Height < 300) wa = Screen.PrimaryScreen.WorkingArea;
                int w = (wa.Width >= 1360) ? 1360 : Math.Max(1024, wa.Width);
                int h = (wa.Height >= 820) ? 820 : Math.Max(680, wa.Height);
                if (form.WindowState != FormWindowState.Normal) {
                    form.WindowState = FormWindowState.Normal;
                }
                Rectangle target = new Rectangle(
                    wa.X + Math.Max(0, (wa.Width - w) / 2),
                    wa.Y + Math.Max(0, (wa.Height - h) / 2),
                    w, h);
                if (form.Bounds != target) {
                    form.Bounds = target;
                }
            } catch { }
        }

        private static void StartDrag(Form form) {
            try {
                ReleaseCapture();
                SendMessage(form.Handle, WM_NCLBUTTONDOWN, HTCAPTION, 0);
            } catch { }
        }

        private static void BuildShell(ShellState st) {
            Form f = st.Form;
            WasPalette.EnableDoubleBuffer(f);

            // Remove chrome legado do MaterialForm (barra superior + drawer lateral antigo)
            SetProp(f, "FormStyle", 0); // StatusAndActionBar_None
            SetProp(f, "Sizable", true);
            SetProp(f, "DrawerAutoHide", false);
            SetProp(f, "DrawerShowIconsWhenHidden", false);
            SetProp(f, "DrawerIsOpen", false);
            SetProp(f, "DrawerWidth", 0);
            SetProp(f, "DrawerTabControl", null);
            try {
                FieldInfo dc = f.GetType().BaseType.GetField("drawerControl", BindingFlags.Instance | BindingFlags.NonPublic);
                if (dc != null) {
                    Control drawer = dc.GetValue(f) as Control;
                    if (drawer != null) { drawer.Visible = false; drawer.Width = 0; }
                }
            } catch { }

            f.Text = "WAS A SENDER";
            f.BackColor = WasPalette.BgWindow;
            f.Padding = new Padding(1);
            f.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen border = new Pen(WasPalette.BorderCard, 1f)) {
                    e.Graphics.DrawRectangle(border, 0, 0, f.Width - 1, f.Height - 1);
                }
            };

            st.TabMain = Field<TabControl>(f, "tabMain");
            st.RealLangCombo = Field<ComboBox>(f, "comboBox1");

            // Oculta controles soltos antigos no topo do WaSenderForm (mantendo-os vivos em f.Controls, mas fora da tela e bloqueados contra reexibição)
            HideLegacyTopControls(st);

            // BodyPanel (abaixo da topbar de largura total)
            st.BodyPanel = new Panel();
            st.BodyPanel.Dock = DockStyle.Fill;
            st.BodyPanel.BackColor = WasPalette.BgCanvas;
            WasPalette.EnableDoubleBuffer(st.BodyPanel);

            // Main Column (direita)
            st.MainCol = new Panel();
            st.MainCol.Dock = DockStyle.Fill;
            st.MainCol.BackColor = WasPalette.BgCanvas;
            WasPalette.EnableDoubleBuffer(st.MainCol);

            // Sidebar (esquerda, 208px)
            st.Sidebar = new Panel();
            st.Sidebar.Dock = DockStyle.Left;
            st.Sidebar.Width = 208;
            st.Sidebar.BackColor = WasPalette.BgSidebar;
            WasPalette.EnableDoubleBuffer(st.Sidebar);
            st.Sidebar.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawLine(p, st.Sidebar.Width - 1, 0, st.Sidebar.Width - 1, st.Sidebar.Height);
                }
                int sepY = st.Sidebar.Height - 122;
                if (sepY > 240) {
                    using (Pen p = new Pen(ColorTranslator.FromHtml("#222227"), 1f)) {
                        e.Graphics.DrawLine(p, 12, sepY, st.Sidebar.Width - 14, sepY);
                    }
                }
            };

            BuildTopbar(st);
            BuildSidebar(st);
            BuildSubbar(st);
            BuildWorkspace(st);

            // Ordem Dock em MainCol: Workspace (Fill) no topo da pilha, Subbar (Top) abaixo
            st.MainCol.Controls.Add(st.Workspace);
            st.MainCol.Controls.Add(st.Subbar);
            st.Subbar.SendToBack();
            st.Workspace.BringToFront();
            if (st.SearchDropdown != null) st.SearchDropdown.BringToFront();

            // Ordem Dock em BodyPanel: Sidebar (Left) à esquerda, MainCol (Fill) preenchendo
            st.BodyPanel.Controls.Add(st.MainCol);
            st.BodyPanel.Controls.Add(st.Sidebar);
            st.Sidebar.SendToBack();
            st.MainCol.BringToFront();

            // Ordem Dock no Form: Topbar (Top) largura total, BodyPanel (Fill) abaixo
            f.Controls.Add(st.BodyPanel);
            f.Controls.Add(st.Topbar);
            st.Topbar.SendToBack();
            st.BodyPanel.BringToFront();
            HideLegacyTopControls(st);
            f.ControlAdded += delegate(object s, ControlEventArgs e) {
                Control ch = e != null ? e.Control : null;
                if (ch != null && ch != st.Topbar && ch != st.BodyPanel && ch != st.TabMain) {
                    ParkLegacyControl(ch);
                    try {
                        if (f.Controls.Contains(ch)) f.Controls.SetChildIndex(ch, f.Controls.Count - 1);
                    } catch { }
                }
            };

            BuildSearchIndex(st);
            UpdateLangLabel(st);
            UpdateLicenseChip(st);
        }

        private static void BuildSidebar(ShellState st) {
            string[] labels = new string[] {
                "Envio Chat",
                "Envio Grupos",
                "Ferramentas",
                "Agendamentos",
                "Configurações",
                "Suporte"
            };
            WasIconKind[] icons = new WasIconKind[] {
                WasIconKind.Users,
                WasIconKind.Users,
                WasIconKind.Grid,
                WasIconKind.Calendar,
                WasIconKind.Settings,
                WasIconKind.Chat
            };

            for (int i = 0; i < 6; i++) {
                int idx = i;
                SidebarNavButton nb = new SidebarNavButton();
                nb.Text = labels[i];
                nb.Icon = icons[i];
                nb.Size = new Size(183, 38);
                nb.Click += delegate { OnSidebarClick(st, idx); };
                st.NavButtons[i] = nb;
                st.Sidebar.Controls.Add(nb);
            }

            st.VersionLabel = new Label();
            st.VersionLabel.UseMnemonic = false;
            WasPalette.LockFont(st.VersionLabel, WasPalette.FontUI(7.4f, FontStyle.Regular));
            st.VersionLabel.ForeColor = WasPalette.TextMuted;
            st.VersionLabel.BackColor = WasPalette.BgSidebar;
            Label origVer = Field<Label>(st.Form, "label1");
            st.FallbackVersion = (origVer != null && !string.IsNullOrWhiteSpace(origVer.Text) && origVer.Text != "label1")
                ? origVer.Text.Trim()
                : "";
            st.VersionLabel.Text = "Edição Desktop • " + GetDisplayDate(st).ToString("dd/MM/yyyy");
            st.VersionLabel.AutoSize = false;
            st.VersionLabel.Size = new Size(180, 16);
            st.VersionLabel.Cursor = Cursors.Hand;
            st.VersionLabel.Click += delegate { ShowLicenseModal(st); };
            st.Tips.SetToolTip(st.VersionLabel, "Data de referência — clique para abrir Licença & Data");
            st.Sidebar.Controls.Add(st.VersionLabel);
        }

        private static void OnSidebarClick(ShellState st, int idx) {
            HideSearchDropdown(st);
            switch (idx) {
                case 0: SwitchView(st, 0); break;
                case 1: SwitchView(st, 1); break;
                case 2: SwitchView(st, 2); break;
                case 3: OpenSchedules(st.Form); break;
                case 4: TriggerClick(Field<Control>(st.Form, "materialButton31")); break;
                case 5: SwitchView(st, 3); break;
            }
        }

        private static void BuildTopbar(ShellState st) {
            st.Topbar = new Panel();
            st.Topbar.Tag = "was-topbar";
            st.Topbar.Dock = DockStyle.Top;
            st.Topbar.Height = 52;
            st.Topbar.BackColor = WasPalette.BgTopbar;
            WasPalette.EnableDoubleBuffer(st.Topbar);
            st.Topbar.Paint += delegate(object s, PaintEventArgs e) {
                WasPalette.FillTopbarBackground(e.Graphics, st.Topbar.ClientRectangle);
                using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawLine(p, 0, st.Topbar.Height - 1, st.Topbar.Width, st.Topbar.Height - 1);
                    if (st.TopDividerX > 100) {
                        e.Graphics.DrawLine(p, st.TopDividerX, 16, st.TopDividerX, st.Topbar.Height - 16);
                    }
                }
            };
            MouseEventHandler drag = delegate(object s, MouseEventArgs e) {
                if (e.Button == MouseButtons.Left) {
                    if (e.Clicks == 2) ToggleMaximize(st);
                    else StartDrag(st.Form);
                }
            };
            st.Topbar.MouseDown += drag;

            st.BrandPanel = new Panel();
            st.BrandPanel.Size = new Size(196, 40);
            st.BrandPanel.Location = new Point(14, 6);
            st.BrandPanel.BackColor = Color.Transparent;
            st.BrandPanel.Cursor = Cursors.SizeAll;
            WasPalette.EnableDoubleBuffer(st.BrandPanel);
            st.BrandPanel.MouseDown += drag;
            st.BrandPanel.Paint += delegate(object s, PaintEventArgs e) {
                Graphics g = e.Graphics;
                g.SmoothingMode = SmoothingMode.None;
                g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
                WasPalette.FillTopbarSlice(g, st.BrandPanel, st.BrandPanel.ClientRectangle);
                g.SmoothingMode = SmoothingMode.AntiAlias;
                WasIcons.Draw(g, WasIconKind.Send, new RectangleF(4, 11, 18, 18), WasPalette.OliveText, 1.75f);
                using (Font tf = WasPalette.FontUI(10.4f, FontStyle.Bold)) {
                    TextRenderer.DrawText(g, "WAS A SENDER", tf, new Rectangle(30, 0, 162, 40),
                        WasPalette.TextPrimary, TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix);
                }
            };
            st.Topbar.Controls.Add(st.BrandPanel);

            st.BtnBrowser = new OlivePillButton {
                Variant = PillVariant.TopAction,
                Icon = WasIconKind.Globe,
                Text = "Navegador",
                CornerRadius = 7,
                Size = new Size(100, 30)
            };
            st.BtnBrowser.SetUiFont(8.5f, FontStyle.Regular);
            st.BtnBrowser.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton35")); };
            st.Tips.SetToolTip(st.BtnBrowser, "Abrir navegador integrado");

            st.BtnTopAccounts = new OlivePillButton {
                Variant = PillVariant.TopAction,
                Icon = WasIconKind.User,
                Text = "Contas",
                CornerRadius = 7,
                Size = new Size(82, 30)
            };
            st.BtnTopAccounts.SetUiFont(8.4f, FontStyle.Bold);
            st.BtnTopAccounts.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton34")); };
            st.Tips.SetToolTip(st.BtnTopAccounts, "Gerenciar contas e proxies");

            st.BtnTopTools = new OlivePillButton {
                Variant = PillVariant.TopAction,
                Icon = WasIconKind.Wrench,
                Text = "Ferramentas",
                CornerRadius = 7,
                Size = new Size(106, 30)
            };
            st.BtnTopTools.SetUiFont(8.5f, FontStyle.Regular);
            st.BtnTopTools.Click += delegate { SwitchView(st, 2); };
            st.Tips.SetToolTip(st.BtnTopTools, "Abrir catálogo de ferramentas");

            st.BtnLang = new OlivePillButton();
            st.BtnLang.Variant = PillVariant.LangSelect;
            st.BtnLang.CornerRadius = 6;
            st.BtnLang.RightIcon = WasIconKind.ChevronDown;
            st.BtnLang.Text = "Português";
            st.BtnLang.Size = new Size(104, 28);
            st.BtnLang.SetUiFont(8.3f, FontStyle.Regular);
            st.BtnLang.Click += delegate { ShowLanguageMenu(st); };
            st.Tips.SetToolTip(st.BtnLang, "Alterar idioma do aplicativo");

            st.BtnLicenseTag = new OlivePillButton {
                Name = "wasLicenseTagBtn",
                Variant = PillVariant.TopAction,
                CornerRadius = 6,
                Text = "30 dias ativado",
                Size = new Size(118, 28)
            };
            st.BtnLicenseTag.SetUiFont(8.1f, FontStyle.Bold);
            st.BtnLicenseTag.Click += delegate { ShowLicenseModal(st); };
            st.Tips.SetToolTip(st.BtnLicenseTag, "Ver status da licença e ajustar data de referência");

            st.BtnMin = new CircleIconButton { Icon = WasIconKind.Minimize, DrawBorder = false, UseRoundedRect = true, CornerRadius = 6, Size = new Size(30, 28) };
            st.BtnMin.Click += delegate { st.Form.WindowState = FormWindowState.Minimized; };
            st.Tips.SetToolTip(st.BtnMin, "Minimizar");

            st.BtnMax = new CircleIconButton { Icon = WasIconKind.Maximize, DrawBorder = false, UseRoundedRect = true, CornerRadius = 6, Size = new Size(30, 28) };
            st.BtnMax.Click += delegate { ToggleMaximize(st); };
            st.Tips.SetToolTip(st.BtnMax, "Maximizar / Restaurar");

            st.BtnClose = new CircleIconButton { Icon = WasIconKind.Close, DrawBorder = false, UseRoundedRect = true, CornerRadius = 6, IsCloseButton = true, Size = new Size(30, 28) };
            st.BtnClose.Click += delegate { st.Form.Close(); };
            st.Tips.SetToolTip(st.BtnClose, "Fechar");

            st.Topbar.Controls.AddRange(new Control[] {
                st.BtnBrowser, st.BtnTopAccounts, st.BtnTopTools,
                st.BtnLang, st.BtnLicenseTag,
                st.BtnMin, st.BtnMax, st.BtnClose
            });
        }

        private static void ToggleMaximize(ShellState st) {
            if (st.Form.WindowState == FormWindowState.Maximized) {
                st.Form.WindowState = FormWindowState.Normal;
            } else {
                SetProp(st.Form, "MaximizedBounds", Screen.FromControl(st.Form).WorkingArea);
                st.Form.WindowState = FormWindowState.Maximized;
            }
            LayoutAll(st);
        }

        private static void BuildSubbar(ShellState st) {
            st.Subbar = new Panel();
            st.Subbar.Dock = DockStyle.Top;
            st.Subbar.Height = 104;
            st.Subbar.BackColor = WasPalette.BgCanvas;
            WasPalette.EnableDoubleBuffer(st.Subbar);

            st.ScreenTitle = new Label();
            st.ScreenTitle.UseMnemonic = false;
            st.ScreenTitle.Text = "Envio Chat";
            WasPalette.LockFont(st.ScreenTitle, WasPalette.FontUI(15.5f, FontStyle.Bold));
            st.ScreenTitle.ForeColor = WasPalette.TextPrimary;
            st.ScreenTitle.BackColor = WasPalette.BgCanvas;
            st.ScreenTitle.AutoSize = true;
            st.Subbar.Controls.Add(st.ScreenTitle);

            st.ScreenSubtitle = new Label();
            st.ScreenSubtitle.UseMnemonic = false;
            st.ScreenSubtitle.Text = "Envie mensagens personalizadas em massa para sua lista de contatos";
            WasPalette.LockFont(st.ScreenSubtitle, WasPalette.FontUI(8.8f, FontStyle.Regular));
            st.ScreenSubtitle.ForeColor = WasPalette.TextSecondary;
            st.ScreenSubtitle.BackColor = WasPalette.BgCanvas;
            st.ScreenSubtitle.AutoSize = true;
            st.Subbar.Controls.Add(st.ScreenSubtitle);

            string[] tabLabels = new string[] { "Contatos", "Mensagens", "Anexos", "Atrasos" };
            int[] tabWidths = new int[] { 86, 98, 78, 78 };
            for (int i = 0; i < 4; i++) {
                int idx = i;
                OlivePillButton pill = new OlivePillButton();
                pill.Variant = PillVariant.SectionPill;
                pill.CornerRadius = 999;
                pill.Text = tabLabels[i];
                pill.Size = new Size(tabWidths[i], 28);
                pill.SetUiFont(8.4f, FontStyle.Regular);
                pill.OuterBackColor = WasPalette.BgCanvas;
                pill.IsActive = (i == 0);
                pill.Click += delegate { FocusCampaignSection(st, idx); };
                st.PillTabs[i] = pill;
                st.Subbar.Controls.Add(pill);
            }

            st.PulseTimer = new Timer { Interval = 700 };
            st.PulseTimer.Tick += delegate {
                st.PulseTimer.Stop();
                if (st.PulsedCard != null && !st.PulsedCard.IsDisposed) {
                    st.PulsedCard.BorderColor = WasPalette.BorderCard;
                    st.PulsedCard.Invalidate();
                }
                st.PulsedCard = null;
            };
            st.Form.Disposed += delegate { try { st.PulseTimer.Dispose(); } catch { } };

            st.SearchBox = new SearchPillBox("Ir para função...");
            st.SearchBox.Size = new Size(242, 28);
            st.SearchBox.QueryChanged += delegate { OnSearchChanged(st); };
            st.SearchBox.QueryKeyDown += delegate(object s, KeyEventArgs e) { OnSearchKeyDown(st, e); };
            st.Subbar.Controls.Add(st.SearchBox);
        }

        private static void FocusCampaignSection(ShellState st, int secIdx) {
            st.ActiveSectionPill = secIdx;
            for (int i = 0; i < st.PillTabs.Length; i++) {
                if (st.PillTabs[i] != null) st.PillTabs[i].IsActive = (i == secIdx);
            }
            SenderTabState ts = (st.ActiveView == 1) ? st.Groups : st.Individual;
            if (ts == null) return;
            RoundedCardPanel target = null;
            switch (secIdx) {
                case 0:
                    target = ts.LeftCard;
                    if (ts.Grid != null) try { ts.Grid.Focus(); } catch { }
                    break;
                case 1:
                    target = ts.MsgCard;
                    int mi = (ts.MsgTabControl != null) ? ts.MsgTabControl.SelectedIndex : 0;
                    if (mi >= 0 && mi < 5 && ts.MsgBoxes[mi] != null) try { ts.MsgBoxes[mi].Focus(); } catch { }
                    break;
                case 2:
                    target = ts.AttachCard;
                    int ai = (ts.MsgTabControl != null) ? ts.MsgTabControl.SelectedIndex : 0;
                    if (ai >= 0 && ai < 5 && ts.AttachAddBtns[ai] != null) try { ts.AttachAddBtns[ai].Focus(); } catch { }
                    break;
                case 3:
                    target = ts.DelayCard;
                    if (ts.DelayInputs[0] != null) try { ts.DelayInputs[0].Focus(); } catch { }
                    break;
            }
            if (st.PulsedCard != null && !st.PulsedCard.IsDisposed) {
                st.PulsedCard.BorderColor = WasPalette.BorderCard;
                st.PulsedCard.Invalidate();
            }
            st.PulsedCard = target;
            if (target != null && !target.IsDisposed) {
                target.BorderColor = WasPalette.BorderFocus;
                target.Invalidate();
                st.PulseTimer.Stop();
                st.PulseTimer.Start();
            }
        }

        private static void BuildWorkspace(ShellState st) {
            st.Workspace = new Panel();
            st.Workspace.Dock = DockStyle.Fill;
            st.Workspace.BackColor = WasPalette.BgCanvas;
            st.Workspace.Padding = new Padding(24, 6, 24, 18);
            WasPalette.EnableDoubleBuffer(st.Workspace);

            st.TabClip = new Panel();
            st.TabClip.Dock = DockStyle.Fill;
            st.TabClip.BackColor = WasPalette.BgCanvas;
            WasPalette.EnableDoubleBuffer(st.TabClip);

            if (st.TabMain != null) {
                st.TabMain.Dock = DockStyle.None;
                st.TabMain.BackColor = WasPalette.BgCanvas;
                st.TabMain.Visible = true;
                st.TabClip.Controls.Add(st.TabMain);
            }

            st.SupportPanel = BuildSupportPanel(st);
            st.SupportPanel.Dock = DockStyle.Fill;
            st.SupportPanel.Visible = false;

            // Dropdown de busca flutuante (adicionado ao MainCol para sobrepor workspace)
            st.SearchDropdown = new Panel();
            st.SearchDropdown.Visible = false;
            st.SearchDropdown.BackColor = WasPalette.BgCard;
            st.SearchDropdown.Padding = new Padding(1);
            st.SearchDropdown.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen p = new Pen(WasPalette.BorderStrong, 1f)) {
                    e.Graphics.DrawRectangle(p, 0, 0, st.SearchDropdown.Width - 1, st.SearchDropdown.Height - 1);
                }
            };
            st.SearchList = new ListBox();
            st.SearchList.Dock = DockStyle.Fill;
            st.SearchList.BorderStyle = BorderStyle.None;
            st.SearchList.BackColor = WasPalette.BgCard;
            st.SearchList.ForeColor = WasPalette.TextPrimary;
            st.SearchList.Font = WasPalette.FontUI(8.8f, FontStyle.Regular);
            st.SearchList.ItemHeight = 28;
            st.SearchList.DrawMode = DrawMode.OwnerDrawFixed;
            st.SearchList.DrawItem += delegate(object s, DrawItemEventArgs e) {
                if (e.Index < 0 || e.Index >= st.SearchList.Items.Count) return;
                SearchEntry item = st.SearchList.Items[e.Index] as SearchEntry;
                bool sel = (e.State & DrawItemState.Selected) == DrawItemState.Selected;
                using (SolidBrush bg = new SolidBrush(sel ? WasPalette.OliveDeep : WasPalette.BgCard)) {
                    e.Graphics.FillRectangle(bg, e.Bounds);
                }
                if (item != null) {
                    using (Font f1 = WasPalette.FontUI(8.6f, sel ? FontStyle.Bold : FontStyle.Regular))
                    using (Font f2 = WasPalette.FontUI(7.4f, FontStyle.Regular)) {
                        TextRenderer.DrawText(e.Graphics, item.Title, f1,
                            new Rectangle(e.Bounds.X + 10, e.Bounds.Y, e.Bounds.Width - 90, e.Bounds.Height),
                            sel ? WasPalette.TextPrimary : WasPalette.TextSecondary,
                            TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding);
                        TextRenderer.DrawText(e.Graphics, item.Subtitle, f2,
                            new Rectangle(e.Bounds.Right - 82, e.Bounds.Y, 74, e.Bounds.Height),
                            WasPalette.TextMuted,
                            TextFormatFlags.VerticalCenter | TextFormatFlags.Right | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding);
                    }
                }
            };
            st.SearchList.Click += delegate { ExecuteSelectedSearch(st); };
            st.SearchDropdown.Controls.Add(st.SearchList);
            st.MainCol.Controls.Add(st.SearchDropdown);
            st.SearchDropdown.BringToFront();

            st.Workspace.Controls.Add(st.TabClip);
            st.Workspace.Controls.Add(st.SupportPanel);

            // Remonta as duas abas de envio com o layout do HTML de referência
            TabPage tp1 = Field<TabPage>(st.Form, "tabPage1");
            TabPage tp2 = Field<TabPage>(st.Form, "tabPage2");
            if (tp1 != null) st.Individual = BuildSenderTab(st, tp1, false);
            if (tp2 != null) st.Groups = BuildSenderTab(st, tp2, true);

            // Configura aba Ferramentas Úteis (webBrowser11 + pictureBox1)
            ConfigureToolsTab(st);
        }

        private static SenderTabState BuildSenderTab(ShellState st, TabPage page, bool isGroup) {
            Form f = st.Form;
            SenderTabState ts = new SenderTabState();
            ts.IsGroup = isGroup;
            ts.HostPage = page;

            page.SuspendLayout();
            page.UseVisualStyleBackColor = false;
            page.BackColor = WasPalette.BgCanvas;
            page.Padding = Padding.Empty;
            WasPalette.EnableDoubleBuffer(page);

            // Oculta cards legados
            string[] legacyCards = isGroup
                ? new string[] { "materialCard4", "materialCard5", "materialCard6" }
                : new string[] { "materialCard1", "materialCard2", "materialCard3" };
            for (int i = 0; i < legacyCards.Length; i++) {
                Control lc = Field<Control>(f, legacyCards[i]);
                if (lc != null) lc.Visible = false;
            }
            for (int i = 1; i <= 5; i++) {
                Control tlp = Field<Control>(f, "tableLayoutPanel" + i);
                if (tlp != null && (tlp.Parent == page || (tlp.Parent != null && tlp.Parent.Parent == page))) {
                    tlp.Visible = false;
                }
            }

            // === CARD ESQUERDO: CONTATOS / GRUPOS ===
            ts.LeftCard = new RoundedCardPanel { CornerRadius = 12, FillColor = WasPalette.BgCard, BorderColor = WasPalette.BorderCard, ParentCanvasColor = WasPalette.BgCanvas };
            ts.LeftTitle = new Label {
                Text = isGroup ? "Grupos" : "Contatos",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.LeftTitle, WasPalette.FontUI(10.5f, FontStyle.Bold));
            ts.LeftCard.Controls.Add(ts.LeftTitle);

            Control btnUpload = Field<Control>(f, isGroup ? "btnUploadExcelGroup" : "btnUploadExcel");
            Control btnSample = Field<Control>(f, isGroup ? "btnDownloadSampleGroup" : "btnDownloadSample");
            if (btnUpload != null) btnUpload.Visible = false;
            if (btnSample != null) btnSample.Visible = false;

            ts.BtnUpload = new OlivePillButton {
                Text = "CARREGAR EXCEL",
                Icon = WasIconKind.Upload,
                Variant = PillVariant.PrimaryOlive,
                CornerRadius = 8,
                OuterBackColor = WasPalette.BgCard,
                Height = 33
            };
            ts.BtnUpload.SetUiFont(8.2f, FontStyle.Bold);
            ts.BtnUpload.Click += delegate { TriggerClick(btnUpload); };
            ts.LeftCard.Controls.Add(ts.BtnUpload);

            if (!isGroup) {
                // Mantém exatamente o botão Adicionar atual (abre importNumbersToolStripMenuItem para colar vários números)
                ts.BtnAddContacts = new OlivePillButton {
                    Text = "Adicionar",
                    Icon = WasIconKind.Plus,
                    Variant = PillVariant.SoftOlive,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCard,
                    Height = 29
                };
                ts.BtnAddContacts.SetUiFont(8.3f, FontStyle.Bold);
                ts.BtnAddContacts.Click += delegate { TriggerMenuItem(f, "importNumbersToolStripMenuItem"); };
                st.Tips.SetToolTip(ts.BtnAddContacts, "Adicionar / colar vários números de uma vez");
                ts.LeftCard.Controls.Add(ts.BtnAddContacts);

                OlivePillButton bDdi = MakeSmallPill("+55 DDI", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
                bDdi.CornerRadius = 6;
                bDdi.Height = 25;
                bDdi.Click += delegate { TriggerMenuItem(f, "addCountryCodeToolStripMenuItem"); };
                OlivePillButton bDup = MakeSmallPill("Duplicados", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
                bDup.CornerRadius = 6;
                bDup.Height = 25;
                bDup.Click += delegate { TriggerMenuItem(f, "removeDuplicatesToolStripMenuItem"); };
                OlivePillButton bDel = MakeSmallPill("Limpar", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
                bDel.CornerRadius = 6;
                bDel.Height = 25;
                bDel.Click += delegate { TriggerMenuItem(f, "deleteAllRowsToolStripMenuItem"); };
                ts.LeftUtilBtns.Add(bDdi);
                ts.LeftUtilBtns.Add(bDup);
                ts.LeftUtilBtns.Add(bDel);
            } else {
                OlivePillButton bExtractG = MakeSmallPill("Extrair grupos", WasIconKind.External, PillVariant.GhostGray, WasPalette.BgCard);
                bExtractG.CornerRadius = 7;
                bExtractG.Height = 27;
                bExtractG.Click += delegate { LaunchToolById(f, "ContactListGrabber"); };
                OlivePillButton bDelG = MakeSmallPill("Limpar grupos", WasIconKind.Trash, PillVariant.GhostGray, WasPalette.BgCard);
                bDelG.CornerRadius = 7;
                bDelG.Height = 27;
                bDelG.Click += delegate {
                    if (ts.Grid != null) {
                        try {
                            for (int r = ts.Grid.Rows.Count - 1; r >= 0; r--) {
                                if (!ts.Grid.Rows[r].IsNewRow) ts.Grid.Rows.RemoveAt(r);
                            }
                            UpdateCounts(ts);
                        } catch { }
                    }
                };
                ts.LeftUtilBtns.Add(bExtractG);
                ts.LeftUtilBtns.Add(bDelG);
            }
            foreach (Control c in ts.LeftUtilBtns) ts.LeftCard.Controls.Add(c);

            ts.GridWrap = new Panel { BackColor = WasPalette.BgInput, Padding = new Padding(1) };
            ts.GridWrap.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawRectangle(p, 0, 0, ts.GridWrap.Width - 1, ts.GridWrap.Height - 1);
                }
            };
            ts.Grid = Field<DataGridView>(f, isGroup ? "gridTargetsGroup" : "gridTargets");
            if (ts.Grid != null) {
                ts.Grid.Dock = DockStyle.Fill;
                ts.Grid.Visible = true;
                ts.Grid.AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill;
                ts.Grid.RowHeadersVisible = false;
                DarkGreenTheme.StyleDataGridView(ts.Grid, DarkGreenTheme.IsPortugueseActive());
                ts.Grid.RowsAdded += delegate { UpdateCounts(ts); };
                ts.Grid.RowsRemoved += delegate { UpdateCounts(ts); };
                ts.GridWrap.Controls.Add(ts.Grid);
            }
            ts.LeftCard.Controls.Add(ts.GridWrap);

            ts.CountBadge = new Label {
                Text = isGroup ? "Grupos: 0" : "Contatos: 0",
                ForeColor = WasPalette.TextSecondary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = false,
                Height = 20,
                TextAlign = ContentAlignment.MiddleLeft
            };
            WasPalette.LockFont(ts.CountBadge, WasPalette.FontUI(8.4f, FontStyle.Regular));
            ts.LeftCard.Controls.Add(ts.CountBadge);

            ts.BtnSample = new OlivePillButton {
                Text = "BAIXAR EXEMPLO",
                Icon = WasIconKind.Download,
                Variant = PillVariant.GhostGray,
                CornerRadius = 8,
                OuterBackColor = WasPalette.BgCard,
                Height = 32
            };
            ts.BtnSample.SetUiFont(8.1f, FontStyle.Bold);
            ts.BtnSample.Click += delegate { TriggerClick(btnSample); };
            ts.LeftCard.Controls.Add(ts.BtnSample);

            Label lblCnt = Field<Label>(f, isGroup ? "lblCountGroup" : "lblCount");
            if (lblCnt != null) {
                lblCnt.Visible = false;
                lblCnt.TextChanged += delegate { UpdateCounts(ts); };
            }

            // === CARD CENTRAL: MENSAGEM & ENQUETES ===
            ts.MsgCard = new RoundedCardPanel { CornerRadius = 12, FillColor = WasPalette.BgCard, BorderColor = WasPalette.BorderCard, ParentCanvasColor = WasPalette.BgCanvas };
            ts.MsgCard.Paint += delegate(object s, PaintEventArgs e) {
                if (ts.MsgTabLineY > 0) {
                    e.Graphics.SmoothingMode = SmoothingMode.None;
                    using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                        e.Graphics.DrawLine(p, 15, ts.MsgTabLineY, ts.MsgCard.Width - 16, ts.MsgTabLineY);
                    }
                }
            };
            ts.MsgTitle = new Label {
                Text = "Mensagem",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.MsgTitle, WasPalette.FontUI(10.5f, FontStyle.Bold));
            ts.MsgCard.Controls.Add(ts.MsgTitle);

            // Barra de formatação & variáveis (container #17171a)
            ts.FormatBar = new RoundedCardPanel {
                CornerRadius = 8,
                FillColor = WasPalette.BgCardInner,
                BackColor = WasPalette.BgCardInner,
                BorderColor = WasPalette.GrayDark,
                ParentCanvasColor = WasPalette.BgCard
            };
            ts.FormatBar.Paint += delegate(object s, PaintEventArgs e) {
                if (ts.FormatBtns.Count >= 4) {
                    int dx = ts.FormatBtns[3].Right + 6;
                    e.Graphics.SmoothingMode = SmoothingMode.None;
                    using (Pen dp = new Pen(WasPalette.GrayDark, 1f)) {
                        e.Graphics.DrawLine(dp, dx, 8, dx, ts.FormatBar.Height - 9);
                    }
                }
            };
            ts.MsgCard.Controls.Add(ts.FormatBar);

            Control btnBold = Field<Control>(f, isGroup ? "button2" : "button5");
            Control btnItalic = Field<Control>(f, isGroup ? "button6" : "button4");
            Control btnQuote = Field<Control>(f, isGroup ? "button7" : "button3");
            Control btnStrike = Field<Control>(f, isGroup ? "button8" : "button1");
            Control btnVars = Field<Control>(f, isGroup ? "materialButton14" : "materialButton13");
            if (btnBold != null) btnBold.Visible = false;
            if (btnItalic != null) btnItalic.Visible = false;
            if (btnQuote != null) btnQuote.Visible = false;
            if (btnStrike != null) btnStrike.Visible = false;
            if (btnVars != null) btnVars.Visible = false;

            OlivePillButton fB = MakeFormatPill("B", FontStyle.Bold, "Negrito (*texto*)", st.Tips);
            fB.Click += delegate { TriggerClick(btnBold); };
            OlivePillButton fI = MakeFormatPill("I", FontStyle.Italic, "Itálico (_texto_)", st.Tips);
            fI.Click += delegate { TriggerClick(btnItalic); };
            OlivePillButton fQ = MakeFormatPill("“", FontStyle.Bold, "Citação (> texto)", st.Tips);
            fQ.Click += delegate { TriggerClick(btnQuote); };
            OlivePillButton fS = MakeFormatPill("S", FontStyle.Strikeout, "Tachado (~texto~)", st.Tips);
            fS.Click += delegate { TriggerClick(btnStrike); };
            OlivePillButton fVar = MakeFlatToolPill("Variável", WasIconKind.None);
            fVar.Click += delegate { TriggerMenuItem(f, "builtInVariableToolStripMenuItem"); };
            OlivePillButton fKey = MakeFlatToolPill("Marcadores", WasIconKind.None);
            fKey.Click += delegate { TriggerMenuItem(f, "keyMarkersToolStripMenuItem"); };
            OlivePillButton fRnd = MakeFlatToolPill("Nº aleatório", WasIconKind.None);
            fRnd.Click += delegate { TriggerMenuItem(f, "randomNumberToolStripMenuItem"); };
            OlivePillButton fMore = MakeFlatToolPill("Mais", WasIconKind.ChevronDown);
            fMore.Click += delegate {
                ContextMenuStrip cms = Field<ContextMenuStrip>(f, "contextMenuStrip1");
                if (cms != null) {
                    DarkGreenTheme.StyleToolStrip(cms, DarkGreenTheme.IsPortugueseActive());
                    cms.Show(fMore, new Point(0, fMore.Height + 2));
                }
            };

            ts.FormatBtns.AddRange(new Control[] { fB, fI, fQ, fS, fVar, fKey, fRnd, fMore });
            foreach (Control c in ts.FormatBtns) ts.FormatBar.Controls.Add(c);

            // Oculta MaterialTabSelector antigo
            Control oldSel = Field<Control>(f, isGroup ? "materialTabSelector1" : "materialTabSelector2");
            if (oldSel != null) oldSel.Visible = false;

            ts.MsgTabControl = Field<TabControl>(f, isGroup ? "materialTabControl1" : "materialTabControl2");
            for (int i = 0; i < 5; i++) {
                int idx = i;
                OlivePillButton mt = new OlivePillButton();
                mt.Variant = PillVariant.UnderlineTab;
                mt.OuterBackColor = WasPalette.BgCard;
                mt.Text = "Mensagem " + (i + 1);
                mt.SetUiFont(8.4f, FontStyle.Regular);
                mt.Click += delegate {
                    if (ts.MsgTabControl != null && idx < ts.MsgTabControl.TabCount) {
                        ts.MsgTabControl.SelectedIndex = idx;
                    }
                    SyncMsgTabPills(ts);
                };
                ts.MsgTabs[i] = mt;
                ts.MsgCard.Controls.Add(mt);
            }
            if (ts.MsgTabControl != null) {
                ts.MsgTabControl.SelectedIndexChanged += delegate {
                    SyncMsgTabPills(ts);
                    LayoutMessagePages(ts);
                };
            }

            // Recipiente clipado para materialTabControl (oculta aba nativa)
            ts.MsgTabClip = new Panel { BackColor = WasPalette.BgCard };
            WasPalette.EnableDoubleBuffer(ts.MsgTabClip);
            if (ts.MsgTabControl != null) {
                ts.MsgTabControl.Dock = DockStyle.None;
                ts.MsgTabControl.Visible = true;
                ts.MsgTabClip.Controls.Add(ts.MsgTabControl);
            }
            ts.MsgCard.Controls.Add(ts.MsgTabClip);

            // === CARD DIREITO: ANEXOS ===
            ts.AttachCard = new RoundedCardPanel { CornerRadius = 12, FillColor = WasPalette.BgCard, BorderColor = WasPalette.BorderCard, ParentCanvasColor = WasPalette.BgCanvas };
            ts.AttachTitle = new Label {
                Text = "Anexos",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.AttachTitle, WasPalette.FontUI(10.5f, FontStyle.Bold));
            ts.AttachCard.Controls.Add(ts.AttachTitle);

            string[] pageNames = isGroup
                ? new string[] { "tabPage7", "tabPage9", "tabPage10", "tabPage11", "tabPage12" }
                : new string[] { "tabPage3", "tabPage4", "tabPage5", "tabPage6", "tabPage8" };
            string[] msgNames = isGroup
                ? new string[] { "txtMsgOneGroup", "txtMsgTwoGroup", "txtMsgTHreeGroup", "txtMsgFourGroup", "txtMsgFiveGroup" }
                : new string[] { "txtMsgOne", "txtMsgTwo", "txtMsgThree", "txtMsgFour", "txtMsgFive" };
            string[] addBtnNames = isGroup
                ? new string[] { "materialButton4", "materialButton5", "materialButton6", "materialButton7", "materialButton8" }
                : new string[] { "btnAddFileOne", "btnAddFileTwo", "btnAddFileThree", "btnAddFileFour", "btnAddFileFive" };
            string[] pollBtnNames = isGroup
                ? new string[] { "materialButton26", "materialButton27", "materialButton28", "materialButton29", "materialButton30" }
                : new string[] { "materialButton19", "materialButton20", "materialButton21", "materialButton22", "materialButton23" };

            for (int i = 0; i < 5; i++) {
                int slot = (isGroup ? 6 : 1) + i;
                TabPage mp = Field<TabPage>(f, pageNames[i]);
                if (mp == null && ts.MsgTabControl != null && i < ts.MsgTabControl.TabCount) mp = ts.MsgTabControl.TabPages[i];
                ts.MsgPages[i] = mp;
                ts.MsgBoxes[i] = Field<Control>(f, msgNames[i]);
                ts.AttachGroups[i] = Field<GroupBox>(f, "groupBox" + slot);
                ts.AttachGrids[i] = Field<DataGridView>(f, "dataGridView" + slot);
                ts.AttachAddBtns[i] = Field<Control>(f, addBtnNames[i]);
                ts.PollGroups[i] = Field<GroupBox>(f, "groupBox" + (slot + 10));
                ts.PollAddBtns[i] = Field<Control>(f, pollBtnNames[i]);
                ts.PollBrowsers[i] = Field<WebBrowser>(f, "_browser" + slot);
                ts.PollBrowsersAlt[i] = Field<WebBrowser>(f, "webBrowser" + slot);

                if (ts.AttachGroups[i] != null) {
                    // Preserva dataGridView1..10.Parent == groupBox1..10 e wasSalvarModelo/wasAbrirModelo intactos
                    ts.AttachGroups[i].Tag = "was-attach-host";
                    ts.AttachGroups[i].FlatStyle = FlatStyle.Flat;
                    ts.AttachGroups[i].Text = "";
                    ts.AttachGroups[i].BackColor = WasPalette.BgCard;
                    ts.AttachGroups[i].Anchor = AnchorStyles.None;
                    ts.AttachGroups[i].Visible = (i == 0);
                    if (ts.AttachGroups[i].Parent != ts.AttachCard) ts.AttachCard.Controls.Add(ts.AttachGroups[i]);
                    if (ts.AttachGrids[i] != null) {
                        ts.AttachGrids[i].Anchor = AnchorStyles.None;
                        ts.AttachGrids[i].AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill;
                        ts.AttachGrids[i].RowHeadersVisible = false;
                        ts.AttachGrids[i].RowsAdded += delegate { UpdateTabDots(ts); };
                        ts.AttachGrids[i].RowsRemoved += delegate { UpdateTabDots(ts); };
                    }
                    if (ts.AttachAddBtns[i] != null) {
                        ts.AttachAddBtns[i].Anchor = AnchorStyles.None;
                        ts.AttachAddBtns[i].AutoSize = false;
                        ts.AttachAddBtns[i].Text = "ADICIONAR ANEXO";
                    }
                }

                if (mp != null) {
                    mp.UseVisualStyleBackColor = false;
                    mp.BackColor = WasPalette.BgCard;
                    mp.Padding = Padding.Empty;
                    if (ts.MsgBoxes[i] != null) {
                        Panel frame = new Panel { BackColor = WasPalette.BgInput, Padding = new Padding(1) };
                        frame.Paint += delegate(object s, PaintEventArgs e) {
                            Panel fp = s as Panel;
                            using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                                e.Graphics.DrawRectangle(p, 0, 0, fp.Width - 1, fp.Height - 1);
                            }
                        };
                        ts.MsgBoxes[i].Dock = DockStyle.Fill;
                        ts.MsgBoxes[i].TextChanged += delegate { UpdateTabDots(ts); };
                        frame.Controls.Add(ts.MsgBoxes[i]);
                        mp.Controls.Add(frame);
                        ts.MsgBoxFrames[i] = frame;
                    }
                    if (ts.PollGroups[i] != null) {
                        ts.PollGroups[i].Text = "Enquetes";
                        ts.PollGroups[i].Anchor = AnchorStyles.None;
                        ts.PollGroups[i].Visible = true;
                        if (ts.PollGroups[i].Parent != mp) mp.Controls.Add(ts.PollGroups[i]);
                        if (ts.PollAddBtns[i] != null) {
                            ts.PollAddBtns[i].Anchor = AnchorStyles.None;
                            ts.PollAddBtns[i].AutoSize = false;
                            ts.PollAddBtns[i].Text = "ENQUETE";
                            if (ts.PollAddBtns[i].Parent != ts.PollGroups[i]) ts.PollGroups[i].Controls.Add(ts.PollAddBtns[i]);
                        }
                        if (ts.PollBrowsers[i] != null) {
                            ts.PollBrowsers[i].Dock = DockStyle.None;
                            ts.PollBrowsers[i].Anchor = AnchorStyles.None;
                            if (ts.PollBrowsers[i].Parent != ts.PollGroups[i]) ts.PollGroups[i].Controls.Add(ts.PollBrowsers[i]);
                        }
                        if (ts.PollBrowsersAlt[i] != null && ts.PollBrowsersAlt[i] != ts.PollBrowsers[i]) {
                            ts.PollBrowsersAlt[i].Dock = DockStyle.None;
                            ts.PollBrowsersAlt[i].Anchor = AnchorStyles.None;
                            if (ts.PollBrowsersAlt[i].Parent != ts.PollGroups[i]) ts.PollGroups[i].Controls.Add(ts.PollBrowsersAlt[i]);
                        }
                        foreach (Control pch in ts.PollGroups[i].Controls) {
                            if (pch is Panel && !pch.HasChildren && pch != ts.PollAddBtns[i] && pch != ts.PollBrowsers[i] && pch != ts.PollBrowsersAlt[i]) {
                                pch.Visible = false;
                            }
                        }
                    }
                    foreach (Control ch in mp.Controls) {
                        if (ch != ts.MsgBoxFrames[i] && ch != ts.PollGroups[i]) {
                            ch.Visible = false;
                        }
                    }
                }
            }
            SyncMsgTabPills(ts);

            // === RODAPÉ LARGURA TOTAL: CONFIGURAÇÕES DE ATRASO ===
            ts.DelayCard = new RoundedCardPanel {
                CornerRadius = 12,
                FillColor = WasPalette.BgCard,
                BorderColor = WasPalette.BorderCard,
                ShowBottomAccent = false,
                ParentCanvasColor = WasPalette.BgCanvas
            };
            ts.DelayTitle = new Label {
                Text = "Configurações de atraso",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.DelayTitle, WasPalette.FontUI(10.0f, FontStyle.Bold));
            ts.DelayCard.Controls.Add(ts.DelayTitle);

            ts.DelayChk1 = Field<Control>(f, isGroup ? "materialCheckbox4" : "materialCheckbox1");
            ts.DelayChk2 = Field<Control>(f, isGroup ? "materialCheckbox3" : "materialCheckbox2");
            string[] delayNames = isGroup
                ? new string[] {
                    "txtdelayAfterMessagesFromGroup", "txtdelayAfterMessagesToGroup", "txtdelayAfterMessagesGroup",
                    "txtdelayAfterEveryMessageFromGroup", "txtdelayAfterEveryMessageToGroup"
                }
                : new string[] {
                    "txtdelayAfterMessagesFrom", "txtdelayAfterMessagesTo", "txtdelayAfterMessages",
                    "txtdelayAfterEveryMessageFrom", "txtdelayAfterEveryMessageTo"
                };

            string[] lblTexts = new string[] { "Aguarda", "para", "segundos após cada", "Mensagens", "Aguarda", "para", "segundos antes de cada mensagem" };
            for (int i = 0; i < 7; i++) {
                ts.DelayLabels[i] = new Label {
                    Text = lblTexts[i],
                    ForeColor = WasPalette.TextSoft,
                    BackColor = WasPalette.BgCard,
                    UseMnemonic = false,
                    AutoSize = true
                };
                WasPalette.LockFont(ts.DelayLabels[i], WasPalette.FontUI(8.4f, FontStyle.Regular));
                ts.DelayCard.Controls.Add(ts.DelayLabels[i]);
            }
            for (int i = 0; i < 5; i++) {
                Control inp = Field<Control>(f, delayNames[i]);
                ts.DelayInputs[i] = inp;
                Panel box = new Panel { BackColor = WasPalette.BgInput, Padding = new Padding(2, 3, 2, 2), Size = new Size(44, 24) };
                box.Paint += delegate(object s, PaintEventArgs e) {
                    Panel bp = s as Panel;
                    using (Pen p = new Pen(WasPalette.BorderCard, 1f)) e.Graphics.DrawRectangle(p, 0, 0, bp.Width - 1, bp.Height - 1);
                };
                if (inp != null) {
                    inp.Dock = DockStyle.Fill;
                    inp.BackColor = WasPalette.BgInput;
                    inp.ForeColor = WasPalette.TextPrimary;
                    inp.Font = WasPalette.FontUI(8.6f, FontStyle.Regular);
                    TextBox tb = inp as TextBox;
                    if (tb != null) { tb.BorderStyle = BorderStyle.None; tb.TextAlign = HorizontalAlignment.Center; }
                    box.Controls.Add(inp);
                }
                ts.DelayInputFrames[i] = box;
                ts.DelayCard.Controls.Add(box);
            }

            if (ts.DelayChk1 != null) {
                ts.DelayChk1.Text = "";
                ts.DelayChk1.AutoSize = false;
                ts.DelayChk1.Size = new Size(26, 26);
                ts.DelayChk1.BackColor = WasPalette.BgCard;
                ts.DelayCard.Controls.Add(ts.DelayChk1);
            }
            if (ts.DelayChk2 != null) {
                ts.DelayChk2.Text = "";
                ts.DelayChk2.AutoSize = false;
                ts.DelayChk2.Size = new Size(26, 26);
                ts.DelayChk2.BackColor = WasPalette.BgCard;
                ts.DelayCard.Controls.Add(ts.DelayChk2);
            }

            ts.BtnClear = Field<Control>(f, isGroup ? "materialButton2" : "materialButton1");
            ts.BtnStart = Field<Control>(f, isGroup ? "btnStartGroup" : "btnStart");
            if (ts.BtnClear != null) {
                ts.BtnClear.Anchor = AnchorStyles.None;
                ts.BtnClear.AutoSize = false;
                ts.BtnClear.Text = "LIMPAR";
                ts.BtnClear.Size = new Size(96, 36);
                ts.BtnClear.Visible = true;
                ts.DelayCard.Controls.Add(ts.BtnClear);
            }
            ts.BtnSchedule = new OlivePillButton {
                Variant = PillVariant.GhostGray,
                CornerRadius = 8,
                OuterBackColor = WasPalette.BgCard,
                Icon = WasIconKind.Calendar,
                Text = "AGENDAR",
                Size = new Size(106, 36)
            };
            ts.BtnSchedule.SetUiFont(8.2f, FontStyle.Bold);
            ts.BtnSchedule.Click += delegate { OpenSchedules(f); };
            ts.DelayCard.Controls.Add(ts.BtnSchedule);

            if (ts.BtnStart != null) {
                ts.BtnStart.Anchor = AnchorStyles.None;
                ts.BtnStart.AutoSize = false;
                ts.BtnStart.Text = isGroup ? "INICIAR EM GRUPOS" : "INICIAR CAMPANHA";
                ts.BtnStart.Size = new Size(192, 36);
                ts.BtnStart.Visible = true;
                ts.DelayCard.Controls.Add(ts.BtnStart);
            }

            page.Controls.Add(ts.LeftCard);
            page.Controls.Add(ts.MsgCard);
            page.Controls.Add(ts.AttachCard);
            page.Controls.Add(ts.DelayCard);
            ts.LeftCard.BringToFront();
            ts.MsgCard.BringToFront();
            ts.AttachCard.BringToFront();
            ts.DelayCard.BringToFront();

            page.ResumeLayout(true);
            UpdateCounts(ts);
            return ts;
        }

        private static void ConfigureToolsTab(ShellState st) {
            TabPage tools = Field<TabPage>(st.Form, "Tools");
            if (tools == null && st.TabMain != null && st.TabMain.TabCount >= 3) tools = st.TabMain.TabPages[2];
            if (tools == null) return;
            tools.UseVisualStyleBackColor = false;
            tools.BackColor = WasPalette.BgCanvas;
            tools.Padding = Padding.Empty;

            WebBrowser wb = Field<WebBrowser>(st.Form, "webBrowser11");
            PictureBox pic = Field<PictureBox>(st.Form, "pictureBox1");
            if (wb != null) {
                wb.Dock = DockStyle.Fill;
                wb.ScriptErrorsSuppressed = true;
                // A sexta ferramenta usa um link de mesma janela somente como sinal de navegação.
                // Cancelamos a navegação no host legado e a encaminhamos ao Chromium do próprio app.
                wb.Navigating += delegate(object sender, WebBrowserNavigatingEventArgs e) {
                    if (!IsGroupSearchUrl(e.Url)) return;
                    e.Cancel = true;
                    OpenGroupSearchInAppBrowser(st.Form, e.Url.AbsoluteUri);
                };
                wb.DocumentCompleted += delegate {
                    if (pic != null && !pic.IsDisposed) pic.Visible = false;
                    // Reaplica busca se o usuário já digitou algo
                    string q = st.SearchBox != null ? st.SearchBox.QueryText : "";
                    if (!string.IsNullOrEmpty(q)) ApplyToolsSearch(st, q);
                };
            }
            if (pic != null) {
                pic.BackColor = WasPalette.BgCanvas;
                pic.SizeMode = PictureBoxSizeMode.CenterImage;
            }
        }

        internal const string SupportUrl = "https://wa.link/kaaa1v";

        internal static readonly string[] SupportQrModules = new string[] {
            "#######...##....#.#######",
            "#.....#..#.#...##.#.....#",
            "#.###.#.###...#...#.###.#",
            "#.###.#.#..#.##...#.###.#",
            "#.###.#.###.#...#.#.###.#",
            "#.....#.#.#.#..##.#.....#",
            "#######.#.#.#.#.#.#######",
            "........###.#.#.#........",
            "#.#####..###.##...#####..",
            "##.###..#.#.#......#...#.",
            "#.#.####...#...##.####.##",
            ".##......###..#..###....#",
            "##.##.#.#.#..#....###.###",
            "###.#....##.#.#.#..#.#.#.",
            "#.##..#.#......#.#.###.##",
            "#.#.#..#.#..#.#.#..##...#",
            "#.#..###.#..###.#####.#..",
            "........#.#...###...##...",
            "#######...#####.#.#.#.###",
            "#.....#.#..#....#...##...",
            "#.###.#.####...######.###",
            "#.###.#.###.##...##.#####",
            "#.###.#.#.#..####....##.#",
            "#.....#..##.##.###.###..#",
            "#######.#...#.#...#######"
        };

        private static Panel BuildSupportPanel(ShellState st) {
            Panel root = new Panel { BackColor = WasPalette.BgCanvas };
            WasPalette.EnableDoubleBuffer(root);
            ToolTip tips = new ToolTip { InitialDelay = 300, ReshowDelay = 120, AutoPopDelay = 6000 };
            root.Disposed += delegate { try { tips.Dispose(); } catch { } };

            const string supportPhone = "5511977888609";
            const string supportEmail = "smartmacro77@gmail.com";
            const string supportPhoneUrl = "https://wa.me/5511977888609";

            RoundedCardPanel c1 = new RoundedCardPanel {
                CornerRadius = 12,
                FillColor = WasPalette.BgCard,
                BorderColor = WasPalette.BorderCard,
                ShowBottomAccent = false,
                ParentCanvasColor = WasPalette.BgCanvas
            };
            Label t1 = new Label {
                Text = "Mensagens Salvas (.wasmsg) & Licença",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                Location = new Point(22, 20),
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(t1, WasPalette.FontUI(11.0f, FontStyle.Bold));
            st.SupportLicenseBadge = new OlivePillButton {
                Variant = PillVariant.BadgeOlive,
                CornerRadius = 999,
                OuterBackColor = WasPalette.BgCard,
                Text = "30 dias ativado",
                Size = new Size(164, 26),
                Location = new Point(22, 52),
                Cursor = Cursors.Hand
            };
            st.SupportLicenseBadge.SetUiFont(8.0f, FontStyle.Bold);
            st.SupportLicenseBadge.Click += delegate { ShowLicenseModal(st); };
            Label body1 = new Label {
                Text =
                    "Como funciona o recurso SALVAR / ABRIR (.wasmsg):\r\n\r\n" +
                    "• Clique em SALVAR (em qualquer aba ou no topo) para gravar todas as mensagens preenchidas (1 a 5) e seus anexos da seção atual em um único arquivo .wasmsg.\r\n\r\n" +
                    "• Clique em ABRIR para restaurar todas as mensagens e anexos salvos de uma só vez (modelos antigos de 1 mensagem continuam compatíveis).\r\n\r\n" +
                    "• Os anexos extraídos ao abrir um modelo ficam em %LOCALAPPDATA%\\WAS A SENDER\\Mensagens Salvas.\r\n\r\n" +
                    "• As novas licenças por plano são validadas online a cada inicialização; chaves WAS1 antigas seguem compatíveis por 30 dias via proteção DPAPI do Windows.",
                ForeColor = WasPalette.TextSecondary,
                BackColor = Color.Transparent,
                UseMnemonic = false,
                Location = new Point(22, 92),
                Size = new Size(420, 250)
            };
            WasPalette.LockFont(body1, WasPalette.FontUI(9.0f, FontStyle.Regular));
            OlivePillButton bData = MakeActionPill("Abrir pasta de dados", WasIconKind.Folder, PillVariant.SoftOlive, 180);
            bData.Click += delegate {
                try {
                    string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
                    Directory.CreateDirectory(dir);
                    Process.Start("explorer.exe", dir);
                } catch { }
            };
            OlivePillButton bAcc = MakeActionPill("Gerenciar contas", WasIconKind.Key, PillVariant.GhostGray, 160);
            bAcc.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton34")); };

            OlivePillButton bCfg = MakeActionPill("Configurações gerais", WasIconKind.Settings, PillVariant.GhostGray, 180);
            bCfg.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton31")); };

            OlivePillButton bBrw = MakeActionPill("Navegador integrado", WasIconKind.Globe, PillVariant.GhostGray, 180);
            bBrw.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton35")); };

            c1.Controls.AddRange(new Control[] { t1, st.SupportLicenseBadge, body1, bData, bAcc, bCfg, bBrw });

            RoundedCardPanel c2 = new RoundedCardPanel {
                CornerRadius = 12,
                FillColor = WasPalette.BgCard,
                BorderColor = WasPalette.BorderCard,
                ParentCanvasColor = WasPalette.BgCanvas
            };
            Label t2 = new Label {
                Text = "Boas Práticas & Suporte",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                Location = new Point(22, 20),
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(t2, WasPalette.FontUI(11.0f, FontStyle.Bold));
            Label body2 = new Label {
                Text =
                    "Recomendações de uso seguro:\r\n\r\n" +
                    "• Mantenha o intervalo anti-ban ativo com pausas variadas entre mensagens e entre lotes.\r\n\r\n" +
                    "• Para contas recém-criadas, utilize antes o Aquecedor de Contas em Ferramentas Úteis.\r\n\r\n" +
                    "• Não mantenha o aplicativo principal aberto no horário exato de um agendamento: o ScheduleChecker aciona o envio automaticamente via DiasSender.exe.\r\n\r\n" +
                    "• Use a barra de busca no topo (Ir para função...) para localizar e abrir rapidamente qualquer uma das 20 ferramentas.",
                ForeColor = WasPalette.TextSecondary,
                BackColor = Color.Transparent,
                UseMnemonic = false,
                Location = new Point(22, 60),
                Size = new Size(420, 220)
            };
            WasPalette.LockFont(body2, WasPalette.FontUI(9.0f, FontStyle.Regular));

            Label comLbl = new Label {
                Text = "Suporte & Contato",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(comLbl, WasPalette.FontUI(9.4f, FontStyle.Bold));

            Color contactFill = WasPalette.BgCardInner;
            Color contactBorder = WasPalette.BorderCard;
            RoundedCardPanel contactBox = new RoundedCardPanel {
                CornerRadius = 12,
                FillColor = contactFill,
                BackColor = contactFill,
                BorderColor = contactBorder,
                ParentCanvasColor = WasPalette.BgCard
            };

            QrCodePanel qrBox = new QrCodePanel {
                Modules = SupportQrModules,
                CornerRadius = 8,
                OuterBackColor = contactFill
            };
            qrBox.Click += delegate { OpenUrl(SupportUrl); };
            tips.SetToolTip(qrBox, "Escaneie ou clique para iniciar atendimento (wa.link/kaaa1v)");

            ContactLinkRow rowPhone = new ContactLinkRow {
                Icon = WasIconKind.Phone,
                Text = supportPhone,
                OuterBackColor = contactFill
            };
            rowPhone.Click += delegate { OpenUrl(supportPhoneUrl); };
            tips.SetToolTip(rowPhone, "Abrir atendimento no número " + supportPhone);

            ContactLinkRow rowMail = new ContactLinkRow {
                Icon = WasIconKind.Mail,
                Text = supportEmail,
                OuterBackColor = contactFill
            };
            rowMail.Click += delegate { OpenUrl("mailto:" + supportEmail); };
            tips.SetToolTip(rowMail, "Enviar e-mail para " + supportEmail);

            OlivePillButton btnSupport = new OlivePillButton {
                Text = "Falar com o suporte",
                Icon = WasIconKind.Chat,
                Variant = PillVariant.SoftOlive,
                CornerRadius = 8,
                OuterBackColor = contactFill,
                Height = 34
            };
            btnSupport.SetUiFont(8.5f, FontStyle.Bold);
            btnSupport.Click += delegate { OpenUrl(SupportUrl); };
            tips.SetToolTip(btnSupport, "Abrir conversa com o suporte");

            contactBox.Controls.AddRange(new Control[] { qrBox, rowPhone, rowMail, btnSupport });
            c2.Controls.AddRange(new Control[] { t2, body2, comLbl, contactBox });

            root.Controls.Add(c1);
            root.Controls.Add(c2);
            Action doLayout = delegate {
                int gap = 16;
                int cw = Math.Max(320, (root.ClientSize.Width - gap) / 2);
                int cw2 = Math.Max(300, root.ClientSize.Width - cw - gap);
                int b1w = Math.Max(200, cw - 44);
                int b2w = Math.Max(200, cw2 - 44);
                TextFormatFlags tf = TextFormatFlags.WordBreak | TextFormatFlags.TextBoxControl | TextFormatFlags.NoPrefix;
                int b1h = TextRenderer.MeasureText(body1.Text, body1.Font, new Size(b1w, 1200), tf).Height + 8;
                int b2h = TextRenderer.MeasureText(body2.Text, body2.Font, new Size(b2w, 1200), tf).Height + 8;

                body1.Bounds = new Rectangle(22, 92, b1w, b1h);
                int btnY1 = body1.Bottom + 14;
                int btnGap = 10;
                int maxBtnW = Math.Max(140, (b1w - btnGap) / 2);
                int bwLeft = Math.Min(180, maxBtnW);
                int bwRight = Math.Min(180, maxBtnW);
                int bwAcc = Math.Min(164, maxBtnW);
                bData.Bounds = new Rectangle(22, btnY1, bwLeft, 36);
                bAcc.Bounds = new Rectangle(22 + bwLeft + btnGap, btnY1, bwAcc, 36);
                bCfg.Bounds = new Rectangle(22, btnY1 + 46, bwLeft, 36);
                bBrw.Bounds = new Rectangle(22 + bwLeft + btnGap, btnY1 + 46, bwRight, 36);

                body2.Bounds = new Rectangle(22, 60, b2w, b2h);
                int comY = body2.Bottom + 12;
                comLbl.Location = new Point(22, comY);
                int boxW = b2w;
                int qrSize = (boxW >= 400) ? 132 : 108;
                int qrPad = (boxW >= 400) ? 18 : 14;
                int boxH = qrSize + qrPad * 2;
                int boxY = comLbl.Bottom + 10;

                int minCh = Math.Max(bCfg.Bottom + 24, boxY + boxH + 24);
                int availH = Math.Max(420, root.ClientSize.Height - 8);
                int ch = Math.Max(minCh, Math.Min(availH, 520));

                c1.Bounds = new Rectangle(0, 0, cw, ch);
                c2.Bounds = new Rectangle(cw + gap, 0, cw2, ch);
                contactBox.Bounds = new Rectangle(22, boxY, boxW, boxH);

                qrBox.Bounds = new Rectangle(qrPad, (boxH - qrSize) / 2, qrSize, qrSize);
                int colGap = (boxW >= 400) ? 22 : 14;
                int rx = qrBox.Right + colGap;
                int rw = Math.Max(120, boxW - rx - qrPad);
                int stackH = 24 + 8 + 24 + 14 + 34;
                int sy = (boxH - stackH) / 2;
                rowPhone.Bounds = new Rectangle(rx, sy, rw, 24);
                rowMail.Bounds = new Rectangle(rx, sy + 32, rw, 24);
                Size sbSz = TextRenderer.MeasureText(btnSupport.Text, btnSupport.Font, new Size(300, 34), TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
                int sbW = Math.Min(rw, Math.Max(156, sbSz.Width + 46));
                btnSupport.Bounds = new Rectangle(rx, sy + 70, sbW, 34);
            };
            root.Resize += delegate { doLayout(); };
            root.VisibleChanged += delegate { if (root.Visible) doLayout(); };
            return root;
        }

        private static bool IsGroupSearchUrl(Uri uri) {
            if (uri == null || !uri.IsAbsoluteUri || uri.Scheme != Uri.UriSchemeHttps || !uri.IsDefaultPort ||
                !string.Equals(uri.Host, "www.google.com", StringComparison.OrdinalIgnoreCase) ||
                !string.Equals(uri.AbsolutePath, "/search", StringComparison.OrdinalIgnoreCase)) return false;
            try {
                string query = Uri.UnescapeDataString(uri.Query.Replace("+", " "));
                bool hasQuery = query.IndexOf("?q=", StringComparison.OrdinalIgnoreCase) >= 0 ||
                    query.IndexOf("&q=", StringComparison.OrdinalIgnoreCase) >= 0;
                return hasQuery && query.IndexOf("site:", StringComparison.OrdinalIgnoreCase) >= 0 &&
                    query.IndexOf("chat.whatsapp.com", StringComparison.OrdinalIgnoreCase) >= 0;
            } catch { return false; }
        }

        internal static bool OpenGroupSearchInAppBrowser(Form owner, string url) {
            Uri uri;
            if (!Uri.TryCreate(url, UriKind.Absolute, out uri) || !IsGroupSearchUrl(uri)) {
                SetGroupSearchStatus(owner, "A pesquisa não corresponde a uma busca pública permitida; nenhum navegador foi aberto.", "error");
                return false;
            }

            Form browser = FindAppBrowserForm(true);
            if (browser != null) {
                if (TryNavigateInAppBrowser(browser, uri.AbsoluteUri)) {
                    CancelPendingGroupSearchNavigation(owner);
                    FocusAppBrowser(browser);
                    SetGroupSearchStatus(owner, "Pesquisa aberta no Chromium integrado do aplicativo.", "success");
                    return true;
                }
                if (QueueGroupSearchNavigation(owner, uri.AbsoluteUri)) {
                    SetGroupSearchStatus(owner, "Preparando a pesquisa no Chromium integrado do app…", "info");
                    return true;
                }
                SetGroupSearchStatus(owner, "O navegador Chromium do app não está disponível. Nenhum navegador externo foi aberto.", "error");
                return false;
            }

            // Aciona o navegador nativo do aplicativo, nunca o navegador padrão do Windows.
            if (FindAppBrowserForm(false) == null) {
                Control launcher = owner == null || owner.IsDisposed ? null : Field<Control>(owner, "materialButton35");
                if (launcher == null || !launcher.Enabled) {
                    SetGroupSearchStatus(owner, "Não foi possível localizar o navegador Chromium do app. Nenhum navegador externo foi aberto.", "error");
                    return false;
                }
                TriggerClick(launcher);
            }

            browser = FindAppBrowserForm(true);
            if (browser != null && TryNavigateInAppBrowser(browser, uri.AbsoluteUri)) {
                CancelPendingGroupSearchNavigation(owner);
                FocusAppBrowser(browser);
                SetGroupSearchStatus(owner, "Pesquisa aberta no Chromium integrado do aplicativo.", "success");
                return true;
            }
            Form appBrowser = FindAppBrowserForm(false);
            if (appBrowser != null && !ContainsChromiumBrowser(appBrowser)) {
                SetGroupSearchStatus(owner, "O navegador integrado disponível não usa Chromium; a busca foi bloqueada e não será aberta no Internet Explorer.", "error");
                return false;
            }
            if (QueueGroupSearchNavigation(owner, uri.AbsoluteUri)) {
                SetGroupSearchStatus(owner, "Abrindo a pesquisa no Chromium integrado do app…", "info");
                return true;
            }
            SetGroupSearchStatus(owner, "Não foi possível iniciar o navegador Chromium do app. Nenhum navegador externo foi aberto.", "error");
            return false;
        }

        private static Form FindAppBrowserForm(bool requireChromium) {
            Form first = null;
            try {
                FormCollection forms = Application.OpenForms;
                for (int i = 0; i < forms.Count; i++) {
                    Form form = null;
                    try { form = forms[i]; } catch { continue; }
                    if (form == null || form.IsDisposed || !DarkGreenTheme.IsBrowserWindow(form)) continue;
                    if (requireChromium && !ContainsChromiumBrowser(form)) continue;
                    if (form.Visible) return form;
                    if (first == null) first = form;
                }
            } catch { }
            return first;
        }

        private static bool ContainsChromiumBrowser(Control root) {
            if (root == null || root.IsDisposed) return false;
            if (IsChromiumBrowserControl(root)) return true;
            try {
                for (int i = 0; i < root.Controls.Count; i++) {
                    if (ContainsChromiumBrowser(root.Controls[i])) return true;
                }
            } catch { }
            return false;
        }

        private static bool IsChromiumBrowserControl(Control control) {
            return IsCefSharpBrowserControl(control) || IsWebView2BrowserControl(control);
        }

        private static bool IsCefSharpBrowserControl(Control control) {
            if (control == null) return false;
            for (Type type = control.GetType(); type != null; type = type.BaseType) {
                string name = type.FullName ?? "";
                if (name.StartsWith("CefSharp.", StringComparison.Ordinal) && name.IndexOf("ChromiumWebBrowser", StringComparison.OrdinalIgnoreCase) >= 0) return true;
            }
            return false;
        }

        private static bool IsWebView2BrowserControl(Control control) {
            if (control == null) return false;
            for (Type type = control.GetType(); type != null; type = type.BaseType) {
                if ((type.FullName ?? "").StartsWith("Microsoft.Web.WebView2.WinForms.WebView2", StringComparison.Ordinal)) return true;
            }
            return false;
        }

        private static bool TryNavigateInAppBrowser(Form browser, string url) {
            return browser != null && !browser.IsDisposed && DarkGreenTheme.IsBrowserWindow(browser) &&
                TryNavigateChromiumControl(browser, url);
        }

        private static bool TryNavigateChromiumControl(Control root, string url) {
            if (root == null || root.IsDisposed) return false;
            if (IsChromiumBrowserControl(root) && TryNavigateChromiumControlInstance(root, url)) return true;
            try {
                for (int i = 0; i < root.Controls.Count; i++) {
                    if (TryNavigateChromiumControl(root.Controls[i], url)) return true;
                }
            } catch { }
            return false;
        }

        private static bool TryNavigateChromiumControlInstance(Control browser, string url) {
            if (IsWebView2BrowserControl(browser)) {
                if (TrySetUrlProperty(browser, "Source", url)) return true;
                object core = GetInstanceProperty(browser, "CoreWebView2");
                if (core != null && TryInvokeUrlMethod(core, new string[] { "Navigate" }, url)) return true;
            }
            if (IsCefSharpBrowserControl(browser)) {
                if (TryInvokeUrlMethod(browser, new string[] { "LoadUrl", "Load", "Navigate", "NavigateTo" }, url)) return true;
                if (TrySetUrlProperty(browser, "Address", url) || TrySetUrlProperty(browser, "Url", url)) return true;
            }
            return false;
        }

        private static object GetInstanceProperty(object target, string name) {
            if (target == null) return null;
            for (Type type = target.GetType(); type != null; type = type.BaseType) {
                try {
                    PropertyInfo property = type.GetProperty(name, BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                    if (property != null && property.CanRead && property.GetIndexParameters().Length == 0) return property.GetValue(target, null);
                } catch { }
            }
            return null;
        }

        private static bool TrySetUrlProperty(object target, string name, string url) {
            if (target == null) return false;
            for (Type type = target.GetType(); type != null; type = type.BaseType) {
                try {
                    PropertyInfo property = type.GetProperty(name, BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                    if (property == null || !property.CanWrite || property.GetIndexParameters().Length != 0) continue;
                    object value;
                    if (property.PropertyType == typeof(Uri)) value = new Uri(url);
                    else if (property.PropertyType == typeof(string)) value = url;
                    else continue;
                    property.SetValue(target, value, null);
                    return true;
                } catch { }
            }
            return false;
        }

        private static bool TryInvokeUrlMethod(object target, string[] names, string url) {
            if (target == null) return false;
            for (int i = 0; i < names.Length; i++) {
                for (Type type = target.GetType(); type != null; type = type.BaseType) {
                    try {
                        MethodInfo method = type.GetMethod(names[i], BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic,
                            null, new Type[] { typeof(string) }, null);
                        if (method == null || method.IsStatic || method.IsGenericMethodDefinition) continue;
                        method.Invoke(target, new object[] { url });
                        return true;
                    } catch { }
                }
            }
            return false;
        }

        private static bool QueueGroupSearchNavigation(Form owner, string url) {
            if (owner == null || owner.IsDisposed) return false;
            PendingGroupSearchNavigation pending;
            try {
                if (PendingGroupSearches.TryGetValue(owner, out pending)) {
                    pending.Url = url;
                    pending.Attempts = 0;
                    return true;
                }
            } catch { }

            pending = new PendingGroupSearchNavigation { Url = url, Attempts = 0, Timer = new Timer { Interval = 250 } };
            try { PendingGroupSearches.Add(owner, pending); }
            catch { return false; }
            pending.Timer.Tick += delegate {
                if (owner.IsDisposed) {
                    FinishGroupSearchNavigation(owner, pending);
                    return;
                }
                pending.Attempts++;
                Form browser = FindAppBrowserForm(true);
                if (browser != null && TryNavigateInAppBrowser(browser, pending.Url)) {
                    FocusAppBrowser(browser);
                    SetGroupSearchStatus(owner, "Pesquisa aberta no Chromium integrado do aplicativo.", "success");
                    FinishGroupSearchNavigation(owner, pending);
                } else if (pending.Attempts >= 40) {
                    SetGroupSearchStatus(owner, "O Chromium integrado do app não ficou disponível. A busca foi bloqueada; nenhum Internet Explorer ou navegador externo foi aberto.", "error");
                    FinishGroupSearchNavigation(owner, pending);
                }
            };
            pending.Timer.Start();
            return true;
        }

        private static void CancelPendingGroupSearchNavigation(Form owner) {
            if (owner == null) return;
            PendingGroupSearchNavigation pending;
            try {
                if (PendingGroupSearches.TryGetValue(owner, out pending)) FinishGroupSearchNavigation(owner, pending);
            } catch { }
        }

        private static void FinishGroupSearchNavigation(Form owner, PendingGroupSearchNavigation pending) {
            try {
                if (pending.Timer != null) {
                    pending.Timer.Stop();
                    pending.Timer.Dispose();
                    pending.Timer = null;
                }
            } catch { }
            try { if (owner != null) PendingGroupSearches.Remove(owner); } catch { }
        }

        private static void FocusAppBrowser(Form browser) {
            if (browser == null || browser.IsDisposed) return;
            try {
                if (!browser.Visible) browser.Show();
                if (browser.WindowState == FormWindowState.Minimized) browser.WindowState = FormWindowState.Normal;
                browser.BringToFront();
                browser.Activate();
            } catch { }
        }

        private static void SetGroupSearchStatus(Form owner, string message, string kind) {
            if (owner == null || owner.IsDisposed) return;
            WebBrowser dashboard = Field<WebBrowser>(owner, "webBrowser11");
            if (dashboard == null || dashboard.IsDisposed) return;
            try {
                HtmlDocument document = dashboard.Document;
                if (document == null) return;
                HtmlElement status = document.GetElementById("wgt-search-status");
                if (status == null) return;
                status.InnerText = message;
                status.SetAttribute("className", "wgt-status" + (string.IsNullOrEmpty(kind) ? "" : " is-" + kind));
            } catch { }
        }

        internal static void OpenUrl(string url) {
            try {
                Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
            } catch { }
        }

        private static OlivePillButton MakeSmallPill(string text, WasIconKind icon, PillVariant variant, Color outer) {
            OlivePillButton b = new OlivePillButton();
            b.Text = text;
            b.Icon = icon;
            b.Variant = variant;
            b.OuterBackColor = outer;
            b.SetUiFont(8.0f, variant == PillVariant.SoftOlive ? FontStyle.Bold : FontStyle.Regular);
            b.Height = 28;
            Size sz = TextRenderer.MeasureText(text, b.Font, new Size(320, 28), TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
            b.Width = sz.Width + 24 + (icon != WasIconKind.None ? 18 : 0);
            return b;
        }

        private static OlivePillButton MakeFormatPill(string text, FontStyle style, string tip, ToolTip tips) {
            OlivePillButton b = new OlivePillButton();
            b.Text = text;
            b.Variant = PillVariant.FlatTool;
            b.OuterBackColor = WasPalette.BgCardInner;
            b.CornerRadius = 5;
            b.Font = WasPalette.FontUI(8.8f, style);
            b.Size = new Size(27, 26);
            if (tips != null) tips.SetToolTip(b, tip);
            return b;
        }

        private static OlivePillButton MakeFlatToolPill(string text, WasIconKind rightIcon) {
            OlivePillButton b = new OlivePillButton();
            b.Text = text;
            b.Variant = PillVariant.FlatTool;
            b.OuterBackColor = WasPalette.BgCardInner;
            b.RightIcon = rightIcon;
            b.CornerRadius = 5;
            b.SetUiFont(8.0f, FontStyle.Regular);
            b.Height = 26;
            Size sz = TextRenderer.MeasureText(text, b.Font, new Size(220, 26), TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
            b.Width = sz.Width + 16 + (rightIcon != WasIconKind.None ? 14 : 0);
            return b;
        }

        private static OlivePillButton MakeActionPill(string text, WasIconKind icon, PillVariant variant, int width) {
            OlivePillButton b = new OlivePillButton();
            b.Text = text;
            b.Icon = icon;
            b.Variant = variant;
            b.CornerRadius = 8;
            b.OuterBackColor = WasPalette.BgCard;
            b.Font = WasPalette.FontUI(8.5f, FontStyle.Bold);
            b.Size = new Size(width, 36);
            return b;
        }

        private static void SyncMsgTabPills(SenderTabState ts) {
            if (ts == null) return;
            int idx = (ts.MsgTabControl != null) ? ts.MsgTabControl.SelectedIndex : 0;
            if (idx < 0 || idx >= 5) idx = 0;
            for (int i = 0; i < 5; i++) {
                if (ts.MsgTabs[i] != null) ts.MsgTabs[i].IsActive = (i == idx);
                if (ts.AttachGroups[i] != null) {
                    bool show = (i == idx);
                    if (ts.AttachGroups[i].Visible != show) ts.AttachGroups[i].Visible = show;
                }
            }
            UpdateTabDots(ts);
            if (ts.MsgCard != null) ts.MsgCard.Invalidate();
        }

        private static void UpdateTabDots(SenderTabState ts) {
            if (ts == null) return;
            for (int i = 0; i < 5; i++) {
                if (ts.MsgTabs[i] == null) continue;
                bool hasText = ts.MsgBoxes[i] != null && !string.IsNullOrWhiteSpace(ts.MsgBoxes[i].Text);
                bool hasAtt = false;
                if (ts.AttachGrids[i] != null) {
                    foreach (DataGridViewRow r in ts.AttachGrids[i].Rows) {
                        if (!r.IsNewRow) { hasAtt = true; break; }
                    }
                }
                ts.MsgTabs[i].HasDot = hasText || hasAtt;
            }
        }

        private static void UpdateCounts(SenderTabState ts) {
            if (ts == null || ts.CountBadge == null || ts.Grid == null) return;
            try {
                int n = 0;
                foreach (DataGridViewRow row in ts.Grid.Rows) {
                    if (!row.IsNewRow) n++;
                }
                string label = ts.IsGroup ? "Grupos: " : "Contatos: ";
                string txt = label + n;
                if (ts.CountBadge.Text != txt) {
                    ts.CountBadge.Text = txt;
                }
            } catch { }
        }

        private static string GetUiPrefsPath() {
            string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER");
            return Path.Combine(dir, "ui-prefs.json");
        }

        private static void LoadUiPrefs(ShellState st) {
            if (st == null) return;
            st.UseCustomRefDate = false;
            st.CustomRefDate = DateTime.Now.Date;
            try {
                string path = GetUiPrefsPath();
                if (!File.Exists(path)) return;
                string raw = File.ReadAllText(path, Encoding.UTF8);
                Match mUse = Regex.Match(raw, "\"useCustomDate\"\\s*:\\s*(true|false)", RegexOptions.IgnoreCase);
                Match mDate = Regex.Match(raw, "\"referenceDate\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"");
                if (mUse.Success && string.Equals(mUse.Groups[1].Value, "true", StringComparison.OrdinalIgnoreCase) && mDate.Success) {
                    DateTime parsed;
                    if (DateTime.TryParseExact(mDate.Groups[1].Value, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out parsed)) {
                        st.UseCustomRefDate = true;
                        st.CustomRefDate = parsed.Date;
                    }
                }
            } catch { }
        }

        private static void SaveUiPrefs(bool useCustom, DateTime refDate) {
            try {
                string path = GetUiPrefsPath();
                string dir = Path.GetDirectoryName(path);
                if (!string.IsNullOrEmpty(dir) && !Directory.Exists(dir)) Directory.CreateDirectory(dir);
                string json = "{\n  \"useCustomDate\": " + (useCustom ? "true" : "false") +
                    ",\n  \"referenceDate\": \"" + refDate.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) + "\"\n}\n";
                File.WriteAllText(path, json, new UTF8Encoding(false));
            } catch { }
        }

        private static DateTime GetDisplayDate(ShellState st) {
            if (st != null && st.UseCustomRefDate) return st.CustomRefDate.Date;
            return DateTime.Now.Date;
        }

        private static Type FindLicenseGateType() {
            try {
                Assembly[] asms = AppDomain.CurrentDomain.GetAssemblies();
                for (int i = 0; i < asms.Length; i++) {
                    Type g = asms[i].GetType("WasLicensing.LicenseGate", false);
                    if (g != null) return g;
                }
                string dll = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "WasLicensing.dll");
                if (File.Exists(dll)) {
                    return Assembly.LoadFrom(dll).GetType("WasLicensing.LicenseGate", false);
                }
            } catch { }
            return null;
        }

        private static void RefreshLicenseCache(ShellState st, bool force) {
            if (st == null) return;
            DateTime nowUtc = DateTime.UtcNow;
            if (!force && st.LastLicCheckUtc != DateTime.MinValue && (nowUtc - st.LastLicCheckUtc).TotalSeconds < 10.0) {
                return;
            }
            st.LastLicCheckUtc = nowUtc;
            st.CachedHasStart = false;
            st.CachedStartUtc = DateTime.MinValue;
            st.CachedExpiresUtc = DateTime.MinValue;
            st.CachedLicenseOnline = false;
            st.CachedPlanCode = "L30";
            st.CachedLicenseStatus = "inactive";
            try {
                Type gate = FindLicenseGateType();
                if (gate == null) return;
                // Leitura apenas via Load() (não altera license.dat)
                MethodInfo mLoad = gate.GetMethod("Load", BindingFlags.Static | BindingFlags.NonPublic);
                if (mLoad != null) {
                    object stateObj = mLoad.Invoke(null, null);
                    if (stateObj != null) {
                        Type stateType = stateObj.GetType();
                        FieldInfo fStart = stateType.GetField("StartUtc", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                        FieldInfo fHash = stateType.GetField("Hash", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                        FieldInfo fExpires = stateType.GetField("ExpiresUtc", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                        FieldInfo fPlan = stateType.GetField("PlanCode", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                        FieldInfo fStatus = stateType.GetField("Status", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                        FieldInfo fOnline = stateType.GetField("Online", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic);
                        string hash = fHash != null ? (fHash.GetValue(stateObj) as string) : null;
                        if (fPlan != null) st.CachedPlanCode = fPlan.GetValue(stateObj) as string ?? "L30";
                        if (fStatus != null) st.CachedLicenseStatus = fStatus.GetValue(stateObj) as string ?? "inactive";
                        if (fOnline != null) st.CachedLicenseOnline = (bool)fOnline.GetValue(stateObj);
                        if (fStart != null) {
                            DateTime su = (DateTime)fStart.GetValue(stateObj);
                            if (!string.IsNullOrEmpty(hash) && su.Year >= 2020) {
                                st.CachedHasStart = true;
                                st.CachedStartUtc = DateTime.SpecifyKind(su, DateTimeKind.Utc);
                            }
                        }
                        if (fExpires != null) {
                            DateTime eu = (DateTime)fExpires.GetValue(stateObj);
                            if (!string.IsNullOrEmpty(hash) && eu.Year >= 2020) st.CachedExpiresUtc = DateTime.SpecifyKind(eu, DateTimeKind.Utc);
                        }
                        if (!st.CachedLicenseOnline && st.CachedHasStart) st.CachedExpiresUtc = st.CachedStartUtc.AddDays(30);
                    }
                }
                MethodInfo mAct = gate.GetMethod("IsActive", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
                if (mAct != null) {
                    st.CachedLicActive = (bool)mAct.Invoke(null, null);
                }
            } catch { }
        }

        private static string LicensePlanLabel(string planCode) {
            switch (planCode ?? "") {
                case "T7": return "7 dias";
                case "M1": return "1 mês";
                case "M3": return "3 meses";
                case "M6": return "6 meses";
                case "M12": return "12 meses";
                case "L30": return "30 dias";
                default: return "Licença";
            }
        }

        private static string FormatRemainingDays(DateTime expiresLocal, DateTime refDate) {
            int diff = (int)Math.Floor((expiresLocal.Date - refDate.Date).TotalDays);
            if (diff > 1) return diff + " dias restantes";
            if (diff == 1) return "1 dia restante";
            if (diff == 0) return "Vence hoje (último dia)";
            int past = -diff;
            return past == 1 ? "Vencida há 1 dia (na ref.)" : ("Vencida há " + past + " dias (na ref.)");
        }

        private static void UpdateLicenseChip(ShellState st) {
            UpdateLicenseChip(st, false);
        }

        private static void UpdateLicenseChip(ShellState st, bool force) {
            if (st == null) return;
            RefreshLicenseCache(st, force);
            bool active = st.CachedLicActive;
            DateTime dispDate = GetDisplayDate(st);
            string dispStr = dispDate.ToString("dd/MM/yyyy");
            string planLabel = LicensePlanLabel(st.CachedPlanCode);
            string shortTag = active ? planLabel + " ativado" : "Licença pendente";
            string statusLine = active ? planLabel + " ativado • " + (st.CachedLicenseOnline ? "Online" : "Local") : "Licença pendente";

            StringBuilder tip = new StringBuilder();
            tip.Append(active ? "Status: " + planLabel + " ativado" : "Status: Licença pendente");
            if (st.CachedHasStart) {
                DateTime startLoc = st.CachedStartUtc.ToLocalTime();
                DateTime expUtc = st.CachedExpiresUtc == DateTime.MinValue ? st.CachedStartUtc.AddDays(30) : st.CachedExpiresUtc;
                DateTime expLoc = expUtc.ToLocalTime();
                tip.Append("\nAtivação: ").Append(startLoc.ToString("dd/MM/yyyy HH:mm"));
                tip.Append(" • Validade até: ").Append(expLoc.ToString("dd/MM/yyyy HH:mm"));
                tip.Append("\n").Append(FormatRemainingDays(expLoc, dispDate));
            }
            tip.Append("\nData exibida: ").Append(dispStr).Append(st.UseCustomRefDate ? " (manual)" : " (atual)");
            tip.Append("\nClique para abrir Licença & Data");
            string tipText = tip.ToString();

            if (st.BtnLicenseTag != null) {
                Size lsz = TextRenderer.MeasureText(shortTag, st.BtnLicenseTag.Font, new Size(220, 28), TextFormatFlags.NoPadding | TextFormatFlags.SingleLine);
                int wantW = Math.Max(108, lsz.Width + 20);
                if (st.BtnLicenseTag.Text != shortTag || st.BtnLicenseTag.Width != wantW) {
                    st.BtnLicenseTag.Text = shortTag;
                    st.BtnLicenseTag.Width = wantW;
                    LayoutAll(st);
                }
                st.Tips.SetToolTip(st.BtnLicenseTag, tipText);
            }
            if (st.SupportLicenseBadge != null) {
                if (st.SupportLicenseBadge.Text != statusLine) {
                    st.SupportLicenseBadge.Text = statusLine;
                    Size sz = TextRenderer.MeasureText(statusLine, st.SupportLicenseBadge.Font, new Size(240, 26), TextFormatFlags.NoPadding);
                    st.SupportLicenseBadge.Width = Math.Max(136, sz.Width + 26);
                    st.SupportLicenseBadge.Invalidate();
                }
                st.Tips.SetToolTip(st.SupportLicenseBadge, tipText);
            }
            if (st.VersionLabel != null) {
                string vtxt = "Edição Desktop • " + dispStr;
                if (st.VersionLabel.Text != vtxt) st.VersionLabel.Text = vtxt;
            }
        }

        private static bool TryParseUserDate(string text, out DateTime result) {
            result = DateTime.Now.Date;
            string s = (text ?? "").Trim();
            string[] fmts = new string[] { "dd/MM/yyyy", "d/M/yyyy", "yyyy-MM-dd", "dd-MM-yyyy" };
            for (int i = 0; i < fmts.Length; i++) {
                if (DateTime.TryParseExact(s, fmts[i], CultureInfo.InvariantCulture, DateTimeStyles.None, out result)) {
                    if (result.Year >= 2000 && result.Year <= 2099) {
                        result = result.Date;
                        return true;
                    }
                }
            }
            return false;
        }

        private static void ShowLicenseModal(ShellState st) {
            if (st == null || st.Form == null || st.Form.IsDisposed) return;
            UpdateLicenseChip(st, true);

            using (Form dlg = new Form()) {
                dlg.Tag = "was-custom-dialog";
                dlg.Text = "Licença & Data — WAS A SENDER";
                dlg.FormBorderStyle = FormBorderStyle.None;
                dlg.StartPosition = FormStartPosition.CenterParent;
                dlg.ClientSize = new Size(512, 434);
                dlg.BackColor = WasPalette.BgCanvas;
                dlg.ShowInTaskbar = false;
                dlg.KeyPreview = true;
                WasPalette.EnableDoubleBuffer(dlg);

                Rectangle outerCard = new Rectangle(12, 12, dlg.ClientSize.Width - 24, dlg.ClientSize.Height - 24);
                dlg.Paint += delegate(object s, PaintEventArgs e) {
                    Graphics g = e.Graphics;
                    g.Clear(WasPalette.BgCanvas);
                    g.SmoothingMode = SmoothingMode.None;
                    g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
                    using (Pen fp = new Pen(WasPalette.BorderStrong, 1f)) g.DrawRectangle(fp, 0, 0, dlg.Width - 1, dlg.Height - 1);
                    g.SmoothingMode = SmoothingMode.AntiAlias;
                    using (GraphicsPath cp = WasPalette.RoundedRect(outerCard, 12)) {
                        using (SolidBrush cb = new SolidBrush(WasPalette.BgCard)) g.FillPath(cb, cp);
                        using (Pen bp = new Pen(WasPalette.BorderCard, 1f)) g.DrawPath(bp, cp);
                    }
                    // Badge de avião de papel (mesma identidade da tela de ativação)
                    Rectangle badge = new Rectangle(30, 28, 36, 36);
                    using (GraphicsPath bp2 = WasPalette.RoundedRect(badge, 9)) {
                        WasPalette.FillPrimaryGradient(g, bp2, badge, false, false);
                        using (Pen bpen = new Pen(WasPalette.AccentBorder, 1f)) g.DrawPath(bpen, bp2);
                    }
                    WasIcons.Draw(g, WasIconKind.Send, new RectangleF(39, 37, 18, 18), WasPalette.OnAccent, 1.8f);
                    using (Font ft = WasPalette.FontUI(11.5f, FontStyle.Bold))
                    using (Font fs = WasPalette.FontUI(8.0f, FontStyle.Regular)) {
                        TextRenderer.DrawText(g, "Licença & Data", ft, new Rectangle(76, 28, 320, 20), WasPalette.TextPrimary,
                            TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix | TextFormatFlags.NoPadding);
                        TextRenderer.DrawText(g, "WAS A SENDER • Status da sessão e data de referência", fs, new Rectangle(76, 48, 340, 16), WasPalette.TextMuted,
                            TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix | TextFormatFlags.NoPadding);
                    }
                    using (Pen sep = new Pen(WasPalette.GrayDark, 1f)) g.DrawLine(sep, 30, 76, dlg.ClientSize.Width - 30, 76);
                };
                dlg.MouseDown += delegate(object s, MouseEventArgs e) {
                    if (e.Button == MouseButtons.Left && e.Y <= 76) StartDrag(dlg);
                };

                CircleIconButton btnX = new CircleIconButton {
                    Icon = WasIconKind.Close,
                    IsCloseButton = true,
                    DrawBorder = false,
                    UseRoundedRect = true,
                    CornerRadius = 6,
                    OuterColor = WasPalette.BgCard,
                    Size = new Size(30, 28),
                    Location = new Point(dlg.ClientSize.Width - 54, 30)
                };
                btnX.Click += delegate { dlg.Close(); };
                dlg.Controls.Add(btnX);

                // === CARD 1: STATUS REAL DA LICENÇA ===
                RoundedCardPanel licCard = new RoundedCardPanel {
                    CornerRadius = 10,
                    FillColor = WasPalette.BgCardInner,
                    BackColor = WasPalette.BgCardInner,
                    BorderColor = WasPalette.GrayDark,
                    ParentCanvasColor = WasPalette.BgCard,
                    Bounds = new Rectangle(30, 90, dlg.ClientSize.Width - 60, 146)
                };
                Label lHead = new Label {
                    Text = "Status da licença",
                    ForeColor = WasPalette.TextPrimary,
                    BackColor = WasPalette.BgCardInner,
                    AutoSize = true,
                    UseMnemonic = false,
                    Location = new Point(14, 13)
                };
                WasPalette.LockFont(lHead, WasPalette.FontUI(9.2f, FontStyle.Bold));

                OlivePillButton lPill = new OlivePillButton {
                    Variant = PillVariant.BadgeOlive,
                    CornerRadius = 999,
                    OuterBackColor = WasPalette.BgCardInner,
                    Text = LicensePlanLabel(st.CachedPlanCode) + " ativado",
                    Size = new Size(124, 24),
                    Location = new Point(licCard.Width - 138, 10),
                    Cursor = Cursors.Default
                };
                lPill.SetUiFont(7.8f, FontStyle.Bold);

                Label lInfo = new Label {
                    ForeColor = WasPalette.TextSoft,
                    BackColor = WasPalette.BgCardInner,
                    UseMnemonic = false,
                    AutoSize = false,
                    Bounds = new Rectangle(14, 42, licCard.Width - 28, 56)
                };
                WasPalette.LockFont(lInfo, WasPalette.FontUI(8.4f, FontStyle.Regular));

                OlivePillButton btnActivate = new OlivePillButton {
                    Variant = PillVariant.SoftOlive,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCardInner,
                    Icon = WasIconKind.Key,
                    Text = "Ativar / Renovar chave",
                    Bounds = new Rectangle(14, 104, 184, 30)
                };
                btnActivate.SetUiFont(8.1f, FontStyle.Bold);

                OlivePillButton btnRefresh = new OlivePillButton {
                    Variant = PillVariant.GhostGray,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCardInner,
                    Text = "Atualizar status",
                    Bounds = new Rectangle(206, 104, 120, 30)
                };
                btnRefresh.SetUiFont(8.1f, FontStyle.Bold);

                licCard.Controls.AddRange(new Control[] { lHead, lPill, lInfo, btnActivate, btnRefresh });
                dlg.Controls.Add(licCard);

                // === CARD 2: CONTROLE DE DATA DE REFERÊNCIA ===
                RoundedCardPanel dateCard = new RoundedCardPanel {
                    CornerRadius = 10,
                    FillColor = WasPalette.BgCardInner,
                    BackColor = WasPalette.BgCardInner,
                    BorderColor = WasPalette.GrayDark,
                    ParentCanvasColor = WasPalette.BgCard,
                    Bounds = new Rectangle(30, 248, dlg.ClientSize.Width - 60, 122)
                };
                Label dHead = new Label {
                    Text = "Atualizar data exibida",
                    ForeColor = WasPalette.TextPrimary,
                    BackColor = WasPalette.BgCardInner,
                    AutoSize = true,
                    UseMnemonic = false,
                    Location = new Point(14, 12)
                };
                WasPalette.LockFont(dHead, WasPalette.FontUI(9.2f, FontStyle.Bold));

                Label dMode = new Label {
                    ForeColor = WasPalette.TextMuted,
                    BackColor = WasPalette.BgCardInner,
                    AutoSize = false,
                    TextAlign = ContentAlignment.MiddleRight,
                    UseMnemonic = false,
                    Bounds = new Rectangle(dateCard.Width - 170, 12, 156, 18)
                };
                WasPalette.LockFont(dMode, WasPalette.FontUI(7.6f, FontStyle.Regular));

                Panel inputWrap = new Panel {
                    BackColor = WasPalette.BgInput,
                    Bounds = new Rectangle(14, 39, 130, 32)
                };
                inputWrap.Paint += delegate(object s, PaintEventArgs e) {
                    using (Pen p = new Pen(WasPalette.BorderStrong, 1f)) {
                        e.Graphics.DrawRectangle(p, 0, 0, inputWrap.Width - 1, inputWrap.Height - 1);
                    }
                };
                TextBox txtDate = new TextBox {
                    BorderStyle = BorderStyle.None,
                    BackColor = WasPalette.BgInput,
                    ForeColor = WasPalette.TextPrimary,
                    TextAlign = HorizontalAlignment.Center,
                    MaxLength = 10,
                    Text = GetDisplayDate(st).ToString("dd/MM/yyyy"),
                    Bounds = new Rectangle(6, 7, 118, 18)
                };
                try { txtDate.Font = new Font("Consolas", 9.6f, FontStyle.Regular); }
                catch { txtDate.Font = WasPalette.FontUI(9.2f, FontStyle.Regular); }
                inputWrap.Controls.Add(txtDate);

                CircleIconButton btnCal = new CircleIconButton {
                    Icon = WasIconKind.Calendar,
                    DrawBorder = true,
                    UseRoundedRect = true,
                    CornerRadius = 7,
                    OuterColor = WasPalette.BgCardInner,
                    Bounds = new Rectangle(150, 39, 32, 32)
                };
                st.Tips.SetToolTip(btnCal, "Escolher data no calendário");

                OlivePillButton btnApplyDate = new OlivePillButton {
                    Variant = PillVariant.PrimaryOlive,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCardInner,
                    Text = "Aplicar data",
                    Bounds = new Rectangle(190, 39, 118, 32)
                };
                btnApplyDate.SetUiFont(8.1f, FontStyle.Bold);

                OlivePillButton btnToday = new OlivePillButton {
                    Variant = PillVariant.GhostGray,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCardInner,
                    Text = "Usar data atual",
                    Bounds = new Rectangle(316, 39, 122, 32)
                };
                btnToday.SetUiFont(8.0f, FontStyle.Bold);

                Label dFeedback = new Label {
                    Text = "Salva localmente em ui-prefs.json. Altera apenas a exibição/referência visual (não modifica o relógio do Windows nem a proteção WasLicensing.dll).",
                    ForeColor = WasPalette.TextMuted,
                    BackColor = WasPalette.BgCardInner,
                    UseMnemonic = false,
                    AutoSize = false,
                    Bounds = new Rectangle(14, 79, dateCard.Width - 28, 34)
                };
                WasPalette.LockFont(dFeedback, WasPalette.FontUI(7.5f, FontStyle.Regular));

                dateCard.Controls.AddRange(new Control[] { dHead, dMode, inputWrap, btnCal, btnApplyDate, btnToday, dFeedback });
                dlg.Controls.Add(dateCard);

                // === RODAPÉ DO MODAL ===
                OlivePillButton btnGoSupport = new OlivePillButton {
                    Variant = PillVariant.GhostGray,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCard,
                    Icon = WasIconKind.Chat,
                    Text = "Ir para Suporte",
                    Bounds = new Rectangle(30, 380, 138, 32)
                };
                btnGoSupport.SetUiFont(8.1f, FontStyle.Bold);
                btnGoSupport.Click += delegate {
                    dlg.Close();
                    SwitchView(st, 3);
                };

                OlivePillButton btnClose = new OlivePillButton {
                    Variant = PillVariant.SoftOlive,
                    CornerRadius = 7,
                    OuterBackColor = WasPalette.BgCard,
                    Text = "Fechar",
                    Bounds = new Rectangle(dlg.ClientSize.Width - 126, 380, 96, 32)
                };
                btnClose.SetUiFont(8.2f, FontStyle.Bold);
                btnClose.Click += delegate { dlg.Close(); };
                dlg.Controls.AddRange(new Control[] { btnGoSupport, btnClose });

                MethodInvoker syncModal = delegate {
                    bool act = st.CachedLicActive;
                    DateTime refD = GetDisplayDate(st);
                    string planLabel = LicensePlanLabel(st.CachedPlanCode);
                    DateTime expiresUtc = st.CachedExpiresUtc == DateTime.MinValue && st.CachedHasStart
                        ? st.CachedStartUtc.AddDays(30) : st.CachedExpiresUtc;
                    lPill.Text = act ? planLabel + " ativado" : "Licença pendente";
                    Size psz = TextRenderer.MeasureText(lPill.Text, lPill.Font, new Size(200, 24), TextFormatFlags.NoPadding);
                    lPill.Width = Math.Max(110, psz.Width + 24);
                    lPill.Left = licCard.Width - lPill.Width - 14;
                    lPill.Invalidate();

                    string line1 = "Ativação: " + (st.CachedHasStart ? st.CachedStartUtc.ToLocalTime().ToString("dd/MM/yyyy HH:mm") : "Não registrada");
                    string line2 = "Validade (" + planLabel + "): " + (st.CachedHasStart && expiresUtc != DateTime.MinValue ? expiresUtc.ToLocalTime().ToString("dd/MM/yyyy HH:mm") : "aguardando ativação");
                    string line3 = "Cálculo (ref. " + refD.ToString("dd/MM/yyyy") + "): " +
                        (st.CachedHasStart && expiresUtc != DateTime.MinValue ? FormatRemainingDays(expiresUtc.ToLocalTime(), refD) : "Aguardando ativação por chave");
                    lInfo.Text = line1 + "\r\n" + line2 + "\r\n" + line3;
                    dMode.Text = st.UseCustomRefDate ? "Modo: data manual" : "Modo: data atual";
                    if (!st.UseCustomRefDate && !txtDate.Focused) txtDate.Text = refD.ToString("dd/MM/yyyy");
                };

                btnRefresh.Click += delegate {
                    bool onlineCheck = false;
                    try {
                        Type gate = FindLicenseGateType();
                        MethodInfo refresh = gate != null ? gate.GetMethod("RefreshOnlineStatus", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic) : null;
                        if (refresh != null) onlineCheck = (bool)refresh.Invoke(null, null);
                    } catch { }
                    UpdateLicenseChip(st, true);
                    syncModal();
                    dFeedback.ForeColor = onlineCheck || !st.CachedLicenseOnline ? WasPalette.TextSoft : WasPalette.CloseHoverIcon;
                    dFeedback.Text = st.CachedLicenseOnline
                        ? (onlineCheck ? "Status confirmado agora pelo servidor online." : "Validação online falhou; verifique a conexão e tente novamente.")
                        : "Status da licença local atualizado.";
                };
                btnActivate.Click += delegate {
                    UpdateLicenseChip(st, true);
                    if (st.CachedLicActive && st.CachedHasStart) {
                        DateTime activeExpiry = st.CachedExpiresUtc == DateTime.MinValue ? st.CachedStartUtc.AddDays(30) : st.CachedExpiresUtc;
                        string exp = activeExpiry.ToLocalTime().ToString("dd/MM/yyyy HH:mm");
                        MessageBox.Show(dlg,
                            "Sua licença de " + LicensePlanLabel(st.CachedPlanCode) + " já está ativa (válida até " + exp + ").\r\nQuando vencer, a janela de ativação solicitará uma nova chave do Keygen.",
                            "WAS A SENDER — Licença", MessageBoxButtons.OK, MessageBoxIcon.Information);
                        return;
                    }
                    try {
                        Type gate = FindLicenseGateType();
                        if (gate != null) {
                            MethodInfo mEns = gate.GetMethod("EnsureActivated", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
                            if (mEns != null) mEns.Invoke(null, null);
                        }
                    } catch { }
                    UpdateLicenseChip(st, true);
                    syncModal();
                };
                btnCal.Click += delegate {
                    MonthCalendar mc = new MonthCalendar();
                    mc.MaxSelectionCount = 1;
                    DateTime cur;
                    mc.SetDate(TryParseUserDate(txtDate.Text, out cur) ? cur : GetDisplayDate(st));
                    ToolStripControlHost host = new ToolStripControlHost(mc);
                    host.Margin = Padding.Empty;
                    host.Padding = Padding.Empty;
                    ToolStripDropDown dd = new ToolStripDropDown();
                    dd.Padding = Padding.Empty;
                    dd.Items.Add(host);
                    mc.DateSelected += delegate(object ms, DateRangeEventArgs me) {
                        txtDate.Text = me.Start.ToString("dd/MM/yyyy");
                        dd.Close();
                    };
                    dd.Show(btnCal, new Point(0, btnCal.Height + 2));
                };
                btnApplyDate.Click += delegate {
                    DateTime parsed;
                    if (!TryParseUserDate(txtDate.Text, out parsed)) {
                        dFeedback.ForeColor = WasPalette.CloseHoverIcon;
                        dFeedback.Text = "Data inválida. Use o formato dd/MM/aaaa (ex.: 17/12/2026) ou clique no calendário.";
                        return;
                    }
                    st.UseCustomRefDate = true;
                    st.CustomRefDate = parsed;
                    SaveUiPrefs(true, parsed);
                    txtDate.Text = parsed.ToString("dd/MM/yyyy");
                    UpdateLicenseChip(st, false);
                    syncModal();
                    dFeedback.ForeColor = WasPalette.TextSoft;
                    dFeedback.Text = "Data atualizada para " + parsed.ToString("dd/MM/yyyy") + " e salva localmente (sem alterar license.dat).";
                };
                btnToday.Click += delegate {
                    st.UseCustomRefDate = false;
                    st.CustomRefDate = DateTime.Now.Date;
                    SaveUiPrefs(false, DateTime.Now.Date);
                    txtDate.Text = DateTime.Now.Date.ToString("dd/MM/yyyy");
                    UpdateLicenseChip(st, false);
                    syncModal();
                    dFeedback.ForeColor = WasPalette.TextSoft;
                    dFeedback.Text = "Data restaurada para a data atual (" + DateTime.Now.Date.ToString("dd/MM/yyyy") + ").";
                };
                dlg.KeyDown += delegate(object s, KeyEventArgs e) {
                    if (e.KeyCode == Keys.Escape) dlg.Close();
                };

                syncModal();
                dlg.ShowDialog(st.Form);
            }
        }

        private static void UpdateLangLabel(ShellState st) {
            if (st.BtnLang == null) return;
            string cur = "Português";
            try {
                if (st.RealLangCombo != null && !string.IsNullOrWhiteSpace(st.RealLangCombo.Text)) {
                    cur = st.RealLangCombo.Text.Trim();
                } else {
                    Assembly[] asms = AppDomain.CurrentDomain.GetAssemblies();
                    for (int i = 0; i < asms.Length; i++) {
                        Type t = asms[i].GetType("WASender.Strings", false);
                        if (t != null) {
                            FieldInfo f = t.GetField("selectedLanguage", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
                            if (f != null) {
                                string v = f.GetValue(null) as string;
                                if (!string.IsNullOrWhiteSpace(v)) cur = v;
                            }
                            break;
                        }
                    }
                }
            } catch { }
            if (string.Equals(cur, "Portuguese", StringComparison.OrdinalIgnoreCase)) cur = "Português";
            if (st.BtnLang.Text != cur) {
                st.BtnLang.Text = cur;
                st.BtnLang.Invalidate();
            }
        }

        private static void ShowLanguageMenu(ShellState st) {
            if (st.RealLangCombo == null || st.RealLangCombo.Items.Count == 0) return;
            ContextMenuStrip cms = new ContextMenuStrip();
            DarkGreenTheme.StyleToolStrip(cms, false);
            for (int i = 0; i < st.RealLangCombo.Items.Count; i++) {
                int idx = i;
                string label = st.RealLangCombo.GetItemText(st.RealLangCombo.Items[i]);
                if (string.IsNullOrWhiteSpace(label)) continue;
                string display = string.Equals(label, "Portuguese", StringComparison.OrdinalIgnoreCase) ? "Português" : label;
                ToolStripMenuItem mi = new ToolStripMenuItem(display);
                mi.ForeColor = WasPalette.TextSecondary;
                mi.Click += delegate {
                    try {
                        st.RealLangCombo.SelectedIndex = idx;
                        st.BtnLang.Text = display;
                        st.BtnLang.Invalidate();
                    } catch { }
                };
                cms.Items.Add(mi);
            }
            cms.MaximumSize = new Size(180, 340);
            cms.Show(st.BtnLang, new Point(0, st.BtnLang.Height + 2));
        }

        private static void SwitchView(ShellState st, int view) {
            st.ActiveView = view;
            HideSearchDropdown(st);

            bool isSupport = (view == 3);
            bool isCampaign = (view == 0 || view == 1);
            st.SupportPanel.Visible = isSupport;
            st.TabClip.Visible = !isSupport;

            if (!isSupport && st.TabMain != null && view >= 0 && view < st.TabMain.TabCount) {
                if (st.TabMain.SelectedIndex != view) {
                    st.TabMain.SelectedIndex = view;
                }
            }

            // Atualiza sidebar (0..2 = abas principais, 3 = Suporte que fica em NavButtons[5])
            for (int i = 0; i < st.NavButtons.Length; i++) {
                if (st.NavButtons[i] != null) {
                    bool act = (view >= 0 && view <= 2 && i == view) || (view == 3 && i == 5);
                    st.NavButtons[i].IsActive = act;
                }
            }

            // Atualiza título, subtítulo e pílulas de seção
            if (st.ScreenTitle != null && st.ScreenSubtitle != null) {
                switch (view) {
                    case 0:
                        st.ScreenTitle.Text = "Envio Chat";
                        st.ScreenSubtitle.Text = "Envie mensagens personalizadas em massa para sua lista de contatos";
                        break;
                    case 1:
                        st.ScreenTitle.Text = "Envio Grupos";
                        st.ScreenSubtitle.Text = "Envie mensagens personalizadas em massa para seus grupos";
                        break;
                    case 2:
                        st.ScreenTitle.Text = "Ferramentas";
                        st.ScreenSubtitle.Text = "Acesse extratores de dados, ferramentas de grupo, automações e geração de leads";
                        break;
                    default:
                        st.ScreenTitle.Text = "Suporte & .wasmsg";
                        st.ScreenSubtitle.Text = "Modelos .wasmsg, status da licença local, boas práticas e canais de atendimento";
                        break;
                }
            }
            if (st.Subbar != null) {
                st.Subbar.Height = isCampaign ? 104 : 68;
            }
            if (st.PillTabs[0] != null) {
                st.PillTabs[0].Text = (view == 1) ? "Grupos" : "Contatos";
                st.PillTabs[0].Width = (view == 1) ? 74 : 86;
            }
            st.ActiveSectionPill = 0;
            for (int i = 0; i < st.PillTabs.Length; i++) {
                if (st.PillTabs[i] != null) {
                    st.PillTabs[i].Visible = isCampaign;
                    st.PillTabs[i].IsActive = (i == 0);
                    st.PillTabs[i].Invalidate();
                }
            }

            LayoutAll(st);
            if (view == 0 && st.Individual != null) SyncMsgTabPills(st.Individual);
            if (view == 1 && st.Groups != null) SyncMsgTabPills(st.Groups);
            if (view == 2) {
                string q = st.SearchBox != null ? st.SearchBox.QueryText : "";
                ApplyToolsSearch(st, q);
            }
        }

        private static void WireEvents(ShellState st) {
            st.Form.Resize += delegate { LayoutAll(st); };
            st.Workspace.Resize += delegate { LayoutWorkspace(st); };
            st.MainCol.Click += delegate { HideSearchDropdown(st); };
            st.Workspace.Click += delegate { HideSearchDropdown(st); };
            st.Sidebar.Click += delegate { HideSearchDropdown(st); };
            if (st.TabMain != null) {
                st.TabMain.SelectedIndexChanged += delegate {
                    if (st.ActiveView != 3 && st.TabMain.SelectedIndex >= 0 && st.TabMain.SelectedIndex < 3) {
                        int idx = st.TabMain.SelectedIndex;
                        if (st.ActiveView != idx) SwitchView(st, idx);
                    }
                };
            }
        }

        private static void LayoutAll(ShellState st) {
            if (st == null || st.Form == null || st.Form.IsDisposed || !st.Built) return;
            if (st.Sidebar == null || st.Topbar == null || st.Subbar == null) return;

            int sw = 208;
            if (st.Sidebar.Width != sw) st.Sidebar.Width = sw;

            int y = 16;
            for (int i = 0; i < 4; i++) {
                st.NavButtons[i].Bounds = new Rectangle(12, y, sw - 25, 38);
                y += 44;
            }
            int sh = st.Sidebar.Height;
            st.NavButtons[4].Bounds = new Rectangle(12, Math.Max(y + 18, sh - 114), sw - 25, 38);
            st.NavButtons[5].Bounds = new Rectangle(12, Math.Max(y + 62, sh - 70), sw - 25, 38);
            st.VersionLabel.Bounds = new Rectangle(16, Math.Max(y + 104, sh - 26), sw - 28, 16);

            // Topbar (52px largura total)
            int tw = st.Topbar.ClientSize.Width;
            st.BrandPanel.Location = new Point(14, (st.Topbar.Height - st.BrandPanel.Height) / 2);
            int rx = tw - 12;
            rx -= st.BtnClose.Width; st.BtnClose.Location = new Point(rx, 12);
            rx -= st.BtnMax.Width + 2; st.BtnMax.Location = new Point(rx, 12);
            WasIconKind wantMaxIcon = st.Form.WindowState == FormWindowState.Maximized ? WasIconKind.Restore : WasIconKind.Maximize;
            if (st.BtnMax.Icon != wantMaxIcon) { st.BtnMax.Icon = wantMaxIcon; st.BtnMax.Invalidate(); }
            rx -= st.BtnMin.Width + 2; st.BtnMin.Location = new Point(rx, 12);
            rx -= 10;
            rx -= st.BtnLicenseTag.Width; st.BtnLicenseTag.Location = new Point(rx, 12);
            rx -= 6;
            rx -= st.BtnLang.Width; st.BtnLang.Location = new Point(rx, 12);
            rx -= 10;
            st.TopDividerX = rx;
            rx -= 11;
            rx -= st.BtnTopTools.Width; st.BtnTopTools.Location = new Point(rx, 11);
            rx -= 6;
            rx -= st.BtnTopAccounts.Width; st.BtnTopAccounts.Location = new Point(rx, 11);
            rx -= 6;
            rx -= st.BtnBrowser.Width; st.BtnBrowser.Location = new Point(rx, 11);
            st.Topbar.Invalidate();

            // Subbar (cabeçalho da tela + pílulas de seção + busca rápida)
            int subW = st.Subbar.ClientSize.Width;
            st.ScreenTitle.Location = new Point(24, 14);
            st.ScreenSubtitle.Location = new Point(24, 42);
            bool isCampaign = (st.ActiveView == 0 || st.ActiveView == 1);
            if (isCampaign) {
                int px = 24;
                for (int i = 0; i < st.PillTabs.Length; i++) {
                    st.PillTabs[i].Location = new Point(px, 68);
                    px += st.PillTabs[i].Width + 8;
                }
                int sbW = subW >= 780 ? 242 : Math.Max(160, subW - px - 36);
                st.SearchBox.Bounds = new Rectangle(subW - sbW - 24, 68, sbW, 28);
            } else {
                int sbW = 242;
                st.SearchBox.Bounds = new Rectangle(subW - sbW - 24, 22, sbW, 30);
            }
            if (st.SearchDropdown != null && st.SearchDropdown.Visible) PositionSearchDropdown(st);

            LayoutWorkspace(st);
        }

        private static void FitTabControlInClip(TabControl tc, Panel clip) {
            if (tc == null || clip == null) return;
            int w = clip.ClientSize.Width;
            int h = clip.ClientSize.Height;
            if (w <= 0 || h <= 0) return;
            // MaterialTabControl já oculta as abas nativas (DisplayRectangle.Top == 0 ou pequeno)
            if (tc.Width <= 0 || tc.Height <= 0) tc.Bounds = new Rectangle(0, 0, w, h);
            Rectangle dr = tc.DisplayRectangle;
            int leftOff = (dr.Left > 0 && dr.Left <= 12) ? dr.Left : 0;
            int topOff = (dr.Top > 0 && dr.Top <= 36) ? dr.Top : 0;
            int rightPad = Math.Max(0, Math.Min(12, tc.Width - dr.Right));
            int botPad = Math.Max(0, Math.Min(12, tc.Height - dr.Bottom));
            tc.Bounds = new Rectangle(-leftOff, -topOff, w + leftOff + rightPad, h + topOff + botPad);
        }

        private static void LayoutWorkspace(ShellState st) {
            FitTabControlInClip(st.TabMain, st.TabClip);
            if (st.Individual != null) LayoutSenderTab(st.Individual);
            if (st.Groups != null) LayoutSenderTab(st.Groups);
        }

        private static void LayoutSenderTab(SenderTabState ts) {
            if (ts == null || ts.HostPage == null) return;
            int w = ts.HostPage.ClientSize.Width;
            int h = ts.HostPage.ClientSize.Height;
            if (w < 420 || h < 300) return;

            int gap = 14;
            bool stackDelayBtns = (w < 900);
            int delayH = stackDelayBtns ? 150 : 112;
            int topH = Math.Max(260, h - delayH - gap);

            int leftW = Math.Max(208, Math.Min(300, (int)(w * 0.265)));
            int attachW = Math.Max(196, Math.Min(272, (int)(w * 0.235)));
            int centerW = Math.Max(220, w - leftW - attachW - gap * 2);
            if (leftW + centerW + attachW + gap * 2 > w) {
                int over = leftW + centerW + attachW + gap * 2 - w;
                int cutL = Math.Min(over / 2, Math.Max(0, leftW - 190));
                int cutA = Math.Min(over - cutL, Math.Max(0, attachW - 180));
                leftW -= cutL;
                attachW -= cutA;
                centerW = Math.Max(180, w - leftW - attachW - gap * 2);
            }

            ts.LeftCard.Bounds = new Rectangle(0, 0, leftW, topH);
            ts.MsgCard.Bounds = new Rectangle(leftW + gap, 0, centerW, topH);
            ts.AttachCard.Bounds = new Rectangle(leftW + gap + centerW + gap, 0, attachW, topH);
            ts.DelayCard.Bounds = new Rectangle(0, topH + gap, w, delayH);

            // === LEFT CARD: CONTATOS / GRUPOS ===
            int pad = 15;
            int liw = leftW - pad * 2;
            ts.LeftTitle.Location = new Point(pad, 13);
            ts.BtnUpload.Bounds = new Rectangle(pad, 39, liw, 33);
            int ly = 79;
            if (ts.BtnAddContacts != null) {
                ts.BtnAddContacts.Bounds = new Rectangle(pad, ly, liw, 29);
                ly += 35;
            }
            if (ts.LeftUtilBtns.Count > 0) {
                int ug = 5;
                int cnt = ts.LeftUtilBtns.Count;
                int uw = (liw - ug * (cnt - 1)) / cnt;
                int uh = ts.LeftUtilBtns[0].Height;
                for (int i = 0; i < cnt; i++) {
                    int bx = pad + i * (uw + ug);
                    int bw = (i == cnt - 1) ? (pad + liw - bx) : uw;
                    ts.LeftUtilBtns[i].Bounds = new Rectangle(bx, ly, bw, uh);
                }
                ly += uh + 9;
            }
            int sampleY = topH - 46;
            int countY = sampleY - 26;
            ts.GridWrap.Bounds = new Rectangle(pad, ly, liw, Math.Max(80, countY - ly - 6));
            ts.CountBadge.Bounds = new Rectangle(pad, countY, liw, 20);
            ts.BtnSample.Bounds = new Rectangle(pad, sampleY, liw, 32);

            // === CENTER CARD: MENSAGEM ===
            int ciw = centerW - pad * 2;
            ts.MsgTitle.Location = new Point(pad, 13);
            ts.FormatBar.Bounds = new Rectangle(pad, 39, ciw, 34);
            int fx = 6;
            Control moreBtn = ts.FormatBtns.Count > 0 ? ts.FormatBtns[ts.FormatBtns.Count - 1] : null;
            int moreReserve = (moreBtn != null) ? (moreBtn.Width + 10) : 6;
            for (int i = 0; i < ts.FormatBtns.Count; i++) {
                Control fb = ts.FormatBtns[i];
                bool isMore = (fb == moreBtn);
                if (i == 4) fx += 12; // espaço para divisória vertical
                int limit = isMore ? (ts.FormatBar.Width - 6) : (ts.FormatBar.Width - moreReserve);
                if (isMore && fx + fb.Width <= limit) {
                    fb.Visible = true;
                    fb.Location = new Point(fx, 4);
                } else if (isMore) {
                    fb.Visible = true;
                    fb.Location = new Point(Math.Max(6, ts.FormatBar.Width - fb.Width - 6), 4);
                } else if (fx + fb.Width <= limit) {
                    fb.Visible = true;
                    fb.Location = new Point(fx, 4);
                    fx += fb.Width + (i < 4 ? 2 : 3);
                } else {
                    fb.Visible = false;
                }
            }

            // 5 abas underline (Mensagem 1..5, ou Msg 1..5 em janelas estreitas)
            int tabY = 81;
            int tabGap = 6;
            int tabW = Math.Max(42, (ciw - tabGap * 4) / 5);
            for (int i = 0; i < 5; i++) {
                int tx = pad + i * (tabW + tabGap);
                int tw2 = (i == 4) ? (pad + ciw - tx) : tabW;
                string wantLabel = (tw2 < 76) ? ("Msg " + (i + 1)) : ("Mensagem " + (i + 1));
                if (ts.MsgTabs[i].Text != wantLabel) ts.MsgTabs[i].Text = wantLabel;
                ts.MsgTabs[i].Bounds = new Rectangle(tx, tabY, tw2, 28);
            }
            ts.MsgTabLineY = tabY + 28;

            int clipTop = tabY + 36;
            ts.MsgTabClip.Bounds = new Rectangle(pad, clipTop, ciw, Math.Max(100, topH - clipTop - 14));
            FitTabControlInClip(ts.MsgTabControl, ts.MsgTabClip);
            LayoutMessagePages(ts);

            // === RIGHT CARD: ANEXOS ===
            int aiw = attachW - pad * 2;
            ts.AttachTitle.Location = new Point(pad, 13);
            Rectangle hostRect = new Rectangle(pad, 39, aiw, Math.Max(100, topH - 53));
            for (int i = 0; i < 5; i++) {
                GroupBox ag = ts.AttachGroups[i];
                if (ag == null) continue;
                ag.Bounds = hostRect;
                int aw = ag.ClientSize.Width;
                int ah = ag.ClientSize.Height;
                if (ts.AttachAddBtns[i] != null) {
                    ts.AttachAddBtns[i].Bounds = new Rectangle(0, 0, aw, 32);
                    ts.AttachAddBtns[i].BringToFront();
                }
                Control[] saveArr = ag.Controls.Find("wasSalvarModelo", false);
                Control[] openArr = ag.Controls.Find("wasAbrirModelo", false);
                int btnH = 32;
                int btnTop = ah - btnH;
                int halfW = Math.Max(60, (aw - 8) / 2);
                if (saveArr.Length > 0) {
                    saveArr[0].Anchor = AnchorStyles.None;
                    saveArr[0].Bounds = new Rectangle(0, btnTop, halfW, btnH);
                    saveArr[0].BringToFront();
                }
                if (openArr.Length > 0) {
                    openArr[0].Anchor = AnchorStyles.None;
                    openArr[0].Bounds = new Rectangle(aw - halfW, btnTop, halfW, btnH);
                    openArr[0].BringToFront();
                }
                if (ts.AttachGrids[i] != null) {
                    int gTop = 42;
                    int gH = Math.Max(30, btnTop - gTop - 10);
                    ts.AttachGrids[i].Bounds = new Rectangle(1, gTop, Math.Max(60, aw - 2), gH);
                }
                for (int ci = 0; ci < ag.Controls.Count; ci++) {
                    Control ach = ag.Controls[ci];
                    if (ach != ts.AttachAddBtns[i] && ach != ts.AttachGrids[i] &&
                        ach.Name != "wasSalvarModelo" && ach.Name != "wasAbrirModelo") {
                        ach.Visible = false;
                    }
                }
                ag.Invalidate();
            }

            // === FULL-WIDTH DELAY FOOTER ===
            ts.DelayTitle.Location = new Point(18, 13);
            LayoutDelayRow(18, 40, 26, ts.DelayChk1, new Control[] {
                ts.DelayLabels[0], ts.DelayInputFrames[0], ts.DelayLabels[1],
                ts.DelayInputFrames[1], ts.DelayLabels[2], ts.DelayInputFrames[2], ts.DelayLabels[3]
            });
            LayoutDelayRow(18, 72, 26, ts.DelayChk2, new Control[] {
                ts.DelayLabels[4], ts.DelayInputFrames[3], ts.DelayLabels[5],
                ts.DelayInputFrames[4], ts.DelayLabels[6]
            });

            int footY = stackDelayBtns ? (delayH - 46) : ((delayH - 36) / 2);
            int drx = w - 18;
            if (ts.BtnStart != null) {
                drx -= ts.BtnStart.Width;
                ts.BtnStart.Location = new Point(drx, footY);
                drx -= 8;
            }
            if (ts.BtnSchedule != null) {
                drx -= ts.BtnSchedule.Width;
                ts.BtnSchedule.Location = new Point(drx, footY);
                drx -= 8;
            }
            if (ts.BtnClear != null) {
                drx -= ts.BtnClear.Width;
                ts.BtnClear.Location = new Point(drx, footY);
            }
        }

        private static void LayoutMessagePages(SenderTabState ts) {
            if (ts == null) return;
            for (int i = 0; i < 5; i++) {
                TabPage mp = ts.MsgPages[i];
                if (mp == null) continue;
                int pw = mp.ClientSize.Width;
                int ph = mp.ClientSize.Height;
                if (pw < 160 || ph < 120) continue;

                int pollH = Math.Max(78, Math.Min(108, ph / 3));
                int vGap = 10;
                int txtH = Math.Max(90, ph - pollH - vGap);

                if (ts.MsgBoxFrames[i] != null) {
                    ts.MsgBoxFrames[i].Bounds = new Rectangle(0, 0, pw, txtH);
                }

                GroupBox pg = ts.PollGroups[i];
                if (pg != null) {
                    pg.Bounds = new Rectangle(0, txtH + vGap, pw, pollH);
                    int pgw = pg.ClientSize.Width;
                    if (ts.PollAddBtns[i] != null) {
                        ts.PollAddBtns[i].Bounds = new Rectangle(12, Math.Max(28, (pollH - 12) / 2), 124, 32);
                        ts.PollAddBtns[i].BringToFront();
                    }
                    int bx = 146;
                    int bw = Math.Max(80, pgw - bx - 10);
                    if (ts.PollBrowsers[i] != null) {
                        ts.PollBrowsers[i].Bounds = new Rectangle(bx, 28, bw, Math.Max(32, pollH - 36));
                        ts.PollBrowsers[i].Visible = true;
                        ts.PollBrowsers[i].BringToFront();
                    }
                    if (ts.PollBrowsersAlt[i] != null && ts.PollBrowsersAlt[i] != ts.PollBrowsers[i]) {
                        ts.PollBrowsersAlt[i].Bounds = new Rectangle(bx, 28, bw, Math.Max(32, pollH - 36));
                    }
                }
            }
        }

        private static void LayoutDelayRow(int startX, int y, int rowH, Control chk, Control[] items) {
            int x = startX;
            if (chk != null) {
                chk.Location = new Point(x, y + (rowH - chk.Height) / 2);
                x += chk.Width + 2;
            }
            for (int i = 0; i < items.Length; i++) {
                Control c = items[i];
                if (c == null) continue;
                c.Location = new Point(x, y + (rowH - c.Height) / 2);
                x += c.Width + 6;
            }
        }

        private static void BuildSearchIndex(ShellState st) {
            st.SearchEntries.Clear();
            st.SearchEntries.Add(new SearchEntry { Title = "Envio Chat", Subtitle = "Seção", Keywords = "contato numero disparo individual chat mensagem", Execute = delegate { SwitchView(st, 0); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Envio Grupos", Subtitle = "Seção", Keywords = "grupo disparo mensagem massa", Execute = delegate { SwitchView(st, 1); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Ferramentas", Subtitle = "Seção", Keywords = "catalogo ferramentas uteis extrator utilidades", Execute = delegate { SwitchView(st, 2); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Licença & Data", Subtitle = "Sistema", Keywords = "licenca 30 dias ativado data validade chave renovar referencia", Execute = delegate { ShowLicenseModal(st); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Agendamentos de Envio", Subtitle = "Ferramenta", Keywords = "agendar agenda horario schedule", Execute = delegate { OpenSchedules(st.Form); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Contas & Proxies", Subtitle = "Config", Keywords = "conta sessao proxy multi conta", Execute = delegate { TriggerClick(Field<Control>(st.Form, "materialButton34")); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Configurações Gerais", Subtitle = "Config", Keywords = "configuracao chrome driver cache bloqueio", Execute = delegate { TriggerClick(Field<Control>(st.Form, "materialButton31")); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Navegador Integrado", Subtitle = "Ação", Keywords = "browser webview whatsapp qr code", Execute = delegate { TriggerClick(Field<Control>(st.Form, "materialButton35")); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Suporte & .wasmsg", Subtitle = "Ajuda", Keywords = "suporte licenca salvar abrir modelo wasmsg contato qr email telefone", Execute = delegate { SwitchView(st, 3); } });

            AddToolEntry(st, "Extrair Membros de Grupos", "Extrator", "GrabGroupMembers", "membros comunidade participantes");
            AddToolEntry(st, "Extrair Lista de Contatos", "Extrator", "ContactListGrabber", "contatos salvos grupos");
            AddToolEntry(st, "Extrair Membros Ativos", "Extrator", "GrabActiveGroupMembers", "ativos interagiram grupo");
            AddToolEntry(st, "Extrair Lista de Conversas", "Extrator", "GrabChatList", "chat conversas etiquetas");
            AddToolEntry(st, "Relatório de Enquetes", "Extrator", "PollReport", "enquete votacao poll");
            AddToolEntry(st, "Links de Grupos na Web", "Grupos", "GetWhatsAppGroupLinksfromweb", "link convite site");
            AddToolEntry(st, "Entrar em Grupos Automaticamente", "Grupos", "AutoGroupJoiner", "joiner entrar grupo");
            AddToolEntry(st, "Adicionar Membros em Massa", "Grupos", "BulkAddGroupMembers", "adicionar membros grupo");
            AddToolEntry(st, "Localizador de Grupos", "Grupos", "GroupFinder", "finder buscar encontrar grupo");
            AddToolEntry(st, "Gerador de Grupos em Massa", "Grupos", "BulkGroupGenerator", "criar gerar grupo");
            AddToolEntry(st, "Bot de Resposta Automática", "Automação", "WhatsAppAutoreplyBot", "bot autoreply regras robo");
            AddToolEntry(st, "Filtro de Números", "Automação", "WhatsAppNumberFilter", "filtrar validar numero business");
            AddToolEntry(st, "Aquecedor de Contas", "Automação", "WhatsAppWarmer", "warmer maturador aquecer chip");
            AddToolEntry(st, "Aquecedor de Grupos", "Automação", "WhatsAppWarmerGroup", "warmer maturador grupo");
            AddToolEntry(st, "Gerador de CSV Google", "Automação", "GoogleContactCSVGenerator", "csv google contatos");
            AddToolEntry(st, "Extrator do Google Maps", "Leads", "GoogleMagDataExtractor", "gmaps google maps empresas leads");
            AddToolEntry(st, "Extrator de E-mail e Telefone", "Leads", "WebsiteEmailMobileExtractor", "site email telefone scrapper");
            AddToolEntry(st, "Extrator de Redes Sociais", "Leads", "SocialMediaExtractor", "instagram facebook linkedin social");
            AddToolEntry(st, "Verificador de Links de Grupo", "Leads", "GroupLinkVerify", "verificar validar link convite");
        }

        private static void AddToolEntry(ShellState st, string title, string sub, string dataId, string kw) {
            st.SearchEntries.Add(new SearchEntry {
                Title = title,
                Subtitle = sub,
                Keywords = kw + " " + dataId,
                Execute = delegate { LaunchToolById(st.Form, dataId); }
            });
        }

        private static string Fold(string s) {
            if (string.IsNullOrEmpty(s)) return "";
            return s.ToLowerInvariant()
                .Replace('á', 'a').Replace('à', 'a').Replace('â', 'a').Replace('ã', 'a')
                .Replace('é', 'e').Replace('ê', 'e')
                .Replace('í', 'i')
                .Replace('ó', 'o').Replace('ô', 'o').Replace('õ', 'o')
                .Replace('ú', 'u').Replace('ç', 'c');
        }

        private static void OnSearchChanged(ShellState st) {
            string q = st.SearchBox.QueryText.Trim();
            if (st.ActiveView == 2) ApplyToolsSearch(st, q);
            if (q.Length == 0) {
                HideSearchDropdown(st);
                return;
            }
            string fq = Fold(q);
            st.SearchList.Items.Clear();
            for (int i = 0; i < st.SearchEntries.Count; i++) {
                SearchEntry e = st.SearchEntries[i];
                if (Fold(e.Title + " " + e.Keywords).IndexOf(fq, StringComparison.Ordinal) >= 0) {
                    st.SearchList.Items.Add(e);
                    if (st.SearchList.Items.Count >= 8) break;
                }
            }
            if (st.SearchList.Items.Count == 0) {
                HideSearchDropdown(st);
                return;
            }
            st.SearchList.SelectedIndex = 0;
            PositionSearchDropdown(st);
            st.SearchDropdown.Visible = true;
            st.SearchDropdown.BringToFront();
        }

        private static void PositionSearchDropdown(ShellState st) {
            int rows = Math.Max(1, Math.Min(8, st.SearchList.Items.Count));
            int dh = rows * st.SearchList.ItemHeight + 4;
            int w = Math.Max(st.SearchBox.Width, 300);
            int x = Math.Max(24, st.SearchBox.Right - w);
            st.SearchDropdown.Bounds = new Rectangle(x, st.SearchBox.Bottom + 4, w, dh);
        }

        private static void HideSearchDropdown(ShellState st) {
            if (st.SearchDropdown != null) st.SearchDropdown.Visible = false;
        }

        private static void OnSearchKeyDown(ShellState st, KeyEventArgs e) {
            if (e.KeyCode == Keys.Escape) {
                HideSearchDropdown(st);
                st.SearchBox.QueryText = "";
                if (st.ActiveView == 2) ApplyToolsSearch(st, "");
                e.SuppressKeyPress = true;
            } else if (e.KeyCode == Keys.Down && st.SearchDropdown.Visible && st.SearchList.Items.Count > 0) {
                st.SearchList.SelectedIndex = (st.SearchList.SelectedIndex + 1) % st.SearchList.Items.Count;
                e.SuppressKeyPress = true;
            } else if (e.KeyCode == Keys.Up && st.SearchDropdown.Visible && st.SearchList.Items.Count > 0) {
                int next = st.SearchList.SelectedIndex - 1;
                if (next < 0) next = st.SearchList.Items.Count - 1;
                st.SearchList.SelectedIndex = next;
                e.SuppressKeyPress = true;
            } else if (e.KeyCode == Keys.Enter) {
                if (st.SearchDropdown.Visible) {
                    ExecuteSelectedSearch(st);
                    e.SuppressKeyPress = true;
                }
            }
        }

        private static void ExecuteSelectedSearch(ShellState st) {
            SearchEntry sel = st.SearchList.SelectedItem as SearchEntry;
            HideSearchDropdown(st);
            if (sel != null && sel.Execute != null) {
                sel.Execute();
            }
        }

        private static void ApplyToolsSearch(ShellState st, string query) {
            try {
                WebBrowser wb = Field<WebBrowser>(st.Form, "webBrowser11");
                if (wb != null && wb.Document != null && wb.ReadyState == WebBrowserReadyState.Complete) {
                    wb.Document.InvokeScript("wasFilterTools", new object[] { query ?? "" });
                }
            } catch { }
        }

        private static void OpenSchedules(Form mainForm) {
            LaunchToolById(mainForm, "Scheduler");
        }

        private static void LaunchToolById(Form mainForm, string dataId) {
            if (mainForm == null || mainForm.IsDisposed || string.IsNullOrEmpty(dataId)) return;
            try {
                Assembly asm = mainForm.GetType().Assembly;
                Form tool = null;
                switch (dataId) {
                    case "GrabGroupMembers": tool = CreateForm(asm, "WASender.GetGroupMember", mainForm); break;
                    case "GetWhatsAppGroupLinksfromweb": tool = CreateForm(asm, "WASender.GrabGroupLinks", mainForm); break;
                    case "WhatsAppAutoreplyBot": tool = CreateForm(asm, "WaAutoReplyBot.WaAutoReplyForm", mainForm, false); break;
                    case "ContactListGrabber": tool = CreateForm(asm, "WASender.ContactGrabber", mainForm); break;
                    case "GoogleMagDataExtractor": tool = CreateForm(asm, "WASender.GmExtractorForm", mainForm); break;
                    case "AutoGroupJoiner": tool = CreateForm(asm, "WASender.GroupsJoiner", mainForm, null); break;
                    case "WhatsAppNumberFilter": tool = CreateForm(asm, "WASender.NumberFilter", mainForm); break;
                    case "GrabActiveGroupMembers": tool = CreateForm(asm, "WASender.GrabGroupActiveMembers", mainForm); break;
                    case "GrabChatList": tool = CreateForm(asm, "WASender.GrabChatList", mainForm); break;
                    case "BulkAddGroupMembers": tool = CreateForm(asm, "WASender.GroupMemberAdder", mainForm); break;
                    case "GroupFinder": tool = CreateForm(asm, "WASender.GroupFinder", mainForm); break;
                    case "BulkGroupGenerator": tool = CreateForm(asm, "WASender.GroupGenerator", mainForm); break;
                    case "GoogleContactCSVGenerator": tool = CreateForm(asm, "WASender.GoogleCSVGenerator", mainForm); break;
                    case "WebsiteEmailMobileExtractor": tool = CreateForm(asm, "WASender.WebScrapper", mainForm); break;
                    case "WhatsAppWarmer": tool = CreateForm(asm, "WASender.Warmer", mainForm, false); break;
                    case "WhatsAppWarmerGroup": tool = CreateForm(asm, "WASender.Warmer", mainForm, true); break;
                    case "PollReport": tool = CreateForm(asm, "WASender.GetPollResults", mainForm); break;
                    case "SocialMediaExtractor": tool = CreateForm(asm, "WASender.SocialMediaExtractor", mainForm); break;
                    case "GroupLinkVerify": tool = CreateForm(asm, "WASender.GroupLinkVerify", mainForm); break;
                    case "Scheduler": tool = CreateForm(asm, "WASender.AllSchedules", mainForm); break;
                }
                if (tool != null) {
                    if (dataId == "Scheduler") {
                        DarkGreenTheme.Apply(tool);
                        tool.ShowDialog(mainForm);
                        return;
                    }
                    tool.FormClosed += delegate {
                        try { if (!mainForm.IsDisposed && !mainForm.Visible) { mainForm.Show(); mainForm.Activate(); } } catch { }
                    };
                    mainForm.Hide();
                    tool.Show();
                    DarkGreenTheme.Apply(tool);
                }
            } catch { }
        }

        private static Form CreateForm(Assembly asm, string fullName, params object[] args) {
            Type t = asm.GetType(fullName, false);
            if (t == null) return null;
            return Activator.CreateInstance(t, args) as Form;
        }
    }
}
