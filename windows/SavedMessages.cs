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
    public sealed class TemplateMessageItem {
        public int Index { get; set; }
        public string Message { get; set; }
        public List<FilesModel> Files { get; set; }
    }

    public sealed class TemplateFile {
        public int Version { get; set; }
        public string Message { get; set; }
        public List<FilesModel> Files { get; set; }
        public List<TemplateMessageItem> Messages { get; set; }
    }

    public sealed class TemplateInfo {
        public int Version { get; set; }
        public int MessageCount { get; set; }
    }

    public static class SavedMessages {
        private const int SlotsPerSection = 5;
        private const int MaxFilesPerMessage = 100;
        private const long MaxManifestSize = 4L * 1024 * 1024;
        private const long MaxAttachmentSize = 512L * 1024 * 1024;
        private const long MaxTotalSizeV1 = 1024L * 1024 * 1024;
        private const long MaxTotalSizeV2 = 2048L * 1024 * 1024;

        private static readonly string[] MessageFields = {
            "txtMsgOne", "txtMsgTwo", "txtMsgThree", "txtMsgFour", "txtMsgFive",
            "txtMsgOneGroup", "txtMsgTwoGroup", "txtMsgTHreeGroup", "txtMsgFourGroup", "txtMsgFiveGroup"
        };

        private static readonly JsonSerializerSettings Settings = new JsonSerializerSettings {
            TypeNameHandling = TypeNameHandling.None,
            MaxDepth = 64,
            NullValueHandling = NullValueHandling.Ignore
        };

        private static object Field(Form form, string name) {
            var field = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
            if (field == null) throw new InvalidOperationException("Controle não encontrado: " + name);
            return field.GetValue(form);
        }

        private static object OptionalField(Form form, string name) {
            var field = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
            return field != null ? field.GetValue(form) : null;
        }

        private static void ValidateSectionStart(int sectionStart) {
            if (sectionStart != 0 && sectionStart != SlotsPerSection) {
                throw new ArgumentOutOfRangeException("sectionStart", "Seção de mensagens inválida.");
            }
        }

        private static void GetSlotControls(Form form, int globalIndex, out Control message, out DataGridView grid) {
            message = Field(form, MessageFields[globalIndex]) as Control;
            grid = Field(form, "dataGridView" + (globalIndex + 1)) as DataGridView;
            if (message == null || grid == null) {
                throw new InvalidOperationException("Não foi possível encontrar os controles da mensagem " + (globalIndex + 1));
            }
        }

        public static void Attach(Form form) {
            try {
                for (int i = 0; i < 10; i++) {
                    int sectionStart = (i < SlotsPerSection) ? 0 : SlotsPerSection;
                    int slotIndex = i - sectionStart;
                    var message = Field(form, MessageFields[i]) as Control;
                    var grid = Field(form, "dataGridView" + (i + 1)) as DataGridView;
                    var group = Field(form, "groupBox" + (i + 1)) as GroupBox;
                    if (message == null || grid == null || group == null || grid.Parent != group) {
                        throw new InvalidOperationException("Não foi possível encontrar os controles da mensagem " + (i + 1));
                    }
                    if (group.Controls.Find("wasSalvarModelo", false).Length != 0) continue;
                    grid.Height = Math.Max(40, grid.Height - 38);
                    var save = new MaterialButton {
                        Name = "wasSalvarModelo",
                        Text = "SALVAR",
                        AutoSize = false,
                        Size = new Size(88, 30),
                        Location = new Point(10, group.ClientSize.Height - 33),
                        Anchor = AnchorStyles.Bottom | AnchorStyles.Left
                    };
                    var load = new MaterialButton {
                        Name = "wasAbrirModelo",
                        Text = "ABRIR",
                        AutoSize = false,
                        Size = new Size(88, 30),
                        Location = new Point(group.ClientSize.Width - 98, group.ClientSize.Height - 33),
                        Anchor = AnchorStyles.Bottom | AnchorStyles.Right
                    };
                    save.Click += (sender, args) => SaveDialog(form, sectionStart);
                    load.Click += (sender, args) => LoadDialog(form, sectionStart, slotIndex);
                    group.Controls.Add(save);
                    group.Controls.Add(load);
                    // Adding Material controls can trigger an immediate parent layout.
                    // Align both buttons after that layout and leave a gap below the grid.
                    int buttonTop = group.ClientSize.Height - 33;
                    save.Location = new Point(10, buttonTop);
                    load.Location = new Point(group.ClientSize.Width - 98, buttonTop);
                    grid.Height = Math.Max(40, Math.Min(grid.Height, buttonTop - grid.Top - 4));
                    save.BringToFront();
                    load.BringToFront();
                }
            } catch (Exception e) {
                MessageBox.Show(form, "Não foi possível iniciar os modelos de mensagem: " + e.Message, "WAS A SENDER");
            }
        }

        private static bool HasMessageContent(string message) {
            // Message text is user data. Do not trim or classify whitespace as empty;
            // the exact contents must survive a save/load round trip.
            return !String.IsNullOrEmpty(message);
        }

        private static int CountPopulatedSlots(Form form, int sectionStart) {
            int count = 0;
            for (int slot = 0; slot < SlotsPerSection; slot++) {
                Control msg;
                DataGridView grid;
                GetSlotControls(form, sectionStart + slot, out msg, out grid);
                if (HasMessageContent(msg.Text) || HasRows(grid)) count++;
            }
            return count;
        }

        private static string FormatCount(int messages, int files, bool loaded) {
            string mPart = (messages == 1) ? "1 mensagem" : (messages + " mensagens");
            string fPart = (files == 0) ? "" : ((files == 1) ? " e 1 anexo" : (" e " + files + " anexos"));
            string verb;
            if (files > 0) verb = loaded ? "carregados" : "salvos";
            else if (messages == 1) verb = loaded ? "carregada" : "salva";
            else verb = loaded ? "carregadas" : "salvas";
            return mPart + fPart + " " + verb;
        }

        private static void SaveDialog(Form form, int sectionStart) {
            int populated;
            try {
                populated = CountPopulatedSlots(form, sectionStart);
            } catch (Exception e) {
                MessageBox.Show(form, "Não foi possível salvar: " + e.Message, "WAS A SENDER");
                return;
            }
            if (populated == 0) {
                MessageBox.Show(form, "Não foi possível salvar: Escreva uma mensagem ou adicione um anexo.", "WAS A SENDER");
                return;
            }
            string title = (populated > 1)
                ? "Salvar todas as mensagens e anexos"
                : "Salvar mensagem e anexos";
            using (var dialog = new SaveFileDialog {
                Title = title,
                Filter = "Modelo de mensagem (*.wasmsg)|*.wasmsg",
                DefaultExt = "wasmsg",
                AddExtension = true,
                OverwritePrompt = true
            }) {
                if (dialog.ShowDialog(form) != DialogResult.OK) return;
                try {
                    int fileCount;
                    int msgCount = SaveSectionToFile(form, sectionStart, dialog.FileName, out fileCount);
                    string suffix = (msgCount > 1) ? " em um único arquivo." : ".";
                    MessageBox.Show(form, FormatCount(msgCount, fileCount, false) + suffix, "WAS A SENDER");
                } catch (Exception e) {
                    MessageBox.Show(form, "Não foi possível salvar: " + e.Message, "WAS A SENDER");
                }
            }
        }

        private static void LoadDialog(Form form, int sectionStart, int activeSlot) {
            using (var dialog = new OpenFileDialog {
                Title = "Abrir mensagem e anexos",
                Filter = "Modelo de mensagem (*.wasmsg)|*.wasmsg",
                Multiselect = false
            }) {
                if (dialog.ShowDialog(form) != DialogResult.OK) return;
                TemplateInfo info;
                try {
                    info = PeekTemplate(dialog.FileName);
                } catch (Exception e) {
                    MessageBox.Show(form, "Não foi possível abrir o modelo: " + e.Message, "WAS A SENDER");
                    return;
                }
                try {
                    if (info.Version == 1) {
                        Control message;
                        DataGridView grid;
                        GetSlotControls(form, sectionStart + activeSlot, out message, out grid);
                        if ((HasMessageContent(message.Text) || HasRows(grid)) &&
                            MessageBox.Show(form, "Substituir a mensagem e os anexos desta aba?", "WAS A SENDER", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) {
                            return;
                        }
                        LoadFromFile(form, message, grid, dialog.FileName);
                    } else {
                        if (CountPopulatedSlots(form, sectionStart) > 0) {
                            string label = (info.MessageCount == 1) ? "1 mensagem" : (info.MessageCount + " mensagens");
                            string prompt = "Este arquivo contém " + label + ". Substituir as mensagens e os anexos de todas as abas desta seção?";
                            if (MessageBox.Show(form, prompt, "WAS A SENDER", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) {
                                return;
                            }
                        }
                        int fileCount;
                        int[] loadedSlots;
                        int msgCount = LoadSectionFromFile(form, sectionStart, activeSlot, dialog.FileName, out fileCount, out loadedSlots);
                        if (loadedSlots != null && loadedSlots.Length > 0 && Array.IndexOf(loadedSlots, activeSlot) < 0) {
                            SelectMessageTab(form, sectionStart, loadedSlots[0]);
                        }
                        string tabsLabel = "";
                        if (loadedSlots != null && loadedSlots.Length > 0) {
                            string nums = String.Join(", ", loadedSlots.Select(s => (s + 1).ToString()).ToArray());
                            tabsLabel = (loadedSlots.Length == 1) ? (" (aba: " + nums + ")") : (" (abas: " + nums + ")");
                        }
                        MessageBox.Show(form, FormatCount(msgCount, fileCount, true) + tabsLabel + ".", "WAS A SENDER");
                    }
                } catch (Exception e) {
                    MessageBox.Show(form, "Não foi possível abrir o modelo: " + e.Message, "WAS A SENDER");
                }
            }
        }

        private static void SelectMessageTab(Form form, int sectionStart, int slotIndex) {
            if (slotIndex < 0 || slotIndex >= SlotsPerSection) return;
            try {
                var tc = OptionalField(form, (sectionStart == 0) ? "materialTabControl2" : "materialTabControl1") as TabControl;
                if (tc != null && slotIndex < tc.TabCount) {
                    tc.SelectedIndex = slotIndex;
                }
            } catch { }
        }

        private static bool HasRows(DataGridView grid) {
            return grid.Rows.Cast<DataGridViewRow>().Any(r => !r.IsNewRow);
        }

        private static List<FilesModel> GetFiles(DataGridView grid, int displaySlot) {
            var result = new List<FilesModel>();
            foreach (DataGridViewRow row in grid.Rows) {
                if (row.IsNewRow) continue;
                var file = row.Tag as FilesModel;
                if (file == null) {
                    string where = (displaySlot > 0) ? (" da Mensagem " + displaySlot) : "";
                    throw new InvalidDataException("Um dos anexos" + where + " não pode ser salvo; remova-o e adicione-o novamente.");
                }
                // Clone to avoid changing the original form while writing the archive.
                result.Add(JsonConvert.DeserializeObject<FilesModel>(JsonConvert.SerializeObject(file, Settings), Settings));
            }
            return result;
        }

        private static void AddFilesToArchive(ZipArchive archive, List<FilesModel> files, string prefix, long maxTotal, ref long totalBytes) {
            for (int i = 0; i < files.Count; i++) {
                var file = files[i];
                if (String.IsNullOrWhiteSpace(file.filePath)) continue;
                string source = Path.GetFullPath(file.filePath);
                if (!File.Exists(source)) throw new FileNotFoundException("Anexo não encontrado: " + Path.GetFileName(source));
                long size = new FileInfo(source).Length;
                totalBytes += size;
                if (size > MaxAttachmentSize || totalBytes > maxTotal) {
                    throw new InvalidOperationException("Os anexos excedem o tamanho permitido pelo modelo.");
                }
                string entryName = "anexos/" + prefix + i.ToString("D3") + "_" + Path.GetFileName(source);
                var entry = archive.CreateEntry(entryName, CompressionLevel.Optimal);
                using (var input = File.OpenRead(source))
                using (var output = entry.Open()) {
                    input.CopyTo(output);
                }
                file.filePath = entryName;
            }
        }

        private static void WriteArchiveAtomic(string filename, Action<ZipArchive> writeAction) {
            string target = Path.GetFullPath(filename);
            string dir = Path.GetDirectoryName(target);
            if (!String.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            string temp = Path.Combine(dir, ".was-" + Guid.NewGuid().ToString("N") + ".tmp");
            try {
                using (var stream = new FileStream(temp, FileMode.CreateNew, FileAccess.ReadWrite, FileShare.None))
                using (var archive = new ZipArchive(stream, ZipArchiveMode.Create)) {
                    writeAction(archive);
                }
                if (File.Exists(target)) File.Replace(temp, target, null);
                else File.Move(temp, target);
            } finally {
                if (File.Exists(temp)) {
                    try { File.Delete(temp); } catch { }
                }
            }
        }

        private static void WriteManifest(ZipArchive archive, TemplateFile manifest) {
            var manifestEntry = archive.CreateEntry("mensagem.json", CompressionLevel.Optimal);
            using (var writer = new StreamWriter(manifestEntry.Open(), new UTF8Encoding(false))) {
                writer.Write(JsonConvert.SerializeObject(manifest, Formatting.Indented, Settings));
            }
        }

        public static void SaveToFile(Control message, DataGridView grid, string filename) {
            var files = GetFiles(grid, 0);
            if (!HasMessageContent(message.Text) && files.Count == 0) {
                throw new InvalidOperationException("Escreva uma mensagem ou adicione um anexo.");
            }
            if (files.Count > MaxFilesPerMessage) {
                throw new InvalidOperationException("O modelo aceita no máximo 100 anexos.");
            }
            WriteArchiveAtomic(filename, delegate(ZipArchive archive) {
                long total = 0;
                AddFilesToArchive(archive, files, "", MaxTotalSizeV1, ref total);
                var manifest = new TemplateFile { Version = 1, Message = message.Text ?? "", Files = files };
                WriteManifest(archive, manifest);
            });
        }

        public static int SaveSectionToFile(Form form, int sectionStart, string filename, out int fileCount) {
            ValidateSectionStart(sectionStart);
            var populated = new List<TemplateMessageItem>();
            fileCount = 0;
            for (int slot = 0; slot < SlotsPerSection; slot++) {
                Control msg;
                DataGridView grid;
                GetSlotControls(form, sectionStart + slot, out msg, out grid);
                var files = GetFiles(grid, slot + 1);
                if (files.Count > MaxFilesPerMessage) {
                    throw new InvalidOperationException("A Mensagem " + (slot + 1) + " excede o limite de 100 anexos.");
                }
                if (HasMessageContent(msg.Text) || files.Count > 0) {
                    populated.Add(new TemplateMessageItem {
                        Index = slot,
                        Message = msg.Text ?? "",
                        Files = files
                    });
                    fileCount += files.Count;
                }
            }
            if (populated.Count == 0) {
                throw new InvalidOperationException("Escreva uma mensagem ou adicione um anexo.");
            }
            if (populated.Count == 1) {
                var single = populated[0];
                WriteArchiveAtomic(filename, delegate(ZipArchive archive) {
                    long total = 0;
                    AddFilesToArchive(archive, single.Files, "", MaxTotalSizeV1, ref total);
                    WriteManifest(archive, new TemplateFile {
                        Version = 1,
                        Message = single.Message,
                        Files = single.Files
                    });
                });
                return 1;
            }
            WriteArchiveAtomic(filename, delegate(ZipArchive archive) {
                long total = 0;
                foreach (var item in populated) {
                    AddFilesToArchive(archive, item.Files, "m" + (item.Index + 1) + "_", MaxTotalSizeV2, ref total);
                }
                WriteManifest(archive, new TemplateFile {
                    Version = 2,
                    Messages = populated
                });
            });
            return populated.Count;
        }

        private static TemplateFile ReadAndValidateManifest(ZipArchive archive) {
            var manifest = archive.GetEntry("mensagem.json");
            if (manifest == null || manifest.Length > MaxManifestSize) {
                throw new InvalidDataException("Modelo inválido.");
            }
            TemplateFile template;
            using (var ms = new MemoryStream()) {
                long manifestTotal = 0;
                using (var input = manifest.Open()) {
                    CopyBounded(input, ms, MaxManifestSize, MaxManifestSize, ref manifestTotal);
                }
                string json = Encoding.UTF8.GetString(ms.ToArray());
                template = JsonConvert.DeserializeObject<TemplateFile>(json, Settings);
            }
            if (template == null) throw new InvalidDataException("Modelo inválido.");
            if (template.Version == 1) {
                if (template.Files == null || template.Files.Count > MaxFilesPerMessage) {
                    throw new InvalidDataException("Modelo inválido ou versão não suportada.");
                }
                return template;
            }
            if (template.Version == 2) {
                if (template.Messages == null || template.Messages.Count == 0 || template.Messages.Count > SlotsPerSection) {
                    throw new InvalidDataException("Modelo inválido ou vazio.");
                }
                var seen = new HashSet<int>();
                foreach (var item in template.Messages) {
                    if (item == null || item.Index < 0 || item.Index >= SlotsPerSection || !seen.Add(item.Index)) {
                        throw new InvalidDataException("Índice de mensagem inválido no modelo.");
                    }
                    if (item.Files == null || item.Files.Count > MaxFilesPerMessage) {
                        throw new InvalidDataException("Lista de anexos inválida no modelo.");
                    }
                }
                return template;
            }
            throw new InvalidDataException("Modelo inválido ou versão não suportada.");
        }

        public static TemplateInfo PeekTemplate(string filename) {
            using (var archive = ZipFile.OpenRead(filename)) {
                var template = ReadAndValidateManifest(archive);
                return new TemplateInfo {
                    Version = template.Version,
                    MessageCount = (template.Version == 1) ? 1 : template.Messages.Count
                };
            }
        }

        private static void CopyBounded(Stream input, Stream output, long maxSingle, long maxTotal, ref long total) {
            var buffer = new byte[81920];
            long written = 0;
            int read;
            while ((read = input.Read(buffer, 0, buffer.Length)) > 0) {
                written += read;
                total += read;
                if (written > maxSingle || total > maxTotal) {
                    throw new InvalidDataException("Os anexos excedem o limite permitido.");
                }
                output.Write(buffer, 0, read);
            }
        }

        private static void ExtractAttachments(ZipArchive archive, List<FilesModel> files, string outputDir, long maxTotal, ref long total, ref bool extracted) {
            foreach (var file in files) {
                if (file == null) throw new InvalidDataException("Anexo inválido.");
                if (String.IsNullOrWhiteSpace(file.filePath)) continue;
                string entryName = file.filePath;
                string relativeName = entryName.StartsWith("anexos/", StringComparison.Ordinal)
                    ? entryName.Substring(7)
                    : "";
                if (relativeName.Length == 0 ||
                    relativeName.IndexOfAny(new[] { '/', '\\', ':' }) >= 0 ||
                    String.Equals(relativeName, ".", StringComparison.Ordinal) ||
                    String.Equals(relativeName, "..", StringComparison.Ordinal)) {
                    throw new InvalidDataException("Caminho de anexo inválido.");
                }
                var entry = archive.GetEntry(entryName);
                if (entry == null) throw new InvalidDataException("Um anexo está ausente do modelo.");
                if (entry.Length > MaxAttachmentSize || total + entry.Length > maxTotal) {
                    throw new InvalidDataException("Os anexos excedem o limite permitido.");
                }
                Directory.CreateDirectory(outputDir);
                extracted = true;
                string output = Path.Combine(outputDir, Guid.NewGuid().ToString("N") + Path.GetExtension(entryName));
                using (var input = entry.Open())
                using (var dest = new FileStream(output, FileMode.CreateNew, FileAccess.Write, FileShare.None)) {
                    CopyBounded(input, dest, MaxAttachmentSize, maxTotal, ref total);
                }
                file.filePath = output;
            }
        }

        private static MethodInfo GetAssignMethod(Form form) {
            var assign = form.GetType().GetMethod("assignOpentoGrid", BindingFlags.Static | BindingFlags.NonPublic | BindingFlags.Public);
            if (assign == null) throw new MissingMethodException("Função original de anexos não encontrada.");
            return assign;
        }

        private static void ApplySlot(MethodInfo assign, Control message, DataGridView grid, string text, List<FilesModel> files) {
            grid.Rows.Clear();
            if (files != null && files.Count > 0) {
                assign.Invoke(null, new object[] { grid, files });
                if (grid.Rows.Cast<DataGridViewRow>().Count(r => !r.IsNewRow) != files.Count) {
                    throw new InvalidDataException("Um tipo de anexo não é suportado nesta versão.");
                }
            }
            message.Text = text ?? "";
        }

        private static int FindGlobalIndex(Form form, Control message, DataGridView grid) {
            for (int i = 0; i < 10; i++) {
                var m = OptionalField(form, MessageFields[i]) as Control;
                var g = OptionalField(form, "dataGridView" + (i + 1)) as DataGridView;
                if (ReferenceEquals(m, message) && ReferenceEquals(g, grid)) return i;
            }
            return -1;
        }

        public static void LoadFromFile(Form form, Control message, DataGridView grid, string filename) {
            TemplateFile template;
            string outputDir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "WAS A SENDER",
                "Mensagens Salvas",
                Guid.NewGuid().ToString("N"));
            bool extracted = false;
            try {
                using (var archive = ZipFile.OpenRead(filename)) {
                    template = ReadAndValidateManifest(archive);
                    if (template.Version == 2) {
                        int idx = FindGlobalIndex(form, message, grid);
                        if (idx < 0) throw new InvalidDataException("Este modelo contém várias mensagens e só pode ser aberto no formulário principal.");
                        int sectionStart = (idx < SlotsPerSection) ? 0 : SlotsPerSection;
                        int ignoredFiles;
                        int[] ignoredSlots;
                        LoadV2Archive(form, sectionStart, archive, template, outputDir, ref extracted, out ignoredFiles, out ignoredSlots);
                        return;
                    }
                    long total = 0;
                    ExtractAttachments(archive, template.Files, outputDir, MaxTotalSizeV1, ref total, ref extracted);
                }
                var assign = GetAssignMethod(form);
                var previous = GetFiles(grid, 0);
                string previousText = message.Text;
                try {
                    ApplySlot(assign, message, grid, template.Message, template.Files);
                } catch {
                    try { ApplySlot(assign, message, grid, previousText, previous); } catch { }
                    throw;
                }
            } catch {
                if (extracted && Directory.Exists(outputDir)) {
                    try { Directory.Delete(outputDir, true); } catch { }
                }
                throw;
            }
        }

        private static int LoadV2Archive(Form form, int sectionStart, ZipArchive archive, TemplateFile template, string outputDir, ref bool extracted, out int fileCount, out int[] loadedSlots) {
            long total = 0;
            fileCount = 0;
            var bySlot = new Dictionary<int, TemplateMessageItem>();
            foreach (var item in template.Messages) {
                ExtractAttachments(archive, item.Files, outputDir, MaxTotalSizeV2, ref total, ref extracted);
                fileCount += item.Files.Count;
                bySlot[item.Index] = item;
            }
            var assign = GetAssignMethod(form);
            var messages = new Control[SlotsPerSection];
            var grids = new DataGridView[SlotsPerSection];
            var prevTexts = new string[SlotsPerSection];
            var prevFiles = new List<FilesModel>[SlotsPerSection];
            for (int slot = 0; slot < SlotsPerSection; slot++) {
                GetSlotControls(form, sectionStart + slot, out messages[slot], out grids[slot]);
                prevTexts[slot] = messages[slot].Text;
                prevFiles[slot] = GetFiles(grids[slot], slot + 1);
            }
            try {
                for (int slot = 0; slot < SlotsPerSection; slot++) {
                    TemplateMessageItem item;
                    if (bySlot.TryGetValue(slot, out item)) {
                        ApplySlot(assign, messages[slot], grids[slot], item.Message, item.Files);
                    } else {
                        ApplySlot(assign, messages[slot], grids[slot], "", null);
                    }
                }
            } catch {
                for (int slot = 0; slot < SlotsPerSection; slot++) {
                    try { ApplySlot(assign, messages[slot], grids[slot], prevTexts[slot], prevFiles[slot]); } catch { }
                }
                throw;
            }
            loadedSlots = bySlot.Keys.OrderBy(k => k).ToArray();
            return loadedSlots.Length;
        }

        public static int LoadSectionFromFile(Form form, int sectionStart, int activeSlot, string filename, out int fileCount, out int[] loadedSlots) {
            ValidateSectionStart(sectionStart);
            if (activeSlot < 0 || activeSlot >= SlotsPerSection) activeSlot = 0;
            string outputDir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "WAS A SENDER",
                "Mensagens Salvas",
                Guid.NewGuid().ToString("N"));
            bool extracted = false;
            try {
                using (var archive = ZipFile.OpenRead(filename)) {
                    var template = ReadAndValidateManifest(archive);
                    if (template.Version == 1) {
                        long total = 0;
                        ExtractAttachments(archive, template.Files, outputDir, MaxTotalSizeV1, ref total, ref extracted);
                        Control message;
                        DataGridView grid;
                        GetSlotControls(form, sectionStart + activeSlot, out message, out grid);
                        var assign = GetAssignMethod(form);
                        var prev = GetFiles(grid, activeSlot + 1);
                        string prevText = message.Text;
                        try {
                            ApplySlot(assign, message, grid, template.Message, template.Files);
                        } catch {
                            try { ApplySlot(assign, message, grid, prevText, prev); } catch { }
                            throw;
                        }
                        fileCount = template.Files.Count;
                        loadedSlots = new int[] { activeSlot };
                        return 1;
                    }
                    return LoadV2Archive(form, sectionStart, archive, template, outputDir, ref extracted, out fileCount, out loadedSlots);
                }
            } catch {
                if (extracted && Directory.Exists(outputDir)) {
                    try { Directory.Delete(outputDir, true); } catch { }
                }
                throw;
            }
        }
    }
}
