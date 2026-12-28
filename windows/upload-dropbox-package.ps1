param(
    [Parameter(Mandatory=$true)][string]$FilePath,
    [Parameter(Mandatory=$true)][string]$DestinationName,
    [Parameter(Mandatory=$true)][string]$DropboxFolder,
    [switch]$CreateDownloadLink,
    [switch]$SkipChecksumUpload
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
if (!$folder.StartsWith('/')) { throw 'A pasta Dropbox deve ser um caminho absoluto iniciado por /.' }

Write-Host ("::add-mask::" + $token)
$sha = (Get-FileHash -LiteralPath $FilePath -Algorithm SHA256).Hash.ToLowerInvariant()
$items = @(@{ LocalPath = $FilePath; Name = $DestinationName })
if (-not $SkipChecksumUpload) {
    $checksumPath = Join-Path (Split-Path -Parent $FilePath) ($DestinationName + '.sha256')
    "$sha  $DestinationName" | Set-Content -LiteralPath $checksumPath -Encoding ascii
    $items += @{ LocalPath = $checksumPath; Name = ($DestinationName + '.sha256') }
}
Write-Host "::notice title=Dropbox checksum::SHA256=$sha arquivo=$DestinationName"
function Get-DropboxSafeFailureDetail {
    param(
        [System.Management.Automation.ErrorRecord]$ErrorRecord,
        [string]$Token,
        [string]$Destination
    )
    $statusCode = 0
    $body = ''
    $response = $null
    try {
        $response = $ErrorRecord.Exception.Response
        if ($null -ne $response -and $null -ne $response.StatusCode) { $statusCode = [int]$response.StatusCode }
    } catch { }
    try {
        if ($ErrorRecord.ErrorDetails -and $ErrorRecord.ErrorDetails.Message) { $body = [string]$ErrorRecord.ErrorDetails.Message }
        if ([string]::IsNullOrWhiteSpace($body) -and $null -ne $response) {
            $stream = $response.GetResponseStream()
            if ($null -ne $stream) {
                $reader = New-Object System.IO.StreamReader($stream)
                try { $body = $reader.ReadToEnd() } finally { $reader.Dispose() }
            }
        }
    } catch { }
    $category = ''
    if (-not [string]::IsNullOrWhiteSpace($body)) {
        try {
            $parsed = $body | ConvertFrom-Json -ErrorAction Stop
            $summary = [string]$parsed.error_summary
            if ($summary) {
                $safeParts = @($summary -split '/' | Select-Object -First 2 | Where-Object { $_ -match '^[A-Za-z0-9_-]{1,40}$' })
                if ($safeParts.Count -gt 0) { $category = $safeParts -join '/' }
            }
        } catch { }
    }
    if ($statusCode -gt 0) {
        if ($category) { return "HTTP $statusCode; Dropbox category=$category" }
        return "HTTP $statusCode"
    }
    $chain = @()
    $exception = $ErrorRecord.Exception
    for ($depth = 0; $null -ne $exception -and $depth -lt 3; $depth++) {
        $type = $exception.GetType().Name
        $message = [string]$exception.Message
        if ($Token) { $message = $message.Replace($Token, '[redacted]') }
        if ($Destination) { $message = $message.Replace($Destination, '[destination]') }
        $message = [regex]::Replace($message, '(?i)\bBearer\s+[^\s,;]+', 'Bearer [redacted]')
        $message = [regex]::Replace($message, '(?i)(access[_ -]?token|refresh[_ -]?token|secret|password)[=: ]+[^&\s,;]+', '$1=[redacted]')
        $message = [regex]::Replace($message, '[\r\n\t]+', ' ').Trim()
        if ($message.Length -gt 180) { $message = $message.Substring(0, 180) }
        if ($message) { $chain += "$type=$message" } else { $chain += $type }
        $exception = $exception.InnerException
    }
    if ($chain.Count -eq 0) { return 'transport=unknown' }
    return ('transport=' + ($chain -join ' -> '))
}
function Invoke-DropboxContentRequest {
    param(
        [string]$Endpoint,
        [string]$ArgumentJson,
        [byte[]]$Payload
    )
    $requestHeaders = @{
        Authorization = "Bearer $token"
        'Dropbox-API-Arg' = $ArgumentJson
    }
    Invoke-WebRequest -Uri ("https://content.dropboxapi.com/2/files/$Endpoint") `
        -Method Post -Headers $requestHeaders -ContentType 'application/octet-stream' `
        -Body $Payload -UseBasicParsing -TimeoutSec 180 -HttpVersion 1.1
}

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
    $expectedSize = (Get-Item -LiteralPath $item.LocalPath).Length
    $response = $null
    if ($expectedSize -le 8MB) {
        $retryDelays = @(3, 10, 25)
        $attempt = 0
        while ($true) {
            $attempt++
            try {
                $response = Invoke-WebRequest -Uri 'https://content.dropboxapi.com/2/files/upload' `
                    -Method Post -Headers $headers -ContentType 'application/octet-stream' `
                    -InFile $item.LocalPath -UseBasicParsing -TimeoutSec 300 -HttpVersion 1.1
                break
            } catch {
                $safeDetail = Get-DropboxSafeFailureDetail -ErrorRecord $_ -Token $token -Destination $destination
                $retryable = $safeDetail -match '^transport=' -or $safeDetail -match '^HTTP (408|429|5[0-9][0-9])(?:\b|;)'
                if ($retryable -and $attempt -le $retryDelays.Count) {
                    $delay = $retryDelays[$attempt - 1]
                    Write-Host "::warning title=Dropbox retry::Falha de transporte/servidor para $($item.Name) na tentativa $attempt ($safeDetail); nova tentativa em ${delay}s."
                    Start-Sleep -Seconds $delay
                    continue
                }
                throw "Falha ao enviar $($item.Name) ao Dropbox em $destination ($safeDetail; tentativa=$attempt). Verifique a validade do token, o escopo de escrita e o acesso à pasta de destino."
            }
        }
    } else {
        $chunkSize = 4 * 1024 * 1024
        $sessionRetryDelays = @(5, 15)
        $sessionAttempt = 0
        while ($null -eq $response) {
            $sessionAttempt++
            try {
                $stream = [IO.File]::OpenRead($item.LocalPath)
                try {
                    $buffer = New-Object byte[] $chunkSize
                    $read = $stream.Read($buffer, 0, $buffer.Length)
                    if ($read -le 0) { throw 'Arquivo vazio; upload de sessão bloqueado.' }
                    if ($read -eq $buffer.Length) { $payload = $buffer }
                    else {
                        $payload = New-Object byte[] $read
                        [Array]::Copy($buffer, 0, $payload, 0, $read)
                    }
                    $startArg = @{ close = $false } | ConvertTo-Json -Compress
                    $startResponse = Invoke-DropboxContentRequest -Endpoint 'upload_session/start' -ArgumentJson $startArg -Payload $payload
                    $sessionInfo = ([string]$startResponse.Content) | ConvertFrom-Json -ErrorAction Stop
                    $sessionId = [string]$sessionInfo.session_id
                    if ([string]::IsNullOrWhiteSpace($sessionId)) { throw 'Dropbox não retornou o identificador da sessão de upload.' }
                    $offset = [long]$read
                    while ($offset -lt $expectedSize) {
                        $remaining = [long]$expectedSize - $offset
                        $readLimit = [int][Math]::Min($chunkSize, $remaining)
                        $read = $stream.Read($buffer, 0, $readLimit)
                        if ($read -ne $readLimit) { throw 'Arquivo mudou durante o upload de sessão; transferência cancelada.' }
                        if ($read -eq $buffer.Length) { $payload = $buffer }
                        else {
                            $payload = New-Object byte[] $read
                            [Array]::Copy($buffer, 0, $payload, 0, $read)
                        }
                        if (($offset + $read) -eq $expectedSize) {
                            $finishArg = @{
                                cursor = @{ session_id = $sessionId; offset = $offset }
                                commit = @{
                                    path = $destination
                                    mode = 'overwrite'
                                    autorename = $false
                                    mute = $true
                                    strict_conflict = $false
                                }
                            } | ConvertTo-Json -Depth 6 -Compress
                            $response = Invoke-DropboxContentRequest -Endpoint 'upload_session/finish' -ArgumentJson $finishArg -Payload $payload
                            break
                        }
                        $appendArg = @{
                            cursor = @{ session_id = $sessionId; offset = $offset }
                            close = $false
                        } | ConvertTo-Json -Depth 4 -Compress
                        $null = Invoke-DropboxContentRequest -Endpoint 'upload_session/append_v2' -ArgumentJson $appendArg -Payload $payload
                        $offset += $read
                    }
                } finally { $stream.Dispose() }
            } catch {
                $safeDetail = Get-DropboxSafeFailureDetail -ErrorRecord $_ -Token $token -Destination $destination
                $retryable = $safeDetail -match '^transport=' -or
                    $safeDetail -match '^HTTP (408|429|5[0-9][0-9])(?:\b|;)' -or
                    $safeDetail -match '^HTTP 409; Dropbox category=incorrect_offset(?:\b|;)'
                if ($retryable -and $sessionAttempt -le $sessionRetryDelays.Count) {
                    $delay = $sessionRetryDelays[$sessionAttempt - 1]
                    Write-Host "::warning title=Dropbox session retry::Upload em partes de $($item.Name) falhou na sessão $sessionAttempt ($safeDetail); iniciando uma sessão nova em ${delay}s."
                    Start-Sleep -Seconds $delay
                    continue
                }
                throw "Falha ao enviar $($item.Name) ao Dropbox em $destination ($safeDetail; sessões=$sessionAttempt). Verifique a validade do token, o escopo de escrita e o acesso à pasta de destino."
            }
        }
    }
    if ($response.StatusCode -lt 200 -or $response.StatusCode -ge 300) {
        throw "Dropbox retornou HTTP $($response.StatusCode) para $destination."
    }
    try {
        $responseText = [string]$response.Content
        $uploaded = $responseText | ConvertFrom-Json -ErrorAction Stop
    } catch { throw "Dropbox aceitou o upload de $destination, mas retornou metadados inválidos para verificação." }
    if ([string]$uploaded.path_display -ine $destination -or [long]$uploaded.size -ne $expectedSize) {
        throw "Dropbox aceitou o upload, mas o caminho/tamanho retornado diverge para $destination."
    }
    Write-Host "::notice title=Dropbox upload::$($item.Name) verificado em $($uploaded.path_display) (size=$($uploaded.size), content_hash=$($uploaded.content_hash))."
}
Write-Host "::notice title=Dropbox checksum::SHA256=$sha arquivo=$DestinationName"

if ($CreateDownloadLink) {
    $zipPath = if ($folder -eq '/') { '/' + $DestinationName } else { $folder + '/' + $DestinationName }
    $shareHeaders = @{ Authorization = "Bearer $token" }
    $shareBody = @{
        path = $zipPath
        settings = @{
            requested_visibility = 'public'
            allow_download = $true
        }
    } | ConvertTo-Json -Depth 5 -Compress
    try {
        $shared = Invoke-RestMethod -Uri 'https://api.dropboxapi.com/2/sharing/create_shared_link_with_settings' `
            -Method Post -Headers $shareHeaders -ContentType 'application/json' -Body $shareBody
    } catch {
        throw "Upload concluído, mas não foi possível criar o link público permanente para $DestinationName. Verifique a permissão sharing.write e a política de compartilhamento do Dropbox."
    }
    if ([string]::IsNullOrWhiteSpace($shared.url)) { throw "Dropbox não retornou link público para $DestinationName." }
    $directUrl = $shared.url -replace '\?dl=0$', '?dl=1'
    if ($directUrl -notmatch '[?&]dl=1(?:&|$)') {
        if ($directUrl.Contains('?')) { $directUrl += '&dl=1' } else { $directUrl += '?dl=1' }
    }
    Write-Host "::notice title=Dropbox direct link::$DestinationName $directUrl"
}
