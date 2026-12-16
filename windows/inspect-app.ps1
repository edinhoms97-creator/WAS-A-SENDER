$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Inspeção da interface real::' + $_.Exception.Message); throw }
# Read-only evidence collection: the real window, its controls and the HelpDocs pages.
# Nothing is injected into the executable here.
$root = Join-Path $env:RUNNER_TEMP 'was-release'
$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-MENSAGENS.zip'
$app = Join-Path $root 'WAS A SENDER'
if (!(Test-Path -LiteralPath $app)) {
  if (!(Test-Path -LiteralPath $zip)) { throw 'Pacote base não encontrado.' }
  Expand-Archive -LiteralPath $zip -DestinationPath $root -Force
}
$target = Join-Path $app 'WAS A SENDER.exe'
if (!(Test-Path -LiteralPath $target)) { $target = Join-Path $app 'DiasSender.exe' }
if (!(Test-Path -LiteralPath $target)) { throw 'Executável principal não encontrado.' }
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$out = Join-Path $env:GITHUB_WORKSPACE 'windows/reference/app'
if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Recurse -Force }
New-Item -ItemType Directory -Path $out -Force | Out-Null
$references = @('/reference:System.Windows.Forms.dll', '/reference:System.Drawing.dll')
$inspect = Join-Path $app 'WasAppInspect.exe'
$compiled = & $csc /nologo /target:exe /out:$inspect $references (Join-Path $env:GITHUB_WORKSPACE 'windows/tools/inspect/WasAppInspect.cs') 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação da inspeção::$_") }; throw 'Não foi possível compilar a inspeção.' }
Push-Location $app
try {
  & $inspect $target $out
  Write-Host ("::notice title=Inspeção::código " + $LASTEXITCODE)
} finally { Pop-Location }
if (Test-Path -LiteralPath (Join-Path $out 'error.txt')) { Get-Content -LiteralPath (Join-Path $out 'error.txt') | Select-Object -First 12 | ForEach-Object { Write-Host ("::error title=Inspeção::$_") } }

# The HelpDocs pages are the only HTML surface the application already uses.
$help = Join-Path $app 'HelpDocs'
$docs = Join-Path $out 'helpdocs'
New-Item -ItemType Directory -Path $docs -Force | Out-Null
if (Test-Path -LiteralPath $help) {
  Get-ChildItem -LiteralPath $help -Filter '*.html' -File -Recurse | ForEach-Object {
    $relative = $_.FullName.Substring($help.Length).TrimStart('\', '/')
    $destination = Join-Path $docs $relative
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    Copy-Item -LiteralPath $_.FullName -Destination $destination -Force
  }
  Get-ChildItem -LiteralPath $help -File -Recurse | Select-Object -First 60 | ForEach-Object {
    ($_.FullName.Substring($help.Length) + ' -> ' + $_.Length) | Add-Content -LiteralPath (Join-Path $out 'helpdocs-listagem.txt')
  }
}
$languages = Join-Path $app 'languages'
if (Test-Path -LiteralPath $languages) {
  Get-ChildItem -LiteralPath $languages -Filter '*.json' -File -Recurse | ForEach-Object {
    ($_.Name + ' -> ' + $_.Length) | Add-Content -LiteralPath (Join-Path $out 'idiomas.txt')
  }
}

# The real application is started so the Windows presentation can be reviewed.
$shots = Join-Path $app 'WasAppShots.exe'
$compiled = & $csc /nologo /target:exe /out:$shots $references (Join-Path $env:GITHUB_WORKSPACE 'windows/tools/inspect/WasAppShots.cs') 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação das capturas::$_") }; throw 'Não foi possível compilar as capturas do aplicativo.' }
Push-Location $app
try { & $shots $target (Join-Path $out 'app-shots') 3 } finally { Pop-Location }
Get-Process 'WAS A SENDER', 'DiasSender' -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue

# Same legacy engine the application uses, with and without Internet Explorer 11 emulation.
$shot = Join-Path $app 'WasDashboardShot.exe'
$compiled = & $csc /nologo /target:exe /out:$shot $references (Join-Path $env:GITHUB_WORKSPACE 'windows/tools/inspect/WasDashboardShot.cs') 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação da captura::$_") }; throw 'Não foi possível compilar a captura do dashboard.' }
$dashboard = Join-Path $help 'Dashboard.html'
Push-Location $app
try {
  if (Test-Path -LiteralPath $dashboard) {
    & $shot $dashboard (Join-Path $out 'dashboard-padrao') 'padrao' 1200 760
    & $shot $dashboard (Join-Path $out 'dashboard-ie11') 'ie11' 1200 760
  }
} finally { Pop-Location }
Get-ChildItem -LiteralPath $out -File -Recurse | ForEach-Object {
  Write-Host ("::notice title=Evidência::" + $_.FullName.Substring($out.Length).TrimStart('\', '/') + ' (' + $_.Length + ' bytes)')
}
Write-Host '::notice title=Inspeção::Evidências gravadas em windows/reference/app para revisão.'
