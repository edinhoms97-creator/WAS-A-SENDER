$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Tema visual::' + $_.Exception.Message); throw }

# The visual workflow creates redistributable Desktop builds, so the online endpoint
# must be configured before any build work starts. WAS1 runtime activation remains offline.
$apiUrl = ([string]$env:WAS_LICENSE_SUPABASE_URL).Trim().TrimEnd('/')
$apiAnon = ([string]$env:WAS_LICENSE_SUPABASE_ANON_KEY).Trim()
$hasApiUrl = -not [string]::IsNullOrWhiteSpace($apiUrl)
$hasApiAnon = -not [string]::IsNullOrWhiteSpace($apiAnon)
if ($hasApiUrl -ne $hasApiAnon) {
  throw 'Defina WAS_LICENSE_SUPABASE_URL e WAS_LICENSE_SUPABASE_ANON_KEY juntos.'
}
if (-not $hasApiUrl) {
  throw 'Build Desktop online bloqueado: configure WAS_LICENSE_SUPABASE_URL e WAS_LICENSE_SUPABASE_ANON_KEY. A compatibilidade WAS1 offline é mantida no runtime.'
}
$expectedApiUrl = 'https://knwyyngxbjeuxauzibcg.supabase.co'
try { $apiUri = [Uri]$apiUrl } catch { throw 'WAS_LICENSE_SUPABASE_URL deve ser a URL HTTPS válida do projeto de licenças.' }
if ($apiUrl -ine $expectedApiUrl -or $apiUri.Scheme -ne 'https' -or $apiUri.Host -ine 'knwyyngxbjeuxauzibcg.supabase.co' -or !$apiUri.IsDefaultPort -or $apiUri.AbsolutePath -ne '/' -or $apiUri.Query -or $apiUri.Fragment) {
  throw 'WAS_LICENSE_SUPABASE_URL deve apontar para https://knwyyngxbjeuxauzibcg.supabase.co.'
}

$root = Join-Path $env:RUNNER_TEMP 'was-release'
if (Test-Path -LiteralPath $root) { Remove-Item -LiteralPath $root -Recurse -Force }
$zip = Join-Path $env:RUNNER_TEMP 'download/WAS-A-SENDER-MENSAGENS.zip'
Expand-Archive -LiteralPath $zip -DestinationPath $root
$app = Join-Path $root 'WAS A SENDER'
$keygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
$gate = Join-Path $app 'WasLicensing.dll'
$messages = Join-Path $app 'WasSavedMessages.dll'

# 1. Atualiza tradução PT-BR (611 entradas, mantendo AppName = WAS A SENDER)
$ptSrc = Join-Path $env:GITHUB_WORKSPACE 'windows/languages/Portuguese.json'
$ptDst = Join-Path $app 'languages/Portuguese.json'
if (!(Test-Path -LiteralPath $ptSrc)) { throw 'Arquivo Portuguese.json atualizado não encontrado.' }
$ptParsed = Get-Content -LiteralPath $ptSrc -Raw -Encoding UTF8 | ConvertFrom-Json
if (@($ptParsed).Count -ne 611) { throw "Portuguese.json inesperado: $(@($ptParsed).Count) entradas." }
Copy-Item -LiteralPath $ptSrc -Destination $ptDst -Force

# 2. Atualiza apenas o dashboard de ferramentas (assets do Chromium/WebView2/Selenium intocados)
$dashboard = Join-Path $app 'HelpDocs/Dashboard.html'
$dashboardText = [IO.File]::ReadAllText($dashboard)
if (([regex]::Matches($dashboardText, '(?i)</head>')).Count -ne 1) { throw 'Dashboard de ferramentas em formato inesperado.' }
if (([regex]::Matches($dashboardText, 'class="card"')).Count -ne 20) { throw 'Os 20 cards originais não foram encontrados.' }
foreach ($id in @(
  'Box_GetGroupMembers','Box_ContactListGrabber','Box_GrabActiveGroupMembers','Box_GrabChatList','Box_PollReport',
  'Box_GetWhatsAppGroupLinksfromweb','Box_AutoGroupJoiner','Box_BulkAddGroupMembers','Box_GroupFinder','Box_BulkGroupGenerator',
  'Box_WhatsAppAutoreplyBot','Box_WhatsAppNumberFilter','Box_WhatsAppWarmer','Box_WhatsAppWarmerGroup','Box_GoogleContactCSVGenerator',
  'Box_GoogleMagDataExtractor','Box_WebsiteEmailMobileExtractor','Box_SocialMediaExtractor','Box_GroupLinkVerify','Box_Scheduler'
)) {
  if (([regex]::Matches($dashboardText, 'id="' + $id + '"')).Count -ne 1) { throw "Card original não encontrado: $id" }
}
if (([regex]::Matches($dashboardText, '(?i)</body>')).Count -ne 1) { throw 'Fim do dashboard em formato inesperado.' }

$iconsDir = Join-Path $app 'HelpDocs/images/was-tools'
New-Item -ItemType Directory -Path $iconsDir -Force | Out-Null
for ($i = 1; $i -le 20; $i++) {
  $icon = Join-Path $env:GITHUB_WORKSPACE "windows/tools-icons/t$i.png"
  if (!(Test-Path -LiteralPath $icon)) { throw "Ícone de ferramenta ausente: t$i" }
  Copy-Item -LiteralPath $icon -Destination $iconsDir -Force
}

$style = [IO.File]::ReadAllText((Join-Path $env:GITHUB_WORKSPACE 'windows/tools-dashboard.css'), [System.Text.Encoding]::UTF8)
$script = [IO.File]::ReadAllText((Join-Path $env:GITHUB_WORKSPACE 'windows/tools-dashboard.js'), [System.Text.Encoding]::UTF8)
$styleBlock = "`r`n<style id=`"was-theme-dashboard`">`r`n" + $style + "`r`n</style>`r`n"
$scriptBlock = "`r`n<script id=`"was-theme-dashboard-js`">`r`n" + $script + "`r`n</script>`r`n"
$enableGroupTools = ([string]$env:WAS_ENABLE_GROUP_TOOLS).Trim().Equals('true', [System.StringComparison]::OrdinalIgnoreCase)
if ($enableGroupTools) {
  $groupToolsSkin = ([string]$env:WAS_GROUP_TOOLS_SKIN).Trim().ToLowerInvariant()
  if ([string]::IsNullOrWhiteSpace($groupToolsSkin)) { $groupToolsSkin = 'grafite-v2' }
  switch ($groupToolsSkin) {
    'grafite-v2' { $groupCssName = 'group-invite-tools.css' }
    'cinza-v3' { $groupCssName = 'group-invite-tools-cinza-v3.css' }
    default { throw "Skin não suportada para ferramentas de grupos: $groupToolsSkin" }
  }
  $groupCssPath = Join-Path $env:GITHUB_WORKSPACE ('windows/' + $groupCssName)
  $groupCorePath = Join-Path $env:GITHUB_WORKSPACE 'windows/group-tools-core.js'
  $groupUiPath = Join-Path $env:GITHUB_WORKSPACE 'windows/group-invite-tools.js'
  foreach ($path in @($groupCssPath, $groupCorePath, $groupUiPath)) {
    if (!(Test-Path -LiteralPath $path)) { throw "Asset das ferramentas Grafite ausente: $path" }
  }
  $groupCss = [IO.File]::ReadAllText($groupCssPath, [System.Text.Encoding]::UTF8)
  $groupCore = [IO.File]::ReadAllText($groupCorePath, [System.Text.Encoding]::UTF8)
  $groupUi = [IO.File]::ReadAllText($groupUiPath, [System.Text.Encoding]::UTF8)
  foreach ($title in @('Coletor de Links de Grupos','Validador de Convites','Filtro por Nicho e DDI','Gerenciador de Fila e Rotação','Exportador para Disparo','Pesquisa de Grupos por Nome')) {
    if (!$groupUi.Contains($title)) { throw "Ferramenta Grafite ausente no módulo: $title" }
  }
  $styleBlock += "`r`n<style id=`"was-group-tools-theme`">`r`n" + $groupCss + "`r`n</style>`r`n"
  $scriptBlock += "`r`n<script id=`"was-group-tools-core`">`r`n" + $groupCore + "`r`n</script>`r`n"
  $scriptBlock += "`r`n<script id=`"was-group-tools-ui`">`r`n" + $groupUi + "`r`n</script>`r`n"
}

# Normaliza doctype/viewport/lang/título e injeta CSS/JS sem interpretação de '$'
$headIdx = $dashboardText.IndexOf('</head>', [System.StringComparison]::OrdinalIgnoreCase)
$dashboardUpdated = $dashboardText.Insert($headIdx, $styleBlock)
$bodyIdx = $dashboardUpdated.IndexOf('</body>', [System.StringComparison]::OrdinalIgnoreCase)
$dashboardUpdated = $dashboardUpdated.Insert($bodyIdx, $scriptBlock)
$dashboardUpdated = $dashboardUpdated -replace '(?i)<meta\s+name="viewport"\s+content="initial-scale=0\.1"\s*/?>', '<meta name="viewport" content="width=device-width, initial-scale=1">'
$dashboardUpdated = $dashboardUpdated -replace '(?i)<html\s+lang="en"\s*>', '<html lang="pt-BR">'
$dashboardUpdated = $dashboardUpdated -replace '(?i)<title>\s*UNTITLED\s*</title>', '<title>WAS A SENDER — Ferramentas Úteis</title>'
if ($enableGroupTools) {
  $skinAttribute = '<html$1 data-was-skin="' + $groupToolsSkin + '">'
  $dashboardUpdated = $dashboardUpdated -replace '(?i)<html\b([^>]*)>', $skinAttribute
  if ($dashboardUpdated -notmatch ('data-was-skin="' + [regex]::Escape($groupToolsSkin) + '"')) { throw "Skin $groupToolsSkin não foi marcada no Dashboard." }
}
if ($dashboardUpdated -notmatch '(?i)^\s*<!doctype\s+html>') {
  $dashboardUpdated = "<!DOCTYPE html>`r`n" + $dashboardUpdated
}
[IO.File]::WriteAllText($dashboard, $dashboardUpdated, (New-Object System.Text.UTF8Encoding($false)))

# 3. Reconstrói WasLicensing.dll com validação online sem perder o lote offline legado.
# O manifesto SHA-256 vem do DLL original pareado com o Keygen, preservando as 2.000 chaves WAS1 já emitidas.
if (!(Test-Path -LiteralPath $keygen) -or !(Test-Path -LiteralPath $gate)) { throw 'Pacote pareado de Keygen/licenciamento incompleto.' }
$beforeKeygen = (Get-FileHash -LiteralPath $keygen -Algorithm SHA256).Hash
$manifest = Join-Path $env:RUNNER_TEMP 'WasLicensing.Manifest.txt'
$gateAssembly = [Reflection.Assembly]::Load([IO.File]::ReadAllBytes($gate))
$manifestName = @($gateAssembly.GetManifestResourceNames() | Where-Object { $_ -eq 'WasLicensing.Manifest' })
if ($manifestName.Count -ne 1) { throw 'Manifesto legado WasLicensing.Manifest não encontrado no DLL original.' }
$manifestStream = $gateAssembly.GetManifestResourceStream('WasLicensing.Manifest')
try {
  $manifestFile = [IO.File]::Create($manifest)
  try { $manifestStream.CopyTo($manifestFile) } finally { $manifestFile.Dispose() }
} finally { $manifestStream.Dispose() }
$manifestLines = @(Get-Content -LiteralPath $manifest -Encoding ASCII)
if ($manifestLines.Count -ne 2000 -or @($manifestLines | Where-Object { $_ -notmatch '^[0-9a-f]{64}$' }).Count -gt 0) {
  throw 'Manifesto offline original inválido (esperadas 2.000 hashes SHA-256).'
}
if ((@($manifestLines | Select-Object -Unique)).Count -ne 2000) { throw 'Manifesto offline original contém duplicatas.' }
$manifestSha = (Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$gateBuildDir = Join-Path $env:RUNNER_TEMP 'was-licensing-build'
if (Test-Path -LiteralPath $gateBuildDir) { Remove-Item -LiteralPath $gateBuildDir -Recurse -Force }
New-Item -ItemType Directory -Path $gateBuildDir | Out-Null
# Keep the compiler output's simple assembly name exactly 'WasLicensing'.
$gateNew = Join-Path $gateBuildDir 'WasLicensing.dll'
$gateSources = @(
  (Join-Path $env:GITHUB_WORKSPACE 'windows/LicenseApiClient.cs'),
  (Join-Path $env:GITHUB_WORKSPACE 'windows/LicenseGate.cs')
)
$gateResult = & $csc /nologo /target:library /utf8output /codepage:65001 /optimize+ "/out:$gateNew" `
  /reference:System.dll /reference:System.Core.dll /reference:System.Drawing.dll `
  /reference:System.Security.dll /reference:System.Windows.Forms.dll /reference:System.Web.Extensions.dll `
  "/resource:$manifest,WasLicensing.Manifest" $gateSources 2>&1
if ($LASTEXITCODE -ne 0) {
  $gateResult | ForEach-Object { Write-Host ("::error title=Compilação WasLicensing::$_") }
  throw 'Compilação do WasLicensing.dll online/legado falhou.'
}
$gateNewAssemblyName = [Reflection.AssemblyName]::GetAssemblyName($gateNew).Name
if ($gateNewAssemblyName -ne 'WasLicensing') {
  throw "Identidade incorreta no DLL de licença: '$gateNewAssemblyName' (esperado 'WasLicensing')."
}
Move-Item -LiteralPath $gateNew -Destination $gate -Force
Remove-Item -LiteralPath $gateBuildDir -Recurse -Force -ErrorAction SilentlyContinue
Write-Host '::notice title=WasLicensing::DLL recompilado como assembly WasLicensing; legado offline de 2.000 chaves preservado e novos planos Supabase habilitados.'

# Configuração pública do endpoint (URL/anon key não autorizam a emissão de chaves).
# Public endpoint config: this is a public anon key, never the administrative token.
$apiConfig = Join-Path $app 'license-api.json'
$apiJson = @{ supabaseUrl = $apiUrl; anonKey = $apiAnon } | ConvertTo-Json -Compress
[IO.File]::WriteAllText($apiConfig, $apiJson, [Text.UTF8Encoding]::new($false))
try {
  $writtenApiConfig = Get-Content -LiteralPath $apiConfig -Raw -Encoding UTF8 | ConvertFrom-Json
} catch {
  throw 'Não foi possível validar o license-api.json criado para o cliente Desktop.'
}
if ($writtenApiConfig.supabaseUrl -ine $expectedApiUrl -or [string]::IsNullOrWhiteSpace([string]$writtenApiConfig.anonKey)) {
  throw 'license-api.json está ausente/incompleto ou não aponta para o projeto Supabase de licenças esperado.'
}
Write-Host '::notice title=OnlineLicenseConfig::license-api.json validado para project_ref=knwyyngxbjeuxauzibcg; anon key presente (valor não registrado).'

# 3b. Recompila WasSavedMessages.dll (suporte a salvar/abrir todas as mensagens preenchidas .wasmsg)
$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$msgSrc = Join-Path $env:GITHUB_WORKSPACE 'windows/SavedMessages.cs'
$msgRefs = @(
  '/reference:System.Core.dll',
  '/reference:System.Windows.Forms.dll',
  '/reference:System.Drawing.dll',
  '/reference:System.IO.Compression.dll',
  '/reference:System.IO.Compression.FileSystem.dll',
  ('/reference:' + (Join-Path $app 'Models.dll')),
  ('/reference:' + (Join-Path $app 'Newtonsoft.Json.dll')),
  ('/reference:' + (Join-Path $app 'MaterialSkin.dll'))
)
$msgOut = & $csc /nologo /target:library /utf8output /codepage:65001 /optimize+ /out:$messages $msgRefs $msgSrc 2>&1
if ($LASTEXITCODE -ne 0) {
  $msgOut | ForEach-Object { Write-Host ("::error title=Compilação WasSavedMessages::$_") }
  throw 'Compilação do WasSavedMessages.dll falhou.'
}
Write-Host ('::notice title=WasSavedMessages::WasSavedMessages.dll compilado com sucesso (SHA256=' + (Get-FileHash -LiteralPath $messages -Algorithm SHA256).Hash + ').')

# 4. Compila WasVisual.dll (C# 5 / .NET Framework 4)
$dll = Join-Path $app 'WasVisual.dll'
$sources = @(
  (Join-Path $env:GITHUB_WORKSPACE 'windows/WasPalette.cs'),
  (Join-Path $env:GITHUB_WORKSPACE 'windows/DarkGreenTheme.cs'),
  (Join-Path $env:GITHUB_WORKSPACE 'windows/WasShellLayout.cs')
)
$out = & $csc /nologo /target:library /utf8output /optimize+ /out:$dll `
  /reference:System.dll `
  /reference:System.Core.dll `
  /reference:System.Drawing.dll `
  /reference:System.Windows.Forms.dll `
  $sources 2>&1
if ($LASTEXITCODE -ne 0) {
  $out | ForEach-Object { Write-Host ("::error title=Compilação WasVisual::$_") }
  throw 'Compilação do WasVisual.dll falhou.'
}
Write-Host '::notice title=WasVisual::WasVisual.dll compilado com sucesso.'

# 5. Aplica hooks em WAS A SENDER.exe e DiasSender.exe via Mono.Cecil 0.11.6
$cecilZip = Join-Path $env:RUNNER_TEMP 'cecil-theme.zip'
if (!(Test-Path -LiteralPath $cecilZip)) {
  Invoke-WebRequest -Uri 'https://api.nuget.org/v3-flatcontainer/mono.cecil/0.11.6/mono.cecil.0.11.6.nupkg' -OutFile $cecilZip
}
$cecil = Join-Path $env:RUNNER_TEMP 'cecil-theme'
if (!(Test-Path -LiteralPath $cecil)) {
  Expand-Archive -LiteralPath $cecilZip -DestinationPath $cecil
}
Add-Type -Path (Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.dll')
$rocksPath = Join-Path $cecil 'lib/netstandard2.0/Mono.Cecil.Rocks.dll'
if (Test-Path -LiteralPath $rocksPath) { Add-Type -Path $rocksPath }

# 5a. Conecta o gate novo ao caminho real de ativação da aplicação (e ao agendador).
# A checagem de produto antiga agora consulta LicenseGate.IsActive; a inicialização chama
# EnsureActivated, que preserva WAS1 offline e exige Supabase para os cinco planos novos.
$gateModule = [Mono.Cecil.ModuleDefinition]::ReadModule($gate)
try {
  $gateType = $gateModule.Types | Where-Object { $_.FullName -eq 'WasLicensing.LicenseGate' }
  $active = $gateType.Methods | Where-Object { $_.Name -eq 'IsActive' -and $_.Parameters.Count -eq 0 }
  $ensure = $gateType.Methods | Where-Object { $_.Name -eq 'EnsureActivated' -and $_.Parameters.Count -eq 0 }
  if (!$active -or !$ensure) { throw 'Métodos de validação do WasLicensing.dll não encontrados.' }

  $commonPath = Join-Path $app 'ProjectCommon.dll'
  if (!(Test-Path -LiteralPath $commonPath)) { throw 'ProjectCommon.dll não encontrado no pacote cliente.' }
  $commonModule = [Mono.Cecil.ModuleDefinition]::ReadModule($commonPath)
  try {
    $configType = $commonModule.Types | Where-Object { $_.FullName -eq 'WASender.Config' }
    $isProductActive = $configType.Methods | Where-Object { $_.Name -eq 'IsProductActive' -and $_.Parameters.Count -eq 0 }
    if (!$isProductActive -or $isProductActive.ReturnType.FullName -ne 'System.Boolean') {
      throw 'Método WASender.Config.IsProductActive() não encontrado; não é seguro publicar sem integrar a licença.'
    }
    $isProductActive.Body.ExceptionHandlers.Clear()
    $isProductActive.Body.Instructions.Clear()
    $isProductActive.Body.Variables.Clear()
    $commonIl = $isProductActive.Body.GetILProcessor()
    $commonIl.Append($commonIl.Create([Mono.Cecil.Cil.OpCodes]::Call, $commonModule.ImportReference($active)))
    $commonIl.Append($commonIl.Create([Mono.Cecil.Cil.OpCodes]::Ret))
    $commonModule.Write("$commonPath.license")
  } finally { $commonModule.Dispose() }
  Move-Item -LiteralPath "$commonPath.license" -Destination $commonPath -Force

  foreach ($name in @('WAS A SENDER.exe', 'DiasSender.exe')) {
    $path = Join-Path $app $name
    if (!(Test-Path -LiteralPath $path)) { throw "Executável de cliente/agendador ausente: $name" }
    $module = [Mono.Cecil.ModuleDefinition]::ReadModule($path)
    try {
      $formType = $module.Types | Where-Object { $_.FullName -eq 'WASender.WaSenderForm' }
      $checkActivation = $formType.Methods | Where-Object { $_.Name -eq 'CHeckForActivation' -and $_.Parameters.Count -eq 0 }
      $exit = $module.GetMemberReferences() | Where-Object {
        $_.Name -eq 'Exit' -and $_.DeclaringType.FullName -eq 'System.Environment' -and $_.Parameters.Count -eq 1
      } | Select-Object -First 1
      if (!$checkActivation -or $checkActivation.ReturnType.FullName -ne 'System.Void' -or !$exit) {
        throw "Hook de inicialização/licença esperado não encontrado ou possui assinatura inesperada em $name."
      }
      # Gate at the app's main-form creation site. This runs after WinForms initialization,
      # before the form is constructed, and avoids gating reflection-based test harnesses that
      # instantiate WaSenderForm directly rather than launching the application entry flow.
      $typesToScan = New-Object System.Collections.ArrayList
      foreach ($topLevel in $module.Types) { [void]$typesToScan.Add($topLevel) }
      for ($typeIndex = 0; $typeIndex -lt $typesToScan.Count; $typeIndex++) {
        foreach ($nested in $typesToScan[$typeIndex].NestedTypes) { [void]$typesToScan.Add($nested) }
      }
      $startupSites = New-Object System.Collections.ArrayList
      foreach ($type in $typesToScan) {
        foreach ($method in $type.Methods) {
          if (!$method.HasBody) { continue }
          foreach ($instruction in $method.Body.Instructions) {
            if ($instruction.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Newobj -and
                $instruction.Operand -is [Mono.Cecil.MethodReference] -and
                $instruction.Operand.Name -eq '.ctor' -and
                $instruction.Operand.DeclaringType.FullName -eq $formType.FullName) {
              [void]$startupSites.Add([pscustomobject]@{ Method = $method; Instruction = $instruction })
            }
          }
        }
      }
      if ($startupSites.Count -eq 0) { throw "Criação principal de WaSenderForm não encontrada em $name." }
      Write-Host ("::notice title=GateStartup::$name protegido em $($startupSites.Count) ponto(s) de criação da janela principal.")
      foreach ($site in $startupSites) {
        $siteIl = $site.Method.Body.GetILProcessor()
        $continue = $site.Instruction
        $site.Method.Body.MaxStackSize++
        $siteIl.InsertBefore($continue, $siteIl.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($ensure)))
        $siteIl.InsertBefore($continue, $siteIl.Create([Mono.Cecil.Cil.OpCodes]::Brtrue, $continue))
        $siteIl.InsertBefore($continue, $siteIl.Create([Mono.Cecil.Cil.OpCodes]::Ldc_I4_0))
        $siteIl.InsertBefore($continue, $siteIl.Create([Mono.Cecil.Cil.OpCodes]::Call, $exit))
      }

      # Keep the old callback as a local-state guard without issuing a duplicate online request.
      $checkActivation.Body.ExceptionHandlers.Clear()
      $checkActivation.Body.Instructions.Clear()
      $checkActivation.Body.Variables.Clear()
      $il = $checkActivation.Body.GetILProcessor()
      $ret = $il.Create([Mono.Cecil.Cil.OpCodes]::Ret)
      $il.Append($il.Create([Mono.Cecil.Cil.OpCodes]::Call, $module.ImportReference($active)))
      $il.Append($il.Create([Mono.Cecil.Cil.OpCodes]::Brtrue_S, $ret))
      $il.Append($il.Create([Mono.Cecil.Cil.OpCodes]::Ldc_I4_0))
      $il.Append($il.Create([Mono.Cecil.Cil.OpCodes]::Call, $exit))
      $il.Append($ret)
      $module.Write("$path.license")
    } finally { $module.Dispose() }
    Move-Item -LiteralPath "$path.license" -Destination $path -Force
  }
} finally { $gateModule.Dispose() }
Write-Host '::notice title=LicenciamentoIntegrado::A criação da janela principal valida online/legado antes do uso; IsProductActive e CHeckForActivation usam LicenseGate nos dois executáveis.'

function Insert-BeforeReturns($method, $ilCreator) {
  $body = $method.Body
  if ([Mono.Cecil.Rocks.MethodBodyRocks] -as [type]) {
    [Mono.Cecil.Rocks.MethodBodyRocks]::SimplifyMacros($body)
  }
  $il = $body.GetILProcessor()
  $rets = @($body.Instructions | Where-Object { $_.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Ret })
  if ($rets.Count -eq 0) { throw "Nenhum ret encontrado em $($method.FullName)." }
  foreach ($ret in $rets) {
    $newIns = & $ilCreator $il
    $firstNew = $newIns[0]
    foreach ($ni in $newIns) { $il.InsertBefore($ret, $ni) }
    # Redireciona saltos e handlers que apontavam para o ret
    foreach ($ins in $body.Instructions) {
      if ($ins.Operand -is [Mono.Cecil.Cil.Instruction] -and $ins.Operand -eq $ret) {
        $ins.Operand = $firstNew
      } elseif ($ins.Operand -is [Mono.Cecil.Cil.Instruction[]]) {
        $arr = $ins.Operand
        for ($k = 0; $k -lt $arr.Length; $k++) {
          if ($arr[$k] -eq $ret) { $arr[$k] = $firstNew }
        }
      }
    }
    foreach ($eh in $body.ExceptionHandlers) {
      if ($eh.TryEnd -eq $ret) { $eh.TryEnd = $firstNew }
      if ($eh.HandlerEnd -eq $ret) { $eh.HandlerEnd = $firstNew }
    }
  }
  if ([Mono.Cecil.Rocks.MethodBodyRocks] -as [type]) {
    [Mono.Cecil.Rocks.MethodBodyRocks]::OptimizeMacros($body)
  }
}

$skin = [Mono.Cecil.ModuleDefinition]::ReadModule($dll)
try {
  $themeType = $skin.Types | Where-Object { $_.FullName -eq 'WasVisual.DarkGreenTheme' }
  $mBootstrap = $themeType.Methods | Where-Object { $_.Name -eq 'Bootstrap' }
  $mAttach = $themeType.Methods | Where-Object { $_.Name -eq 'Attach' }
  $mApply = $themeType.Methods | Where-Object { $_.Name -eq 'Apply' }
  if (!$mBootstrap -or !$mAttach -or !$mApply) { throw 'Métodos públicos de WasVisual.DarkGreenTheme não encontrados.' }

  foreach ($name in @('WAS A SENDER.exe', 'DiasSender.exe')) {
    $path = Join-Path $app $name
    $resolver = New-Object Mono.Cecil.DefaultAssemblyResolver
    $resolver.AddSearchDirectory($app)
    $rp = New-Object Mono.Cecil.ReaderParameters
    $rp.AssemblyResolver = $resolver
    $module = [Mono.Cecil.ModuleDefinition]::ReadModule($path, $rp)
    try {
      $refBoot = $module.ImportReference($mBootstrap)
      $refAttach = $module.ImportReference($mAttach)
      $refApply = $module.ImportReference($mApply)

      # 5a. EntryPoint -> DarkGreenTheme.Bootstrap() antes de criar qualquer Form
      $entry = $module.EntryPoint
      if (!$entry) { throw "EntryPoint não encontrado em $name." }
      $eil = $entry.Body.GetILProcessor()
      $eil.InsertBefore($entry.Body.Instructions[0], $eil.Create([Mono.Cecil.Cil.OpCodes]::Call, $refBoot))

      # 5b. WaSenderForm.Form1_Load -> DarkGreenTheme.Attach(this) ao final (após SavedMessages, Branding, initLanguage)
      $form = $module.Types | Where-Object { $_.FullName -eq 'WASender.WaSenderForm' }
      $load = $form.Methods | Where-Object { $_.Name -eq 'Form1_Load' }
      if (!$load) { throw "Form1_Load não encontrado em $name." }
      Insert-BeforeReturns $load {
        param($il)
        @(
          $il.Create([Mono.Cecil.Cil.OpCodes]::Ldarg_0),
          $il.Create([Mono.Cecil.Cil.OpCodes]::Call, $refAttach)
        )
      }

      # 5c. Utils.SetColorScheme -> paleta Preto/Cinza Escuro/Cinza Claro + Theme.DARK + DarkGreenTheme.Apply(form)
      $utils = $module.Types | Where-Object { $_.FullName -eq 'WASender.Utils' }
      $scheme = $utils.Methods | Where-Object { $_.Name -eq 'SetColorScheme' }
      if (!$scheme) { throw "SetColorScheme não encontrado em $name." }
      $instructions = $scheme.Body.Instructions
      $changed = 0; $darkSet = 0
      for ($i = 5; $i -lt $instructions.Count; $i++) {
        $item = $instructions[$i]
        if ($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Newobj -and $item.Operand.DeclaringType.FullName -eq 'MaterialSkin.ColorScheme') {
          # Primary #1e1e22, DarkPrimary #17171a, LightPrimary #2b2b30, Accent #8f8f98 (prata escovado), TextShade WHITE
          $colors = @(0x1e1e22, 0x17171a, 0x2b2b30, 0x8f8f98, 0xffffff)
          for ($j = 0; $j -lt 5; $j++) {
            $previous = $instructions[$i - 5 + $j]
            if ($previous.OpCode.Code -ne [Mono.Cecil.Cil.Code]::Ldc_I4) { throw 'Esquema de cor em formato inesperado.' }
            $previous.Operand = [int]$colors[$j]
          }
          $changed++
        }
        if ($item.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Callvirt -and $item.Operand.Name -eq 'set_Theme' -and $item.Operand.DeclaringType.FullName -eq 'MaterialSkin.MaterialSkinManager') {
          $previous = $instructions[$i - 1]
          $previous.OpCode = [Mono.Cecil.Cil.OpCodes]::Ldc_I4_1
          $previous.Operand = $null
          $darkSet++
        }
      }
      if ($changed -lt 1 -or $darkSet -ne 1) { throw "Esquema de cor ($changed) ou tema escuro ($darkSet) não encontrado em $name." }
      Insert-BeforeReturns $scheme {
        param($il)
        @(
          $il.Create([Mono.Cecil.Cil.OpCodes]::Ldarg_1),
          $il.Create([Mono.Cecil.Cil.OpCodes]::Call, $refApply)
        )
      }

      # 5d. Idioma padrão = Português (14) quando não há preferência salva
      $strings = $module.Types | Where-Object { $_.FullName -eq 'WASender.Strings' }
      if ($strings) {
        $cctor = $strings.Methods | Where-Object { $_.Name -eq '.cctor' }
        $langPatched = $false
        if ($cctor) {
          if ([Mono.Cecil.Rocks.MethodBodyRocks] -as [type]) { [Mono.Cecil.Rocks.MethodBodyRocks]::SimplifyMacros($cctor.Body) }
          $cins = $cctor.Body.Instructions
          for ($i = 1; $i -lt $cins.Count; $i++) {
            if ($cins[$i].OpCode.Code -eq [Mono.Cecil.Cil.Code]::Call -and $cins[$i].Operand.Name -eq 'getLanguage') {
              $prev = $cins[$i - 1]
              $prev.OpCode = [Mono.Cecil.Cil.OpCodes]::Ldc_I4
              $prev.Operand = [int]14
              $langPatched = $true
              break
            }
          }
          if ([Mono.Cecil.Rocks.MethodBodyRocks] -as [type]) { [Mono.Cecil.Rocks.MethodBodyRocks]::OptimizeMacros($cctor.Body) }
        }
        if (!$langPatched) { throw "Idioma padrão não encontrado em Strings..cctor de $name." }
        $llj = $strings.Methods | Where-Object { $_.Name -eq 'LoadLanguageJson' }
        if ($llj) {
          foreach ($ins in $llj.Body.Instructions) {
            if ($ins.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Ldstr -and $ins.Operand -eq 'English.json') {
              $ins.Operand = 'Portuguese.json'
            }
          }
        }
      }
      foreach ($ucName in @('WASender.NewUI', 'WASender.OldClassic')) {
        $uct = $module.Types | Where-Object { $_.FullName -eq $ucName }
        if ($uct) {
          $gsl = $uct.Methods | Where-Object { $_.Name -eq 'getSelectedLanguage' }
          if ($gsl) {
            foreach ($ins in $gsl.Body.Instructions) {
              if ($ins.OpCode.Code -eq [Mono.Cecil.Cil.Code]::Ldstr -and $ins.Operand -eq 'English') {
                $ins.Operand = 'Portuguese'
              }
            }
          }
        }
      }

      $module.Write("$path.new")
    } finally {
      $module.Dispose()
      $resolver.Dispose()
    }
    Move-Item -LiteralPath "$path.new" -Destination $path -Force
  }
} finally {
  $skin.Dispose()
}

# 6. Restaura ícone logo.ico nos dois executáveis após reescrita PE
$rcDir = Join-Path $env:RUNNER_TEMP 'rcedit-theme'
if (!(Test-Path -LiteralPath $rcDir)) {
  New-Item -ItemType Directory -Path $rcDir | Out-Null
  Push-Location $rcDir
  try {
    $tarball = (npm pack rcedit@5.0.2 --ignore-scripts --silent | Select-Object -Last 1)
    if ($LASTEXITCODE -ne 0) { throw 'Editor de recursos indisponível.' }
    & tar -xzf $tarball
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao extrair editor de recursos.' }
  } finally { Pop-Location }
}
foreach ($name in @('WAS A SENDER.exe', 'DiasSender.exe')) {
  & (Join-Path $rcDir 'package/bin/rcedit-x64.exe') (Join-Path $app $name) --set-icon (Join-Path $env:GITHUB_WORKSPACE 'branding/logo.ico')
  if ($LASTEXITCODE -ne 0) { throw "Falha ao preservar ícone em $name." }
}

# 7. Confirma que o Keygen original não mudou e que a fonte do manifesto legado permanece íntegra.
$afterKeygen = (Get-FileHash -LiteralPath $keygen -Algorithm SHA256).Hash
if ($afterKeygen -ne $beforeKeygen) { throw 'O Keygen privado original foi alterado durante a compilação do cliente.' }
if ((Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash -ne $manifestSha) {
  throw 'O manifesto de 2.000 chaves WAS1 foi alterado durante a reconstrução do gate.'
}
Write-Host ('::notice title=Compatibilidade::Keygen original SHA256=' + $beforeKeygen + ' | manifesto WAS1 SHA256=' + $manifestSha + ' | WasLicensing.dll recompilado com fluxo online e legado.')
