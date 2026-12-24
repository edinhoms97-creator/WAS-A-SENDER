$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Modelos::' + $_.Exception.Message); throw }
$root = Join-Path $env:RUNNER_TEMP 'was-release'
$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-RELEASE.zip'
Expand-Archive -LiteralPath $zip -DestinationPath $root
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$gate = Join-Path $app 'WasLicensing.dll'
$beforeKeygen = (Get-FileHash -LiteralPath $keygen -Algorithm SHA256).Hash
$beforeGate = (Get-FileHash -LiteralPath $gate -Algorithm SHA256).Hash
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$dll = Join-Path $app 'WasSavedMessages.dll'
$references = @('/reference:System.Windows.Forms.dll', '/reference:System.Drawing.dll', '/reference:System.IO.Compression.dll', '/reference:System.IO.Compression.FileSystem.dll', ('/reference:' + (Join-Path $app 'Models.dll')), ('/reference:' + (Join-Path $app 'Newtonsoft.Json.dll')), ('/reference:' + (Join-Path $app 'MaterialSkin.dll')))
$compiled = & $csc /nologo /target:library /out:$dll $references (Join-Path $env:GITHUB_WORKSPACE 'windows/SavedMessages.cs') 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação::$_") }; throw 'Não foi possível compilar os modelos de mensagens.' }
$cecilZip = Join-Path $env:RUNNER_TEMP 'cecil-messages.zip'
Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $cecilZip
$cecil = Join-Path $env:RUNNER_TEMP 'cecil-messages'
Expand-Archive -LiteralPath $cecilZip -DestinationPath $cecil
Add-Type -Path (Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.dll')
$plugin = [Mono.Cecil.ModuleDefinition]::ReadModule($dll)
try {
  $attach = ($plugin.Types | Where-Object { $_.FullName -eq 'WasSavedMessages.SavedMessages' }).Methods | Where-Object { $_.Name -eq 'Attach' }
  if (!$attach) { throw 'Método de integração não encontrado.' }
  foreach ($name in @('WAS A SENDER.exe','DiasSender.exe')) {
    $path = Join-Path $app $name
    $module = [Mono.Cecil.ModuleDefinition]::ReadModule($path)
    try {
      $form = $module.Types | Where-Object { $_.FullName -eq 'WASender.WaSenderForm' }
      $load = $form.Methods | Where-Object { $_.Name -eq 'Form1_Load' }
      if (!$load) { throw "Formulário principal não encontrado em $name." }
      $il = $load.Body.GetILProcessor(); $first = $load.Body.Instructions[0]
      $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Ldarg_0))
      $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($attach)))
      $module.Write("$path.new")
    } finally { $module.Dispose() }
    Move-Item -LiteralPath "$path.new" -Destination $path -Force
  }
} finally { $plugin.Dispose() }
# Reapply the previously verified icon after rewriting each executable.
$rcDir = Join-Path $env:RUNNER_TEMP 'rcedit-messages'
New-Item -ItemType Directory -Path $rcDir | Out-Null
Push-Location $rcDir
try {
  $tarball = (npm pack rcedit@5.0.2 --ignore-scripts --silent | Select-Object -Last 1)
  if ($LASTEXITCODE -ne 0) { throw 'Não foi possível obter o editor de recursos.' }
  & tar -xzf $tarball
  if ($LASTEXITCODE -ne 0) { throw 'Não foi possível extrair o editor de recursos.' }
  $rc = Join-Path $rcDir 'package/bin/rcedit-x64.exe'
  foreach ($name in @('WAS A SENDER.exe','DiasSender.exe')) {
    & $rc (Join-Path $app $name) --set-icon (Join-Path $env:GITHUB_WORKSPACE 'branding/logo.ico')
    if ($LASTEXITCODE -ne 0) { throw "Não foi possível preservar o ícone em $name." }
  }
} finally { Pop-Location }
if ((Get-FileHash -LiteralPath $keygen -Algorithm SHA256).Hash -ne $beforeKeygen -or (Get-FileHash -LiteralPath $gate -Algorithm SHA256).Hash -ne $beforeGate) { throw 'O licenciamento anterior foi alterado.' }
Write-Host '::notice title=Compatibilidade::Keygen, lote e licenciamento anteriores preservados.'
