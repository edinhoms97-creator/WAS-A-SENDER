$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Teste Windows::' + $_.Exception.Message); throw }
$root = Join-Path $env:RUNNER_TEMP 'was-release'
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$exe = Join-Path $app 'WAS A SENDER.exe'
$gate = Join-Path $app 'WasLicensing.dll'
$icon = [System.Drawing.Icon]::ExtractAssociatedIcon($exe)
if ($null -eq $icon) { throw 'Ícone do executável não encontrado.' }
$icon.Dispose()
# Inspect all translation files and verify that branding and JSON structure remain readable.
$languageCount = 0
Get-ChildItem -LiteralPath (Join-Path $app 'languages') -Filter '*.json' -File -Recurse | ForEach-Object {
  $values = Get-Content -LiteralPath $_.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
  if (@($values).Count -eq 0) { throw "Idioma vazio: $($_.Name)" }
  $appNames = @($values | Where-Object { $_.name -eq 'AppName' })
  if ($appNames.Count -gt 0 -and @($appNames | Where-Object { $_.value -ne 'WAS A SENDER' }).Count -gt 0) { throw "Nome inesperado no idioma $($_.Name)." }
  $script:languageCount++
}
if ($languageCount -lt 20) { throw 'Conjunto de idiomas incompleto.' }
Write-Host ("::notice title=Idiomas::$languageCount arquivos carregados com sucesso.")

# Run a first-use activation with a real key embedded in the original paired generator.
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$testSource = Join-Path $env:RUNNER_TEMP 'WasReleaseActivationTest.cs'
$testExe = Join-Path $app 'WasReleaseActivationTest.exe'
@'
using System;
using System.IO;
using System.Reflection;
using System.Windows.Forms;
using WasLicensing;
public static class ReleaseActivationTest {
  [STAThread] public static int Main(string[] args) {
    var keygen = Assembly.LoadFrom(args[0]);
    string key;
    using (var stream = keygen.GetManifestResourceStream("WasKeygen.Keys")) {
      if (stream == null) return 2;
      using (var reader = new StreamReader(stream)) { key = reader.ReadLine(); }
    }
    bool invoked = false;
    Application.Idle += delegate {
      if (invoked) return;
      foreach (Form form in Application.OpenForms) {
        if (form.Text != "Ativar WAS A SENDER") continue;
        TextBox input = null; Button button = null;
        foreach (Control c in form.Controls) {
          if (c is TextBox) input = (TextBox)c;
          if (c is Button && c.Text == "Ativar") button = (Button)c;
        }
        if (input != null && button != null) { invoked = true; input.Text = key; button.PerformClick(); }
        break;
      }
    };
    return LicenseGate.EnsureActivated() && invoked && LicenseGate.IsActive() ? 0 : 1;
  }
}
'@ | Set-Content -LiteralPath $testSource -Encoding utf8
$compilation = & $csc /nologo /target:exe /out:$testExe /reference:$gate /reference:System.Windows.Forms.dll /reference:System.Web.Extensions.dll $testSource 2>&1
if ($LASTEXITCODE -ne 0) { $compilation | ForEach-Object { Write-Host ("::error title=Compilação::$_") }; throw 'Não foi possível compilar o teste de ativação.' }
$state = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'WAS A SENDER/license.dat'
Remove-Item -LiteralPath $state -Force -ErrorAction SilentlyContinue

# Prove the shipped application itself blocks a first launch and presents the Gate activation UI.
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
$unlicensedProcess = Start-Process -FilePath $exe -WorkingDirectory $app -PassThru
try {
  $activationWindow = $null
  $windowNames = @()
  for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Milliseconds 500
    $unlicensedProcess.Refresh()
    if ($unlicensedProcess.HasExited) {
      $crashDetails = ''
      try {
        $events = @(Get-WinEvent -FilterHashtable @{ LogName = 'Application'; StartTime = (Get-Date).AddMinutes(-2) } -ErrorAction SilentlyContinue |
          Where-Object { $_.Message -match 'WAS A SENDER\.exe|WasLicensing' } | Select-Object -First 4)
        $runtimeEvent = $events | Where-Object { $_.ProviderName -match '\.NET Runtime' } | Select-Object -First 1
        $eventText = if ($runtimeEvent) { $runtimeEvent.Message } else { ($events | ForEach-Object { $_.Message }) -join ' | ' }
        $flatMessage = $eventText -replace '[\r\n]+', ' | '
        $missingMatch = [regex]::Match($flatMessage, "Could not load file or assembly '([^']+)'")
        if ($missingMatch.Success) { $crashDetails = "MissingAssembly=$($missingMatch.Groups[1].Value)" }
        else {
          $exceptionIndex = $flatMessage.IndexOf('Exception Info:', [StringComparison]::OrdinalIgnoreCase)
          if ($exceptionIndex -ge 0) { $crashDetails = $flatMessage.Substring($exceptionIndex) }
          else { $crashDetails = $flatMessage }
        }
        if ($crashDetails.Length -gt 1000) { $crashDetails = $crashDetails.Substring(0, 1000) }
      } catch { }
      throw "Aplicativo encerrou sem apresentar a tela de ativação inicial (exit=$($unlicensedProcess.ExitCode); $crashDetails)."
    }
    $rootElement = [System.Windows.Automation.AutomationElement]::RootElement
    $condition = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ProcessIdProperty, $unlicensedProcess.Id)
    $windows = $rootElement.FindAll([System.Windows.Automation.TreeScope]::Children, $condition)
    $windowNames = @()
    foreach ($window in $windows) {
      $windowNames += $window.Current.Name
      if ($window.Current.Name -eq 'Ativar WAS A SENDER') { $activationWindow = $window; break }
    }
    if ($null -ne $activationWindow) { break }
  }
  if ($null -eq $activationWindow) {
    $stateExists = Test-Path -LiteralPath $state
    throw "Primeira inicialização sem licença não exigiu ativação (janelas: '$($windowNames -join '|')'; license.dat=$stateExists)."
  }
  $cancelCondition = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::NameProperty, 'Cancelar')
  $cancelButton = $activationWindow.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $cancelCondition)
  if ($null -eq $cancelButton) { throw 'Botão Cancelar não encontrado na tela de ativação de primeira inicialização.' }
  try {
    if ($cancelButton.Current.IsEnabled) {
      $cancelButton.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke()
    } else {
      throw 'Cancel button is disabled or unsupported by UIA.'
    }
  } catch {
    # Some WinForms UIA providers expose only keyboard/default-action patterns for this button.
    Add-Type -AssemblyName System.Windows.Forms
    $activationWindow.SetFocus()
    [System.Windows.Forms.SendKeys]::SendWait('{ESC}')
  }
  if (-not $unlicensedProcess.WaitForExit(15000)) { throw 'O aplicativo não encerrou após cancelar a ativação.' }
  if ($unlicensedProcess.ExitCode -ne 0) { throw "Saída inesperada após cancelar ativação: $($unlicensedProcess.ExitCode)." }
  Write-Host '::notice title=Gate inicial::Aplicativo sem licença exigiu ativação online/legada e encerrou ao cancelar.'
} finally {
  $unlicensedProcess.Refresh(); if (!$unlicensedProcess.HasExited) { Stop-Process -Id $unlicensedProcess.Id -Force }
}

$testProcess = Start-Process -FilePath $testExe -WorkingDirectory $app -ArgumentList ('"' + $keygen + '"') -PassThru
try {
  if (-not $testProcess.WaitForExit(30000)) { throw 'Tempo excedido no teste de ativação.' }
  if ($testProcess.ExitCode -ne 0) { throw "Falha no teste de ativação: $($testProcess.ExitCode)." }
} finally {
  $testProcess.Refresh(); if (!$testProcess.HasExited) { Stop-Process -Id $testProcess.Id -Force }
  Remove-Item -LiteralPath $testExe -Force -ErrorAction SilentlyContinue
}
Write-Host '::notice title=Ativação::Chave do Keygen anterior ativa a licença no Windows.'

# Verify a valid legacy session starts the renamed application and exposes its main window.
$process = Start-Process -FilePath $exe -WorkingDirectory $app -PassThru
try {
  $found = $false
  $names = @()
  for ($i = 0; $i -lt 45; $i++) {
    Start-Sleep -Seconds 1
    $process.Refresh()
    if ($process.HasExited) { throw "Aplicativo encerrou durante inicialização: $($process.ExitCode)." }
    if ($i -lt 4) { continue }
    $rootElement = [System.Windows.Automation.AutomationElement]::RootElement
    $condition = New-Object System.Windows.Automation.PropertyCondition([System.Windows.Automation.AutomationElement]::ProcessIdProperty, $process.Id)
    $windows = $rootElement.FindAll([System.Windows.Automation.TreeScope]::Children, $condition)
    $names = @(); foreach ($window in $windows) { $names += $window.Current.Name }
    if ('WAS A SENDER' -in $names) { $found = $true; break }
  }
  if (-not $found) { throw "A janela principal com o nome esperado não foi encontrada (responding=$($process.Responding), mainTitle='$($process.MainWindowTitle)', names='$($names -join '|')')." }
  Write-Host '::notice title=Inicialização::Janela principal WAS A SENDER aberta com a licença preservada.'
} finally { $process.Refresh(); if (!$process.HasExited) { Stop-Process -Id $process.Id -Force } }
