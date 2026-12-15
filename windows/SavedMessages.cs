using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Text;
using System.Windows.Forms;
using MaterialSkin.Controls;
using Newtonsoft.Json;
using WASender.Models;

namespace WasSavedMessages {
    public sealed class TemplateFile {
        public int Version { get; set; }
        public string Message { get; set; }
        public List<FilesModel> Files { get; set; }
    }
    public static class SavedMessages {
        private const long MaxAttachmentSize = 512L * 1024 * 1024;
        private const long MaxTotalSize = 1024L * 1024 * 1024;
        private static readonly string[] MessageFields = {"txtMsgOne", "txtMsgTwo", "txtMsgThree", "txtMsgFour", "txtMsgFive", "txtMsgOneGroup", "txtMsgTwoGroup", "txtMsgTHreeGroup", "txtMsgFourGroup", "txtMsgFiveGroup"};
        private static readonly JsonSerializerSettings Settings = new JsonSerializerSettings { TypeNameHandling = TypeNameHandling.None, MaxDepth = 64 };
        private static object Field(Form form, string name) {
            var field = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
            if (field == null) throw new InvalidOperationException("Controle não encontrado: " + name);
            return field.GetValue(form);
        }
        public static void Attach(Form form) {
            try {
                for (int i = 0; i < 10; i++) {
                    var message = Field(form, MessageFields[i]) as Control;
                    var grid = Field(form, "dataGridView" + (i + 1)) as DataGridView;
                    var group = Field(form, "groupBox" + (i + 1)) as GroupBox;
                    if (message == null || grid == null || group == null || grid.Parent != group) throw new InvalidOperationException("Não foi possível encontrar os controles da mensagem " + (i + 1));
                    if (group.Controls.Find("wasSalvarModelo", false).Length != 0) continue;
                    grid.Height = Math.Max(40, grid.Height - 38);
                    var save = new MaterialButton { Name = "wasSalvarModelo", Text = "SALVAR", AutoSize = false, Size = new Size(88, 30), Location = new Point(10, group.ClientSize.Height - 33), Anchor = AnchorStyles.Bottom | AnchorStyles.Left };
                    var load = new MaterialButton { Name = "wasAbrirModelo", Text = "ABRIR", AutoSize = false, Size = new Size(88, 30), Location = new Point(group.ClientSize.Width - 98, group.ClientSize.Height - 33), Anchor = AnchorStyles.Bottom | AnchorStyles.Right };
                    save.Click += (sender, args) => SaveDialog(form, message, grid);
                    load.Click += (sender, args) => LoadDialog(form, message, grid);
                    group.Controls.Add(save); group.Controls.Add(load);
                    // Adding Material controls can trigger an immediate parent layout.
                    // Align both buttons after that layout and leave a gap below the grid.
                    int buttonTop = group.ClientSize.Height - 33;
                    save.Location = new Point(10, buttonTop);
                    load.Location = new Point(group.ClientSize.Width - 98, buttonTop);
                    grid.Height = Math.Max(40, Math.Min(grid.Height, buttonTop - grid.Top - 4));
                    save.BringToFront(); load.BringToFront();
                }
            } catch (Exception e) { MessageBox.Show(form, "Não foi possível iniciar os modelos de mensagem: " + e.Message, "WAS A SENDER"); }
        }
        private static void SaveDialog(Form form, Control message, DataGridView grid) {
            using (var dialog = new SaveFileDialog { Title = "Salvar mensagem e anexos", Filter = "Modelo de mensagem (*.wasmsg)|*.wasmsg", DefaultExt = "wasmsg", AddExtension = true, OverwritePrompt = true }) {
                if (dialog.ShowDialog(form) != DialogResult.OK) return;
                try { SaveToFile(message, grid, dialog.FileName); MessageBox.Show(form, "Mensagem e anexos salvos.", "WAS A SENDER"); }
                catch (Exception e) { MessageBox.Show(form, "Não foi possível salvar: " + e.Message, "WAS A SENDER"); }
            }
        }
        private static void LoadDialog(Form form, Control message, DataGridView grid) {
            using (var dialog = new OpenFileDialog { Title = "Abrir mensagem e anexos", Filter = "Modelo de mensagem (*.wasmsg)|*.wasmsg", Multiselect = false }) {
                if (dialog.ShowDialog(form) != DialogResult.OK) return;
                if ((!String.IsNullOrWhiteSpace(message.Text) || HasRows(grid)) && MessageBox.Show(form, "Substituir a mensagem e os anexos desta aba?", "WAS A SENDER", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
                try { LoadFromFile(form, message, grid, dialog.FileName); }
                catch (Exception e) { MessageBox.Show(form, "Não foi possível abrir o modelo: " + e.Message, "WAS A SENDER"); }
            }
        }
        private static bool HasRows(DataGridView grid) { return grid.Rows.Cast<DataGridViewRow>().Any(r => !r.IsNewRow); }
        private static List<FilesModel> GetFiles(DataGridView grid) {
            var result = new List<FilesModel>();
            foreach (DataGridViewRow row in grid.Rows) {
                if (row.IsNewRow) continue;
                var file = row.Tag as FilesModel;
                if (file == null) throw new InvalidDataException("Um dos anexos não pode ser salvo; remova-o e adicione-o novamente.");
                // Clone to avoid changing the original form while writing the archive.
                result.Add(JsonConvert.DeserializeObject<FilesModel>(JsonConvert.SerializeObject(file, Settings), Settings));
            }
            return result;
        }
        public static void SaveToFile(Control message, DataGridView grid, string filename) {
            var files = GetFiles(grid);
            if (String.IsNullOrWhiteSpace(message.Text) && files.Count == 0) throw new InvalidOperationException("Escreva uma mensagem ou adicione um anexo.");
            if (files.Count > 100) throw new InvalidOperationException("O modelo aceita no máximo 100 anexos.");
            string target = Path.GetFullPath(filename);
            string temp = Path.Combine(Path.GetDirectoryName(target), ".was-" + Guid.NewGuid().ToString("N") + ".tmp");
            try {
                using (var stream = new FileStream(temp, FileMode.CreateNew, FileAccess.ReadWrite, FileShare.None))
                using (var archive = new ZipArchive(stream, ZipArchiveMode.Create)) {
                    long total = 0;
                    for (int i = 0; i < files.Count; i++) {
                        var file = files[i];
                        if (String.IsNullOrWhiteSpace(file.filePath)) continue;
                        string source = Path.GetFullPath(file.filePath);
                        if (!File.Exists(source)) throw new FileNotFoundException("Anexo não encontrado: " + Path.GetFileName(source));
                        long size = new FileInfo(source).Length; total += size;
                        if (size > MaxAttachmentSize || total > MaxTotalSize) throw new InvalidOperationException("Os anexos excedem o tamanho permitido pelo modelo.");
                        string entryName = "anexos/" + i.ToString("D3") + "_" + Path.GetFileName(source);
                        var entry = archive.CreateEntry(entryName, CompressionLevel.Optimal);
                        using (var input = File.OpenRead(source)) using (var output = entry.Open()) input.CopyTo(output);
                        file.filePath = entryName;
                    }
                    var manifest = new TemplateFile { Version = 1, Message = message.Text, Files = files };
                    var manifestEntry = archive.CreateEntry("mensagem.json", CompressionLevel.Optimal);
                    using (var writer = new StreamWriter(manifestEntry.Open(), new UTF8Encoding(false))) writer.Write(JsonConvert.SerializeObject(manifest, Formatting.Indented, Settings));
                }
                if (File.Exists(target)) File.Replace(temp, target, null); else File.Move(temp, target);
            } finally { if (File.Exists(temp)) File.Delete(temp); }
        }
        public static void LoadFromFile(Form form, Control message, DataGridView grid, string filename) {
            TemplateFile template;
            string outputDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WAS A SENDER", "Mensagens Salvas", Guid.NewGuid().ToString("N"));
            bool extracted = false;
            try {
                using (var archive = ZipFile.OpenRead(filename)) {
                    var manifest = archive.GetEntry("mensagem.json");
                    if (manifest == null || manifest.Length > 4 * 1024 * 1024) throw new InvalidDataException("Modelo inválido.");
                    using (var reader = new StreamReader(manifest.Open(), Encoding.UTF8)) template = JsonConvert.DeserializeObject<TemplateFile>(reader.ReadToEnd(), Settings);
                    if (template == null || template.Version != 1 || template.Files == null || template.Files.Count > 100) throw new InvalidDataException("Modelo inválido ou versão não suportada.");
                    long total = 0;
                    foreach (var file in template.Files) {
                        if (file == null) throw new InvalidDataException("Anexo inválido.");
                        if (String.IsNullOrWhiteSpace(file.filePath)) continue;
                        string entryName = file.filePath;
                        if (!entryName.StartsWith("anexos/", StringComparison.Ordinal) || entryName.Substring(7).IndexOfAny(new[] {'/', '\\', ':'}) >= 0 || entryName.Substring(7).Contains("..")) throw new InvalidDataException("Caminho de anexo inválido.");
                        var entry = archive.GetEntry(entryName);
                        if (entry == null) throw new InvalidDataException("Um anexo está ausente do modelo.");
                        total += entry.Length;
                        if (entry.Length > MaxAttachmentSize || total > MaxTotalSize) throw new InvalidDataException("Os anexos excedem o limite permitido.");
                        Directory.CreateDirectory(outputDir); extracted = true;
                        string output = Path.Combine(outputDir, Guid.NewGuid().ToString("N") + Path.GetExtension(entryName));
                        using (var input = entry.Open()) using (var dest = new FileStream(output, FileMode.CreateNew, FileAccess.Write, FileShare.None)) input.CopyTo(dest);
                        file.filePath = output;
                    }
                }
                var assign = form.GetType().GetMethod("assignOpentoGrid", BindingFlags.Static | BindingFlags.NonPublic | BindingFlags.Public);
                if (assign == null) throw new MissingMethodException("Função original de anexos não encontrada.");
                var previous = GetFiles(grid); string previousText = message.Text;
                try {
                    grid.Rows.Clear(); assign.Invoke(null, new object[] { grid, template.Files }); message.Text = template.Message ?? "";
                    if (grid.Rows.Cast<DataGridViewRow>().Count(r => !r.IsNewRow) != template.Files.Count) throw new InvalidDataException("Um tipo de anexo não é suportado nesta versão.");
                } catch {
                    grid.Rows.Clear(); assign.Invoke(null, new object[] { grid, previous }); message.Text = previousText;
                    throw;
                }
            } catch { if (extracted && Directory.Exists(outputDir)) { try { Directory.Delete(outputDir, true); } catch { } } throw; }
        }
    }
}
