$ErrorActionPreference = 'Stop'
$root = Join-Path $env:RUNNER_TEMP 'was-release'
New-Item -ItemType Directory -Path $root -Force | Out-Null
$oldZip = Join-Path $env:RUNNER_TEMP 'previous-build/WAS-A-SENDER-TESTE.zip'
if (!(Test-Path -LiteralPath $oldZip)) { throw 'Pacote testado anteriormente não encontrado.' }
Expand-Archive -LiteralPath $oldZip -DestinationPath $root
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$common = Join-Path $app 'ProjectCommon.dll'
$originalExe = Join-Path $app 'DiasSender.exe'
$gate = Join-Path $app 'WasLicensing.dll'
foreach ($path in @($app,$keygen,$common,$originalExe,$gate)) { if (!(Test-Path -LiteralPath $path)) { throw "Arquivo necessário não encontrado: $path" } }
$beforeKeygen = (Get-FileHash -Algorithm SHA256 $keygen).Hash
$beforeGate = (Get-FileHash -Algorithm SHA256 $gate).Hash

# Preserve the tested key batch: edit the existing executable, never rebuild the keygen or licensing library.
$pkg = Join-Path $env:RUNNER_TEMP 'cecil.zip'
Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $pkg
$cecil = Join-Path $env:RUNNER_TEMP 'cecil-release'
Expand-Archive -LiteralPath $pkg -DestinationPath $cecil
Add-Type -Path (Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.dll')
$module = [Mono.Cecil.ModuleDefinition]::ReadModule($originalExe)
try {
  # Replace legacy branding only in display literals, not in activation protocol or identifiers.
  $renamed = 0
  foreach ($type in $module.Types) {
    foreach ($method in $type.Methods) {
      if (-not $method.HasBody -or ($type.FullName -eq 'WASender.Activate' -and $method.Name -eq 'btnActivate_Click')) { continue }
      foreach ($item in $method.Body.Instructions) {
        if ($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Ldstr -and $item.Operand -is [string] -and $item.Operand -match '(?i)dias\s*sender') {
          $item.Operand = [regex]::Replace($item.Operand, '(?i)dias\s*sender', 'WAS A SENDER')
          $renamed++
        }
      }
    }
  }
  if ($renamed -lt 1) { throw 'Rótulos de marca anteriores não encontrados.' }
  Write-Host ("::notice title=Marca::Rótulos anteriores substituídos: $renamed")
  $strings = $module.Types | Where-Object { $_.FullName -eq 'WASender.Strings' }
  $initializer = $strings.Methods | Where-Object { $_.Name -eq '.cctor' }
  $instruction = $initializer.Body.Instructions | Where-Object { $_.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Call -and $_.Operand.Name -eq 'get_LogoWA' } | Select-Object -First 1
  $pathGetter = $module.GetMemberReferences() | Where-Object { $_.Name -eq 'get_ExecutablePath' -and $_.DeclaringType.FullName -eq 'System.Windows.Forms.Application' } | Select-Object -First 1
  $drawing = $module.AssemblyReferences | Where-Object { $_.Name -eq 'System.Drawing' } | Select-Object -First 1
  if ($null -eq $instruction -or $null -eq $pathGetter -or $null -eq $drawing) { throw 'Ponto de ícone do aplicativo não encontrado.' }
  $iconType = [Mono.Cecil.TypeReference]::new('System.Drawing','Icon',$module,$drawing)
  $extract = [Mono.Cecil.MethodReference]::new('ExtractAssociatedIcon',$iconType,$iconType)
  $extract.HasThis = $false
  $extract.Parameters.Add([Mono.Cecil.ParameterDefinition]::new($module.TypeSystem.String))
  $instruction.Operand = $pathGetter
  $processor = $initializer.Body.GetILProcessor()
  $processor.InsertAfter($instruction, $processor.Create([Mono.Cecil.Cil.OpCodes]::Call, $extract))
  $module.Write("$originalExe.changed")
} finally { $module.Dispose() }
Move-Item -LiteralPath "$originalExe.changed" -Destination $originalExe -Force

# Modify only visible translation values, not technical identifiers or the Portuguese word "dias".
Get-ChildItem -LiteralPath (Join-Path $app 'languages') -Filter '*.json' -File -Recurse | ForEach-Object {
  $path = $_.FullName
  $translations = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
  foreach ($item in $translations) {
    if ($null -ne $item.value -and $item.value -is [string]) {
      if ($item.name -eq 'AppName') { $item.value = 'WAS A SENDER' }
      else { $item.value = [regex]::Replace($item.value, '(?i)dias\s*sender|@diasdotrafego', 'WAS A SENDER') }
    }
  }
  [IO.File]::WriteAllText($path, (ConvertTo-Json -InputObject @($translations) -Depth 30), [Text.UTF8Encoding]::new($false))
}
$dashboard = Join-Path $app 'HelpDocs/Dashboard.html'
if (Test-Path -LiteralPath $dashboard) {
  $html = [IO.File]::ReadAllText($dashboard)
  $pattern = '(?is)<script\b[^>]*>.*?</script\s*>|<style\b[^>]*>.*?</style\s*>|(?<text>>[^<]+<)'
  $html = [regex]::Replace($html, $pattern, [System.Text.RegularExpressions.MatchEvaluator]{
    param($match)
    if (-not $match.Groups['text'].Success) { return $match.Value }
    return [regex]::Replace($match.Value, '(?i)dias\s*sender|@diasdotrafego', 'WAS A SENDER')
  })
  [IO.File]::WriteAllText($dashboard, $html, [Text.UTF8Encoding]::new($false))
}
Copy-Item -LiteralPath (Join-Path $env:GITHUB_WORKSPACE 'branding/logo.png') -Destination (Join-Path $app 'Logo WAS A SENDER.png')

# The original filename remains for the scheduler, which refers to it. A user-facing alias is added.
$alias = Join-Path $app 'WAS A SENDER.exe'
Copy-Item -LiteralPath $originalExe -Destination $alias
Copy-Item -LiteralPath "$originalExe.config" -Destination "$alias.config"
$icon = Join-Path $env:GITHUB_WORKSPACE 'branding/logo.ico'
$rcFolder = Join-Path $env:RUNNER_TEMP 'rcedit'
New-Item -ItemType Directory -Path $rcFolder | Out-Null
Push-Location $rcFolder
try {
  $tarball = (npm pack rcedit@5.0.2 --ignore-scripts --silent | Select-Object -Last 1)
  if ($LASTEXITCODE -ne 0) { throw 'Não foi possível obter o editor de recursos.' }
  & tar -xzf $tarball
  if ($LASTEXITCODE -ne 0) { throw 'Não foi possível extrair o editor de recursos.' }
  $rc = Join-Path $rcFolder 'package/bin/rcedit-x64.exe'
  foreach ($exe in @($originalExe,$alias)) {
    & $rc $exe --set-icon $icon
    if ($LASTEXITCODE -ne 0) { throw 'Não foi possível aplicar o ícone ao aplicativo.' }
  }
} finally { Pop-Location }
if ((Get-FileHash -Algorithm SHA256 $keygen).Hash -ne $beforeKeygen) { throw 'O gerador foi alterado.' }
if ((Get-FileHash -Algorithm SHA256 $gate).Hash -ne $beforeGate) { throw 'A biblioteca de licenças foi alterada.' }
Write-Host '::notice title=Compatibilidade::Gerador e lote de licenças preservados byte a byte.'
