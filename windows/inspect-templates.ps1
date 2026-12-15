$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Inspeção::' + $_.Exception.Message); throw }
$root = Join-Path $env:RUNNER_TEMP 'was-release'
$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-RELEASE.zip'
Expand-Archive -LiteralPath $zip -DestinationPath $root
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$exe = Join-Path $app 'WAS A SENDER.exe'
$gate = Join-Path $app 'WasLicensing.dll'
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$source = Join-Path $env:RUNNER_TEMP 'WasLayout.cs'
$dll = Join-Path $app 'WasLayout.dll'
@'
using System;
using System.IO;
using System.Reflection;
using System.Windows.Forms;
public static class WasLayout {
  public static void Attach(Form form) {
    try {
      var names = new [] {"tabMain","materialCard2","materialCard5","materialTabControl2","materialTabControl1", "tabPage3","tabPage7","txtMsgOne","txtMsgOneGroup","groupBox1","groupBox6","dataGridView1","dataGridView6","btnAddFileOne","materialButton4"};
      var list = new System.Collections.Generic.List<string>();
      foreach (var name in names) {
        var field = form.GetType().GetField(name, BindingFlags.Instance | BindingFlags.NonPublic | BindingFlags.Public);
        var control = field == null ? null : field.GetValue(form) as Control;
        if (control == null) { list.Add(name+"=ausente"); continue; }
        list.Add(name+"="+control.GetType().FullName+", parent="+(control.Parent == null ? "none" : control.Parent.Name)+", bounds="+control.Bounds+", anchor="+control.Anchor+", dock="+control.Dock);
      }
      File.WriteAllLines(Path.Combine(Path.GetTempPath(), "was-control-layout.txt"), list);
    } catch (Exception e) { File.WriteAllText(Path.Combine(Path.GetTempPath(), "was-control-layout.txt"), "ERROR: "+e.Message); }
  }
}
'@ | Set-Content -LiteralPath $source -Encoding utf8
$output = & $csc /nologo /target:library /out:$dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll $source 2>&1
if ($LASTEXITCODE -ne 0) { $output | ForEach-Object { Write-Host ("::error title=Compilação::$_") }; throw 'Falha de compilação da inspeção.' }
$pkg = Join-Path $env:RUNNER_TEMP 'cecil-inspection.zip'
Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $pkg
$cecil = Join-Path $env:RUNNER_TEMP 'cecil-inspection'
Expand-Archive -LiteralPath $pkg -DestinationPath $cecil
Add-Type -Path (Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.dll')
$plugin = [Mono.Cecil.ModuleDefinition]::ReadModule($dll)
$module = [Mono.Cecil.ModuleDefinition]::ReadModule($exe)
try {
  $target = ($module.Types | Where-Object { $_.FullName -eq 'WASender.WaSenderForm' }).Methods | Where-Object { $_.Name -eq 'Form1_Load' }
  $attach = $plugin.Types | Where-Object { $_.FullName -eq 'WasLayout' } | ForEach-Object { $_.Methods | Where-Object { $_.Name -eq 'Attach' } }
  if (!$target -or !$attach) { throw 'Métodos de inspeção ausentes.' }
  $il = $target.Body.GetILProcessor(); $first = $target.Body.Instructions[0]
  $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Ldarg_0))
  $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($attach)))
  $module.Write("$exe.inspection")
} finally { $module.Dispose(); $plugin.Dispose() }
Move-Item -LiteralPath "$exe.inspection" -Destination $exe -Force
# Activate only the disposable runner, using a key from the paired generator without printing it.
$testSource = Join-Path $env:GITHUB_WORKSPACE 'windows/test-release.ps1'
# Reuse the existing test harness: it activates and runs the inspected executable.
& $testSource
$report = Join-Path ([IO.Path]::GetTempPath()) 'was-control-layout.txt'
if (!(Test-Path -LiteralPath $report)) { throw 'Relatório de layout não foi gerado.' }
$lines = Get-Content -LiteralPath $report -Encoding UTF8
if ($lines[0] -like 'ERROR:*') { throw $lines[0] }
for ($i=0; $i -lt $lines.Count; $i+=4) {
  $last = [Math]::Min($i+3, $lines.Count-1)
  Write-Host ('::notice title=Controles::' + ($lines[$i..$last] -join ' || '))
}
