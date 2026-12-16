$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Tema visual::' + $_.Exception.Message); throw }
$root = Join-Path $env:RUNNER_TEMP 'was-release'
$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-MENSAGENS.zip'
Expand-Archive -LiteralPath $zip -DestinationPath $root
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$gate = Join-Path $app 'WasLicensing.dll'
$messages = Join-Path $app 'WasSavedMessages.dll'
# Style only the legacy tools dashboard; Chromium assets are not changed.
$dashboard = Join-Path $app 'HelpDocs/Dashboard.html'
$dashboardText = [IO.File]::ReadAllText($dashboard)
if (([regex]::Matches($dashboardText, '(?i)</head>')).Count -ne 1) { throw 'Dashboard de ferramentas em formato inesperado.' }
if (([regex]::Matches($dashboardText, 'class="card"')).Count -ne 20) { throw 'Os 20 cards originais não foram encontrados.' }
$iconsDir = Join-Path $app 'HelpDocs/images/was-tools'
New-Item -ItemType Directory -Path $iconsDir -Force | Out-Null
for ($i = 1; $i -le 20; $i++) {
  $icon = Join-Path $env:GITHUB_WORKSPACE "windows/tools-icons/t$i.svg"
  if (!(Test-Path -LiteralPath $icon)) { throw "Ícone de ferramenta ausente: t$i" }
  Copy-Item -LiteralPath $icon -Destination $iconsDir
}
$style = [IO.File]::ReadAllText((Join-Path $env:GITHUB_WORKSPACE 'windows/tools-dashboard.css'))
foreach ($id in @('Box_GoogleContactCSVGenerator','Box_WhatsAppWarmerGroup','Box_GroupLinkVerify','Box_Scheduler','Box_SocialMediaExtractor')) {
  if (([regex]::Matches($dashboardText, 'id="' + $id + '"')).Count -ne 1) { throw "Card original não encontrado: $id" }
}
if (([regex]::Matches($dashboardText, '(?i)</body>')).Count -ne 1) { throw 'Fim do dashboard em formato inesperado.' }
$script = [IO.File]::ReadAllText((Join-Path $env:GITHUB_WORKSPACE 'windows/tools-dashboard.js'))
$styleBlock = "<style>`r`n" + $style + "`r`n</style>`r`n"
$scriptBlock = "<script>`r`n" + $script + "`r`n</script>`r`n"
$dashboardUpdated = $dashboardText -replace '(?i)</head>', ($styleBlock + '</head>')
$dashboardUpdated = $dashboardUpdated -replace '(?i)</body>', ($scriptBlock + '</body>')
if ($dashboardUpdated.Replace($styleBlock, '').Replace($scriptBlock, '') -cne $dashboardText) { throw 'Conteúdo original do dashboard foi modificado.' }
[IO.File]::WriteAllText($dashboard, $dashboardUpdated, (New-Object System.Text.UTF8Encoding($true)))
$before = @{}; foreach ($item in @($keygen,$gate,$messages)) { $before[$item] = (Get-FileHash -LiteralPath $item -Algorithm SHA256).Hash }
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$dll = Join-Path $app 'WasVisual.dll'
$out = & $csc /nologo /target:library /out:$dll /reference:System.Windows.Forms.dll /reference:System.Drawing.dll (Join-Path $env:GITHUB_WORKSPACE 'windows/DarkGreenTheme.cs') 2>&1
if ($LASTEXITCODE -ne 0) { $out | ForEach-Object { Write-Host ("::error title=Compilação::$_") }; throw 'Compilação do tema falhou.' }
$cecilZip = Join-Path $env:RUNNER_TEMP 'cecil-theme.zip'
Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $cecilZip
$cecil = Join-Path $env:RUNNER_TEMP 'cecil-theme'
Expand-Archive -LiteralPath $cecilZip -DestinationPath $cecil
Add-Type -Path (Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.dll')
$skin = [Mono.Cecil.ModuleDefinition]::ReadModule($dll)
try {
  $attach = ($skin.Types | Where-Object { $_.FullName -eq 'WasVisual.DarkGreenTheme' }).Methods | Where-Object { $_.Name -eq 'Attach' }
  if (!$attach) { throw 'Método de tema não encontrado.' }
  foreach ($name in @('WAS A SENDER.exe','DiasSender.exe')) {
    $path = Join-Path $app $name
    $module = [Mono.Cecil.ModuleDefinition]::ReadModule($path)
    try {
      $form = $module.Types | Where-Object { $_.FullName -eq 'WASender.WaSenderForm' }
      $load = $form.Methods | Where-Object { $_.Name -eq 'Form1_Load' }
      $utils = $module.Types | Where-Object { $_.FullName -eq 'WASender.Utils' }
      $scheme = $utils.Methods | Where-Object { $_.Name -eq 'SetColorScheme' }
      if (!$load -or !$scheme) { throw "Pontos de aparência não encontrados em $name." }
      $il = $load.Body.GetILProcessor(); $first = $load.Body.Instructions[0]
      $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Ldarg_0))
      $il.InsertBefore($first, $il.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($attach)))
      $instructions = $scheme.Body.Instructions
      $changed = 0; $darkSet = 0
      for ($i = 5; $i -lt $instructions.Count; $i++) {
        $item = $instructions[$i]
        if ($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Newobj -and $item.Operand.DeclaringType.FullName -eq 'MaterialSkin.ColorScheme') {
          $colors = @(0x144A36, 0x090E0C, 0x1A5C43, 0x227053, 0xffffff)
          for ($j = 0; $j -lt 5; $j++) {
            $previous = $instructions[$i-5+$j]
            if ($previous.OpCode.Code -ne [Mono.Cecil.Cil.Code]::Ldc_I4) { throw 'Esquema de cor em formato inesperado.' }
            $previous.Operand = [int]$colors[$j]
          }
          $changed++
        }
        if (($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Callvirt) -and $item.Operand.Name -eq 'set_Theme' -and $item.Operand.DeclaringType.FullName -eq 'MaterialSkin.MaterialSkinManager') {
          $previous = $instructions[$i-1]
          if ($previous.OpCode.Code -ne [Mono.Cecil.Cil.Code]::Ldc_I4_0) { throw 'Tema Material em formato inesperado.' }
          $previous.OpCode = [Mono.Cecil.Cil.OpCodes]::Ldc_I4_1
          $darkSet++
        }
      }
      if ($changed -lt 1 -or $darkSet -ne 1) { throw 'Esquema de cor ou tema escuro não encontrado.' }
      $module.Write("$path.new")
    } finally { $module.Dispose() }
    Move-Item -LiteralPath "$path.new" -Destination $path -Force
  }
} finally { $skin.Dispose() }
# Restore the logo resource after rewriting the PE image.
$rcDir = Join-Path $env:RUNNER_TEMP 'rcedit-theme'
New-Item -ItemType Directory -Path $rcDir | Out-Null
Push-Location $rcDir
try {
  $tarball = (npm pack rcedit@5.0.2 --ignore-scripts --silent | Select-Object -Last 1)
  if ($LASTEXITCODE -ne 0) { throw 'Editor de recursos indisponível.' }
  & tar -xzf $tarball
  if ($LASTEXITCODE -ne 0) { throw 'Falha ao extrair editor de recursos.' }
  foreach ($name in @('WAS A SENDER.exe','DiasSender.exe')) {
    & (Join-Path $rcDir 'package/bin/rcedit-x64.exe') (Join-Path $app $name) --set-icon (Join-Path $env:GITHUB_WORKSPACE 'branding/logo.ico')
    if ($LASTEXITCODE -ne 0) { throw "Falha ao preservar ícone em $name." }
  }
} finally { Pop-Location }
foreach ($item in $before.Keys) { if ((Get-FileHash -LiteralPath $item -Algorithm SHA256).Hash -ne $before[$item]) { throw 'Licenciamento ou salvamento de mensagens foi alterado.' } }
Write-Host '::notice title=Compatibilidade::Gerador, licenciamento e salvamento de mensagens preservados.'
