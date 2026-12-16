using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.CompilerServices;
using System.Windows.Forms;

namespace WasVisual {
    // Presentation only: palette, rounded cards and dark tables from the approved
    // reference. Messages, campaigns, attachments, licensing, browser controls and
    // system dialogs are never modified here.
    public static class DarkGreenTheme {
        private sealed class Marker { public int Ticks; }
        private static readonly ConditionalWeakTable<Control, Marker> Styled = new ConditionalWeakTable<Control, Marker>();
        private static bool running;

        public static void Attach(Form main) {
            try {
                if (!running) { running = true; Application.Idle += HandleIdle; }
                Apply(main);
            } catch (Exception error) { UiLog.Error(error); /* a presentation failure must not stop a campaign */ }
        }
        private static void HandleIdle(object sender, EventArgs e) {
            try {
                foreach (Form form in Application.OpenForms) {
                    if (!IsBrowser(form)) Apply(form);
                }
            } catch (InvalidOperationException) { } catch (Exception error) { UiLog.Error(error); }
        }
        public static bool IsBrowser(Control control) {
            if (control is WebBrowser) return true;
            // Controls and windows can be application-specific subclasses of browser
            // types. Check the entire hierarchy so those subclasses stay untouched.
            for (Type type = control.GetType(); type != null; type = type.BaseType) {
                string name = type.FullName ?? "";
                if (name.StartsWith("Microsoft.Web.WebView2.", StringComparison.Ordinal) ||
                    name.StartsWith("CefSharp.", StringComparison.Ordinal) ||
                    name == "WASender.Browser" || name == "WASender.WaSenderBrowser") return true;
            }
            return false;
        }
        public static void Apply(Control control) {
            if (control == null || control.IsDisposed || IsBrowser(control)) return;
            try {
                Marker marker;
                if (!Styled.TryGetValue(control, out marker)) {
                    marker = new Marker();
                    marker.Ticks = Environment.TickCount;
                    Styled.Add(control, marker);
                    control.ControlAdded += delegate(object sender, ControlEventArgs e) { Apply(e.Control); };
                    PaintControl(control);
                } else {
                    // Idle passes repeat often; a short window keeps the interface responsive
                    // while still catching dynamically created controls.
                    if (unchecked(Environment.TickCount - marker.Ticks) < 700) return;
                    marker.Ticks = Environment.TickCount;
                }
                foreach (Control child in control.Controls) Apply(child);
            } catch (ObjectDisposedException) { } catch (Exception error) { UiLog.Error(error); }
        }

        private static bool IsMaterial(Control control) {
            return (control.GetType().FullName ?? "").StartsWith("MaterialSkin.", StringComparison.Ordinal);
        }

        private static void PaintControl(Control control) {
            // MaterialSkin draws its own controls using the application's ColorScheme.
            // Cards are the exception: the original designer colour is light, so the card
            // surface must follow the approved palette.
            if (control.GetType().FullName == "MaterialSkin.Controls.MaterialCard") {
                control.BackColor = Palette.Card;
                control.ForeColor = Palette.Text;
                Round(control, 10);
                control.Paint += PaintCardBorder;
                return;
            }
            if (IsMaterial(control)) return;
            var grid = control as DataGridView;
            if (grid != null) { PaintGrid(grid); return; }
            if (control is Form) { PaintForm((Form)control); return; }
            if (control is GroupBox || control is Panel || control is TabPage || control is TableLayoutPanel ||
                control is FlowLayoutPanel || control is SplitContainer || control is SplitterPanel) {
                control.BackColor = Palette.Card;
                control.ForeColor = Palette.Text;
                if (!(control is TabPage)) Round(control, 8);
                if (control is GroupBox || control is Panel || control is TableLayoutPanel) {
                    control.Paint += PaintCardBorder;
                }
                return;
            }
            if (control is ComboBox) {
                var combo = (ComboBox)control;
                combo.FlatStyle = FlatStyle.Flat;
                combo.BackColor = Palette.Input;
                combo.ForeColor = Palette.Text;
                return;
            }
            if (control is TextBoxBase || control is NumericUpDown || control is DateTimePicker) {
                if (control is TextBoxBase) ((TextBoxBase)control).BorderStyle = BorderStyle.FixedSingle;
                control.BackColor = Palette.Input;
                control.ForeColor = Palette.Text;
                return;
            }
            if (control is ListBox || control is ListView || control is TreeView || control is CheckedListBox) {
                control.BackColor = Palette.Input;
                control.ForeColor = Palette.Text;
                return;
            }
            if (control is Label || control is CheckBox || control is RadioButton || control is LinkLabel) {
                control.ForeColor = Palette.Text;
                if (control.BackColor == SystemColors.Control || control.Parent != null && control.Parent.BackColor == Palette.Card) {
                    control.BackColor = Color.Transparent;
                }
                return;
            }
            if (control is TabControl) {
                control.BackColor = Palette.Card;
                control.ForeColor = Palette.Text;
                return;
            }
            var button = control as Button;
            if (button != null) { PaintButton(button); return; }
            if (control is PropertyGrid || control is DomainUpDown) {
                control.BackColor = Palette.Input; control.ForeColor = Palette.Text; return;
            }
        }

        private static void PaintForm(Form form) {
            form.BackColor = Palette.Shell;
            form.ForeColor = Palette.Text;
        }

        private static void PaintButton(Button button) {
            button.FlatStyle = FlatStyle.Flat;
            button.FlatAppearance.BorderSize = 1;
            button.FlatAppearance.BorderColor = Palette.AccentBorder;
            button.FlatAppearance.MouseOverBackColor = Palette.AccentBright;
            button.FlatAppearance.MouseDownBackColor = Palette.Accent;
            button.BackColor = Palette.Accent;
            button.ForeColor = Palette.Text;
            button.UseVisualStyleBackColor = false;
            Round(button, 6);
        }

        private static void PaintGrid(DataGridView grid) {
            grid.EnableHeadersVisualStyles = false;
            grid.BackgroundColor = Palette.Input;
            grid.BorderStyle = BorderStyle.None;
            grid.CellBorderStyle = DataGridViewCellBorderStyle.SingleHorizontal;
            grid.GridColor = Palette.GridLine;
            grid.ColumnHeadersBorderStyle = DataGridViewHeaderBorderStyle.Single;
            grid.ColumnHeadersHeight = 30;
            grid.ColumnHeadersHeightSizeMode = DataGridViewColumnHeadersHeightSizeMode.DisableResizing;
            grid.RowHeadersVisible = false;
            grid.ColumnHeadersDefaultCellStyle.BackColor = Palette.HeaderCell;
            grid.ColumnHeadersDefaultCellStyle.ForeColor = ColorTranslator.FromHtml("#AEBBB5");
            grid.ColumnHeadersDefaultCellStyle.SelectionBackColor = Palette.HeaderCell;
            grid.ColumnHeadersDefaultCellStyle.SelectionForeColor = ColorTranslator.FromHtml("#AEBBB5");
            grid.ColumnHeadersDefaultCellStyle.Font = new Font(grid.Font, FontStyle.Regular);
            grid.DefaultCellStyle.BackColor = Palette.Input;
            grid.DefaultCellStyle.ForeColor = ColorTranslator.FromHtml("#CDD7D3");
            grid.DefaultCellStyle.SelectionBackColor = Palette.AccentSoft;
            grid.DefaultCellStyle.SelectionForeColor = Palette.Text;
            grid.DefaultCellStyle.Padding = new Padding(4, 0, 4, 0);
            grid.RowTemplate.Height = 27;
            grid.AlternatingRowsDefaultCellStyle.BackColor = Palette.Input;
            grid.AlternatingRowsDefaultCellStyle.ForeColor = ColorTranslator.FromHtml("#CDD7D3");
            grid.AlternatingRowsDefaultCellStyle.SelectionBackColor = Palette.AccentSoft;
            grid.AlternatingRowsDefaultCellStyle.SelectionForeColor = Palette.Text;
            grid.AdvancedCellBorderStyle.All = DataGridViewAdvancedCellBorderStyle.None;
        }

        private static void PaintCardBorder(object sender, PaintEventArgs e) {
            var control = sender as Control;
            if (control == null) return;
            try {
                using (var pen = new Pen(Palette.Border)) {
                    var rectangle = new Rectangle(0, 0, Math.Max(0, control.Width - 1), Math.Max(0, control.Height - 1));
                    using (var path = RoundedPath(rectangle, 8)) e.Graphics.DrawPath(pen, path);
                }
            } catch (Exception error) { UiLog.Error(error); }
        }

        public static GraphicsPath RoundedPath(Rectangle bounds, int radius) {
            var path = new GraphicsPath();
            int limit = Math.Min(bounds.Width, bounds.Height);
            if (limit <= 0) { path.AddRectangle(bounds); return path; }
            int size = Math.Max(1, Math.Min(radius, limit / 2));
            int diameter = size * 2;
            var arc = new Rectangle(bounds.Location, new Size(diameter, diameter));
            path.AddArc(arc, 180, 90);
            arc.X = bounds.Right - diameter;
            path.AddArc(arc, 270, 90);
            arc.Y = bounds.Bottom - diameter;
            path.AddArc(arc, 0, 90);
            arc.X = bounds.Left;
            path.AddArc(arc, 90, 90);
            path.CloseFigure();
            return path;
        }

        private static void Round(Control control, int radius) {
            try {
                if (control.Width < 8 || control.Height < 8) return;
                var path = RoundedPath(new Rectangle(0, 0, control.Width, control.Height), radius);
                Region previous = control.Region;
                control.Region = new Region(path);
                if (previous != null) previous.Dispose();
            } catch (Exception error) { UiLog.Error(error); }
        }
    }
}
