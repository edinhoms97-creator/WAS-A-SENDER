$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Interface::' + $_.Exception.Message); throw }
# Applies the approved interface (index.html) to the tested package:
#   * HelpDocs dashboard: new identity, four real sections, zoom, settings and support
#   * Windows presentation: palette, rounded cards, dark tables (Chromium untouched)
#   * COM bridge so the page can use real application data
# The key batch, the license gate, the saved messages and the browser are preserved.
$root = Join-Path $env:RUNNER_TEMP 'was-release'
$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-MENSAGENS.zip'
if (!(Test-Path -LiteralPath $zip)) { throw 'Pacote base não encontrado.' }
Expand-Archive -LiteralPath $zip -DestinationPath $root -Force
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$gate = Join-Path $app 'WasLicensing.dll'
$messages = Join-Path $app 'WasSavedMessages.dll'
foreach ($path in @($app, $keygen, $gate, $messages)) { if (!(Test-Path -LiteralPath $path)) { throw "Item necessário não encontrado: $path" } }
$before = @{}
foreach ($item in @($keygen, $gate, $messages)) { $before[$item] = (Get-FileHash -LiteralPath $item -Algorithm SHA256).Hash }

# ------------------------------------------------------------------ dashboard
$dashboard = Join-Path $app 'HelpDocs/Dashboard.html'
if (!(Test-Path -LiteralPath $dashboard)) { throw 'Dashboard de ferramentas não encontrado.' }
$dashboardText = [IO.File]::ReadAllText($dashboard)
if (([regex]::Matches($dashboardText, '(?i)</head>')).Count -ne 1) { throw 'Dashboard em formato inesperado (head).' }
if (([regex]::Matches($dashboardText, '(?i)</body>')).Count -ne 1) { throw 'Dashboard em formato inesperado (body).' }
if (([regex]::Matches($dashboardText, 'class="card"')).Count -ne 20) { throw 'Os 20 cards originais não foram encontrados.' }
foreach ($id in @('Box_GoogleContactCSVGenerator', 'Box_WhatsAppWarmerGroup', 'Box_GroupLinkVerify', 'Box_Scheduler', 'Box_SocialMediaExtractor')) {
  if (([regex]::Matches($dashboardText, 'id="' + $id + '"')).Count -ne 1) { throw "Card original não encontrado: $id" }
}

$iconsDir = Join-Path $app 'HelpDocs/images/was-tools'
New-Item -ItemType Directory -Path $iconsDir -Force | Out-Null
for ($i = 1; $i -le 20; $i++) {
  $icon = Join-Path $env:GITHUB_WORKSPACE "windows/tools-icons/t$i.png"
  if (!(Test-Path -LiteralPath $icon)) { throw "Ícone de ferramenta ausente: t$i" }
  Copy-Item -LiteralPath $icon -Destination $iconsDir -Force
}
$uiDir = Join-Path $app 'HelpDocs/images/was-ui'
New-Item -ItemType Directory -Path $uiDir -Force | Out-Null
$qrSource = Join-Path $env:GITHUB_WORKSPACE 'windows/ui/support-qr.png'
if (!(Test-Path -LiteralPath $qrSource)) { throw 'QR Code oficial de suporte ausente.' }
Copy-Item -LiteralPath $qrSource -Destination (Join-Path $uiDir 'support-qr.png') -Force

$style = [IO.File]::ReadAllText((Join-Path $env:GITHUB_WORKSPACE 'windows/ui/was-ui.css'))
$script = [IO.File]::ReadAllText((Join-Path $env:GITHUB_WORKSPACE 'windows/ui/was-ui.js'))
if ($style.Length -lt 2000 -or $script.Length -lt 5000) { throw 'Camada de interface incompleta.' }
$styleBlock = "<style id=`"was-ui-style`">`r`n" + $style + "`r`n</style>`r`n"
$scriptBlock = "<script id=`"was-ui-script`">`r`n" + $script + "`r`n</script>`r`n"
$updated = $dashboardText -replace '(?i)</head>', ($styleBlock + '</head>')
$updated = $updated -replace '(?i)</body>', ($scriptBlock + '</body>')
if ($updated.Replace($styleBlock, '').Replace($scriptBlock, '') -cne $dashboardText) { throw 'Conteúdo original do dashboard foi modificado.' }
[IO.File]::WriteAllText($dashboard, $updated, (New-Object System.Text.UTF8Encoding($true)))

# ------------------------------------------------------------------ presentation + bridge
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$dll = Join-Path $app 'WasVisual.dll'
$compiled = & $csc /nologo /target:library /out:$dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll (Join-Path $env:GITHUB_WORKSPACE 'windows/DarkGreenTheme.cs') (Join-Path $env:GITHUB_WORKSPACE 'windows/WasUi.cs') 2>&1
if ($LASTEXITCODE -ne 0) { $compiled | ForEach-Object { Write-Host ("::error title=Compilação::~$_") }; throw 'Compilação da interface falhou.' }

$cecilZip = Join-Path $env:RUNNER_TEMP 'cecil-ui.zip'
Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $cecilZip
$cecil = Join-Path $env:RUNNER_TEMP 'cecil-ui'
Expand-Archive -LiteralPath $cecilZip -DestinationPath $cecil -Force
Add-Type -Path (Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.dll')
$skin = [Mono.Cecil.ModuleDefinition]::ReadModule($dll)
try {
  $uiType = $skin.Types | Where-Object { $_.FullName -eq 'WasVisual.WasUi' }
  if (!$uiType) { throw 'Tipo de interface não encontrado na biblioteca.' }
  $bootstrap = $uiType.Methods | Where-Object { $_.Name -eq 'Bootstrap' }
  $attach = $uiType.Methods | Where-Object { $_.Name -eq 'Attach' }
  if (!$bootstrap -or !$attach) { throw 'Métodos de integração não encontrados.' }
  foreach ($name in @('WAS A SENDER.exe', 'DiasSender.exe')) {
    $path = Join-Path $app $name
    $module = [Mono.Cecil.ModuleDefinition]::ReadModule($path)
    try {
      $form = $module.Types | Where-Object { $_.FullName -eq 'WASender.WaSenderForm' }
      $load = $form.Methods | Where-Object { $_.Name -eq 'Form1_Load' }
      $utils = $module.Types | Where-Object { $_.FullName -eq 'WASender.Utils' }
      $scheme = $utils.Methods | Where-Object { $_.Name -eq 'SetColorScheme' }
      if (!$load -or !$scheme) { throw "Pontos de aparência não encontrados em $name." }
      # Palette first: the page engine must use the modern rendering mode before the
      # browser control is created by the original code.
      $entry = $module.EntryPoint
      if ($entry -and $entry.HasBody) {
        $il = $entry.Body.GetILProcessor()
        $only = $entry.Body.Instructions
        $present = $false
        foreach ($instruction in $only) { if ($instruction.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Call -and $instruction.Operand -and $instruction.Operand.Name -eq 'Bootstrap') { $present = $true } }
        if (!$present) {
          $first = $entry.Body.Instructions[0]
          $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($bootstrap)))
        }
      }
      $processor = $load.Body.GetILProcessor()
      $firstLoad = $load.Body.Instructions[0]
      $processor.InsertBefore($firstLoad, $processor.Create([Mono.Cecil.Cil.OpCodes]::Ldarg_0))
      $processor.InsertBefore($firstLoad, $processor.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($attach)))
      $instructions = $scheme.Body.Instructions
      $changed = 0; $darkSet = 0
      for ($i = 5; $i -lt $instructions.Count; $i++) {
        $item = $instructions[$i]
        if ($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Newobj -and $item.Operand.DeclaringType.FullName -eq 'MaterialSkin.ColorScheme') {
          # primary, darkPrimary, lightPrimary, accent, textShade from the approved palette.
          $colors = @(0x1C5F45, 0x101714, 0x237052, 0x2FB985, 0xffffff)
          for ($j = 0; $j -lt 5; $j++) {
            $previous = $instructions[$i - 5 + $j]
            if ($previous.OpCode.Code -ne [Mono.Cecil.Cil.Code]::Ldc_I4) { throw 'Esquema de cor em formato inesperado.' }
            $previous.Operand = [int]$colors[$j]
          }
          $changed++
        }
        if (($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Callvirt) -and $item.Operand.Name -eq 'set_Theme' -and $item.Operand.DeclaringType.FullName -eq 'MaterialSkin.MaterialSkinManager') {
          $previous = $instructions[$i - 1]
          if ($previous.OpCode.Code -ne [Mono.Cecil.Cil.Code]::Ldc_I4_0) { throw 'Tema Material em formato inesperado.' }
          $previous.OpCode = [Mono.Cecil.Cil.OpCodes]::Ldc_I4_1
          $darkSet++
        }
      }
      if ($changed -lt 1 -or $darkSet -ne 1) { throw "Esquema de cor ou tema escuro não encontrado em $name." }
      $module.Write("$path.new")
    } finally { $module.Dispose() }
    Move-Item -LiteralPath "$path.new" -Destination $path -Force
    Write-Host ("::notice title=Interface::Aplicada em $name")
  }
} finally { $skin.Dispose() }

# Restore the logo resource after rewriting the PE image.
$rcDir = Join-Path $env:RUNNER_TEMP 'rcedit-ui'
New-Item -ItemType Directory -Path $rcDir -Force | Out-Null
Push-Location $rcDir
try {
  $tarball = (npm pack rcedit@5.0.2 --ignore-scripts --silent | Select-Object -Last 1)
  if ($LASTEXITCODE -ne 0) { throw 'Editor de recursos indisponível.' }
  & tar -xzf $tarball
  if ($LASTEXITCODE -ne 0) { throw 'Falha ao extrair editor de recursos.' }
  foreach ($name in @('WAS A SENDER.exe', 'DiasSender.exe')) {
    & (Join-Path $rcDir 'package/bin/rcedit-x64.exe') (Join-Path $app $name) --set-icon (Join-Path $env:GITHUB_WORKSPACE 'branding/logo.ico')
    if ($LASTEXITCODE -ne 0) { throw "Falha ao preservar ícone em $name." }
  }
} finally { Pop-Location }
foreach ($item in $before.Keys) { if ((Get-FileHash -LiteralPath $item -Algorithm SHA256).Hash -ne $before[$item]) { throw 'Licenciamento ou salvamento de mensagens foi alterado.' } }
foreach ($name in @('WasVisual.dll', 'HelpDocs/images/was-ui/support-qr.png')) {
  if (!(Test-Path -LiteralPath (Join-Path $app $name))) { throw "Arquivo da interface ausente: $name" }
}
Write-Host '::notice title=Compatibilidade::Gerador, licenciamento, mensagens salvas e Chromium preservados.'
