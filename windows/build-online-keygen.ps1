param(
    [Parameter(Mandatory=$true)][string]$BaseZip,
    [Parameter(Mandatory=$true)][string]$OutDir
)
$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Keygen online::' + $_.Exception.Message); throw }

if (!(Test-Path -LiteralPath $BaseZip)) { throw 'Pacote WAS-A-SENDER-MENSAGENS.zip pareado não encontrado.' }
if (Test-Path -LiteralPath $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
$work = Join-Path $env:RUNNER_TEMP 'was-online-keygen-build'
if (Test-Path -LiteralPath $work) { Remove-Item -LiteralPath $work -Recurse -Force }
New-Item -ItemType Directory -Path $work -Force | Out-Null
$root = Join-Path $work 'base'
Expand-Archive -LiteralPath $BaseZip -DestinationPath $root
$oldKeygen = Join-Path $root 'GERADOR PRIVADO/Keygen.exe'
if (!(Test-Path -LiteralPath $oldKeygen)) { throw 'Keygen legado pareado ausente no pacote base.' }

# Keep the original WAS1 key batch embedded so the updated private tool remains readable by WAS Keygen Android.
$assembly = [Reflection.Assembly]::Load([IO.File]::ReadAllBytes($oldKeygen))
$resources = @($assembly.GetManifestResourceNames() | Where-Object { $_ -eq 'WasKeygen.Keys' })
if ($resources.Count -ne 1) { throw 'Lote WasKeygen.Keys não encontrado no Keygen original.' }
$keysPath = Join-Path $work 'legacy-keys.txt'
$stream = $assembly.GetManifestResourceStream('WasKeygen.Keys')
try {
    $file = [IO.File]::Create($keysPath)
    try { $stream.CopyTo($file) } finally { $file.Dispose() }
} finally { $stream.Dispose() }
$keys = @(Get-Content -LiteralPath $keysPath -Encoding UTF8 | Where-Object { ![string]::IsNullOrWhiteSpace($_) })
if ($keys.Count -ne 2000 -or @($keys | Select-Object -Unique).Count -ne 2000) { throw 'O lote WAS1 original está vazio, incompleto ou contém duplicatas.' }
if (@($keys | Where-Object { $_ -notmatch '^WAS1-(?:[0-9A-F]{4}-){7}[0-9A-F]{4}$' }).Count -gt 0) { throw 'Formato inesperado no lote legado; conteúdo não será exibido.' }

$apiUrl = ([string]$env:WAS_LICENSE_SUPABASE_URL).Trim().TrimEnd('/')
$apiAnon = ([string]$env:WAS_LICENSE_SUPABASE_ANON_KEY).Trim()
if ([string]::IsNullOrWhiteSpace($apiUrl) -or [string]::IsNullOrWhiteSpace($apiAnon)) {
    throw 'Build do Keygen online bloqueado: configure WAS_LICENSE_SUPABASE_URL e WAS_LICENSE_SUPABASE_ANON_KEY.'
}
. (Join-Path $PSScriptRoot 'validate-supabase-public-key.ps1')
if (-not (Test-SupabasePublicApiKey -Value $apiAnon)) {
    throw 'Build do Keygen online bloqueado: use somente uma chave pública anon/publishable; chaves secret/service_role não podem ser incluídas no cliente.'
}
$expectedApiUrl = 'https://knwyyngxbjeuxauzibcg.supabase.co'
try { $apiUri = [Uri]$apiUrl } catch { throw 'WAS_LICENSE_SUPABASE_URL deve ser a URL HTTPS válida do projeto de licenças.' }
if ($apiUrl -ine $expectedApiUrl -or $apiUri.Scheme -ne 'https' -or $apiUri.Host -ine 'knwyyngxbjeuxauzibcg.supabase.co' -or !$apiUri.IsDefaultPort -or $apiUri.AbsolutePath -ne '/' -or $apiUri.Query -or $apiUri.Fragment) {
    throw 'WAS_LICENSE_SUPABASE_URL deve apontar para https://knwyyngxbjeuxauzibcg.supabase.co.'
}
$config = @{ supabaseUrl = $apiUrl; anonKey = $apiAnon } | ConvertTo-Json -Compress
[IO.File]::WriteAllText((Join-Path $OutDir 'license-api.json'), $config, [Text.UTF8Encoding]::new($false))
try { $writtenConfig = Get-Content -LiteralPath (Join-Path $OutDir 'license-api.json') -Raw -Encoding UTF8 | ConvertFrom-Json -ErrorAction Stop }
catch { throw 'Não foi possível validar o license-api.json do Keygen privado.' }
if ($writtenConfig.supabaseUrl -ine $expectedApiUrl -or [string]::IsNullOrWhiteSpace([string]$writtenConfig.anonKey)) {
    throw 'license-api.json do Keygen privado está ausente/incompleto ou aponta para o projeto errado.'
}

$csc = "$env:WINDIR/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
$exe = Join-Path $OutDir 'Keygen.exe'
$source = Join-Path $env:GITHUB_WORKSPACE 'windows/Keygen.cs'
$apiSource = Join-Path $env:GITHUB_WORKSPACE 'windows/LicenseApiClient.cs'
$result = & $csc /nologo /target:winexe /utf8output /codepage:65001 /optimize+ "/out:$exe" `
    /reference:System.dll /reference:System.Core.dll /reference:System.Drawing.dll `
    /reference:System.Security.dll /reference:System.Windows.Forms.dll /reference:System.Web.Extensions.dll `
    "/resource:$keysPath,WasKeygen.Keys" $apiSource $source 2>&1
if ($LASTEXITCODE -ne 0) {
    $result | ForEach-Object { Write-Host ("::error title=Compilação Keygen::$_") }
    throw 'Compilação do Keygen online falhou.'
}

$sha = (Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash
$size = (Get-Item -LiteralPath $exe).Length
Write-Host "::notice title=KeygenCompilado::Keygen.exe compilado com lote legado compatível (size=$size SHA256=$sha)."
$files = @($exe)
if (Test-Path -LiteralPath (Join-Path $OutDir 'license-api.json')) {
    $files += Join-Path $OutDir 'license-api.json'
    Write-Host '::notice title=APIKeygen::Configuração pública de URL e anon key incluída; token administrativo continua sendo solicitado em tempo de execução.'
} else {
    throw 'Pacote do Keygen privado bloqueado: license-api.json ausente; geração online não estaria funcional.'
}
$readme = Join-Path $OutDir 'LEIA-ME-Keygen.txt'
@'
WAS A SENDER — KEYGEN ONLINE (PRIVADO)

1. Mantenha este Keygen apenas com o administrador. Ele também preserva o lote WAS1 legado para compatibilidade com a versão Android.
2. Cada clique em “Licença online” emite uma chave para o plano selecionado. Selecione T7 · 7 dias, M1 · 1 mês, M3 · 3 meses, M6 · 6 meses ou M12 · 12 meses. O próprio prefixo da chave define o plano e a validade; não há marcação de teste nem ajuste manual de duração.
3. A validade começa na primeira ativação online do cliente. Na geração, o status é “issued”; após ativação, o Supabase salva o início, a expiração exata e o status.
4. Informe o token administrativo de pelo menos 32 caracteres quando solicitado. Ele deve ser o mesmo valor configurado como secret LICENSE_ADMIN_TOKEN no Supabase. O token não é salvo nem incluído no arquivo.
5. A URL do projeto e a anon/publishable key ficam em license-api.json; esses valores são públicos. Nunca substitua o token administrativo por uma chave anon.
6. O botão “Licença offline (1 mês)” emite uma única chave WAS1 do lote legado. A emissão online não consome esse lote.
7. As novas chaves online exigem conexão em toda inicialização do aplicativo. As chaves WAS1 antigas continuam com validação offline local por 30 dias.

Guarde backups deste ZIP e da pasta %LOCALAPPDATA%\WAS A SENDER Keygen, que contém o histórico DPAPI de emissão WAS1.
'@ | Set-Content -LiteralPath $readme -Encoding utf8
$files += $readme
$zip = Join-Path $OutDir 'WAS-A-SENDER-KEYGEN-ONLINE.zip'
Compress-Archive -LiteralPath $files -DestinationPath $zip -CompressionLevel Optimal
$zipSha = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash
"$zipSha  WAS-A-SENDER-KEYGEN-ONLINE.zip" | Set-Content -LiteralPath "$zip.sha256" -Encoding ascii
Write-Host "::notice title=KeygenPrivado::Pacote privado criado (size=$((Get-Item -LiteralPath $zip).Length) sha256=$zipSha); não anexar a release pública."
