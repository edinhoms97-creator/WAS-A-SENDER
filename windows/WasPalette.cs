using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.CompilerServices;
using System.Windows.Forms;

namespace WasVisual {
    internal static class WasPalette {
        // Fundos zinc / grafite escuro (skin was-a-sender.html)
        public static readonly Color BgOuter = ColorTranslator.FromHtml("#0b0b0d");
        public static readonly Color BgWindow = ColorTranslator.FromHtml("#161618");
        public static readonly Color BgTopbar = ColorTranslator.FromHtml("#19191c");
        public static readonly Color BgTopbarTop = ColorTranslator.FromHtml("#1d1d21");
        public static readonly Color BgTopbarBot = ColorTranslator.FromHtml("#17171a");
        public static readonly Color BgCanvas = ColorTranslator.FromHtml("#131316");
        public static readonly Color BgSidebar = ColorTranslator.FromHtml("#17171a");
        public static readonly Color BgCard = ColorTranslator.FromHtml("#1e1e22");
        public static readonly Color BgCardInner = ColorTranslator.FromHtml("#17171a");
        public static readonly Color BgElevated = ColorTranslator.FromHtml("#1b1b1f");
        public static readonly Color BgTableHead = ColorTranslator.FromHtml("#18181c");
        public static readonly Color BgAltRow = ColorTranslator.FromHtml("#16161a");
        public static readonly Color BgInput = ColorTranslator.FromHtml("#131316");
        public static readonly Color BgPill = ColorTranslator.FromHtml("#1b1b1f");
        public static readonly Color BgPillActive = ColorTranslator.FromHtml("#27272c");
        public static readonly Color BgBtnSec = ColorTranslator.FromHtml("#26262b");
        public static readonly Color BgBtnSecTop = ColorTranslator.FromHtml("#2a2a30");
        public static readonly Color BgBtnSecBot = ColorTranslator.FromHtml("#222227");
        public static readonly Color BgBtnSecHoverTop = ColorTranslator.FromHtml("#323239");
        public static readonly Color BgBtnSecHoverBot = ColorTranslator.FromHtml("#29292f");
        public static readonly Color BgSidebarActiveTop = ColorTranslator.FromHtml("#2d2d32");
        public static readonly Color BgSidebarActiveBot = ColorTranslator.FromHtml("#242429");

        // Bordas e textos zinc/prata
        public static readonly Color GrayDark = ColorTranslator.FromHtml("#2b2b30");
        public static readonly Color BorderCard = ColorTranslator.FromHtml("#343439");
        public static readonly Color GrayMid = ColorTranslator.FromHtml("#3f3f46");
        public static readonly Color BorderStrong = ColorTranslator.FromHtml("#4f4f58");
        public static readonly Color BorderFocus = ColorTranslator.FromHtml("#63636e");
        public static readonly Color TextMuted = ColorTranslator.FromHtml("#71717a");
        public static readonly Color TextSecondary = ColorTranslator.FromHtml("#a1a1aa");
        public static readonly Color TextSoft = ColorTranslator.FromHtml("#d4d4d8");
        public static readonly Color TextPrimary = ColorTranslator.FromHtml("#f4f4f5");

        // Acentos prata escovado (botões primários e destaques)
        public static readonly Color SilverTop = ColorTranslator.FromHtml("#8f8f98");
        public static readonly Color SilverBot = ColorTranslator.FromHtml("#62626a");
        public static readonly Color SilverHoverTop = ColorTranslator.FromHtml("#9e9ea7");
        public static readonly Color SilverHoverBot = ColorTranslator.FromHtml("#707079");
        public static readonly Color SilverPressTop = ColorTranslator.FromHtml("#7a7a84");
        public static readonly Color SilverPressBot = ColorTranslator.FromHtml("#55555d");
        public static readonly Color Olive = ColorTranslator.FromHtml("#787881");
        public static readonly Color OliveMid = ColorTranslator.FromHtml("#62626a");
        public static readonly Color OliveDeep = ColorTranslator.FromHtml("#27272c");
        public static readonly Color OliveHover = ColorTranslator.FromHtml("#878790");
        public static readonly Color OliveText = ColorTranslator.FromHtml("#e4e4e7");
        public static readonly Color OnAccent = ColorTranslator.FromHtml("#ffffff");
        public static readonly Color AccentBorder = ColorTranslator.FromHtml("#a3a3ab");
        public static readonly Color AccentBorderHover = ColorTranslator.FromHtml("#bcbcc4");
        public static readonly Color SoftAccentHover = ColorTranslator.FromHtml("#323239");
        public static readonly Color OliveBorderSoft = Color.FromArgb(140, 165, 165, 175);
        public static readonly Color OliveGlowSoft = Color.FromArgb(20, 200, 200, 210);
        public static readonly Color NavDot = ColorTranslator.FromHtml("#b8b8c2");

        // Sutil vermelho escuro apenas para hover do botão fechar
        public static readonly Color CloseHover = ColorTranslator.FromHtml("#5a2326");
        public static readonly Color CloseHoverIcon = ColorTranslator.FromHtml("#fca5a5");

        public static void FillPrimaryGradient(Graphics g, GraphicsPath path, Rectangle rect, bool hover, bool pressed) {
            if (rect.Width <= 0 || rect.Height <= 0) return;
            Color top = pressed ? SilverPressTop : (hover ? SilverHoverTop : SilverTop);
            Color bot = pressed ? SilverPressBot : (hover ? SilverHoverBot : SilverBot);
            using (LinearGradientBrush lg = new LinearGradientBrush(
                new Rectangle(rect.X, rect.Y, Math.Max(1, rect.Width), Math.Max(1, rect.Height + 1)),
                top, bot, LinearGradientMode.Vertical)) {
                lg.WrapMode = WrapMode.TileFlipXY;
                g.FillPath(lg, path);
            }
            if (!pressed && rect.Height >= 10) {
                GraphicsState st = g.Save();
                g.SetClip(path);
                using (Pen hi = new Pen(Color.FromArgb(48, 255, 255, 255), 1f)) {
                    g.DrawLine(hi, rect.X + 1, rect.Y + 1, rect.Right - 1, rect.Y + 1);
                }
                g.Restore(st);
            }
        }

        public static void FillSecondaryGradient(Graphics g, GraphicsPath path, Rectangle rect, bool hover, bool pressed, bool elevated) {
            if (rect.Width <= 0 || rect.Height <= 0) return;
            Color top = pressed ? BgPillActive : (hover ? BgBtnSecHoverTop : (elevated ? ColorTranslator.FromHtml("#313138") : BgBtnSecTop));
            Color bot = pressed ? BgBtnSecBot : (hover ? BgBtnSecHoverBot : (elevated ? ColorTranslator.FromHtml("#26262c") : BgBtnSecBot));
            using (LinearGradientBrush lg = new LinearGradientBrush(
                new Rectangle(rect.X, rect.Y, Math.Max(1, rect.Width), Math.Max(1, rect.Height + 1)),
                top, bot, LinearGradientMode.Vertical)) {
                lg.WrapMode = WrapMode.TileFlipXY;
                g.FillPath(lg, path);
            }
        }

        public static void FillTopbarBackground(Graphics g, Rectangle bounds) {
            if (bounds.Width <= 0 || bounds.Height <= 0) return;
            SmoothingMode prev = g.SmoothingMode;
            g.SmoothingMode = SmoothingMode.None;
            using (LinearGradientBrush lg = new LinearGradientBrush(
                new Rectangle(bounds.X, bounds.Y, Math.Max(1, bounds.Width), Math.Max(1, bounds.Height)),
                BgTopbarTop, BgTopbarBot, LinearGradientMode.Vertical)) {
                lg.WrapMode = WrapMode.TileFlipXY;
                g.FillRectangle(lg, bounds);
            }
            g.SmoothingMode = prev;
        }

        public static void FillTopbarSlice(Graphics g, Control c, Rectangle client) {
            if (client.Width <= 0 || client.Height <= 0) return;
            SmoothingMode prev = g.SmoothingMode;
            g.SmoothingMode = SmoothingMode.None;
            if (c != null && c.Parent != null && c.Parent.Height > 0 &&
                string.Equals(c.Parent.Tag as string, "was-topbar", StringComparison.Ordinal)) {
                Rectangle full = new Rectangle(0, -c.Top, Math.Max(1, client.Width), Math.Max(1, c.Parent.Height));
                using (LinearGradientBrush lg = new LinearGradientBrush(full, BgTopbarTop, BgTopbarBot, LinearGradientMode.Vertical)) {
                    lg.WrapMode = WrapMode.TileFlipXY;
                    g.FillRectangle(lg, client);
                }
                g.SmoothingMode = prev;
                return;
            }
            using (SolidBrush sb = new SolidBrush(BgTopbar)) g.FillRectangle(sb, client);
            g.SmoothingMode = prev;
        }

        public static Font FontUI(float size, FontStyle style) {
            return new Font("Segoe UI", size, style, GraphicsUnit.Point);
        }

        private static readonly ConditionalWeakTable<Control, Font> LockedFonts = new ConditionalWeakTable<Control, Font>();
        private static readonly ConditionalWeakTable<Control, object> LockInProgress = new ConditionalWeakTable<Control, object>();

        // Impede que MaterialSkinManager sobrescreva a fonte de controles do novo shell com Roboto 14px
        public static void LockFont(Control c, Font font) {
            if (c == null || font == null) return;
            Font existing;
            bool hooked = LockedFonts.TryGetValue(c, out existing);
            if (hooked) LockedFonts.Remove(c);
            LockedFonts.Add(c, font);
            try {
                LockInProgress.Remove(c);
                LockInProgress.Add(c, new object());
                c.Font = font;
            } finally {
                LockInProgress.Remove(c);
            }
            if (!hooked) {
                c.FontChanged += delegate {
                    object busy;
                    if (LockInProgress.TryGetValue(c, out busy)) return;
                    Font want;
                    if (LockedFonts.TryGetValue(c, out want) && !ReferenceEquals(c.Font, want)) {
                        Font cur = c.Font;
                        if (cur != null && cur.Unit == GraphicsUnit.Point &&
                            string.Equals(cur.FontFamily.Name, "Segoe UI", StringComparison.OrdinalIgnoreCase)) {
                            LockedFonts.Remove(c);
                            LockedFonts.Add(c, cur);
                            return;
                        }
                        try {
                            LockInProgress.Add(c, new object());
                            c.Font = want;
                        } catch { } finally {
                            LockInProgress.Remove(c);
                        }
                    }
                };
            }
        }

        public static void LockFontTree(Control root) {
            if (root == null || root.IsDisposed) return;
            if (root is Label || root is OlivePillButton || root is SidebarNavButton || root is ContactLinkRow) {
                Font f = root.Font;
                if (f != null && f.Unit == GraphicsUnit.Point && string.Equals(f.FontFamily.Name, "Segoe UI", StringComparison.OrdinalIgnoreCase)) {
                    LockFont(root, f);
                }
                Label lbl = root as Label;
                if (lbl != null) lbl.UseMnemonic = false;
            }
            SearchPillBox spb = root as SearchPillBox;
            if (spb != null) LockFont(spb.Input, FontUI(8.8f, FontStyle.Regular));
            foreach (Control ch in root.Controls) {
                if (ch.GetType().Namespace == "WasVisual" || ch is Panel || ch is Label) {
                    string fn = ch.GetType().FullName ?? "";
                    if (!fn.StartsWith("MaterialSkin.", StringComparison.Ordinal)) {
                        LockFontTree(ch);
                    }
                }
            }
        }

        public static GraphicsPath RoundedRect(Rectangle bounds, int radius) {
            GraphicsPath path = new GraphicsPath();
            if (bounds.Width <= 0 || bounds.Height <= 0) return path;
            int r = Math.Max(0, Math.Min(radius, Math.Min(bounds.Width, bounds.Height) / 2));
            if (r == 0) {
                path.AddRectangle(bounds);
                return path;
            }
            int d = r * 2;
            Rectangle arc = new Rectangle(bounds.Location, new Size(d, d));
            path.AddArc(arc, 180, 90);
            arc.X = bounds.Right - d;
            path.AddArc(arc, 270, 90);
            arc.Y = bounds.Bottom - d;
            path.AddArc(arc, 0, 90);
            arc.X = bounds.Left;
            path.AddArc(arc, 90, 90);
            path.CloseFigure();
            return path;
        }

        public static GraphicsPath RoundedRectF(RectangleF bounds, float radius) {
            GraphicsPath path = new GraphicsPath();
            if (bounds.Width <= 0 || bounds.Height <= 0) return path;
            float r = Math.Max(0f, Math.Min(radius, Math.Min(bounds.Width, bounds.Height) / 2f));
            if (r < 0.5f) {
                path.AddRectangle(bounds);
                return path;
            }
            float d = r * 2f;
            path.AddArc(bounds.X, bounds.Y, d, d, 180, 90);
            path.AddArc(bounds.Right - d, bounds.Y, d, d, 270, 90);
            path.AddArc(bounds.Right - d, bounds.Bottom - d, d, d, 0, 90);
            path.AddArc(bounds.X, bounds.Bottom - d, d, d, 90, 90);
            path.CloseFigure();
            return path;
        }

        public static void EnableDoubleBuffer(Control c) {
            if (c == null) return;
            try {
                var prop = typeof(Control).GetProperty("DoubleBuffered",
                    System.Reflection.BindingFlags.Instance | System.Reflection.BindingFlags.NonPublic);
                if (prop != null) prop.SetValue(c, true, null);
            } catch { }
        }
    }

    internal enum WasIconKind {
        None,
        Send,
        Users,
        Grid,
        Calendar,
        Key,
        Settings,
        Support,
        Globe,
        Search,
        Plus,
        Upload,
        Download,
        Filter,
        Trash,
        Save,
        Folder,
        Play,
        Minimize,
        Maximize,
        Restore,
        Close,
        ChevronDown,
        Check,
        External,
        Phone,
        Mail,
        Chat,
        User,
        Wrench
    }

    internal static class WasIcons {
        public static void Draw(Graphics g, WasIconKind kind, RectangleF r, Color color, float strokeWidth) {
            if (kind == WasIconKind.None) return;
            SmoothingMode prev = g.SmoothingMode;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using (Pen p = new Pen(color, strokeWidth))
            using (SolidBrush b = new SolidBrush(color)) {
                p.StartCap = LineCap.Round;
                p.EndCap = LineCap.Round;
                p.LineJoin = LineJoin.Round;
                float x = r.X, y = r.Y, w = r.Width, h = r.Height;
                switch (kind) {
                    case WasIconKind.Send: {
                        PointF[] pts = new PointF[] {
                            new PointF(x + w * 0.92f, y + h * 0.12f),
                            new PointF(x + w * 0.08f, y + h * 0.48f),
                            new PointF(x + w * 0.44f, y + h * 0.60f),
                            new PointF(x + w * 0.56f, y + h * 0.92f)
                        };
                        g.DrawPolygon(p, pts);
                        g.DrawLine(p, x + w * 0.90f, y + h * 0.14f, x + w * 0.44f, y + h * 0.60f);
                        break;
                    }
                    case WasIconKind.Users: {
                        g.DrawEllipse(p, x + w * 0.24f, y + h * 0.16f, w * 0.34f, h * 0.34f);
                        g.DrawArc(p, x + w * 0.06f, y + h * 0.56f, w * 0.70f, h * 0.50f, 200, 140);
                        g.DrawArc(p, x + w * 0.56f, y + h * 0.20f, w * 0.28f, h * 0.28f, -70, 150);
                        g.DrawArc(p, x + w * 0.52f, y + h * 0.58f, w * 0.44f, h * 0.44f, 225, 110);
                        break;
                    }
                    case WasIconKind.Grid: {
                        float cw = w * 0.38f, ch = h * 0.38f;
                        float g2 = w * 0.54f;
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.08f, y + h * 0.08f, cw, ch), 2.2f);
                        DrawRoundRect(g, p, new RectangleF(x + g2, y + h * 0.08f, cw, ch), 2.2f);
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.08f, y + g2, cw, ch), 2.2f);
                        DrawRoundRect(g, p, new RectangleF(x + g2, y + g2, cw, ch), 2.2f);
                        break;
                    }
                    case WasIconKind.Calendar: {
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.10f, y + h * 0.22f, w * 0.80f, h * 0.68f), 2.5f);
                        g.DrawLine(p, x + w * 0.32f, y + h * 0.10f, x + w * 0.32f, y + h * 0.30f);
                        g.DrawLine(p, x + w * 0.68f, y + h * 0.10f, x + w * 0.68f, y + h * 0.30f);
                        g.DrawLine(p, x + w * 0.12f, y + h * 0.44f, x + w * 0.88f, y + h * 0.44f);
                        break;
                    }
                    case WasIconKind.Key: {
                        g.DrawEllipse(p, x + w * 0.10f, y + h * 0.28f, w * 0.40f, h * 0.40f);
                        g.DrawLine(p, x + w * 0.50f, y + h * 0.48f, x + w * 0.90f, y + h * 0.48f);
                        g.DrawLine(p, x + w * 0.74f, y + h * 0.48f, x + w * 0.74f, y + h * 0.66f);
                        g.DrawLine(p, x + w * 0.88f, y + h * 0.48f, x + w * 0.88f, y + h * 0.62f);
                        break;
                    }
                    case WasIconKind.Settings: {
                        float cx = x + w / 2f, cy = y + h / 2f;
                        float rOut = w * 0.42f, rIn = w * 0.30f;
                        for (int i = 0; i < 8; i++) {
                            double a = i * Math.PI / 4.0;
                            float x1 = cx + (float)(Math.Cos(a) * rIn);
                            float y1 = cy + (float)(Math.Sin(a) * rIn);
                            float x2 = cx + (float)(Math.Cos(a) * rOut);
                            float y2 = cy + (float)(Math.Sin(a) * rOut);
                            g.DrawLine(p, x1, y1, x2, y2);
                        }
                        g.DrawEllipse(p, cx - rIn, cy - rIn, rIn * 2f, rIn * 2f);
                        g.DrawEllipse(p, cx - w * 0.13f, cy - h * 0.13f, w * 0.26f, h * 0.26f);
                        break;
                    }
                    case WasIconKind.Support: {
                        g.DrawEllipse(p, x + w * 0.10f, y + h * 0.10f, w * 0.80f, h * 0.80f);
                        g.DrawArc(p, x + w * 0.34f, y + h * 0.28f, w * 0.32f, h * 0.26f, 195, 235);
                        g.DrawLine(p, x + w * 0.50f, y + h * 0.54f, x + w * 0.50f, y + h * 0.60f);
                        g.FillEllipse(b, x + w * 0.45f, y + h * 0.68f, w * 0.10f, h * 0.10f);
                        break;
                    }
                    case WasIconKind.Globe: {
                        g.DrawEllipse(p, x + w * 0.10f, y + h * 0.10f, w * 0.80f, h * 0.80f);
                        g.DrawEllipse(p, x + w * 0.30f, y + h * 0.10f, w * 0.40f, h * 0.80f);
                        g.DrawLine(p, x + w * 0.12f, y + h * 0.50f, x + w * 0.88f, y + h * 0.50f);
                        break;
                    }
                    case WasIconKind.Search: {
                        g.DrawEllipse(p, x + w * 0.12f, y + h * 0.12f, w * 0.56f, h * 0.56f);
                        g.DrawLine(p, x + w * 0.60f, y + h * 0.60f, x + w * 0.88f, y + h * 0.88f);
                        break;
                    }
                    case WasIconKind.Plus: {
                        g.DrawLine(p, x + w * 0.50f, y + h * 0.18f, x + w * 0.50f, y + h * 0.82f);
                        g.DrawLine(p, x + w * 0.18f, y + h * 0.50f, x + w * 0.82f, y + h * 0.50f);
                        break;
                    }
                    case WasIconKind.Upload: {
                        g.DrawLine(p, x + w * 0.50f, y + h * 0.18f, x + w * 0.50f, y + h * 0.66f);
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.30f, y + h * 0.36f),
                            new PointF(x + w * 0.50f, y + h * 0.16f),
                            new PointF(x + w * 0.70f, y + h * 0.36f)
                        });
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.16f, y + h * 0.66f),
                            new PointF(x + w * 0.16f, y + h * 0.84f),
                            new PointF(x + w * 0.84f, y + h * 0.84f),
                            new PointF(x + w * 0.84f, y + h * 0.66f)
                        });
                        break;
                    }
                    case WasIconKind.Download: {
                        g.DrawLine(p, x + w * 0.50f, y + h * 0.16f, x + w * 0.50f, y + h * 0.64f);
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.30f, y + h * 0.46f),
                            new PointF(x + w * 0.50f, y + h * 0.66f),
                            new PointF(x + w * 0.70f, y + h * 0.46f)
                        });
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.16f, y + h * 0.66f),
                            new PointF(x + w * 0.16f, y + h * 0.84f),
                            new PointF(x + w * 0.84f, y + h * 0.84f),
                            new PointF(x + w * 0.84f, y + h * 0.66f)
                        });
                        break;
                    }
                    case WasIconKind.Save: {
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.14f, y + h * 0.14f, w * 0.72f, h * 0.72f), 2f);
                        g.DrawRectangle(p, x + w * 0.30f, y + h * 0.14f, w * 0.36f, h * 0.24f);
                        g.DrawRectangle(p, x + w * 0.28f, y + h * 0.56f, w * 0.44f, h * 0.30f);
                        break;
                    }
                    case WasIconKind.Folder: {
                        PointF[] pts = new PointF[] {
                            new PointF(x + w * 0.12f, y + h * 0.24f),
                            new PointF(x + w * 0.42f, y + h * 0.24f),
                            new PointF(x + w * 0.52f, y + h * 0.34f),
                            new PointF(x + w * 0.88f, y + h * 0.34f),
                            new PointF(x + w * 0.88f, y + h * 0.80f),
                            new PointF(x + w * 0.12f, y + h * 0.80f)
                        };
                        g.DrawPolygon(p, pts);
                        break;
                    }
                    case WasIconKind.Play: {
                        PointF[] pts = new PointF[] {
                            new PointF(x + w * 0.28f, y + h * 0.18f),
                            new PointF(x + w * 0.82f, y + h * 0.50f),
                            new PointF(x + w * 0.28f, y + h * 0.82f)
                        };
                        g.FillPolygon(b, pts);
                        break;
                    }
                    case WasIconKind.Minimize: {
                        g.DrawLine(p, x + w * 0.22f, y + h * 0.54f, x + w * 0.78f, y + h * 0.54f);
                        break;
                    }
                    case WasIconKind.Maximize: {
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.22f, y + h * 0.22f, w * 0.56f, h * 0.56f), 1.2f);
                        break;
                    }
                    case WasIconKind.Restore: {
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.20f, y + h * 0.34f, w * 0.48f, h * 0.48f), 1.0f);
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.34f, y + h * 0.34f),
                            new PointF(x + w * 0.34f, y + h * 0.20f),
                            new PointF(x + w * 0.82f, y + h * 0.20f),
                            new PointF(x + w * 0.82f, y + h * 0.68f),
                            new PointF(x + w * 0.68f, y + h * 0.68f)
                        });
                        break;
                    }
                    case WasIconKind.Close: {
                        g.DrawLine(p, x + w * 0.24f, y + h * 0.24f, x + w * 0.76f, y + h * 0.76f);
                        g.DrawLine(p, x + w * 0.76f, y + h * 0.24f, x + w * 0.24f, y + h * 0.76f);
                        break;
                    }
                    case WasIconKind.ChevronDown: {
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.22f, y + h * 0.36f),
                            new PointF(x + w * 0.50f, y + h * 0.66f),
                            new PointF(x + w * 0.78f, y + h * 0.36f)
                        });
                        break;
                    }
                    case WasIconKind.Check: {
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.18f, y + h * 0.54f),
                            new PointF(x + w * 0.40f, y + h * 0.76f),
                            new PointF(x + w * 0.82f, y + h * 0.26f)
                        });
                        break;
                    }
                    case WasIconKind.External: {
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.14f, y + h * 0.28f, w * 0.56f, h * 0.56f), 2f);
                        g.DrawLine(p, x + w * 0.48f, y + h * 0.50f, x + w * 0.86f, y + h * 0.14f);
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.60f, y + h * 0.14f),
                            new PointF(x + w * 0.86f, y + h * 0.14f),
                            new PointF(x + w * 0.86f, y + h * 0.40f)
                        });
                        break;
                    }
                    case WasIconKind.Filter: {
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.12f, y + h * 0.20f),
                            new PointF(x + w * 0.88f, y + h * 0.20f),
                            new PointF(x + w * 0.58f, y + h * 0.54f),
                            new PointF(x + w * 0.58f, y + h * 0.84f),
                            new PointF(x + w * 0.42f, y + h * 0.76f),
                            new PointF(x + w * 0.42f, y + h * 0.54f),
                            new PointF(x + w * 0.12f, y + h * 0.20f)
                        });
                        break;
                    }
                    case WasIconKind.Trash: {
                        g.DrawLine(p, x + w * 0.18f, y + h * 0.26f, x + w * 0.82f, y + h * 0.26f);
                        g.DrawLine(p, x + w * 0.36f, y + h * 0.14f, x + w * 0.64f, y + h * 0.14f);
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.26f, y + h * 0.26f),
                            new PointF(x + w * 0.30f, y + h * 0.84f),
                            new PointF(x + w * 0.70f, y + h * 0.84f),
                            new PointF(x + w * 0.74f, y + h * 0.26f)
                        });
                        break;
                    }
                    case WasIconKind.Phone: {
                        PointF[] pts = new PointF[] {
                            new PointF(x + w * 0.88f, y + h * 0.69f),
                            new PointF(x + w * 0.88f, y + h * 0.81f),
                            new PointF(x + w * 0.80f, y + h * 0.89f),
                            new PointF(x + w * 0.62f, y + h * 0.85f),
                            new PointF(x + w * 0.42f, y + h * 0.72f),
                            new PointF(x + w * 0.28f, y + h * 0.58f),
                            new PointF(x + w * 0.15f, y + h * 0.38f),
                            new PointF(x + w * 0.11f, y + h * 0.20f),
                            new PointF(x + w * 0.19f, y + h * 0.12f),
                            new PointF(x + w * 0.31f, y + h * 0.12f),
                            new PointF(x + w * 0.39f, y + h * 0.29f),
                            new PointF(x + w * 0.33f, y + h * 0.37f),
                            new PointF(x + w * 0.46f, y + h * 0.54f),
                            new PointF(x + w * 0.63f, y + h * 0.67f),
                            new PointF(x + w * 0.71f, y + h * 0.61f)
                        };
                        g.DrawPolygon(p, pts);
                        break;
                    }
                    case WasIconKind.Mail: {
                        DrawRoundRect(g, p, new RectangleF(x + w * 0.10f, y + h * 0.20f, w * 0.80f, h * 0.60f), 2.2f);
                        g.DrawLines(p, new PointF[] {
                            new PointF(x + w * 0.13f, y + h * 0.25f),
                            new PointF(x + w * 0.50f, y + h * 0.54f),
                            new PointF(x + w * 0.87f, y + h * 0.25f)
                        });
                        break;
                    }
                    case WasIconKind.Chat: {
                        PointF[] pts = new PointF[] {
                            new PointF(x + w * 0.14f, y + h * 0.24f),
                            new PointF(x + w * 0.22f, y + h * 0.16f),
                            new PointF(x + w * 0.78f, y + h * 0.16f),
                            new PointF(x + w * 0.86f, y + h * 0.24f),
                            new PointF(x + w * 0.86f, y + h * 0.64f),
                            new PointF(x + w * 0.78f, y + h * 0.72f),
                            new PointF(x + w * 0.38f, y + h * 0.72f),
                            new PointF(x + w * 0.16f, y + h * 0.86f),
                            new PointF(x + w * 0.20f, y + h * 0.68f),
                            new PointF(x + w * 0.14f, y + h * 0.62f)
                        };
                        g.DrawPolygon(p, pts);
                        break;
                    }
                    case WasIconKind.User: {
                        g.DrawEllipse(p, x + w * 0.30f, y + h * 0.14f, w * 0.40f, h * 0.40f);
                        g.DrawArc(p, x + w * 0.14f, y + h * 0.56f, w * 0.72f, h * 0.54f, 190, 160);
                        break;
                    }
                    case WasIconKind.Wrench: {
                        g.DrawArc(p, x + w * 0.48f, y + h * 0.10f, w * 0.40f, h * 0.40f, 35, 225);
                        g.DrawLine(p, x + w * 0.54f, y + h * 0.44f, x + w * 0.16f, y + h * 0.82f);
                        g.DrawLine(p, x + w * 0.16f, y + h * 0.82f, x + w * 0.24f, y + h * 0.90f);
                        g.DrawLine(p, x + w * 0.24f, y + h * 0.90f, x + w * 0.62f, y + h * 0.52f);
                        g.DrawLine(p, x + w * 0.64f, y + h * 0.26f, x + w * 0.78f, y + h * 0.40f);
                        break;
                    }
                }
            }
            g.SmoothingMode = prev;
        }

        private static void DrawRoundRect(Graphics g, Pen p, RectangleF r, float radius) {
            using (GraphicsPath gp = WasPalette.RoundedRectF(r, radius)) {
                g.DrawPath(p, gp);
            }
        }
    }

    internal class RoundedCardPanel : Panel {
        public int CornerRadius { get; set; }
        public Color FillColor { get; set; }
        public Color BorderColor { get; set; }
        public Color BottomAccentColor { get; set; }
        public bool ShowBottomAccent { get; set; }
        public Color ParentCanvasColor { get; set; }

        public RoundedCardPanel() {
            CornerRadius = 12;
            FillColor = WasPalette.BgCard;
            BorderColor = WasPalette.BorderCard;
            BottomAccentColor = WasPalette.Olive;
            ParentCanvasColor = WasPalette.BgCanvas;
            BackColor = WasPalette.BgCard;
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnPaintBackground(PaintEventArgs e) {
            Color outer = (!ParentCanvasColor.IsEmpty && ParentCanvasColor != Color.Transparent)
                ? ParentCanvasColor
                : (Parent != null && Parent.BackColor != Color.Transparent ? Parent.BackColor : WasPalette.BgCanvas);
            e.Graphics.SmoothingMode = SmoothingMode.None;
            e.Graphics.PixelOffsetMode = PixelOffsetMode.Default;
            using (SolidBrush bg = new SolidBrush(outer)) {
                e.Graphics.FillRectangle(bg, -1, -1, Width + 2, Height + 2);
            }
        }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            Rectangle rect = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = WasPalette.RoundedRect(rect, CornerRadius)) {
                using (SolidBrush fill = new SolidBrush(FillColor)) {
                    g.FillPath(fill, path);
                }
                if (Height > 12) {
                    GraphicsState hst = g.Save();
                    g.SetClip(path);
                    using (Pen hi = new Pen(Color.FromArgb(10, 255, 255, 255), 1f)) {
                        g.DrawLine(hi, 1, 1, Width - 2, 1);
                    }
                    g.Restore(hst);
                }
                if (ShowBottomAccent && Height > 24) {
                    GraphicsState st = g.Save();
                    g.SetClip(path);
                    Rectangle glow = new Rectangle(0, Height - 28, Width, 28);
                    using (LinearGradientBrush lg = new LinearGradientBrush(
                        glow, Color.FromArgb(0, BottomAccentColor),
                        Color.FromArgb(18, BottomAccentColor), LinearGradientMode.Vertical)) {
                        lg.WrapMode = WrapMode.TileFlipXY;
                        g.SmoothingMode = SmoothingMode.None;
                        g.FillRectangle(lg, glow);
                        g.SmoothingMode = SmoothingMode.AntiAlias;
                    }
                    g.Restore(st);
                }
                using (Pen pen = new Pen(BorderColor, 1f)) {
                    g.DrawPath(pen, path);
                }
            }
        }
    }

    internal enum PillVariant {
        PrimaryOlive,
        SoftOlive,
        GhostGray,
        SubtleTab,
        BadgeOlive,
        UnderlineTab,
        TopAction,
        SectionPill,
        LangSelect,
        FlatTool
    }

    internal class OlivePillButton : Control {
        private bool _hover;
        private bool _pressed;
        private bool _active;
        private bool _hasDot;

        public PillVariant Variant { get; set; }
        public WasIconKind Icon { get; set; }
        public WasIconKind RightIcon { get; set; }
        public int CornerRadius { get; set; }
        public bool IsActive {
            get { return _active; }
            set { if (_active != value) { _active = value; Invalidate(); } }
        }
        public bool HasDot {
            get { return _hasDot; }
            set { if (_hasDot != value) { _hasDot = value; Invalidate(); } }
        }
        public Color OuterBackColor { get; set; }

        public OlivePillButton() {
            Variant = PillVariant.GhostGray;
            Icon = WasIconKind.None;
            RightIcon = WasIconKind.None;
            CornerRadius = 8;
            OuterBackColor = Color.Empty;
            Cursor = Cursors.Hand;
            SetUiFont(8.6f, FontStyle.Regular);
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw |
                     ControlStyles.SupportsTransparentBackColor, true);
            BackColor = Color.Transparent;
        }

        public void SetUiFont(float pt, FontStyle style) {
            WasPalette.LockFont(this, WasPalette.FontUI(pt, style));
        }

        protected override void OnMouseEnter(EventArgs e) { _hover = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { _hover = false; _pressed = false; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnMouseDown(MouseEventArgs e) { if (e.Button == MouseButtons.Left) { _pressed = true; Invalidate(); } base.OnMouseDown(e); }
        protected override void OnMouseUp(MouseEventArgs e) { _pressed = false; Invalidate(); base.OnMouseUp(e); }
        protected override void OnTextChanged(EventArgs e) { Invalidate(); base.OnTextChanged(e); }

        protected override void OnPaintBackground(PaintEventArgs e) {
            e.Graphics.SmoothingMode = SmoothingMode.None;
            e.Graphics.PixelOffsetMode = PixelOffsetMode.Default;
            if (Parent != null && string.Equals(Parent.Tag as string, "was-topbar", StringComparison.Ordinal)) {
                WasPalette.FillTopbarSlice(e.Graphics, this, ClientRectangle);
                return;
            }
            Color outer = OuterBackColor.IsEmpty ? (Parent != null ? Parent.BackColor : WasPalette.BgCanvas) : OuterBackColor;
            if (outer == Color.Transparent) outer = WasPalette.BgCanvas;
            using (SolidBrush b = new SolidBrush(outer)) e.Graphics.FillRectangle(b, -1, -1, Width + 2, Height + 2);
        }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

            if (Variant == PillVariant.UnderlineTab) {
                string utxt = Text ?? "";
                Color ufg = _active ? Color.White : (_hover ? WasPalette.OliveText : WasPalette.TextSecondary);
                using (Font uf = WasPalette.FontUI(Font.SizeInPoints, _active ? FontStyle.Bold : FontStyle.Regular)) {
                    TextFormatFlags mf = TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;
                    Size usz = TextRenderer.MeasureText(g, utxt, uf, new Size(Math.Max(Width, 200), Height), mf);
                    int dotSpace = _hasDot ? 10 : 0;
                    int total = usz.Width + dotSpace;
                    int sx = Math.Max(2, (Width - total) / 2);
                    int avail = Math.Max(8, Width - sx - dotSpace - 2);
                    TextRenderer.DrawText(g, utxt, uf, new Rectangle(sx, 0, avail, Height - 3), ufg,
                        TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
                    if (_hasDot) {
                        int dx = Math.Min(Width - 7, sx + Math.Min(usz.Width, avail) + 4);
                        using (SolidBrush db = new SolidBrush(_active ? Color.White : ColorTranslator.FromHtml("#9ca3af"))) {
                            g.FillEllipse(db, dx, (Height - 3) / 2 - 2, 5, 5);
                        }
                    }
                }
                if (_active) {
                    g.SmoothingMode = SmoothingMode.None;
                    using (SolidBrush lb = new SolidBrush(WasPalette.OliveText)) {
                        g.FillRectangle(lb, 2, Height - 2, Math.Max(4, Width - 4), 2);
                    }
                    g.SmoothingMode = SmoothingMode.AntiAlias;
                }
                return;
            }

            Rectangle rect = new Rectangle(0, 0, Width - 1, Height - 1);
            int r = CornerRadius >= 500 ? Height / 2 : CornerRadius;
            Color fg = WasPalette.OliveText;
            Color iconFg = Color.Empty;

            if (Variant == PillVariant.PrimaryOlive) {
                Color border = _hover ? WasPalette.AccentBorderHover : WasPalette.AccentBorder;
                fg = WasPalette.OnAccent;
                using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                    WasPalette.FillPrimaryGradient(g, path, rect, _hover, _pressed);
                    using (Pen pen = new Pen(border, 1f)) g.DrawPath(pen, path);
                }
            } else if (Variant == PillVariant.SoftOlive || Variant == PillVariant.GhostGray) {
                bool elev = (Variant == PillVariant.SoftOlive);
                Color border = _hover ? WasPalette.BorderStrong : (elev ? WasPalette.BorderStrong : WasPalette.BorderCard);
                fg = _hover ? Color.White : (elev ? WasPalette.TextPrimary : WasPalette.OliveText);
                using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                    WasPalette.FillSecondaryGradient(g, path, rect, _hover, _pressed, elev);
                    using (Pen pen = new Pen(border, 1f)) g.DrawPath(pen, path);
                }
            } else if (Variant == PillVariant.TopAction) {
                fg = _hover ? Color.White : WasPalette.TextSoft;
                iconFg = _hover ? WasPalette.TextPrimary : WasPalette.TextSecondary;
                if (_hover || _pressed) {
                    using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                        using (SolidBrush sb = new SolidBrush(_pressed ? ColorTranslator.FromHtml("#2a2a30") : ColorTranslator.FromHtml("#242429"))) g.FillPath(sb, path);
                        using (Pen pen = new Pen(ColorTranslator.FromHtml("#2e2e35"), 1f)) g.DrawPath(pen, path);
                    }
                }
            } else if (Variant == PillVariant.FlatTool) {
                fg = _hover ? Color.White : WasPalette.TextSoft;
                if (_hover || _pressed) {
                    using (GraphicsPath path = WasPalette.RoundedRect(rect, 5)) {
                        using (SolidBrush sb = new SolidBrush(_pressed ? ColorTranslator.FromHtml("#303038") : ColorTranslator.FromHtml("#27272e"))) g.FillPath(sb, path);
                    }
                }
            } else if (Variant == PillVariant.LangSelect) {
                Color fill = _hover ? ColorTranslator.FromHtml("#242429") : WasPalette.BgTopbarTop;
                Color border = _hover ? WasPalette.BorderStrong : WasPalette.BorderCard;
                fg = WasPalette.OliveText;
                using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                    using (SolidBrush sb = new SolidBrush(fill)) g.FillPath(sb, path);
                    using (Pen pen = new Pen(border, 1f)) g.DrawPath(pen, path);
                }
            } else if (Variant == PillVariant.SectionPill) {
                Color fill = _active ? WasPalette.BgPillActive : (_hover ? ColorTranslator.FromHtml("#232328") : WasPalette.BgPill);
                Color border = _active ? WasPalette.BorderFocus : (_hover ? WasPalette.GrayMid : WasPalette.GrayDark);
                fg = _active ? Color.White : (_hover ? WasPalette.OliveText : WasPalette.TextSecondary);
                using (GraphicsPath path = WasPalette.RoundedRect(rect, Height / 2)) {
                    using (SolidBrush sb = new SolidBrush(fill)) g.FillPath(sb, path);
                    using (Pen pen = new Pen(border, 1f)) g.DrawPath(pen, path);
                }
            } else if (Variant == PillVariant.BadgeOlive) {
                fg = WasPalette.OliveText;
                using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                    using (SolidBrush sb = new SolidBrush(WasPalette.BgPillActive)) g.FillPath(sb, path);
                    using (Pen pen = new Pen(WasPalette.GrayMid, 1f)) g.DrawPath(pen, path);
                }
            } else { // SubtleTab
                Color fill = _active ? WasPalette.BgPillActive : (_pressed ? WasPalette.GrayDark : (_hover ? ColorTranslator.FromHtml("#232328") : WasPalette.BgPill));
                Color border = _active ? WasPalette.BorderFocus : (_hover ? WasPalette.GrayMid : WasPalette.GrayDark);
                fg = _active ? WasPalette.TextPrimary : (_hover ? WasPalette.TextPrimary : WasPalette.TextSecondary);
                using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                    using (SolidBrush sb = new SolidBrush(fill)) g.FillPath(sb, path);
                    using (Pen pen = new Pen(border, 1f)) g.DrawPath(pen, path);
                }
            }

            if (iconFg.IsEmpty) iconFg = fg;
            float iconSize = Math.Min(13f, Height - 12f);
            bool hasLeft = Icon != WasIconKind.None && iconSize >= 6f;
            bool hasRight = RightIcon != WasIconKind.None && iconSize >= 6f;
            string txt = Text ?? "";
            TextFormatFlags measureFlags = TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;
            Size textSize = txt.Length > 0
                ? TextRenderer.MeasureText(g, txt, Font, new Size(Math.Max(Width, 400), Height), measureFlags)
                : Size.Empty;

            float totalW = textSize.Width + (hasLeft ? iconSize + 6f : 0f) + (hasRight ? iconSize + 6f : 0f);
            float startX = (Width - totalW) / 2f;
            if (startX < 4f) startX = 4f;

            if (hasLeft) {
                WasIcons.Draw(g, Icon, new RectangleF(startX, (Height - iconSize) / 2f, iconSize, iconSize), iconFg, 1.55f);
                startX += iconSize + 6f;
            }
            if (txt.Length > 0) {
                int avail = Width - (int)startX - (hasRight ? (int)iconSize + 8 : 4);
                if (avail < 8) avail = Width - 6;
                Rectangle tr = new Rectangle((int)startX, 0, avail, Height);
                TextRenderer.DrawText(g, txt, Font, tr, fg,
                    TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
                startX += Math.Min(textSize.Width, avail) + 5f;
            }
            if (hasRight) {
                float rx = Math.Min(Width - iconSize - 6f, startX);
                WasIcons.Draw(g, RightIcon, new RectangleF(rx, (Height - iconSize) / 2f, iconSize, iconSize), iconFg, 1.5f);
            }
        }
    }

    internal class SidebarNavButton : Control {
        private bool _hover;
        private bool _active;

        public WasIconKind Icon { get; set; }
        public bool IsActive {
            get { return _active; }
            set { if (_active != value) { _active = value; Invalidate(); } }
        }

        public SidebarNavButton() {
            Icon = WasIconKind.None;
            Cursor = Cursors.Hand;
            WasPalette.LockFont(this, WasPalette.FontUI(9.2f, FontStyle.Regular));
            BackColor = WasPalette.BgSidebar;
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnMouseEnter(EventArgs e) { _hover = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { _hover = false; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnTextChanged(EventArgs e) { Invalidate(); base.OnTextChanged(e); }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.None;
            g.PixelOffsetMode = PixelOffsetMode.Default;
            g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

            using (SolidBrush bg = new SolidBrush(WasPalette.BgSidebar)) {
                g.FillRectangle(bg, -1, -1, Width + 2, Height + 2);
            }
            g.SmoothingMode = SmoothingMode.AntiAlias;

            Rectangle rect = new Rectangle(0, 1, Width - 1, Height - 3);
            if (_active || _hover) {
                using (GraphicsPath path = WasPalette.RoundedRect(rect, 9)) {
                    if (_active) {
                        using (LinearGradientBrush lg = new LinearGradientBrush(
                            rect, WasPalette.BgSidebarActiveTop, WasPalette.BgSidebarActiveBot,
                            LinearGradientMode.Horizontal)) {
                            lg.WrapMode = WrapMode.TileFlipXY;
                            g.FillPath(lg, path);
                        }
                        GraphicsState st = g.Save();
                        g.SetClip(path);
                        using (Pen hi = new Pen(Color.FromArgb(16, 255, 255, 255), 1f)) {
                            g.DrawLine(hi, rect.X + 1, rect.Y + 1, rect.Right - 1, rect.Y + 1);
                        }
                        g.Restore(st);
                        using (Pen p = new Pen(ColorTranslator.FromHtml("#3e3e46"), 1f)) {
                            g.DrawPath(p, path);
                        }
                    } else {
                        using (SolidBrush sb = new SolidBrush(ColorTranslator.FromHtml("#202025"))) {
                            g.FillPath(sb, path);
                        }
                    }
                }
            }

            Color iconColor = _active ? WasPalette.TextPrimary : (_hover ? WasPalette.TextSoft : ColorTranslator.FromHtml("#8b8b94"));
            Color textColor = _active ? WasPalette.TextPrimary : (_hover ? WasPalette.OliveText : WasPalette.TextSecondary);
            WasIcons.Draw(g, Icon, new RectangleF(12, (Height - 16) / 2f, 16, 16), iconColor, 1.6f);

            using (Font f = WasPalette.FontUI(Font.SizeInPoints, _active ? FontStyle.Bold : FontStyle.Regular)) {
                Rectangle tr = new Rectangle(37, 0, Width - (_active ? 54 : 44), Height);
                TextRenderer.DrawText(g, Text ?? "", f, tr, textColor,
                    TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
            }

            if (_active) {
                int dx = Width - 16;
                int dy = Height / 2 - 3;
                using (SolidBrush halo = new SolidBrush(Color.FromArgb(50, 255, 255, 255))) {
                    g.FillEllipse(halo, dx - 2, dy - 2, 10, 10);
                }
                using (SolidBrush dot = new SolidBrush(WasPalette.NavDot)) {
                    g.FillEllipse(dot, dx, dy, 6, 6);
                }
            }
        }
    }

    internal class CircleIconButton : Control {
        private bool _hover;
        public WasIconKind Icon { get; set; }
        public bool IsCloseButton { get; set; }
        public bool DrawBorder { get; set; }
        public bool UseRoundedRect { get; set; }
        public int CornerRadius { get; set; }
        public Color OuterColor { get; set; }

        public CircleIconButton() {
            DrawBorder = true;
            CornerRadius = 6;
            OuterColor = WasPalette.BgSidebar;
            Cursor = Cursors.Hand;
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnMouseEnter(EventArgs e) { _hover = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { _hover = false; Invalidate(); base.OnMouseLeave(e); }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.None;
            g.PixelOffsetMode = PixelOffsetMode.Default;
            if (Parent != null && string.Equals(Parent.Tag as string, "was-topbar", StringComparison.Ordinal)) {
                WasPalette.FillTopbarSlice(g, this, ClientRectangle);
            } else {
                using (SolidBrush bg = new SolidBrush(OuterColor)) g.FillRectangle(bg, -1, -1, Width + 2, Height + 2);
            }
            g.SmoothingMode = SmoothingMode.AntiAlias;

            Rectangle rect = new Rectangle(1, 1, Width - 3, Height - 3);
            Color fill = DrawBorder ? WasPalette.BgElevated : Color.Transparent;
            if (_hover) {
                fill = IsCloseButton ? WasPalette.CloseHover : ColorTranslator.FromHtml("#2a2a31");
            }
            if (DrawBorder || _hover) {
                if (UseRoundedRect || !DrawBorder) {
                    using (GraphicsPath gp = WasPalette.RoundedRect(rect, CornerRadius)) {
                        using (SolidBrush fb = new SolidBrush(fill)) g.FillPath(fb, gp);
                        if (DrawBorder) {
                            using (Pen p = new Pen(_hover ? WasPalette.GrayMid : WasPalette.GrayDark, 1f)) g.DrawPath(p, gp);
                        }
                    }
                } else {
                    using (SolidBrush fb = new SolidBrush(fill)) g.FillEllipse(fb, rect);
                    using (Pen p = new Pen(_hover ? WasPalette.GrayMid : WasPalette.GrayDark, 1f)) g.DrawEllipse(p, rect);
                }
            }
            Color ic = _hover ? (IsCloseButton ? WasPalette.CloseHoverIcon : Color.White) : WasPalette.TextSecondary;
            float sz = Math.Min(12.5f, Math.Min(Width, Height) - 14f);
            WasIcons.Draw(g, Icon, new RectangleF((Width - sz) / 2f, (Height - sz) / 2f, sz, sz), ic, 1.6f);
        }
    }

    internal class SearchPillBox : Control {
        public readonly TextBox Input;
        private readonly string _placeholder;
        private bool _focused;
        private bool _showingPlaceholder;

        public event EventHandler QueryChanged;
        public event KeyEventHandler QueryKeyDown;

        public string QueryText {
            get { return _showingPlaceholder ? "" : (Input.Text ?? ""); }
            set {
                if (string.IsNullOrEmpty(value)) {
                    SetPlaceholder();
                } else {
                    _showingPlaceholder = false;
                    Input.ForeColor = WasPalette.TextPrimary;
                    Input.Text = value;
                }
            }
        }

        public SearchPillBox(string placeholder) {
            _placeholder = placeholder ?? "Ir para função...";
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
            BackColor = WasPalette.BgCanvas;
            Cursor = Cursors.IBeam;

            Input = new TextBox();
            Input.BorderStyle = BorderStyle.None;
            Input.BackColor = WasPalette.BgPill;
            Input.ForeColor = WasPalette.TextMuted;
            WasPalette.LockFont(Input, WasPalette.FontUI(8.4f, FontStyle.Regular));
            Input.GotFocus += delegate {
                _focused = true;
                if (_showingPlaceholder) {
                    _showingPlaceholder = false;
                    Input.Text = "";
                    Input.ForeColor = WasPalette.TextPrimary;
                }
                Invalidate();
            };
            Input.LostFocus += delegate {
                _focused = false;
                if (string.IsNullOrWhiteSpace(Input.Text)) SetPlaceholder();
                Invalidate();
            };
            Input.TextChanged += delegate {
                if (!_showingPlaceholder && QueryChanged != null) QueryChanged(this, EventArgs.Empty);
            };
            Input.KeyDown += delegate(object s, KeyEventArgs e) {
                if (QueryKeyDown != null) QueryKeyDown(this, e);
            };
            Controls.Add(Input);
            SetPlaceholder();
            Click += delegate { Input.Focus(); };
        }

        private void SetPlaceholder() {
            _showingPlaceholder = true;
            Input.ForeColor = WasPalette.TextMuted;
            Input.Text = _placeholder;
        }

        protected override void OnResize(EventArgs e) {
            base.OnResize(e);
            Input.Location = new Point(34, (Height - Input.Height) / 2);
            Input.Width = Math.Max(40, Width - 48);
        }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.None;
            g.PixelOffsetMode = PixelOffsetMode.Default;
            Color outer = Parent != null ? Parent.BackColor : WasPalette.BgCanvas;
            using (SolidBrush bg = new SolidBrush(outer)) g.FillRectangle(bg, -1, -1, Width + 2, Height + 2);
            g.SmoothingMode = SmoothingMode.AntiAlias;

            Rectangle rect = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = WasPalette.RoundedRect(rect, Height / 2)) {
                using (SolidBrush fb = new SolidBrush(WasPalette.BgPill)) g.FillPath(fb, path);
                using (Pen p = new Pen(_focused ? WasPalette.BorderFocus : WasPalette.GrayDark, 1f)) g.DrawPath(p, path);
            }
            WasIcons.Draw(g, WasIconKind.Search, new RectangleF(12, (Height - 12) / 2f, 12, 12),
                _focused ? WasPalette.OliveText : WasPalette.TextMuted, 1.5f);
        }
    }

    internal sealed class QrCodePanel : Control {
        public string[] Modules { get; set; }
        public int CornerRadius { get; set; }
        public Color OuterBackColor { get; set; }

        public QrCodePanel() {
            CornerRadius = 8;
            OuterBackColor = WasPalette.BgCard;
            BackColor = Color.White;
            Cursor = Cursors.Hand;
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnPaintBackground(PaintEventArgs e) {
            Color outer = OuterBackColor.IsEmpty ? (Parent != null ? Parent.BackColor : WasPalette.BgCard) : OuterBackColor;
            e.Graphics.SmoothingMode = SmoothingMode.None;
            e.Graphics.PixelOffsetMode = PixelOffsetMode.Default;
            using (SolidBrush bg = new SolidBrush(outer)) {
                e.Graphics.FillRectangle(bg, -1, -1, Width + 2, Height + 2);
            }
        }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            int side = Math.Min(Width, Height);
            int bx = (Width - side) / 2;
            int by = (Height - side) / 2;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using (GraphicsPath path = WasPalette.RoundedRect(new Rectangle(bx, by, side - 1, side - 1), CornerRadius)) {
                g.FillPath(Brushes.White, path);
            }
            if (Modules == null || Modules.Length == 0) return;
            int n = Modules.Length;
            int cell = Math.Max(1, side / (n + 8));
            int qrSide = n * cell;
            int ox = bx + (side - qrSide) / 2;
            int oy = by + (side - qrSide) / 2;
            g.SmoothingMode = SmoothingMode.None;
            g.PixelOffsetMode = PixelOffsetMode.Default;
            using (SolidBrush ink = new SolidBrush(Color.Black)) {
                for (int r = 0; r < n; r++) {
                    string row = Modules[r];
                    if (row == null) continue;
                    int cols = Math.Min(n, row.Length);
                    for (int c = 0; c < cols; c++) {
                        if (row[c] == '#') {
                            g.FillRectangle(ink, ox + c * cell, oy + r * cell, cell, cell);
                        }
                    }
                }
            }
        }
    }

    internal sealed class ContactLinkRow : Control {
        private bool _hover;
        public WasIconKind Icon { get; set; }
        public Color IconColor { get; set; }
        public Color OuterBackColor { get; set; }

        public ContactLinkRow() {
            Icon = WasIconKind.None;
            IconColor = WasPalette.Olive;
            OuterBackColor = WasPalette.BgCard;
            ForeColor = WasPalette.TextPrimary;
            Cursor = Cursors.Hand;
            WasPalette.LockFont(this, WasPalette.FontUI(9.0f, FontStyle.Regular));
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnMouseEnter(EventArgs e) { _hover = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { _hover = false; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnTextChanged(EventArgs e) { Invalidate(); base.OnTextChanged(e); }

        protected override void OnPaintBackground(PaintEventArgs e) {
            Color outer = OuterBackColor.IsEmpty ? (Parent != null ? Parent.BackColor : WasPalette.BgCard) : OuterBackColor;
            e.Graphics.SmoothingMode = SmoothingMode.None;
            e.Graphics.PixelOffsetMode = PixelOffsetMode.Default;
            using (SolidBrush bg = new SolidBrush(outer)) {
                e.Graphics.FillRectangle(bg, -1, -1, Width + 2, Height + 2);
            }
        }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;
            Color ic = _hover ? WasPalette.OliveText : IconColor;
            Color fg = _hover ? WasPalette.OliveText : ForeColor;
            float iconSize = 14f;
            float iy = (Height - iconSize) / 2f;
            int tx = 0;
            if (Icon != WasIconKind.None) {
                WasIcons.Draw(g, Icon, new RectangleF(0f, iy, iconSize, iconSize), ic, 1.55f);
                tx = (int)iconSize + 8;
            }
            string txt = Text ?? "";
            Rectangle tr = new Rectangle(tx, 0, Math.Max(0, Width - tx), Height);
            TextFormatFlags flags = TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix | TextFormatFlags.NoPadding | TextFormatFlags.EndEllipsis;
            if (_hover) {
                using (Font uf = new Font(Font, Font.Style | FontStyle.Underline)) {
                    TextRenderer.DrawText(g, txt, uf, tr, fg, flags);
                }
            } else {
                TextRenderer.DrawText(g, txt, Font, tr, fg, flags);
            }
        }
    }

    internal sealed class WasDarkColorTable : ProfessionalColorTable {
        public override Color MenuStripGradientBegin { get { return WasPalette.BgSidebar; } }
        public override Color MenuStripGradientEnd { get { return WasPalette.BgSidebar; } }
        public override Color ToolStripDropDownBackground { get { return WasPalette.BgCard; } }
        public override Color ImageMarginGradientBegin { get { return WasPalette.BgCard; } }
        public override Color ImageMarginGradientMiddle { get { return WasPalette.BgCard; } }
        public override Color ImageMarginGradientEnd { get { return WasPalette.BgCard; } }
        public override Color MenuBorder { get { return WasPalette.GrayMid; } }
        public override Color MenuItemBorder { get { return WasPalette.Olive; } }
        public override Color MenuItemSelected { get { return WasPalette.OliveDeep; } }
        public override Color MenuItemSelectedGradientBegin { get { return WasPalette.OliveDeep; } }
        public override Color MenuItemSelectedGradientEnd { get { return WasPalette.OliveDeep; } }
        public override Color MenuItemPressedGradientBegin { get { return WasPalette.OliveMid; } }
        public override Color MenuItemPressedGradientEnd { get { return WasPalette.OliveMid; } }
        public override Color SeparatorDark { get { return WasPalette.GrayDark; } }
        public override Color SeparatorLight { get { return WasPalette.GrayDark; } }
        public override Color CheckBackground { get { return WasPalette.OliveDeep; } }
        public override Color CheckSelectedBackground { get { return WasPalette.Olive; } }
    }

    internal sealed class WasDarkMenuRenderer : ToolStripProfessionalRenderer {
        public WasDarkMenuRenderer() : base(new WasDarkColorTable()) {
            RoundedEdges = false;
        }
        protected override void OnRenderItemText(ToolStripItemTextRenderEventArgs e) {
            e.TextColor = e.Item.Enabled
                ? (e.Item.Selected ? WasPalette.TextPrimary : WasPalette.TextSecondary)
                : WasPalette.TextMuted;
            base.OnRenderItemText(e);
        }
    }
}
