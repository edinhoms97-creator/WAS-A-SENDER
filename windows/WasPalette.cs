using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.Runtime.CompilerServices;
using System.Windows.Forms;

namespace WasVisual {
    internal static class WasPalette {
        // Fundos preto / grafite escuro (neutros)
        public static readonly Color BgCanvas = ColorTranslator.FromHtml("#050505");
        public static readonly Color BgSidebar = ColorTranslator.FromHtml("#090909");
        public static readonly Color BgCard = ColorTranslator.FromHtml("#0f0f10");
        public static readonly Color BgElevated = ColorTranslator.FromHtml("#161717");
        public static readonly Color BgInput = ColorTranslator.FromHtml("#0a0a0a");

        // Cinzas (elementos secundários, bordas e textos)
        public static readonly Color GrayDark = ColorTranslator.FromHtml("#2a2b2b");
        public static readonly Color GrayMid = ColorTranslator.FromHtml("#3c3e3e");
        public static readonly Color TextMuted = ColorTranslator.FromHtml("#909292");
        public static readonly Color TextSecondary = ColorTranslator.FromHtml("#b6b8b8");
        public static readonly Color TextPrimary = ColorTranslator.FromHtml("#f3f4f4");

        // Cinza claro (acentos principais — substitui o verde em todo o app)
        public static readonly Color Olive = ColorTranslator.FromHtml("#c8caca");
        public static readonly Color OliveMid = ColorTranslator.FromHtml("#aeb0b0");
        public static readonly Color OliveDeep = ColorTranslator.FromHtml("#242626");
        public static readonly Color OliveHover = ColorTranslator.FromHtml("#dcdddd");
        public static readonly Color OliveText = ColorTranslator.FromHtml("#e6e8e8");
        public static readonly Color OnAccent = ColorTranslator.FromHtml("#0d0d0d");
        public static readonly Color AccentBorder = ColorTranslator.FromHtml("#d8dada");
        public static readonly Color AccentBorderHover = ColorTranslator.FromHtml("#eceeee");
        public static readonly Color SoftAccentHover = ColorTranslator.FromHtml("#303232");
        public static readonly Color OliveBorderSoft = Color.FromArgb(140, 200, 202, 202);
        public static readonly Color OliveGlowSoft = Color.FromArgb(40, 200, 202, 202);

        // Sutil vermelho escuro apenas para hover do botão fechar
        public static readonly Color CloseHover = ColorTranslator.FromHtml("#7a2828");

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
        Chat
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
            CornerRadius = 16;
            FillColor = WasPalette.BgCard;
            BorderColor = WasPalette.GrayDark;
            BottomAccentColor = WasPalette.Olive;
            ParentCanvasColor = WasPalette.BgCanvas;
            BackColor = WasPalette.BgCard;
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnPaintBackground(PaintEventArgs e) {
            Color outer = Parent != null ? Parent.BackColor : ParentCanvasColor;
            if (outer == Color.Transparent) outer = ParentCanvasColor;
            using (SolidBrush bg = new SolidBrush(outer)) {
                e.Graphics.FillRectangle(bg, ClientRectangle);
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
                if (ShowBottomAccent && Height > 24) {
                    GraphicsState st = g.Save();
                    g.SetClip(path);
                    Rectangle glow = new Rectangle(0, Height - 32, Width, 32);
                    using (LinearGradientBrush lg = new LinearGradientBrush(
                        glow, Color.FromArgb(0, BottomAccentColor),
                        Color.FromArgb(24, BottomAccentColor), LinearGradientMode.Vertical)) {
                        g.FillRectangle(lg, glow);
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
        BadgeOlive
    }

    internal class OlivePillButton : Control {
        private bool _hover;
        private bool _pressed;
        private bool _active;

        public PillVariant Variant { get; set; }
        public WasIconKind Icon { get; set; }
        public WasIconKind RightIcon { get; set; }
        public int CornerRadius { get; set; }
        public bool IsActive {
            get { return _active; }
            set { if (_active != value) { _active = value; Invalidate(); } }
        }
        public Color OuterBackColor { get; set; }

        public OlivePillButton() {
            Variant = PillVariant.GhostGray;
            Icon = WasIconKind.None;
            RightIcon = WasIconKind.None;
            CornerRadius = 999;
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
            Color outer = OuterBackColor.IsEmpty ? (Parent != null ? Parent.BackColor : WasPalette.BgCanvas) : OuterBackColor;
            if (outer == Color.Transparent) outer = WasPalette.BgCanvas;
            using (SolidBrush b = new SolidBrush(outer)) e.Graphics.FillRectangle(b, ClientRectangle);
        }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

            Color fill, border, fg;
            switch (Variant) {
                case PillVariant.PrimaryOlive:
                    fill = _pressed ? WasPalette.OliveMid : (_hover ? WasPalette.OliveHover : WasPalette.Olive);
                    border = _hover ? WasPalette.AccentBorderHover : WasPalette.AccentBorder;
                    fg = WasPalette.OnAccent;
                    break;
                case PillVariant.SoftOlive:
                    fill = _pressed ? WasPalette.GrayMid : (_hover ? WasPalette.SoftAccentHover : WasPalette.OliveDeep);
                    border = WasPalette.Olive;
                    fg = _hover ? WasPalette.TextPrimary : WasPalette.OliveText;
                    break;
                case PillVariant.SubtleTab:
                    if (_active) {
                        fill = WasPalette.OliveDeep;
                        border = WasPalette.Olive;
                        fg = WasPalette.TextPrimary;
                    } else {
                        fill = _pressed ? WasPalette.GrayDark : (_hover ? ColorTranslator.FromHtml("#1d1e1e") : WasPalette.BgElevated);
                        border = _hover ? WasPalette.GrayMid : WasPalette.GrayDark;
                        fg = _hover ? WasPalette.TextPrimary : WasPalette.TextSecondary;
                    }
                    break;
                case PillVariant.BadgeOlive:
                    fill = WasPalette.OliveDeep;
                    border = WasPalette.OliveBorderSoft;
                    fg = WasPalette.OliveText;
                    break;
                default: // GhostGray
                    fill = _pressed ? WasPalette.GrayMid : (_hover ? ColorTranslator.FromHtml("#232525") : WasPalette.BgElevated);
                    border = _hover ? WasPalette.GrayMid : WasPalette.GrayDark;
                    fg = _hover ? WasPalette.TextPrimary : WasPalette.TextSecondary;
                    break;
            }

            Rectangle rect = new Rectangle(0, 0, Width - 1, Height - 1);
            int r = CornerRadius >= 500 ? Height / 2 : CornerRadius;
            using (GraphicsPath path = WasPalette.RoundedRect(rect, r)) {
                using (SolidBrush sb = new SolidBrush(fill)) g.FillPath(sb, path);
                using (Pen pen = new Pen(border, 1f)) g.DrawPath(pen, path);
            }

            float iconSize = Math.Min(13f, Height - 12f);
            bool hasLeft = Icon != WasIconKind.None && iconSize >= 6f;
            bool hasRight = RightIcon != WasIconKind.None && iconSize >= 6f;
            string txt = Text ?? "";
            TextFormatFlags measureFlags = TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;
            Size textSize = txt.Length > 0
                ? TextRenderer.MeasureText(g, txt, Font, new Size(Math.Max(Width, 400), Height), measureFlags)
                : Size.Empty;

            float totalW = textSize.Width + (hasLeft ? iconSize + 5f : 0f) + (hasRight ? iconSize + 5f : 0f);
            float startX = (Width - totalW) / 2f;
            if (startX < 6f) startX = 6f;

            if (hasLeft) {
                WasIcons.Draw(g, Icon, new RectangleF(startX, (Height - iconSize) / 2f, iconSize, iconSize), fg, 1.5f);
                startX += iconSize + 5f;
            }
            if (txt.Length > 0) {
                int avail = Width - (int)startX - (hasRight ? (int)iconSize + 10 : 6);
                if (avail < 10) avail = Width - 8;
                Rectangle tr = new Rectangle((int)startX, 0, avail, Height);
                TextRenderer.DrawText(g, txt, Font, tr, fg,
                    TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
                startX += Math.Min(textSize.Width, avail) + 5f;
            }
            if (hasRight) {
                float rx = Math.Min(Width - iconSize - 8f, startX);
                WasIcons.Draw(g, RightIcon, new RectangleF(rx, (Height - iconSize) / 2f, iconSize, iconSize), fg, 1.5f);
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
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.TextRenderingHint = TextRenderingHint.ClearTypeGridFit;

            using (SolidBrush bg = new SolidBrush(WasPalette.BgSidebar)) {
                g.FillRectangle(bg, ClientRectangle);
            }

            Rectangle rect = new Rectangle(0, 1, Width - 1, Height - 3);
            if (_active || _hover) {
                using (GraphicsPath path = WasPalette.RoundedRect(rect, 11)) {
                    if (_active) {
                        using (LinearGradientBrush lg = new LinearGradientBrush(
                            rect, Color.FromArgb(255, 42, 44, 44), Color.FromArgb(255, 22, 23, 23),
                            LinearGradientMode.Horizontal)) {
                            g.FillPath(lg, path);
                        }
                        using (Pen p = new Pen(WasPalette.OliveBorderSoft, 1f)) {
                            g.DrawPath(p, path);
                        }
                    } else {
                        using (SolidBrush sb = new SolidBrush(WasPalette.BgElevated)) {
                            g.FillPath(sb, path);
                        }
                    }
                }
                if (_active) {
                    using (GraphicsPath bar = WasPalette.RoundedRect(new Rectangle(2, 9, 3, Height - 18), 2))
                    using (SolidBrush bb = new SolidBrush(WasPalette.OliveHover)) {
                        g.FillPath(bb, bar);
                    }
                }
            }

            Color iconColor = _active ? WasPalette.OliveText : (_hover ? WasPalette.TextPrimary : WasPalette.TextMuted);
            Color textColor = _active ? WasPalette.TextPrimary : (_hover ? WasPalette.TextPrimary : WasPalette.TextSecondary);
            WasIcons.Draw(g, Icon, new RectangleF(14, (Height - 16) / 2f, 16, 16), iconColor, 1.6f);

            using (Font f = WasPalette.FontUI(Font.SizeInPoints, _active ? FontStyle.Bold : FontStyle.Regular)) {
                Rectangle tr = new Rectangle(39, 0, Width - 48, Height);
                TextRenderer.DrawText(g, Text ?? "", f, tr, textColor,
                    TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPadding | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix);
            }
        }
    }

    internal class CircleIconButton : Control {
        private bool _hover;
        public WasIconKind Icon { get; set; }
        public bool IsCloseButton { get; set; }
        public bool DrawBorder { get; set; }
        public Color OuterColor { get; set; }

        public CircleIconButton() {
            DrawBorder = true;
            OuterColor = WasPalette.BgSidebar;
            Cursor = Cursors.Hand;
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint |
                     ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
        }

        protected override void OnMouseEnter(EventArgs e) { _hover = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { _hover = false; Invalidate(); base.OnMouseLeave(e); }

        protected override void OnPaint(PaintEventArgs e) {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using (SolidBrush bg = new SolidBrush(OuterColor)) g.FillRectangle(bg, ClientRectangle);

            Rectangle rect = new Rectangle(1, 1, Width - 3, Height - 3);
            Color fill = DrawBorder ? WasPalette.BgElevated : OuterColor;
            if (_hover) {
                fill = IsCloseButton ? WasPalette.CloseHover : WasPalette.GrayDark;
            }
            if (DrawBorder || _hover) {
                using (SolidBrush fb = new SolidBrush(fill)) g.FillEllipse(fb, rect);
                if (DrawBorder) {
                    using (Pen p = new Pen(_hover ? WasPalette.GrayMid : WasPalette.GrayDark, 1f)) {
                        g.DrawEllipse(p, rect);
                    }
                }
            }
            Color ic = _hover ? WasPalette.TextPrimary : WasPalette.TextSecondary;
            float sz = Math.Min(15f, Width - 16f);
            WasIcons.Draw(g, Icon, new RectangleF((Width - sz) / 2f, (Height - sz) / 2f, sz, sz), ic, 1.55f);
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
            Input.BackColor = WasPalette.BgCard;
            Input.ForeColor = WasPalette.TextMuted;
            WasPalette.LockFont(Input, WasPalette.FontUI(8.8f, FontStyle.Regular));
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
            g.SmoothingMode = SmoothingMode.AntiAlias;
            Color outer = Parent != null ? Parent.BackColor : WasPalette.BgCanvas;
            using (SolidBrush bg = new SolidBrush(outer)) g.FillRectangle(bg, ClientRectangle);

            Rectangle rect = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = WasPalette.RoundedRect(rect, Height / 2)) {
                using (SolidBrush fb = new SolidBrush(WasPalette.BgCard)) g.FillPath(fb, path);
                using (Pen p = new Pen(_focused ? WasPalette.Olive : WasPalette.GrayDark, 1f)) g.DrawPath(p, path);
            }
            WasIcons.Draw(g, WasIconKind.Search, new RectangleF(13, (Height - 13) / 2f, 13, 13),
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
            using (SolidBrush bg = new SolidBrush(outer)) {
                e.Graphics.FillRectangle(bg, ClientRectangle);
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
            using (SolidBrush bg = new SolidBrush(outer)) {
                e.Graphics.FillRectangle(bg, ClientRectangle);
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
