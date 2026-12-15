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
using System.Linq;
using System.Reflection;
using System.Windows.Forms;
using WasSavedMessages;
using WASender.Models;
public static class WasSavedMessagesTest {
  static object Field(Form form, string name) {
    var f = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
    if (f == null) throw new Exception("Campo não encontrado: " + name);
    return f.GetValue(form);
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
          if (grid.Bounds.IntersectsWith(save[0].Bounds) || grid.Bounds.IntersectsWith(open[0].Bounds)) throw new Exception("Botões sobrepostos à grade " + i + ": grupo=" + group.ClientRectangle + ", grade=" + grid.Bounds + ", salvar=" + save[0].Bounds + ", abrir=" + open[0].Bounds);
        }
        var text = (Control)Field(form, "txtMsgOne");
        var targetGrid = (DataGridView)Field(form, "dataGridView1");
        targetGrid.Rows.Clear();
        text.Text = "Olá {NOME}, teste com anexo e acentuação.";
        string temp = Path.Combine(args[1], "templates-test"); Directory.CreateDirectory(temp);
        string source = Path.Combine(temp, "original.png");
        byte[] bytes = { 7, 9, 13, 21, 34, 55 };
        File.WriteAllBytes(source, bytes);
        var model = new FilesModel { type = "media", filePath = source, fileName = "original.png", Caption = "Legenda de teste", attachWithMainMessage = true };
        int row = targetGrid.Rows.Add("media", source, "Legenda de teste", true);
        targetGrid.Rows[row].Tag = model;
        string template = Path.Combine(temp, "mensagem.wasmsg");
        SavedMessages.SaveToFile(text, targetGrid, template);
        if (!File.Exists(template)) throw new Exception("Modelo não criado.");
        if (model.filePath != source || !File.Exists(source)) throw new Exception("O salvamento alterou o anexo original.");
        File.Delete(source); text.Text = "Conteúdo a substituir"; targetGrid.Rows.Clear();
        SavedMessages.LoadFromFile(form, text, targetGrid, template);
        if (text.Text != "Olá {NOME}, teste com anexo e acentuação.") throw new Exception("Mensagem restaurada incorretamente.");
        var restored = targetGrid.Rows.Cast<DataGridViewRow>().Where(r => !r.IsNewRow).Select(r => r.Tag as FilesModel).FirstOrDefault();
        if (restored == null || restored.Caption != "Legenda de teste" || !restored.attachWithMainMessage || !File.Exists(restored.filePath)) throw new Exception("Metadados do anexo não foram restaurados.");
        if (!File.ReadAllBytes(restored.filePath).SequenceEqual(bytes)) throw new Exception("Conteúdo do anexo não confere.");
        string invalid = Path.Combine(temp, "invalido.wasmsg"); File.WriteAllText(invalid, "não é um arquivo válido");
        bool failed = false; try { SavedMessages.LoadFromFile(form, text, targetGrid, invalid); } catch { failed = true; }
        if (!failed || text.Text != "Olá {NOME}, teste com anexo e acentuação." || targetGrid.Rows.Cast<DataGridViewRow>().Count(r => !r.IsNewRow) != 1) throw new Exception("Modelo inválido alterou conteúdo existente.");
        targetGrid.Rows.Clear(); text.Text = "Somente texto";
        string textOnly = Path.Combine(temp, "texto.wasmsg");
        SavedMessages.SaveToFile(text, targetGrid, textOnly); text.Text = "Outro";
        SavedMessages.LoadFromFile(form, text, targetGrid, textOnly);
        if (text.Text != "Somente texto" || targetGrid.Rows.Cast<DataGridViewRow>().Any(r => !r.IsNewRow)) throw new Exception("Modelo só de texto falhou.");
      }
      Console.WriteLine("OK"); return 0;
    } catch (Exception e) { Console.Error.WriteLine(e.ToString()); return 1; }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8
$references = @('/reference:System.Windows.Forms.dll', '/reference:System.Drawing.dll', '/reference:System.Core.dll', ('/reference:' + (Join-Path $app 'Models.dll')), ('/reference:' + (Join-Path $app 'WasSavedMessages.dll')))
$compiled = & $csc /nologo /target:exe /out:$testExe $references $source 2>&1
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
Write-Host '::notice title=Modelos::Texto, anexo, legenda, cópia portátil, modelo inválido e botões em 10 abas testados.'
