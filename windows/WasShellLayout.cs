using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.IO;
using System.Reflection;
using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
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
            public RoundedCardPanel DelayCard;
            public Label CountBadge;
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
            public RoundedCardPanel DelayTile1;
            public RoundedCardPanel DelayTile2;
            public Control DelayChk1;
            public Control DelayChk2;
            public Control[] DelayInputs = new Control[5];
            public Panel[] DelayInputFrames = new Panel[5];
            public Label[] DelayLabels = new Label[7];
            public Control BtnClear;
            public Control BtnStart;
            public OlivePillButton BtnSchedule;
            public Label DelayHint;
            public List<Control> LeftRow1 = new List<Control>();
            public List<Control> LeftRow2 = new List<Control>();
            public List<Control> FormatBtns = new List<Control>();
            public OlivePillButton BtnSaveHeader;
            public OlivePillButton BtnOpenHeader;
            public Label LeftTitle;
            public Label MsgTitle;
            public Label DelayTitle;
            public OlivePillButton AntibanBadge;
        }

        private sealed class ShellState {
            public Form Form;
            public Panel Sidebar;
            public Panel BrandPanel;
            public SidebarNavButton[] NavButtons = new SidebarNavButton[7];
            public Label VersionLabel;
            public Panel MainCol;
            public Panel Topbar;
            public Label GreetingLabel;
            public CircleIconButton BtnBrowser;
            public CircleIconButton BtnSettings;
            public OlivePillButton BtnLang;
            public Panel UserChip;
            public Label UserSubLabel;
            public CircleIconButton BtnMin;
            public CircleIconButton BtnMax;
            public CircleIconButton BtnClose;
            public Panel Subbar;
            public OlivePillButton[] PillTabs = new OlivePillButton[3];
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
            public bool Built;
        }

        private static readonly ConditionalWeakTable<Form, ShellState> Shells = new ConditionalWeakTable<Form, ShellState>();

        public static void Attach(Form form) {
            if (form == null || form.IsDisposed) return;
            ShellState st = Shells.GetOrCreateValue(form);
            if (st.Built) {
                RefreshDynamic(form);
                return;
            }
            st.Built = true;
            st.Form = form;
            form.SuspendLayout();
            try {
                BuildShell(st);
                WireEvents(st);
                SwitchView(st, 0);
                AdjustInitialWindowBounds(form);
                WasPalette.LockFontTree(form);
                LayoutAll(st);
            } finally {
                form.ResumeLayout(true);
            }
            // Refina layout após Shown (quando DPI / WindowState / handles estão prontos)
            form.Shown += delegate {
                try {
                    LayoutAll(st);
                    RefreshDynamic(form);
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
                UpdateLangLabel(st);
                Control[] db = form.Controls.Find("diasBrandingPanel", false);
                for (int i = 0; i < db.Length; i++) db[i].Visible = false;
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
                if (wa.Width < 1024) wa = new Rectangle(0, 0, Math.Max(wa.Width, 1024), Math.Max(wa.Height, 700));
                int w = Math.Min(1400, Math.Max(1024, wa.Width - 20));
                int h = Math.Min(840, Math.Max(680, wa.Height - 20));
                if (form.WindowState == FormWindowState.Normal) {
                    form.Size = new Size(w, h);
                    form.Location = new Point(
                        wa.X + Math.Max(0, (wa.Width - w) / 2),
                        wa.Y + Math.Max(0, (wa.Height - h) / 2));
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

            // Remove chrome legado do MaterialForm (barra verde superior + drawer lateral antigo)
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
            f.BackColor = WasPalette.BgCanvas;
            f.Padding = new Padding(1);
            f.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen border = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawRectangle(border, 0, 0, f.Width - 1, f.Height - 1);
                }
            };

            st.TabMain = Field<TabControl>(f, "tabMain");
            st.RealLangCombo = Field<ComboBox>(f, "comboBox1");

            // Oculta controles soltos antigos no topo do WaSenderForm (mantendo-os vivos em f.Controls)
            string[] hideNames = new string[] {
                "lblSection", "label1", "comboBox1", "chkDarkMode",
                "materialButton31", "materialButton34", "materialButton35", "diasBrandingPanel"
            };
            for (int i = 0; i < hideNames.Length; i++) {
                Control c = Field<Control>(f, hideNames[i]);
                if (c != null) c.Visible = false;
            }
            Control[] db = f.Controls.Find("diasBrandingPanel", false);
            for (int i = 0; i < db.Length; i++) db[i].Visible = false;

            // 1. Main Column (direita)
            st.MainCol = new Panel();
            st.MainCol.Dock = DockStyle.Fill;
            st.MainCol.BackColor = WasPalette.BgCanvas;
            WasPalette.EnableDoubleBuffer(st.MainCol);

            // 2. Sidebar (esquerda)
            st.Sidebar = new Panel();
            st.Sidebar.Dock = DockStyle.Left;
            st.Sidebar.Width = 236;
            st.Sidebar.BackColor = WasPalette.BgSidebar;
            WasPalette.EnableDoubleBuffer(st.Sidebar);
            st.Sidebar.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawLine(p, st.Sidebar.Width - 1, 0, st.Sidebar.Width - 1, st.Sidebar.Height);
                }
                int sepY = st.Sidebar.Height - 126;
                if (sepY > 300) {
                    using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                        e.Graphics.DrawLine(p, 16, sepY, st.Sidebar.Width - 18, sepY);
                    }
                }
            };

            BuildSidebar(st);
            BuildTopbar(st);
            BuildSubbar(st);
            BuildWorkspace(st);

            // Ordem Dock: Workspace (Fill) primeiro, depois Subbar (Top), depois Topbar (Top)
            st.MainCol.Controls.Add(st.Workspace);
            st.MainCol.Controls.Add(st.Subbar);
            st.MainCol.Controls.Add(st.Topbar);

            f.Controls.Add(st.MainCol);
            f.Controls.Add(st.Sidebar);
            st.Sidebar.BringToFront();
            st.MainCol.BringToFront();

            BuildSearchIndex(st);
            UpdateLangLabel(st);
            UpdateLicenseChip(st);
        }

        private static void BuildSidebar(ShellState st) {
            st.BrandPanel = new Panel();
            st.BrandPanel.Location = new Point(0, 0);
            st.BrandPanel.Size = new Size(235, 76);
            st.BrandPanel.BackColor = WasPalette.BgSidebar;
            st.BrandPanel.Cursor = Cursors.SizeAll;
            WasPalette.EnableDoubleBuffer(st.BrandPanel);
            st.BrandPanel.MouseDown += delegate(object s, MouseEventArgs e) {
                if (e.Button == MouseButtons.Left) StartDrag(st.Form);
            };
            st.BrandPanel.Paint += delegate(object s, PaintEventArgs e) {
                Graphics g = e.Graphics;
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
                Rectangle logo = new Rectangle(18, 18, 38, 38);
                using (GraphicsPath gp = WasPalette.RoundedRect(logo, 11)) {
                    using (LinearGradientBrush lg = new LinearGradientBrush(
                        logo, WasPalette.OliveHover, WasPalette.OliveMid, LinearGradientMode.ForwardDiagonal)) {
                        g.FillPath(lg, gp);
                    }
                    using (Pen bp = new Pen(WasPalette.AccentBorder, 1f)) g.DrawPath(bp, gp);
                }
                using (Font wf = WasPalette.FontUI(14.5f, FontStyle.Bold)) {
                    TextRenderer.DrawText(g, "W", wf, logo, WasPalette.OnAccent,
                        TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding);
                }
                using (Font tf = WasPalette.FontUI(10.2f, FontStyle.Bold))
                using (Font sf = WasPalette.FontUI(8.0f, FontStyle.Regular)) {
                    TextRenderer.DrawText(g, "WAS A SENDER", tf, new Rectangle(66, 20, 160, 18),
                        WasPalette.TextPrimary, TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding);
                    TextRenderer.DrawText(g, "Suíte de Mensagens", sf, new Rectangle(66, 39, 160, 16),
                        WasPalette.TextMuted, TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix);
                }
            };
            st.Sidebar.Controls.Add(st.BrandPanel);

            string[] labels = new string[] {
                "Envio Individual",
                "Envio em Grupos",
                "Ferramentas Úteis",
                "Agendamentos",
                "Contas & Proxies",
                "Configurações",
                "Suporte & .wasmsg"
            };
            WasIconKind[] icons = new WasIconKind[] {
                WasIconKind.Send,
                WasIconKind.Users,
                WasIconKind.Grid,
                WasIconKind.Calendar,
                WasIconKind.Key,
                WasIconKind.Settings,
                WasIconKind.Support
            };

            for (int i = 0; i < 7; i++) {
                int idx = i;
                SidebarNavButton nb = new SidebarNavButton();
                nb.Text = labels[i];
                nb.Icon = icons[i];
                nb.Size = new Size(206, 40);
                nb.Click += delegate { OnSidebarClick(st, idx); };
                st.NavButtons[i] = nb;
                st.Sidebar.Controls.Add(nb);
            }

            st.VersionLabel = new Label();
            st.VersionLabel.UseMnemonic = false;
            WasPalette.LockFont(st.VersionLabel, WasPalette.FontUI(7.6f, FontStyle.Regular));
            st.VersionLabel.ForeColor = WasPalette.TextMuted;
            st.VersionLabel.BackColor = WasPalette.BgSidebar;
            Label origVer = Field<Label>(st.Form, "label1");
            string verTxt = (origVer != null && !string.IsNullOrWhiteSpace(origVer.Text) && origVer.Text != "label1")
                ? origVer.Text.Trim()
                : "";
            st.VersionLabel.Text = verTxt.Length > 0 ? ("Edição Desktop • " + verTxt) : "Edição Desktop";
            st.VersionLabel.AutoSize = false;
            st.VersionLabel.Size = new Size(204, 18);
            st.Sidebar.Controls.Add(st.VersionLabel);
        }

        private static void OnSidebarClick(ShellState st, int idx) {
            HideSearchDropdown(st);
            switch (idx) {
                case 0: SwitchView(st, 0); break;
                case 1: SwitchView(st, 1); break;
                case 2: SwitchView(st, 2); break;
                case 3: OpenSchedules(st.Form); break;
                case 4: TriggerClick(Field<Control>(st.Form, "materialButton34")); break;
                case 5: TriggerClick(Field<Control>(st.Form, "materialButton31")); break;
                case 6: SwitchView(st, 3); break;
            }
        }

        private static void BuildTopbar(ShellState st) {
            st.Topbar = new Panel();
            st.Topbar.Dock = DockStyle.Top;
            st.Topbar.Height = 62;
            st.Topbar.BackColor = WasPalette.BgSidebar;
            WasPalette.EnableDoubleBuffer(st.Topbar);
            st.Topbar.Paint += delegate(object s, PaintEventArgs e) {
                using (Pen p = new Pen(WasPalette.GrayDark, 1f)) {
                    e.Graphics.DrawLine(p, 0, st.Topbar.Height - 1, st.Topbar.Width, st.Topbar.Height - 1);
                }
            };
            MouseEventHandler drag = delegate(object s, MouseEventArgs e) {
                if (e.Button == MouseButtons.Left) {
                    if (e.Clicks == 2) ToggleMaximize(st);
                    else StartDrag(st.Form);
                }
            };
            st.Topbar.MouseDown += drag;

            st.GreetingLabel = new Label();
            st.GreetingLabel.UseMnemonic = false;
            st.GreetingLabel.Text = "Bem-vindo, WAS A SENDER";
            WasPalette.LockFont(st.GreetingLabel, WasPalette.FontUI(12.2f, FontStyle.Bold));
            st.GreetingLabel.ForeColor = WasPalette.TextPrimary;
            st.GreetingLabel.BackColor = WasPalette.BgSidebar;
            st.GreetingLabel.AutoSize = true;
            st.GreetingLabel.MouseDown += drag;
            st.Topbar.Controls.Add(st.GreetingLabel);

            st.BtnBrowser = new CircleIconButton { Icon = WasIconKind.Globe, Size = new Size(34, 34), OuterColor = WasPalette.BgSidebar };
            st.BtnBrowser.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton35")); };
            st.Tips.SetToolTip(st.BtnBrowser, "Abrir navegador integrado");

            st.BtnSettings = new CircleIconButton { Icon = WasIconKind.Settings, Size = new Size(34, 34), OuterColor = WasPalette.BgSidebar };
            st.BtnSettings.Click += delegate { TriggerClick(Field<Control>(st.Form, "materialButton31")); };
            st.Tips.SetToolTip(st.BtnSettings, "Configurações gerais");

            st.BtnLang = new OlivePillButton();
            st.BtnLang.Variant = PillVariant.GhostGray;
            st.BtnLang.OuterBackColor = WasPalette.BgSidebar;
            st.BtnLang.RightIcon = WasIconKind.ChevronDown;
            st.BtnLang.Text = "Português";
            st.BtnLang.Size = new Size(116, 32);
            st.BtnLang.Font = WasPalette.FontUI(8.4f, FontStyle.Regular);
            st.BtnLang.Click += delegate { ShowLanguageMenu(st); };
            st.Tips.SetToolTip(st.BtnLang, "Alterar idioma do aplicativo");

            st.UserChip = new Panel();
            st.UserChip.Size = new Size(188, 38);
            st.UserChip.BackColor = WasPalette.BgSidebar;
            st.UserChip.Cursor = Cursors.Hand;
            WasPalette.EnableDoubleBuffer(st.UserChip);
            st.UserChip.Click += delegate { SwitchView(st, 3); };
            st.UserChip.Paint += delegate(object s, PaintEventArgs e) {
                Graphics g = e.Graphics;
                g.SmoothingMode = SmoothingMode.AntiAlias;
                g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
                Rectangle rect = new Rectangle(0, 0, st.UserChip.Width - 1, st.UserChip.Height - 1);
                using (GraphicsPath gp = WasPalette.RoundedRect(rect, 19)) {
                    using (SolidBrush fb = new SolidBrush(WasPalette.BgElevated)) g.FillPath(fb, gp);
                    using (Pen bp = new Pen(WasPalette.GrayDark, 1f)) g.DrawPath(bp, gp);
                }
                Rectangle av = new Rectangle(5, 5, 28, 28);
                using (LinearGradientBrush lg = new LinearGradientBrush(av, WasPalette.OliveHover, WasPalette.OliveMid, LinearGradientMode.ForwardDiagonal)) {
                    g.FillEllipse(lg, av);
                }
                using (Font af = WasPalette.FontUI(8.2f, FontStyle.Bold)) {
                    TextRenderer.DrawText(g, "WA", af, av, WasPalette.OnAccent,
                        TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding);
                }
                using (Font tf = WasPalette.FontUI(8.2f, FontStyle.Bold)) {
                    TextRenderer.DrawText(g, "Sessão Principal", tf, new Rectangle(40, 4, st.UserChip.Width - 48, 15),
                        WasPalette.TextPrimary, TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding);
                }
            };
            st.UserSubLabel = new Label();
            st.UserSubLabel.UseMnemonic = false;
            st.UserSubLabel.Text = "Licença ativa";
            WasPalette.LockFont(st.UserSubLabel, WasPalette.FontUI(7.2f, FontStyle.Regular));
            st.UserSubLabel.ForeColor = WasPalette.OliveText;
            st.UserSubLabel.BackColor = WasPalette.BgElevated;
            st.UserSubLabel.Location = new Point(40, 19);
            st.UserSubLabel.Size = new Size(138, 15);
            st.UserSubLabel.Cursor = Cursors.Hand;
            st.UserSubLabel.Click += delegate { SwitchView(st, 3); };
            st.UserChip.Controls.Add(st.UserSubLabel);

            st.BtnMin = new CircleIconButton { Icon = WasIconKind.Minimize, DrawBorder = false, Size = new Size(32, 32), OuterColor = WasPalette.BgSidebar };
            st.BtnMin.Click += delegate { st.Form.WindowState = FormWindowState.Minimized; };
            st.Tips.SetToolTip(st.BtnMin, "Minimizar");

            st.BtnMax = new CircleIconButton { Icon = WasIconKind.Maximize, DrawBorder = false, Size = new Size(32, 32), OuterColor = WasPalette.BgSidebar };
            st.BtnMax.Click += delegate { ToggleMaximize(st); };
            st.Tips.SetToolTip(st.BtnMax, "Maximizar / Restaurar");

            st.BtnClose = new CircleIconButton { Icon = WasIconKind.Close, DrawBorder = false, IsCloseButton = true, Size = new Size(32, 32), OuterColor = WasPalette.BgSidebar };
            st.BtnClose.Click += delegate { st.Form.Close(); };
            st.Tips.SetToolTip(st.BtnClose, "Fechar");

            st.Topbar.Controls.AddRange(new Control[] {
                st.BtnBrowser, st.BtnSettings, st.BtnLang, st.UserChip,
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
            st.Subbar.Height = 52;
            st.Subbar.BackColor = WasPalette.BgCanvas;
            WasPalette.EnableDoubleBuffer(st.Subbar);

            string[] tabLabels = new string[] { "Envio Individual", "Envio em Grupos", "Ferramentas Úteis" };
            int[] tabWidths = new int[] { 134, 134, 140 };
            for (int i = 0; i < 3; i++) {
                int idx = i;
                OlivePillButton pill = new OlivePillButton();
                pill.Text = tabLabels[i];
                pill.Size = new Size(tabWidths[i], 34);
                pill.Font = WasPalette.FontUI(8.8f, FontStyle.Bold);
                pill.OuterBackColor = WasPalette.BgCanvas;
                pill.Click += delegate { SwitchView(st, idx); };
                st.PillTabs[i] = pill;
                st.Subbar.Controls.Add(pill);
            }

            st.SearchBox = new SearchPillBox("Ir para função...");
            st.SearchBox.Size = new Size(258, 34);
            st.SearchBox.QueryChanged += delegate { OnSearchChanged(st); };
            st.SearchBox.QueryKeyDown += delegate(object s, KeyEventArgs e) { OnSearchKeyDown(st, e); };
            st.Subbar.Controls.Add(st.SearchBox);
        }

        private static void BuildWorkspace(ShellState st) {
            st.Workspace = new Panel();
            st.Workspace.Dock = DockStyle.Fill;
            st.Workspace.BackColor = WasPalette.BgCanvas;
            st.Workspace.Padding = new Padding(18, 4, 18, 14);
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
                using (Pen p = new Pen(WasPalette.Olive, 1f)) {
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

            // === CARD ESQUERDO: LISTA DE CONTATOS / GRUPOS ===
            ts.LeftCard = new RoundedCardPanel { CornerRadius = 16, FillColor = WasPalette.BgCard, BorderColor = WasPalette.GrayDark, ParentCanvasColor = WasPalette.BgCanvas };
            ts.LeftTitle = new Label {
                Text = isGroup ? "Lista de Grupos" : "Lista de Contatos",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.LeftTitle, WasPalette.FontUI(10.0f, FontStyle.Bold));
            ts.CountBadge = new Label {
                Text = isGroup ? "0 grupos" : "0 contatos",
                ForeColor = WasPalette.OliveText,
                BackColor = WasPalette.OliveDeep,
                TextAlign = ContentAlignment.MiddleCenter,
                UseMnemonic = false,
                AutoSize = false,
                Size = new Size(82, 22)
            };
            WasPalette.LockFont(ts.CountBadge, WasPalette.FontUI(7.9f, FontStyle.Bold));
            ts.CountBadge.Paint += delegate(object s, PaintEventArgs e) {
                e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
                using (SolidBrush ob = new SolidBrush(WasPalette.BgCard)) e.Graphics.FillRectangle(ob, ts.CountBadge.ClientRectangle);
                using (GraphicsPath gp = WasPalette.RoundedRect(new Rectangle(0, 0, ts.CountBadge.Width - 1, ts.CountBadge.Height - 1), 11)) {
                    using (SolidBrush fb = new SolidBrush(WasPalette.OliveDeep)) e.Graphics.FillPath(fb, gp);
                    using (Pen bp = new Pen(WasPalette.OliveBorderSoft, 1f)) e.Graphics.DrawPath(bp, gp);
                }
                TextRenderer.DrawText(e.Graphics, ts.CountBadge.Text, ts.CountBadge.Font, ts.CountBadge.ClientRectangle,
                    WasPalette.OliveText, TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding);
            };
            ts.LeftCard.Controls.Add(ts.LeftTitle);
            ts.LeftCard.Controls.Add(ts.CountBadge);

            Control btnUpload = Field<Control>(f, isGroup ? "btnUploadExcelGroup" : "btnUploadExcel");
            Control btnSample = Field<Control>(f, isGroup ? "btnDownloadSampleGroup" : "btnDownloadSample");
            if (btnUpload != null) btnUpload.Visible = false;
            if (btnSample != null) btnSample.Visible = false;

            if (!isGroup) {
                OlivePillButton bAdd = MakeSmallPill("Adicionar", WasIconKind.Plus, PillVariant.SoftOlive, WasPalette.BgCard);
                bAdd.Click += delegate { TriggerMenuItem(f, "importNumbersToolStripMenuItem"); };
                ts.LeftRow1.Add(bAdd);
            }
            OlivePillButton bUp = MakeSmallPill("Carregar Excel", WasIconKind.Upload, isGroup ? PillVariant.SoftOlive : PillVariant.GhostGray, WasPalette.BgCard);
            bUp.Click += delegate { TriggerClick(btnUpload); };
            ts.LeftRow1.Add(bUp);

            OlivePillButton bDown = MakeSmallPill("Baixar exemplo", WasIconKind.Download, PillVariant.GhostGray, WasPalette.BgCard);
            bDown.Click += delegate { TriggerClick(btnSample); };
            ts.LeftRow1.Add(bDown);

            if (!isGroup) {
                OlivePillButton bDdi = MakeSmallPill("+55 DDI", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
                bDdi.Click += delegate { TriggerMenuItem(f, "addCountryCodeToolStripMenuItem"); };
                OlivePillButton bDup = MakeSmallPill("Duplicados", WasIconKind.Filter, PillVariant.GhostGray, WasPalette.BgCard);
                bDup.Click += delegate { TriggerMenuItem(f, "removeDuplicatesToolStripMenuItem"); };
                OlivePillButton bDel = MakeSmallPill("Limpar lista", WasIconKind.Trash, PillVariant.GhostGray, WasPalette.BgCard);
                bDel.Click += delegate { TriggerMenuItem(f, "deleteAllRowsToolStripMenuItem"); };
                ts.LeftRow2.Add(bDdi);
                ts.LeftRow2.Add(bDup);
                ts.LeftRow2.Add(bDel);
            } else {
                OlivePillButton bDelG = MakeSmallPill("Limpar grupos", WasIconKind.Trash, PillVariant.GhostGray, WasPalette.BgCard);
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
                OlivePillButton bExtractG = MakeSmallPill("Extrair grupos", WasIconKind.External, PillVariant.GhostGray, WasPalette.BgCard);
                bExtractG.Click += delegate { LaunchToolById(f, "ContactListGrabber"); };
                ts.LeftRow2.Add(bExtractG);
                ts.LeftRow2.Add(bDelG);
            }

            foreach (Control c in ts.LeftRow1) ts.LeftCard.Controls.Add(c);
            foreach (Control c in ts.LeftRow2) ts.LeftCard.Controls.Add(c);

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

            Label lblCnt = Field<Label>(f, isGroup ? "lblCountGroup" : "lblCount");
            if (lblCnt != null) {
                lblCnt.Visible = false;
                lblCnt.TextChanged += delegate { UpdateCounts(ts); };
            }

            // === CARD DIREITO SUPERIOR: MENSAGENS (1 A 5) & ANEXOS ===
            ts.MsgCard = new RoundedCardPanel { CornerRadius = 16, FillColor = WasPalette.BgCard, BorderColor = WasPalette.GrayDark, ParentCanvasColor = WasPalette.BgCanvas };
            ts.MsgTitle = new Label {
                Text = isGroup ? "Mensagens para Grupos (1 a 5) & Anexos" : "Mensagens (1 a 5) & Anexos",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.MsgTitle, WasPalette.FontUI(10.0f, FontStyle.Bold));
            ts.BtnSaveHeader = MakeSmallPill("Salvar .wasmsg", WasIconKind.Save, PillVariant.SoftOlive, WasPalette.BgCard);
            ts.BtnSaveHeader.Click += delegate { TriggerActiveTemplateButton(ts, "wasSalvarModelo"); };
            ts.BtnOpenHeader = MakeSmallPill("Abrir .wasmsg", WasIconKind.Folder, PillVariant.GhostGray, WasPalette.BgCard);
            ts.BtnOpenHeader.Click += delegate { TriggerActiveTemplateButton(ts, "wasAbrirModelo"); };
            ts.MsgCard.Controls.Add(ts.MsgTitle);
            ts.MsgCard.Controls.Add(ts.BtnSaveHeader);
            ts.MsgCard.Controls.Add(ts.BtnOpenHeader);

            // Oculta MaterialTabSelector antigo (que cortava "Mensagem 5")
            Control oldSel = Field<Control>(f, isGroup ? "materialTabSelector1" : "materialTabSelector2");
            if (oldSel != null) oldSel.Visible = false;

            ts.MsgTabControl = Field<TabControl>(f, isGroup ? "materialTabControl1" : "materialTabControl2");
            for (int i = 0; i < 5; i++) {
                int idx = i;
                OlivePillButton mt = new OlivePillButton();
                mt.Variant = PillVariant.SubtleTab;
                mt.OuterBackColor = WasPalette.BgCard;
                mt.Text = "Mensagem " + (i + 1);
                mt.Font = WasPalette.FontUI(8.4f, FontStyle.Bold);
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

            // Barra de formatação & variáveis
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
            OlivePillButton fVar = MakeSmallPill("Variável", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
            fVar.Click += delegate { TriggerMenuItem(f, "builtInVariableToolStripMenuItem"); };
            OlivePillButton fKey = MakeSmallPill("Marcadores", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
            fKey.Click += delegate { TriggerMenuItem(f, "keyMarkersToolStripMenuItem"); };
            OlivePillButton fRnd = MakeSmallPill("Nº aleatório", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
            fRnd.Click += delegate { TriggerMenuItem(f, "randomNumberToolStripMenuItem"); };
            OlivePillButton fMore = MakeSmallPill("Mais", WasIconKind.None, PillVariant.GhostGray, WasPalette.BgCard);
            fMore.RightIcon = WasIconKind.ChevronDown;
            fMore.Width += 18;
            fMore.Click += delegate {
                ContextMenuStrip cms = Field<ContextMenuStrip>(f, "contextMenuStrip1");
                if (cms != null) {
                    DarkGreenTheme.StyleToolStrip(cms, DarkGreenTheme.IsPortugueseActive());
                    cms.Show(fMore, new Point(0, fMore.Height + 2));
                }
            };

            ts.FormatBtns.AddRange(new Control[] { fB, fI, fQ, fS, fVar, fKey, fRnd, fMore });
            foreach (Control c in ts.FormatBtns) ts.MsgCard.Controls.Add(c);

            // Recipiente clipado para materialTabControl (oculta aba nativa)
            ts.MsgTabClip = new Panel { BackColor = WasPalette.BgCard };
            WasPalette.EnableDoubleBuffer(ts.MsgTabClip);
            if (ts.MsgTabControl != null) {
                ts.MsgTabControl.Dock = DockStyle.None;
                ts.MsgTabControl.Visible = true;
                ts.MsgTabClip.Controls.Add(ts.MsgTabControl);
            }
            ts.MsgCard.Controls.Add(ts.MsgTabClip);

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
                        frame.Controls.Add(ts.MsgBoxes[i]);
                        mp.Controls.Add(frame);
                        ts.MsgBoxFrames[i] = frame;
                    }
                    if (ts.AttachGroups[i] != null) {
                        ts.AttachGroups[i].Text = "Anexos";
                        ts.AttachGroups[i].Anchor = AnchorStyles.None;
                        ts.AttachGroups[i].Visible = true;
                        if (ts.AttachGroups[i].Parent != mp) mp.Controls.Add(ts.AttachGroups[i]);
                        if (ts.AttachGrids[i] != null) {
                            ts.AttachGrids[i].Anchor = AnchorStyles.None;
                            ts.AttachGrids[i].AutoSizeColumnsMode = DataGridViewAutoSizeColumnsMode.Fill;
                            ts.AttachGrids[i].RowHeadersVisible = false;
                        }
                        if (ts.AttachAddBtns[i] != null) {
                            ts.AttachAddBtns[i].Anchor = AnchorStyles.None;
                            ts.AttachAddBtns[i].Text = "Arquivo";
                        }
                    }
                    if (ts.PollGroups[i] != null) {
                        ts.PollGroups[i].Text = "Enquetes";
                        ts.PollGroups[i].Anchor = AnchorStyles.None;
                        ts.PollGroups[i].Visible = true;
                        if (ts.PollGroups[i].Parent != mp) mp.Controls.Add(ts.PollGroups[i]);
                        if (ts.PollAddBtns[i] != null) {
                            ts.PollAddBtns[i].Anchor = AnchorStyles.None;
                            ts.PollAddBtns[i].Text = "Enquete";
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
                        // Oculta painéis legados vazios (ex.: panel1..panel10) que sobrepunham o título "Enquetes"
                        foreach (Control pch in ts.PollGroups[i].Controls) {
                            if (pch is Panel && !pch.HasChildren && pch != ts.PollAddBtns[i] && pch != ts.PollBrowsers[i] && pch != ts.PollBrowsersAlt[i]) {
                                pch.Visible = false;
                            }
                        }
                    }
                    // Oculta qualquer controle legado solto dentro da aba de mensagem
                    foreach (Control ch in mp.Controls) {
                        if (ch != ts.MsgBoxFrames[i] && ch != ts.AttachGroups[i] && ch != ts.PollGroups[i]) {
                            ch.Visible = false;
                        }
                    }
                }
            }
            SyncMsgTabPills(ts);

            // === CARD DIREITO INFERIOR: CONFIGURAÇÕES DE ATRASO & DISPARO ===
            ts.DelayCard = new RoundedCardPanel {
                CornerRadius = 16,
                FillColor = WasPalette.BgCard,
                BorderColor = WasPalette.GrayDark,
                ShowBottomAccent = true,
                BottomAccentColor = WasPalette.Olive,
                ParentCanvasColor = WasPalette.BgCanvas
            };
            ts.DelayTitle = new Label {
                Text = "Configurações de Atraso & Disparo",
                ForeColor = WasPalette.TextPrimary,
                BackColor = WasPalette.BgCard,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.DelayTitle, WasPalette.FontUI(10.0f, FontStyle.Bold));
            ts.AntibanBadge = new OlivePillButton {
                Variant = PillVariant.BadgeOlive,
                OuterBackColor = WasPalette.BgCard,
                Text = "Anti-ban ativo",
                Size = new Size(108, 22),
                Cursor = Cursors.Default
            };
            ts.AntibanBadge.SetUiFont(7.6f, FontStyle.Bold);
            ts.DelayCard.Controls.Add(ts.DelayTitle);
            ts.DelayCard.Controls.Add(ts.AntibanBadge);

            ts.DelayTile1 = new RoundedCardPanel { CornerRadius = 11, FillColor = WasPalette.BgElevated, BorderColor = WasPalette.GrayDark, ParentCanvasColor = WasPalette.BgCard };
            ts.DelayTile2 = new RoundedCardPanel { CornerRadius = 11, FillColor = WasPalette.BgElevated, BorderColor = WasPalette.GrayDark, ParentCanvasColor = WasPalette.BgCard };
            ts.DelayCard.Controls.Add(ts.DelayTile1);
            ts.DelayCard.Controls.Add(ts.DelayTile2);

            ts.DelayChk1 = Field<Control>(f, isGroup ? "materialCheckbox4" : "materialCheckbox1");
            ts.DelayChk2 = Field<Control>(f, isGroup ? "materialCheckbox3" : "materialCheckbox2");
            // Verifica qual checkbox está ligado ao lote vs cada mensagem (MaterialCheckbox1 = lote, 2 = cada; 4 = lote, 3 = cada)
            string[] delayNames = isGroup
                ? new string[] {
                    "txtdelayAfterMessagesFromGroup", "txtdelayAfterMessagesToGroup", "txtdelayAfterMessagesGroup",
                    "txtdelayAfterEveryMessageFromGroup", "txtdelayAfterEveryMessageToGroup"
                }
                : new string[] {
                    "txtdelayAfterMessagesFrom", "txtdelayAfterMessagesTo", "txtdelayAfterMessages",
                    "txtdelayAfterEveryMessageFrom", "txtdelayAfterEveryMessageTo"
                };

            string[] lblTexts = new string[] { "Pausa", "a", "s a cada", "msgs", "Pausa", "a", "s por envio" };
            for (int i = 0; i < 7; i++) {
                ts.DelayLabels[i] = new Label {
                    Text = lblTexts[i],
                    ForeColor = WasPalette.TextSecondary,
                    BackColor = WasPalette.BgElevated,
                    UseMnemonic = false,
                    AutoSize = true
                };
                WasPalette.LockFont(ts.DelayLabels[i], WasPalette.FontUI(8.4f, FontStyle.Regular));
            }
            for (int i = 0; i < 5; i++) {
                Control inp = Field<Control>(f, delayNames[i]);
                ts.DelayInputs[i] = inp;
                Panel box = new Panel { BackColor = WasPalette.BgInput, Padding = new Padding(2, 3, 2, 2), Size = new Size(38, 24) };
                box.Paint += delegate(object s, PaintEventArgs e) {
                    Panel bp = s as Panel;
                    using (Pen p = new Pen(WasPalette.GrayMid, 1f)) e.Graphics.DrawRectangle(p, 0, 0, bp.Width - 1, bp.Height - 1);
                };
                if (inp != null) {
                    inp.Dock = DockStyle.Fill;
                    inp.BackColor = WasPalette.BgInput;
                    inp.ForeColor = WasPalette.TextPrimary;
                    inp.Font = WasPalette.FontUI(8.6f, FontStyle.Bold);
                    TextBox tb = inp as TextBox;
                    if (tb != null) { tb.BorderStyle = BorderStyle.None; tb.TextAlign = HorizontalAlignment.Center; }
                    box.Controls.Add(inp);
                }
                ts.DelayInputFrames[i] = box;
            }

            if (ts.DelayChk1 != null) {
                ts.DelayChk1.Text = "";
                ts.DelayChk1.AutoSize = false;
                ts.DelayChk1.Size = new Size(26, 26);
                ts.DelayChk1.BackColor = WasPalette.BgElevated;
                ts.DelayTile1.Controls.Add(ts.DelayChk1);
            }
            ts.DelayTile1.Controls.Add(ts.DelayLabels[0]);
            ts.DelayTile1.Controls.Add(ts.DelayInputFrames[0]);
            ts.DelayTile1.Controls.Add(ts.DelayLabels[1]);
            ts.DelayTile1.Controls.Add(ts.DelayInputFrames[1]);
            ts.DelayTile1.Controls.Add(ts.DelayLabels[2]);
            ts.DelayTile1.Controls.Add(ts.DelayInputFrames[2]);
            ts.DelayTile1.Controls.Add(ts.DelayLabels[3]);

            if (ts.DelayChk2 != null) {
                ts.DelayChk2.Text = "";
                ts.DelayChk2.AutoSize = false;
                ts.DelayChk2.Size = new Size(26, 26);
                ts.DelayChk2.BackColor = WasPalette.BgElevated;
                ts.DelayTile2.Controls.Add(ts.DelayChk2);
            }
            ts.DelayTile2.Controls.Add(ts.DelayLabels[4]);
            ts.DelayTile2.Controls.Add(ts.DelayInputFrames[3]);
            ts.DelayTile2.Controls.Add(ts.DelayLabels[5]);
            ts.DelayTile2.Controls.Add(ts.DelayInputFrames[4]);
            ts.DelayTile2.Controls.Add(ts.DelayLabels[6]);

            ts.DelayHint = new Label {
                Text = "Revise a lista e a mensagem antes de iniciar.",
                ForeColor = WasPalette.TextMuted,
                BackColor = Color.Transparent,
                UseMnemonic = false,
                AutoSize = true
            };
            WasPalette.LockFont(ts.DelayHint, WasPalette.FontUI(8.0f, FontStyle.Regular));
            ts.DelayCard.Controls.Add(ts.DelayHint);

            ts.BtnClear = Field<Control>(f, isGroup ? "materialButton2" : "materialButton1");
            ts.BtnStart = Field<Control>(f, isGroup ? "btnStartGroup" : "btnStart");
            if (ts.BtnClear != null) {
                ts.BtnClear.Anchor = AnchorStyles.None;
                ts.BtnClear.AutoSize = false;
                ts.BtnClear.Text = "Limpar";
                ts.BtnClear.Size = new Size(106, 36);
                ts.BtnClear.Visible = true;
                ts.DelayCard.Controls.Add(ts.BtnClear);
            }
            ts.BtnSchedule = new OlivePillButton {
                Variant = PillVariant.GhostGray,
                OuterBackColor = WasPalette.BgCard,
                Icon = WasIconKind.Calendar,
                Text = "Agendar",
                Size = new Size(108, 36)
            };
            ts.BtnSchedule.SetUiFont(8.5f, FontStyle.Bold);
            ts.BtnSchedule.Click += delegate { OpenSchedules(f); };
            ts.DelayCard.Controls.Add(ts.BtnSchedule);

            if (ts.BtnStart != null) {
                ts.BtnStart.Anchor = AnchorStyles.None;
                ts.BtnStart.AutoSize = false;
                ts.BtnStart.Text = isGroup ? "Iniciar em grupos" : "Iniciar campanha";
                ts.BtnStart.Size = new Size(202, 36);
                ts.BtnStart.Visible = true;
                ts.DelayCard.Controls.Add(ts.BtnStart);
            }

            page.Controls.Add(ts.LeftCard);
            page.Controls.Add(ts.MsgCard);
            page.Controls.Add(ts.DelayCard);
            ts.LeftCard.BringToFront();
            ts.MsgCard.BringToFront();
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
                CornerRadius = 16,
                FillColor = WasPalette.BgCard,
                BorderColor = WasPalette.GrayDark,
                ShowBottomAccent = true,
                BottomAccentColor = WasPalette.Olive,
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
                OuterBackColor = WasPalette.BgCard,
                Text = "Licença ativa",
                Size = new Size(140, 26),
                Location = new Point(22, 52),
                Cursor = Cursors.Default
            };
            st.SupportLicenseBadge.SetUiFont(8.0f, FontStyle.Bold);
            Label body1 = new Label {
                Text =
                    "Como funciona o recurso SALVAR / ABRIR (.wasmsg):\r\n\r\n" +
                    "• Clique em SALVAR (em qualquer aba ou no topo) para gravar todas as mensagens preenchidas (1 a 5) e seus anexos da seção atual em um único arquivo .wasmsg.\r\n\r\n" +
                    "• Clique em ABRIR para restaurar todas as mensagens e anexos salvos de uma só vez (modelos antigos de 1 mensagem continuam compatíveis).\r\n\r\n" +
                    "• Os anexos extraídos ao abrir um modelo ficam em %LOCALAPPDATA%\\WAS A SENDER\\Mensagens Salvas.\r\n\r\n" +
                    "• A licença é validada localmente (offline) por 30 dias via proteção DPAPI do Windows.",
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
                CornerRadius = 16,
                FillColor = WasPalette.BgCard,
                BorderColor = WasPalette.GrayDark,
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

            Color contactFill = ColorTranslator.FromHtml("#151616");
            Color contactBorder = ColorTranslator.FromHtml("#4b4e4e");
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
            b.Variant = PillVariant.GhostGray;
            b.OuterBackColor = WasPalette.BgCard;
            b.CornerRadius = 8;
            b.Font = WasPalette.FontUI(8.6f, style);
            b.Size = new Size(30, 28);
            if (tips != null) tips.SetToolTip(b, tip);
            return b;
        }

        private static OlivePillButton MakeActionPill(string text, WasIconKind icon, PillVariant variant, int width) {
            OlivePillButton b = new OlivePillButton();
            b.Text = text;
            b.Icon = icon;
            b.Variant = variant;
            b.OuterBackColor = WasPalette.BgCard;
            b.Font = WasPalette.FontUI(8.7f, FontStyle.Bold);
            b.Size = new Size(width, 36);
            return b;
        }

        private static void TriggerActiveTemplateButton(SenderTabState ts, string btnName) {
            if (ts == null) return;
            int idx = (ts.MsgTabControl != null) ? ts.MsgTabControl.SelectedIndex : 0;
            if (idx < 0 || idx >= 5) idx = 0;
            GroupBox gb = ts.AttachGroups[idx];
            if (gb == null) return;
            Control[] found = gb.Controls.Find(btnName, false);
            if (found.Length > 0) TriggerClick(found[0]);
        }

        private static void SyncMsgTabPills(SenderTabState ts) {
            if (ts == null) return;
            int idx = (ts.MsgTabControl != null) ? ts.MsgTabControl.SelectedIndex : 0;
            for (int i = 0; i < 5; i++) {
                if (ts.MsgTabs[i] != null) ts.MsgTabs[i].IsActive = (i == idx);
            }
        }

        private static void UpdateCounts(SenderTabState ts) {
            if (ts == null || ts.CountBadge == null || ts.Grid == null) return;
            try {
                int n = 0;
                foreach (DataGridViewRow row in ts.Grid.Rows) {
                    if (!row.IsNewRow) n++;
                }
                string unit = ts.IsGroup ? (n == 1 ? "grupo" : "grupos") : (n == 1 ? "contato" : "contatos");
                string txt = n + " " + unit;
                if (ts.CountBadge.Text != txt) {
                    ts.CountBadge.Text = txt;
                    Size sz = TextRenderer.MeasureText(txt, ts.CountBadge.Font, new Size(160, 22), TextFormatFlags.NoPadding);
                    ts.CountBadge.Width = Math.Max(74, sz.Width + 20);
                    if (ts.LeftCard != null) ts.CountBadge.Left = ts.LeftCard.Width - ts.CountBadge.Width - 16;
                    ts.CountBadge.Invalidate();
                }
            } catch { }
        }

        private static void UpdateLicenseChip(ShellState st) {
            string status = "Sessão ativa";
            try {
                Assembly[] asms = AppDomain.CurrentDomain.GetAssemblies();
                Type gate = null;
                for (int i = 0; i < asms.Length; i++) {
                    gate = asms[i].GetType("WasLicensing.LicenseGate", false);
                    if (gate != null) break;
                }
                if (gate == null) {
                    string dll = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "WasLicensing.dll");
                    if (File.Exists(dll)) {
                        gate = Assembly.LoadFrom(dll).GetType("WasLicensing.LicenseGate", false);
                    }
                }
                if (gate != null) {
                    MethodInfo m = gate.GetMethod("IsActive", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic);
                    if (m != null) {
                        bool active = (bool)m.Invoke(null, null);
                        status = active ? "Licença ativa • 30d" : "Licença pendente";
                    }
                }
            } catch { }
            if (st.UserSubLabel != null && st.UserSubLabel.Text != status) st.UserSubLabel.Text = status;
            if (st.SupportLicenseBadge != null) {
                string btxt = status.StartsWith("Licença ativa") ? "Licença ativa • Local" : status;
                if (st.SupportLicenseBadge.Text != btxt) {
                    st.SupportLicenseBadge.Text = btxt;
                    Size sz = TextRenderer.MeasureText(btxt, st.SupportLicenseBadge.Font, new Size(220, 26), TextFormatFlags.NoPadding);
                    st.SupportLicenseBadge.Width = Math.Max(120, sz.Width + 24);
                    st.SupportLicenseBadge.Invalidate();
                }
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
            st.SupportPanel.Visible = isSupport;
            st.TabClip.Visible = !isSupport;

            if (!isSupport && st.TabMain != null && view >= 0 && view < st.TabMain.TabCount) {
                if (st.TabMain.SelectedIndex != view) {
                    st.TabMain.SelectedIndex = view;
                }
            }

            // Atualiza sidebar (0..2 = abas principais, 3 = Suporte que fica em NavButtons[6])
            for (int i = 0; i < 7; i++) {
                if (st.NavButtons[i] != null) {
                    bool act = (view >= 0 && view <= 2 && i == view) || (view == 3 && i == 6);
                    st.NavButtons[i].IsActive = act;
                }
            }

            // Atualiza pill tabs do subbar
            for (int i = 0; i < 3; i++) {
                if (st.PillTabs[i] != null) {
                    st.PillTabs[i].Variant = (i == view) ? PillVariant.PrimaryOlive : PillVariant.GhostGray;
                    st.PillTabs[i].Invalidate();
                }
            }

            LayoutAll(st);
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
            int fw = st.Form.ClientSize.Width;
            int sw = fw >= 1200 ? 234 : 206;
            if (st.Sidebar.Width != sw) st.Sidebar.Width = sw;
            st.BrandPanel.Width = sw - 1;

            int y = 84;
            for (int i = 0; i < 5; i++) {
                st.NavButtons[i].Bounds = new Rectangle(12, y, sw - 26, 39);
                y += 44;
            }
            int sh = st.Sidebar.Height;
            st.NavButtons[5].Bounds = new Rectangle(12, Math.Max(y + 16, sh - 114), sw - 26, 38);
            st.NavButtons[6].Bounds = new Rectangle(12, Math.Max(y + 58, sh - 72), sw - 26, 38);
            st.VersionLabel.Bounds = new Rectangle(18, Math.Max(y + 100, sh - 26), sw - 32, 16);

            // Topbar
            int tw = st.Topbar.ClientSize.Width;
            st.GreetingLabel.Location = new Point(20, (st.Topbar.Height - st.GreetingLabel.Height) / 2);
            int rx = tw - 12;
            rx -= st.BtnClose.Width; st.BtnClose.Location = new Point(rx, 15);
            rx -= st.BtnMax.Width + 2; st.BtnMax.Location = new Point(rx, 15);
            rx -= st.BtnMin.Width + 2; st.BtnMin.Location = new Point(rx, 15);
            rx -= 14;
            rx -= st.UserChip.Width; st.UserChip.Location = new Point(rx, 12);
            rx -= 10;
            rx -= st.BtnLang.Width; st.BtnLang.Location = new Point(rx, 15);
            rx -= 8;
            rx -= st.BtnSettings.Width; st.BtnSettings.Location = new Point(rx, 14);
            rx -= 8;
            rx -= st.BtnBrowser.Width; st.BtnBrowser.Location = new Point(rx, 14);

            // Subbar
            int px = 18;
            for (int i = 0; i < 3; i++) {
                st.PillTabs[i].Location = new Point(px, 10);
                px += st.PillTabs[i].Width + 8;
            }
            int sbW = st.Subbar.ClientSize.Width >= 820 ? 258 : Math.Max(180, st.Subbar.ClientSize.Width - px - 26);
            st.SearchBox.Bounds = new Rectangle(st.Subbar.ClientSize.Width - sbW - 18, 10, sbW, 34);
            if (st.SearchDropdown.Visible) PositionSearchDropdown(st);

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
            if (w < 400 || h < 300) return;

            int gap = 14;
            int leftW = Math.Max(310, Math.Min(420, (int)(w * 0.35)));
            int rightW = Math.Max(420, w - leftW - gap);
            int delayH = rightW < 640 ? 182 : 148;
            int msgH = Math.Max(260, h - delayH - gap);

            ts.LeftCard.Bounds = new Rectangle(0, 0, leftW, h);
            ts.MsgCard.Bounds = new Rectangle(leftW + gap, 0, rightW, msgH);
            ts.DelayCard.Bounds = new Rectangle(leftW + gap, msgH + gap, rightW, delayH);

            // Left Card internals
            ts.LeftTitle.Location = new Point(16, 15);
            ts.CountBadge.Location = new Point(leftW - ts.CountBadge.Width - 16, 13);
            int y = 46;
            y = FlowControls(ts.LeftRow1, 16, y, leftW - 32, 6, 6);
            y = FlowControls(ts.LeftRow2, 16, y + 6, leftW - 32, 6, 6);
            int gridTop = y + 10;
            ts.GridWrap.Bounds = new Rectangle(16, gridTop, leftW - 32, Math.Max(120, h - gridTop - 16));

            // Msg Card internals
            ts.MsgTitle.Location = new Point(16, 15);
            int mrx = rightW - 16;
            mrx -= ts.BtnOpenHeader.Width; ts.BtnOpenHeader.Location = new Point(mrx, 11);
            mrx -= ts.BtnSaveHeader.Width + 6; ts.BtnSaveHeader.Location = new Point(mrx, 11);

            // 5 abas de mensagem — sempre 100% visíveis sem corte
            int tabGap = 6;
            int tabAvail = rightW - 32;
            int tabW = Math.Max(72, (tabAvail - tabGap * 4) / 5);
            for (int i = 0; i < 5; i++) {
                ts.MsgTabs[i].Bounds = new Rectangle(16 + i * (tabW + tabGap), 46, tabW, 30);
            }

            int fy = FlowControls(ts.FormatBtns, 16, 84, rightW - 32, 5, 5);
            int clipTop = fy + 8;
            ts.MsgTabClip.Bounds = new Rectangle(16, clipTop, rightW - 32, Math.Max(120, msgH - clipTop - 14));
            FitTabControlInClip(ts.MsgTabControl, ts.MsgTabClip);
            LayoutMessagePages(ts);

            // Delay Card internals
            ts.DelayTitle.Location = new Point(16, 13);
            ts.AntibanBadge.Location = new Point(rightW - ts.AntibanBadge.Width - 16, 11);
            if (rightW >= 620) {
                int tGap = 10;
                int t1W = (int)((rightW - 32 - tGap) * 0.56);
                int t2W = rightW - 32 - tGap - t1W;
                ts.DelayTile1.Bounds = new Rectangle(16, 42, t1W, 46);
                ts.DelayTile2.Bounds = new Rectangle(16 + t1W + tGap, 42, t2W, 46);
            } else {
                ts.DelayTile1.Bounds = new Rectangle(16, 40, rightW - 32, 40);
                ts.DelayTile2.Bounds = new Rectangle(16, 86, rightW - 32, 40);
            }
            LayoutDelayTile(ts.DelayTile1, ts.DelayChk1, new Control[] {
                ts.DelayLabels[0], ts.DelayInputFrames[0], ts.DelayLabels[1],
                ts.DelayInputFrames[1], ts.DelayLabels[2], ts.DelayInputFrames[2], ts.DelayLabels[3]
            });
            LayoutDelayTile(ts.DelayTile2, ts.DelayChk2, new Control[] {
                ts.DelayLabels[4], ts.DelayInputFrames[3], ts.DelayLabels[5],
                ts.DelayInputFrames[4], ts.DelayLabels[6]
            });

            int footY = delayH - 46;
            ts.DelayHint.Location = new Point(16, footY + 9);
            int drx = rightW - 16;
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
            ts.DelayHint.Visible = (drx - 24) >= ts.DelayHint.Width;
        }

        private static void LayoutMessagePages(SenderTabState ts) {
            if (ts == null) return;
            for (int i = 0; i < 5; i++) {
                TabPage mp = ts.MsgPages[i];
                if (mp == null) continue;
                int pw = mp.ClientSize.Width;
                int ph = mp.ClientSize.Height;
                if (pw < 200 || ph < 120) continue;

                int pollH = 72;
                int vGap = 10;
                int topH = Math.Max(110, ph - pollH - vGap);
                int hGap = 10;
                int attW = Math.Max(220, Math.Min(305, (int)(pw * 0.37)));
                int txtW = Math.Max(180, pw - attW - hGap);

                if (ts.MsgBoxFrames[i] != null) {
                    ts.MsgBoxFrames[i].Bounds = new Rectangle(0, 0, txtW, topH);
                }

                GroupBox ag = ts.AttachGroups[i];
                if (ag != null) {
                    ag.Bounds = new Rectangle(txtW + hGap, 0, attW, topH);
                    int aw = ag.ClientSize.Width;
                    int ah = ag.ClientSize.Height;
                    if (ts.AttachAddBtns[i] != null) {
                        ts.AttachAddBtns[i].Size = new Size(106, 28);
                        ts.AttachAddBtns[i].Location = new Point(aw - 114, 16);
                        ts.AttachAddBtns[i].BringToFront();
                    }
                    Control[] saveArr = ag.Controls.Find("wasSalvarModelo", false);
                    Control[] openArr = ag.Controls.Find("wasAbrirModelo", false);
                    int btnTop = ah - 36;
                    int halfW = Math.Max(76, (aw - 24) / 2);
                    if (saveArr.Length > 0) {
                        saveArr[0].Anchor = AnchorStyles.None;
                        saveArr[0].Bounds = new Rectangle(8, btnTop, halfW, 28);
                        saveArr[0].BringToFront();
                    }
                    if (openArr.Length > 0) {
                        openArr[0].Anchor = AnchorStyles.None;
                        openArr[0].Bounds = new Rectangle(aw - halfW - 8, btnTop, halfW, 28);
                        openArr[0].BringToFront();
                    }
                    if (ts.AttachGrids[i] != null) {
                        int gTop = 50;
                        int gH = Math.Max(20, btnTop - gTop - 4);
                        ts.AttachGrids[i].Bounds = new Rectangle(8, gTop, Math.Max(80, aw - 16), gH);
                    }
                }

                GroupBox pg = ts.PollGroups[i];
                if (pg != null) {
                    pg.Bounds = new Rectangle(0, topH + vGap, pw, pollH);
                    int pgw = pg.ClientSize.Width;
                    if (ts.PollAddBtns[i] != null) {
                        ts.PollAddBtns[i].Bounds = new Rectangle(10, 28, 112, 32);
                        ts.PollAddBtns[i].BringToFront();
                    }
                    int bx = 132;
                    int bw = Math.Max(100, pgw - bx - 10);
                    if (ts.PollBrowsers[i] != null) {
                        ts.PollBrowsers[i].Bounds = new Rectangle(bx, 26, bw, pollH - 36);
                        ts.PollBrowsers[i].Visible = true;
                        ts.PollBrowsers[i].BringToFront();
                    }
                    if (ts.PollBrowsersAlt[i] != null && ts.PollBrowsersAlt[i] != ts.PollBrowsers[i]) {
                        ts.PollBrowsersAlt[i].Bounds = new Rectangle(bx, 26, bw, pollH - 36);
                    }
                }
            }
        }

        private static void LayoutDelayTile(Panel tile, Control chk, Control[] items) {
            if (tile == null) return;
            int h = tile.ClientSize.Height;
            int x = 10;
            if (chk != null) {
                chk.Location = new Point(x, (h - chk.Height) / 2);
                x += chk.Width + 2;
            }
            for (int i = 0; i < items.Length; i++) {
                Control c = items[i];
                if (c == null) continue;
                c.Location = new Point(x, (h - c.Height) / 2);
                x += c.Width + 5;
            }
        }

        private static int FlowControls(List<Control> items, int startX, int startY, int maxWidth, int gapX, int gapY) {
            int x = startX;
            int y = startY;
            int rowH = 0;
            for (int i = 0; i < items.Count; i++) {
                Control c = items[i];
                if (x > startX && x + c.Width > startX + maxWidth) {
                    x = startX;
                    y += rowH + gapY;
                    rowH = 0;
                }
                c.Location = new Point(x, y);
                x += c.Width + gapX;
                if (c.Height > rowH) rowH = c.Height;
            }
            return y + rowH;
        }

        private static void BuildSearchIndex(ShellState st) {
            st.SearchEntries.Clear();
            st.SearchEntries.Add(new SearchEntry { Title = "Envio Individual", Subtitle = "Seção", Keywords = "contato numero disparo individual mensagem", Execute = delegate { SwitchView(st, 0); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Envio em Grupos", Subtitle = "Seção", Keywords = "grupo disparo mensagem massa", Execute = delegate { SwitchView(st, 1); } });
            st.SearchEntries.Add(new SearchEntry { Title = "Ferramentas Úteis", Subtitle = "Seção", Keywords = "catalogo ferramentas extrator utilidades", Execute = delegate { SwitchView(st, 2); } });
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
            st.SearchDropdown.Bounds = new Rectangle(
                st.Subbar.ClientSize.Width - w - 18,
                st.Topbar.Height + st.Subbar.Height - 4,
                w, dh);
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
