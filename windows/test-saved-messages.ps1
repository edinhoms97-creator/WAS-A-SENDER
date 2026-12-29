$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Teste modelos::' + $_.Exception.Message); throw }
$app = Join-Path $env:RUNNER_TEMP 'was-release/WAS A SENDER'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$source = Join-Path $env:RUNNER_TEMP 'WasSavedMessagesTest.cs'
$testExe = Join-Path $app 'WasSavedMessagesTest.exe'
@'
using System;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Text;
using System.Windows.Forms;
using WasSavedMessages;
using WASender.Models;
public static class WasSavedMessagesTest {
  static readonly string[] MsgFields = {
    "txtMsgOne", "txtMsgTwo", "txtMsgThree", "txtMsgFour", "txtMsgFive",
    "txtMsgOneGroup", "txtMsgTwoGroup", "txtMsgTHreeGroup", "txtMsgFourGroup", "txtMsgFiveGroup"
  };
  static object Field(Form form, string name) {
    var f = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
    if (f == null) throw new Exception("Campo não encontrado: " + name);
    return f.GetValue(form);
  }
  static Control Msg(Form form, int idx) { return (Control)Field(form, MsgFields[idx]); }
  static DataGridView Grid(Form form, int idx) { return (DataGridView)Field(form, "dataGridView" + (idx + 1)); }
  static void ClearSection(Form form, int start) {
    for (int i = 0; i < 5; i++) { Msg(form, start + i).Text = ""; Grid(form, start + i).Rows.Clear(); }
  }
  static void AddAttachment(DataGridView grid, string path, string caption, bool withMain) {
    var model = new FilesModel { type = "media", filePath = path, fileName = Path.GetFileName(path), Caption = caption, attachWithMainMessage = withMain };
    int row = grid.Rows.Add("media", path, caption, withMain);
    grid.Rows[row].Tag = model;
  }
  static FilesModel[] GetModels(DataGridView grid) {
    return grid.Rows.Cast<DataGridViewRow>().Where(r => !r.IsNewRow).Select(r => r.Tag as FilesModel).ToArray();
  }
  static void WriteZipManifest(string path, string json, string extraEntry, byte[] extraBytes) {
    if (File.Exists(path)) File.Delete(path);
    using (var fs = File.Create(path))
    using (var za = new ZipArchive(fs, ZipArchiveMode.Create)) {
      var me = za.CreateEntry("mensagem.json");
      using (var sw = new StreamWriter(me.Open(), new UTF8Encoding(false))) sw.Write(json);
      if (extraEntry != null) {
        var ee = za.CreateEntry(extraEntry);
        using (var s = ee.Open()) s.Write(extraBytes, 0, extraBytes.Length);
      }
    }
  }
  static void AssertThrows(string label, Action action) {
    bool failed = false;
    try { action(); } catch { failed = true; }
    if (!failed) throw new Exception("Esperava falha em: " + label);
  }
  [STAThread] public static int Main(string[] args) {
    try {
      var original = Assembly.LoadFrom(args[0]);
      var type = original.GetType("WASender.WaSenderForm", true);
      using (var form = (Form)Activator.CreateInstance(type, new object[] { new string[0] })) {
        SavedMessages.Attach(form);
        for (int i = 1; i <= 10; i++) {
          var group = (GroupBox)Field(form, "groupBox" + i);
          var grid = (DataGridView)Field(form, "dataGridView" + i);
          var save = group.Controls.Find("wasSalvarModelo", false);
          var open = group.Controls.Find("wasAbrirModelo", false);
          if (save.Length != 1 || open.Length != 1) throw new Exception("Botões ausentes no grupo " + i);
          if (grid.Bounds.IntersectsWith(save[0].Bounds) || grid.Bounds.IntersectsWith(open[0].Bounds)) {
            throw new Exception("Botões sobrepostos à grade " + i);
          }
        }

        string temp = Path.Combine(args[1], "templates-test-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(temp);
        Directory.CreateDirectory(Path.Combine(temp, "d1"));
        Directory.CreateDirectory(Path.Combine(temp, "d2"));

        // 1. Teste v1 legado (mensagem única + anexo + legenda + cópia portátil + inválido + somente texto)
        ClearSection(form, 0);
        var text = Msg(form, 0);
        var targetGrid = Grid(form, 0);
        text.Text = "Olá {NOME}, teste com anexo e acentuação.";
        string source = Path.Combine(temp, "original.png");
        byte[] bytes = { 7, 9, 13, 21, 34, 55 };
        File.WriteAllBytes(source, bytes);
        AddAttachment(targetGrid, source, "Legenda de teste", true);
        var origModel = GetModels(targetGrid)[0];
        string template = Path.Combine(temp, "mensagem-v1.wasmsg");
        SavedMessages.SaveToFile(text, targetGrid, template);
        if (!File.Exists(template) || origModel.filePath != source) throw new Exception("Salvamento v1 falhou ou alterou origem.");
        var infoV1 = SavedMessages.PeekTemplate(template);
        if (infoV1.Version != 1 || infoV1.MessageCount != 1) throw new Exception("Peek v1 inesperado.");
        File.Delete(source); text.Text = "Substituir"; targetGrid.Rows.Clear();
        SavedMessages.LoadFromFile(form, text, targetGrid, template);
        if (text.Text != "Olá {NOME}, teste com anexo e acentuação.") throw new Exception("Mensagem v1 restaurada incorretamente.");
        var restored = GetModels(targetGrid)[0];
        if (restored == null || restored.Caption != "Legenda de teste" || !restored.attachWithMainMessage || !File.ReadAllBytes(restored.filePath).SequenceEqual(bytes)) {
          throw new Exception("Anexo v1 não foi restaurado corretamente.");
        }
        string invalid = Path.Combine(temp, "invalido.wasmsg"); File.WriteAllText(invalid, "não é um arquivo válido");
        AssertThrows("arquivo inválido", delegate { SavedMessages.LoadFromFile(form, text, targetGrid, invalid); });
        if (text.Text != "Olá {NOME}, teste com anexo e acentuação." || GetModels(targetGrid).Length != 1) throw new Exception("Modelo inválido alterou conteúdo.");
        targetGrid.Rows.Clear(); text.Text = "Somente texto";
        string textOnly = Path.Combine(temp, "texto.wasmsg");
        SavedMessages.SaveToFile(text, targetGrid, textOnly); text.Text = "Outro";
        SavedMessages.LoadFromFile(form, text, targetGrid, textOnly);
        if (text.Text != "Somente texto" || GetModels(targetGrid).Length != 0) throw new Exception("Modelo v1 só de texto falhou.");

        // 1b. O texto é conteúdo opaco: preservar aspas, barras, controles, placeholders e Unicode.
        string unusualText = "Aspas: \"Olá, {NOME}\"; barra: C:\\campanhas\\v1; tab:\tOK\r\nLinha 2 — emoji 🚀 & <tag>";
        text.Text = unusualText;
        string expectedUnusualText = text.Text;
        string unusualV1 = Path.Combine(temp, "texto-variado-v1.wasmsg");
        SavedMessages.SaveToFile(text, targetGrid, unusualV1);
        text.Text = "substituído";
        SavedMessages.LoadFromFile(form, text, targetGrid, unusualV1);
        if (text.Text != expectedUnusualText) throw new Exception("Round-trip v1 alterou conteúdo com escapes/Unicode.");

        // Mensagem composta apenas de espaços e quebras também deve ser preservada, sem trim silencioso.
        text.Text = " \t\r\n  ";
        string expectedWhitespace = text.Text;
        string whitespaceV1 = Path.Combine(temp, "texto-em-branco-v1.wasmsg");
        SavedMessages.SaveToFile(text, targetGrid, whitespaceV1);
        text.Text = "";
        SavedMessages.LoadFromFile(form, text, targetGrid, whitespaceV1);
        if (text.Text != expectedWhitespace) throw new Exception("Round-trip v1 descartou conteúdo composto por espaços.");

        // 2. Seção vazia deve rejeitar salvamento
        ClearSection(form, 0);
        AssertThrows("seção vazia", delegate { int fc; SavedMessages.SaveSectionToFile(form, 0, Path.Combine(temp, "vazio.wasmsg"), out fc); });

        // 3. Apenas 1 aba preenchida (ex.: aba 3) via SaveSectionToFile -> salva como v1 compatível
        Msg(form, 2).Text = "Única na aba 3";
        string singleFile = Path.Combine(temp, "unica-aba3.wasmsg");
        int singleFiles;
        int singleCount = SavedMessages.SaveSectionToFile(form, 0, singleFile, out singleFiles);
        if (singleCount != 1 || singleFiles != 0) throw new Exception("Contagem aba única incorreta.");
        if (SavedMessages.PeekTemplate(singleFile).Version != 1) throw new Exception("1 mensagem deve gerar versão 1 compatível.");
        ClearSection(form, 0);
        int lf; int[] ls;
        SavedMessages.LoadSectionFromFile(form, 0, 0, singleFile, out lf, out ls);
        if (Msg(form, 0).Text != "Única na aba 3") throw new Exception("Carregamento compatível de 1 mensagem na aba ativa falhou.");

        // 4. 4 mensagens (abas 1..4) com anexos (inclusive nomes iguais 'foto.png' em abas diferentes) + aba 5 vazia
        ClearSection(form, 0);
        string f1 = Path.Combine(temp, "d1", "foto.png"); byte[] b1 = { 1, 2, 3, 4 }; File.WriteAllBytes(f1, b1);
        string f2 = Path.Combine(temp, "d2", "foto.png"); byte[] b2 = { 9, 8, 7, 6, 5 }; File.WriteAllBytes(f2, b2);
        string f3 = Path.Combine(temp, "d2", "doc.pdf"); byte[] b3 = { 42, 43, 44 }; File.WriteAllBytes(f3, b3);
        Msg(form, 0).Text = "Mensagem Um";
        AddAttachment(Grid(form, 0), f1, "Foto 1", true);
        Msg(form, 1).Text = "Mensagem Dois (só texto)";
        Msg(form, 2).Text = ""; // só anexos
        AddAttachment(Grid(form, 2), f2, "Foto 3", false);
        AddAttachment(Grid(form, 2), f3, "PDF 3", true);
        Msg(form, 3).Text = "Mensagem Quatro";

        string multiFile = Path.Combine(temp, "quatro-mensagens.wasmsg");
        int multiFiles;
        int multiCount = SavedMessages.SaveSectionToFile(form, 0, multiFile, out multiFiles);
        if (multiCount != 4 || multiFiles != 3) throw new Exception("Contagem v2 esperada 4/3, obtida " + multiCount + "/" + multiFiles);
        var infoV2 = SavedMessages.PeekTemplate(multiFile);
        if (infoV2.Version != 2 || infoV2.MessageCount != 4) throw new Exception("Peek v2 inesperado.");

        // Remove originais e suja todas as 5 abas (inclusive aba 5)
        File.Delete(f1); File.Delete(f2); File.Delete(f3);
        for (int i = 0; i < 5; i++) { Msg(form, i).Text = "Lixo " + i; Grid(form, i).Rows.Clear(); }
        int loadedFiles; int[] loadedSlots;
        int loadedCount = SavedMessages.LoadSectionFromFile(form, 0, 4, multiFile, out loadedFiles, out loadedSlots);
        if (loadedCount != 4 || loadedFiles != 3 || !loadedSlots.SequenceEqual(new[] { 0, 1, 2, 3 })) throw new Exception("Retorno LoadSection v2 inesperado.");
        if (Msg(form, 0).Text != "Mensagem Um" || GetModels(Grid(form, 0)).Length != 1) throw new Exception("Aba 1 não restaurada.");
        if (!File.ReadAllBytes(GetModels(Grid(form, 0))[0].filePath).SequenceEqual(b1)) throw new Exception("Bytes foto.png aba 1 divergem.");
        if (Msg(form, 1).Text != "Mensagem Dois (só texto)" || GetModels(Grid(form, 1)).Length != 0) throw new Exception("Aba 2 não restaurada.");
        var m3 = GetModels(Grid(form, 2));
        if (Msg(form, 2).Text != "" || m3.Length != 2) throw new Exception("Aba 3 (só anexos) não restaurada.");
        if (!File.ReadAllBytes(m3[0].filePath).SequenceEqual(b2) || m3[0].Caption != "Foto 3") throw new Exception("Anexo 1 da aba 3 diverge.");
        if (!File.ReadAllBytes(m3[1].filePath).SequenceEqual(b3) || m3[1].Caption != "PDF 3") throw new Exception("Anexo 2 da aba 3 diverge.");
        if (Msg(form, 3).Text != "Mensagem Quatro" || GetModels(Grid(form, 3)).Length != 0) throw new Exception("Aba 4 não restaurada.");
        if (Msg(form, 4).Text != "" || GetModels(Grid(form, 4)).Length != 0) throw new Exception("Aba 5 antiga não foi limpa.");

        // 5. Carregamento cruzado: arquivo v2 salvo no Individual -> carregado em Grupos (sectionStart = 5)
        ClearSection(form, 5);
        Msg(form, 9).Text = "Antigo grupo 5";
        SavedMessages.LoadFromFile(form, Msg(form, 5), Grid(form, 5), multiFile);
        if (Msg(form, 5).Text != "Mensagem Um" || Msg(form, 8).Text != "Mensagem Quatro" || Msg(form, 9).Text != "") {
          throw new Exception("Carregamento cruzado para Grupos falhou.");
        }
        if (GetModels(Grid(form, 7)).Length != 2) throw new Exception("Anexos cruzados para Grupos falharam.");

        // 6. Abas esparsas (2 e 5)
        ClearSection(form, 0);
        Msg(form, 1).Text = "Esparsa 2";
        Msg(form, 4).Text = "Esparsa 5";
        string sparseFile = Path.Combine(temp, "esparsas.wasmsg");
        int sf; int sc = SavedMessages.SaveSectionToFile(form, 0, sparseFile, out sf);
        if (sc != 2 || sf != 0) throw new Exception("Contagem esparsa incorreta.");
        for (int i = 0; i < 5; i++) Msg(form, i).Text = "Velho " + i;
        int slf; int[] sls;
        SavedMessages.LoadSectionFromFile(form, 0, 0, sparseFile, out slf, out sls);
        if (!sls.SequenceEqual(new[] { 1, 4 })) throw new Exception("Índices esparsos incorretos.");
        if (Msg(form, 0).Text != "" || Msg(form, 1).Text != "Esparsa 2" || Msg(form, 2).Text != "" || Msg(form, 3).Text != "" || Msg(form, 4).Text != "Esparsa 5") {
          throw new Exception("Restauração esparsa incorreta.");
        }

        // 6b. Round-trip misto com texto complexo, conteúdo só de whitespace, anexos e mensagem vazia.
        ClearSection(form, 0);
        string[] variedValues = {
          "Aspas: \"Olá\"; barra C:\\campanhas; {NOME}; emoji 🚀\t\r\nlinha 2",
          " \t\r\n ",
          "",
          "URL https://example.test/?a=1&b=2; <tag> & texto\r\nsegunda linha",
          "{{grupo}} — ação, São Paulo, 日本語 e [1|2]"
        };
        string[] expectedVaried = new string[5];
        for (int i = 0; i < variedValues.Length; i++) {
          Msg(form, i).Text = variedValues[i];
          expectedVaried[i] = Msg(form, i).Text;
        }
        string doubleDotImage = Path.Combine(temp, "d1", "version..png"); byte[] doubleDotBytes = { 88, 0, 12, 255, 41 };
        string doubleDotDocument = Path.Combine(temp, "d2", "notes..pdf"); byte[] doubleDotDocumentBytes = { 31, 32, 33, 34 };
        File.WriteAllBytes(doubleDotImage, doubleDotBytes);
        File.WriteAllBytes(doubleDotDocument, doubleDotDocumentBytes);
        AddAttachment(Grid(form, 0), doubleDotImage, "Imagem com dois pontos", true);
        AddAttachment(Grid(form, 2), doubleDotDocument, "Anexo sem texto", false);
        string variedSection = Path.Combine(temp, "misto-conteudo.wasmsg");
        int variedFiles;
        int variedCount = SavedMessages.SaveSectionToFile(form, 0, variedSection, out variedFiles);
        if (variedCount != 5 || variedFiles != 2) throw new Exception("Round-trip misto deveria conter 5 mensagens e 2 anexos.");
        File.Delete(doubleDotImage); File.Delete(doubleDotDocument);
        for (int i = 0; i < 5; i++) { Msg(form, i).Text = "substituído " + i; Grid(form, i).Rows.Clear(); }
        int variedLoadedFiles; int[] variedLoadedSlots;
        int variedLoadedCount = SavedMessages.LoadSectionFromFile(form, 0, 4, variedSection, out variedLoadedFiles, out variedLoadedSlots);
        if (variedLoadedCount != 5 || variedLoadedFiles != 2 || !variedLoadedSlots.SequenceEqual(new[] { 0, 1, 2, 3, 4 })) {
          throw new Exception("Retorno do round-trip misto inesperado.");
        }
        for (int i = 0; i < 5; i++) {
          if (Msg(form, i).Text != expectedVaried[i]) throw new Exception("Conteúdo da mensagem " + (i + 1) + " foi alterado no round-trip misto.");
        }
        var variedImage = GetModels(Grid(form, 0));
        var variedDocument = GetModels(Grid(form, 2));
        if (variedImage.Length != 1 || !File.ReadAllBytes(variedImage[0].filePath).SequenceEqual(doubleDotBytes) || variedImage[0].Caption != "Imagem com dois pontos") {
          throw new Exception("Anexo com nome contendo '..' não foi restaurado.");
        }
        if (variedDocument.Length != 1 || !File.ReadAllBytes(variedDocument[0].filePath).SequenceEqual(doubleDotDocumentBytes) || variedDocument[0].Caption != "Anexo sem texto") {
          throw new Exception("Anexo em aba com texto vazio não foi restaurado.");
        }

        // 7. Validações de segurança e preservação em erro (anexo ausente, path traversal, índice duplicado)
        string missingAtt = Path.Combine(temp, "ausente.wasmsg");
        WriteZipManifest(missingAtt, "{\"Version\":2,\"Messages\":[{\"Index\":0,\"Message\":\"X\",\"Files\":[{\"type\":\"media\",\"filePath\":\"anexos/m1_000_naoexiste.png\"}]}]}", null, null);
        AssertThrows("anexo ausente v2", delegate { int a; int[] b; SavedMessages.LoadSectionFromFile(form, 0, 0, missingAtt, out a, out b); });

        string traversal = Path.Combine(temp, "traversal.wasmsg");
        WriteZipManifest(traversal, "{\"Version\":2,\"Messages\":[{\"Index\":0,\"Message\":\"X\",\"Files\":[{\"type\":\"media\",\"filePath\":\"anexos/../evil.txt\"}]}]}", "anexos/../evil.txt", new byte[] { 1 });
        AssertThrows("path traversal v2", delegate { int a; int[] b; SavedMessages.LoadSectionFromFile(form, 0, 0, traversal, out a, out b); });

        string dupIdx = Path.Combine(temp, "duplicado.wasmsg");
        WriteZipManifest(dupIdx, "{\"Version\":2,\"Messages\":[{\"Index\":1,\"Message\":\"A\",\"Files\":[]},{\"Index\":1,\"Message\":\"B\",\"Files\":[]}]}", null, null);
        AssertThrows("índice duplicado v2", delegate { int a; int[] b; SavedMessages.LoadSectionFromFile(form, 0, 0, dupIdx, out a, out b); });

        for (int i = 0; i < 5; i++) {
          if (Msg(form, i).Text != expectedVaried[i]) throw new Exception("Erros v2 alteraram a mensagem existente " + (i + 1) + ".");
        }
      }
      Console.WriteLine("OK"); return 0;
    } catch (Exception e) { Console.Error.WriteLine(e.ToString()); return 1; }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8
$references = @(
  '/reference:System.Windows.Forms.dll',
  '/reference:System.Drawing.dll',
  '/reference:System.Core.dll',
  '/reference:System.IO.Compression.dll',
  '/reference:System.IO.Compression.FileSystem.dll',
  ('/reference:' + (Join-Path $app 'Models.dll')),
  ('/reference:' + (Join-Path $app 'WasSavedMessages.dll'))
)
$compiled = & $csc /nologo /utf8output /codepage:65001 /target:exe /out:$testExe $references $source 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação teste::$_") }; throw 'Falha de compilação do teste de modelos.' }
Copy-Item -LiteralPath (Join-Path $app 'WAS A SENDER.exe.config') -Destination "$testExe.config"
try {
  Push-Location $app
  try { $result = & $testExe (Join-Path $app 'WAS A SENDER.exe') $env:RUNNER_TEMP 2>&1; $code = $LASTEXITCODE }
  finally { Pop-Location }
  if ($code -ne 0) { $result | ForEach-Object { Write-Host ("::error title=Detalhe teste::$_") }; throw "Teste de modelos falhou: $code" }
} finally {
  Remove-Item -LiteralPath $testExe -Force -ErrorAction SilentlyContinue
  Remove-Item -LiteralPath "$testExe.config" -Force -ErrorAction SilentlyContinue
}
Write-Host '::notice title=Modelos::Round-trip v1/v2 com conteúdo Unicode/escapado/whitespace, combinações de texto/anexos, nomes com duplo ponto, compatibilidade e rollback testados.'
