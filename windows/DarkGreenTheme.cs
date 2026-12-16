using System;
using System.Drawing;
using System.Runtime.CompilerServices;
using System.Windows.Forms;

namespace WasVisual {
    // Applies presentation only. It does not change messages, campaign logic, license,
    // browser controls, their children, or the system file dialogs.
    public static class DarkGreenTheme {
        private static readonly Color Background = ColorTranslator.FromHtml("#0D1310");
        private static readonly Color Card = ColorTranslator.FromHtml("#151F1B");
        private static readonly Color Input = ColorTranslator.FromHtml("#111916");
        private static readonly Color Border = ColorTranslator.FromHtml("#1E2D27");
        private static readonly Color Accent = ColorTranslator.FromHtml("#144A36");
        private static readonly Color Text = ColorTranslator.FromHtml("#E7EFEB");
        private static readonly ConditionalWeakTable<Control, object> Styled = new ConditionalWeakTable<Control, object>();
        private static readonly object Marker = new object();
        private static bool running;

        public static void Attach(Form main) {
            try {
                if (!running) { running = true; Application.Idle += HandleIdle; }
                Apply(main);
            } catch { /* A presentation failure must not stop a campaign. */ }
        }
        private static void HandleIdle(object sender, EventArgs e) {
            try {
                foreach (Form form in Application.OpenForms) {
                    if (!IsBrowser(form)) Apply(form);
                }
            } catch (InvalidOperationException) { }
        }
        private static bool IsBrowser(Control control) {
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
                object ignored;
                if (!Styled.TryGetValue(control, out ignored)) {
                    Styled.Add(control, Marker);
                    control.ControlAdded += delegate(object sender, ControlEventArgs e) { Apply(e.Control); };
                    PaintControl(control);
                }
                foreach (Control child in control.Controls) Apply(child);
            } catch (ObjectDisposedException) { }
        }
        private static void PaintControl(Control control) {
            // MaterialSkin draws its own controls using the application's ColorScheme.
            if ((control.GetType().FullName ?? "").StartsWith("MaterialSkin.", StringComparison.Ordinal)) return;
            var grid = control as DataGridView;
            if (grid != null) {
                grid.EnableHeadersVisualStyles = false;
                grid.BackgroundColor = Input; grid.GridColor = Border;
                grid.DefaultCellStyle.BackColor = Input; grid.DefaultCellStyle.ForeColor = Text;
                grid.DefaultCellStyle.SelectionBackColor = Accent; grid.DefaultCellStyle.SelectionForeColor = Text;
                grid.ColumnHeadersDefaultCellStyle.BackColor = Card; grid.ColumnHeadersDefaultCellStyle.ForeColor = Text;
                grid.RowHeadersDefaultCellStyle.BackColor = Card; grid.RowHeadersDefaultCellStyle.ForeColor = Text;
                return;
            }
            if (control is Form) { control.BackColor = Background; control.ForeColor = Text; return; }
            if (control is GroupBox || control is Panel || control is TabPage) { control.BackColor = Card; control.ForeColor = Text; return; }
            if (control is TextBoxBase || control is ComboBox || control is NumericUpDown) { control.BackColor = Input; control.ForeColor = Text; return; }
            if (control is Label || control is CheckBox || control is RadioButton) { control.ForeColor = Text; return; }
            var button = control as Button;
            if (button != null) {
                button.BackColor = Accent; button.ForeColor = Text; button.FlatStyle = FlatStyle.Flat;
                button.FlatAppearance.BorderColor = Border;
            }
        }
    }
}
