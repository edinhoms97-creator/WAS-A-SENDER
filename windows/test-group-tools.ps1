$ErrorActionPreference = 'Stop'

$workspace = [string]$env:GITHUB_WORKSPACE
if ([string]::IsNullOrWhiteSpace($workspace)) { $workspace = (Get-Location).Path }
$runnerTemp = [string]$env:RUNNER_TEMP
if ([string]::IsNullOrWhiteSpace($runnerTemp)) { $runnerTemp = [IO.Path]::GetTempPath() }
$dashboard = [string]$env:WAS_GROUP_TOOLS_DASHBOARD
if ([string]::IsNullOrWhiteSpace($dashboard)) {
  $dashboard = Join-Path $runnerTemp 'was-release/WAS A SENDER/HelpDocs/Dashboard.html'
}
if (!(Test-Path -LiteralPath $dashboard)) { throw "Dashboard.html do build não encontrado: $dashboard" }

$skin = ([string]$env:WAS_GROUP_TOOLS_SKIN).Trim().ToLowerInvariant()
if ([string]::IsNullOrWhiteSpace($skin)) { $skin = 'grafite-v2' }
if ($skin -notin @('grafite-v2','cinza-v3')) { throw "Skin de teste não suportada: $skin" }
$testMode = ([string]$env:WAS_GROUP_TOOLS_TEST_MODE).Trim().ToLowerInvariant()
if ([string]::IsNullOrWhiteSpace($testMode)) { $testMode = 'all' }
if ($testMode -notin @('all','dashboard')) { throw "Modo de teste não suportado: $testMode" }

$browserPath = [string]$env:WAS_CHROMIUM_PATH
if ([string]::IsNullOrWhiteSpace($browserPath) -or !(Test-Path -LiteralPath $browserPath)) {
  $candidates = New-Object 'System.Collections.Generic.List[string]'
  $programFiles = [Environment]::GetEnvironmentVariable('ProgramFiles')
  $programFilesX86 = [Environment]::GetEnvironmentVariable('ProgramFiles(x86)')
  $localAppData = [Environment]::GetEnvironmentVariable('LOCALAPPDATA')
  foreach ($base in @($programFiles, $programFilesX86)) {
    if ([string]::IsNullOrWhiteSpace($base)) { continue }
    $candidates.Add((Join-Path $base 'Google/Chrome/Application/chrome.exe'))
    $candidates.Add((Join-Path $base 'Microsoft/Edge/Application/msedge.exe'))
    $candidates.Add((Join-Path $base 'Chromium/Application/chrome.exe'))
  }
  if (-not [string]::IsNullOrWhiteSpace($localAppData)) {
    $candidates.Add((Join-Path $localAppData 'Google/Chrome/Application/chrome.exe'))
    $candidates.Add((Join-Path $localAppData 'Microsoft/Edge/Application/msedge.exe'))
  }
  foreach ($commandName in @('chrome.exe', 'msedge.exe', 'chromium.exe')) {
    $command = Get-Command -Name $commandName -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($command -and $command.Source) { $candidates.Add($command.Source) }
  }
  foreach ($candidate in $candidates) {
    if (Test-Path -LiteralPath $candidate) { $browserPath = $candidate; break }
  }
}

$testTools = Join-Path $runnerTemp 'was-group-tools-chromium'
if ([string]::IsNullOrWhiteSpace($browserPath)) {
  $playwrightPackageName = 'playwright'
  $playwrightPackage = Join-Path $testTools 'node_modules/playwright'
} else {
  $playwrightPackageName = 'playwright-core'
  $playwrightPackage = Join-Path $testTools 'node_modules/playwright-core'
}
if (!(Test-Path -LiteralPath (Join-Path $playwrightPackage 'index.js'))) {
  New-Item -ItemType Directory -Path $testTools -Force | Out-Null
  $installOutput = & npm install --prefix $testTools --no-audit --no-fund --no-save ($playwrightPackageName + '@1.66.1') 2>&1
  $installCode = $LASTEXITCODE
  $installOutput | ForEach-Object { Write-Host $_.ToString() }
  if ($installCode -ne 0) { throw "Não foi possível instalar $playwrightPackageName para os testes Chromium (exit=$installCode)." }
}

if ([string]::IsNullOrWhiteSpace($browserPath)) {
  $playwrightCli = Join-Path $playwrightPackage 'cli.js'
  if (!(Test-Path -LiteralPath $playwrightCli)) { throw "CLI do Playwright não encontrada: $playwrightCli" }
  $browserInstallOutput = & node $playwrightCli install chromium 2>&1
  $browserInstallCode = $LASTEXITCODE
  $browserInstallOutput | ForEach-Object { Write-Host $_.ToString() }
  if ($browserInstallCode -ne 0) { throw "Não foi possível instalar Chromium pelo Playwright (exit=$browserInstallCode)." }
  Remove-Item Env:WAS_CHROMIUM_PATH -ErrorAction SilentlyContinue
} else {
  $env:WAS_CHROMIUM_PATH = $browserPath
  Write-Host "Usando Chromium compatível instalado: $browserPath"
}

$testScript = Join-Path $workspace 'scripts/test-group-tools-chromium.mjs'
if (!(Test-Path -LiteralPath $testScript)) { throw "Teste Chromium não encontrado: $testScript" }
$env:WAS_GROUP_TOOLS_SKIN = $skin
$env:WAS_GROUP_TOOLS_TEST_MODE = $testMode
$env:WAS_GROUP_TOOLS_DASHBOARD = (Resolve-Path -LiteralPath $dashboard).Path
$env:WAS_PLAYWRIGHT_CORE = $playwrightPackage

Write-Host "Dashboard: $env:WAS_GROUP_TOOLS_DASHBOARD"
$testOutput = & node $testScript 2>&1
$testCode = $LASTEXITCODE
$testOutput | ForEach-Object { Write-Host $_.ToString() }
if ($testCode -ne 0) { throw "Teste Chromium das ferramentas/dashboard falhou (exit=$testCode)." }
if ($testMode -eq 'dashboard') {
  Write-Host "::notice title=Dashboard::20 cards, ações e ícones originais em 4x5 (95%) passaram no Chromium ($skin)."
} else {
  Write-Host "::notice title=Ferramentas de grupos::Seis ferramentas locais e dashboard de 20 cards passaram no Chromium ($skin)."
}
