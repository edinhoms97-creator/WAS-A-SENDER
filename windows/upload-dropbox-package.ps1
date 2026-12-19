param(
    [Parameter(Mandatory=$true)][string]$FilePath,
    [Parameter(Mandatory=$true)][string]$DestinationName,
    [Parameter(Mandatory=$true)][string]$DropboxFolder
)
$ErrorActionPreference = 'Stop'
trap { Write-Host ('::error title=Dropbox upload::' + $_.Exception.Message); throw }

$token = $env:DROPBOX_ACCESS_TOKEN
if ([string]::IsNullOrWhiteSpace($token)) { throw 'DROPBOX_ACCESS_TOKEN ausente.' }
if (!(Test-Path -LiteralPath $FilePath -PathType Leaf)) { throw "Arquivo para upload não encontrado: $FilePath" }
if ([IO.Path]::GetFileName($DestinationName) -ne $DestinationName -or $DestinationName -notmatch '\.zip$') {
    throw 'DestinationName precisa ser somente o nome de um arquivo .zip.'
}
if ([string]::IsNullOrWhiteSpace($DropboxFolder)) { throw 'A pasta Dropbox de destino está vazia.' }
$folder = $DropboxFolder.TrimEnd('/')
if ($folder -eq '') { $folder = '/' }
if (!$folder.StartsWith('/')) { throw 'A pasta Dropbox deve ser um caminho absoluto iniciado por /. ' }

Write-Host ("::add-mask::" + $token)
$sha = (Get-FileHash -LiteralPath $FilePath -Algorithm SHA256).Hash.ToLowerInvariant()
$checksumPath = Join-Path (Split-Path -Parent $FilePath) ($DestinationName + '.sha256')
"$sha  $DestinationName" | Set-Content -LiteralPath $checksumPath -Encoding ascii
$items = @(
    @{ LocalPath = $FilePath; Name = $DestinationName },
    @{ LocalPath = $checksumPath; Name = ($DestinationName + '.sha256') }
)
foreach ($item in $items) {
    if ($folder -eq '/') { $destination = '/' + $item.Name }
    else { $destination = $folder + '/' + $item.Name }
    $dropboxArg = @{
        path = $destination
        mode = 'overwrite'
        autorename = $false
        mute = $true
        strict_conflict = $false
    } | ConvertTo-Json -Compress
    $headers = @{
        Authorization = "Bearer $token"
        'Dropbox-API-Arg' = $dropboxArg
    }
    try {
        $response = Invoke-WebRequest -Uri 'https://content.dropboxapi.com/2/files/upload' `
            -Method Post -Headers $headers -ContentType 'application/octet-stream' `
            -InFile $item.LocalPath -UseBasicParsing
    } catch {
        throw "Falha ao enviar $($item.Name) ao Dropbox em $destination. Verifique o token e a pasta de destino."
    }
    if ($response.StatusCode -lt 200 -or $response.StatusCode -ge 300) {
        throw "Dropbox retornou HTTP $($response.StatusCode) para $destination."
    }
    Write-Host "::notice title=Dropbox upload::$($item.Name) enviado para $destination."
}
Write-Host "::notice title=Dropbox checksum::SHA256=$sha arquivo=$DestinationName"
