param(
    [string]$AppDirectory
)

$ErrorActionPreference = 'Stop'

function Write-Result([string]$Name, [object]$Value) {
    Write-Output ($Name + '=' + [string]$Value)
}

if ([string]::IsNullOrWhiteSpace($AppDirectory)) {
    $likelyFolder = Join-Path $env:USERPROFILE 'Downloads\WAS A SENDER'
    if (Test-Path -LiteralPath (Join-Path $likelyFolder 'WasLicensing.dll') -PathType Leaf) {
        $AppDirectory = $likelyFolder
    } else {
        try {
            Add-Type -AssemblyName System.Windows.Forms
            $picker = New-Object System.Windows.Forms.FolderBrowserDialog
            $picker.Description = 'Selecione a pasta extraída do ZIP do WAS A SENDER'
            $picker.ShowNewFolderButton = $false
            $downloads = Join-Path $env:USERPROFILE 'Downloads'
            if (Test-Path -LiteralPath $downloads -PathType Container) { $picker.SelectedPath = $downloads }
            if ($picker.ShowDialog() -ne [System.Windows.Forms.DialogResult]::OK) {
                Write-Result 'diagnostic' 'CANCELLED'
                exit 3
            }
            $AppDirectory = $picker.SelectedPath
            $picker.Dispose()
        } catch {
            Write-Result 'diagnostic' 'ERROR'
            Write-Result 'error_type' $_.Exception.GetType().Name
            exit 2
        }
    }
}

function Get-ProjectRef([string]$Url) {
    if ([string]::IsNullOrWhiteSpace($Url)) { return 'missing' }
    try {
        $uri = [Uri]$Url.Trim()
        if ($uri.Scheme -ne 'https' -or $uri.Host -notmatch '^([a-z0-9-]+)\.supabase\.co$') { return 'invalid-url' }
        return $Matches[1]
    } catch { return 'invalid-url' }
}

try {
    $resolved = (Resolve-Path -LiteralPath $AppDirectory).Path
    if (!(Test-Path -LiteralPath $resolved -PathType Container)) { throw 'app_directory_not_found' }
} catch {
    Write-Result 'diagnostic' 'ERROR'
    Write-Result 'error_type' $_.Exception.GetType().Name
    exit 2
}

Write-Result 'diagnostic' 'READ_ONLY'
Write-Result 'app_folder_name' (Split-Path -Leaf $resolved)

$exePath = Join-Path $resolved 'WAS A SENDER.exe'
$gatePath = Join-Path $resolved 'WasLicensing.dll'
foreach ($candidate in @(@{ Name = 'app_exe'; Path = $exePath }, @{ Name = 'license_dll'; Path = $gatePath })) {
    if (Test-Path -LiteralPath $candidate.Path -PathType Leaf) {
        $version = [Diagnostics.FileVersionInfo]::GetVersionInfo($candidate.Path)
        Write-Result ($candidate.Name + '_present') 'true'
        Write-Result ($candidate.Name + '_file_version') $(if ($version.FileVersion) { $version.FileVersion } else { 'unavailable' })
        Write-Result ($candidate.Name + '_modified_utc') (Get-Item -LiteralPath $candidate.Path).LastWriteTimeUtc.ToString('yyyy-MM-ddTHH:mm:ssZ')
    } else {
        Write-Result ($candidate.Name + '_present') 'false'
    }
}

$configPath = Join-Path $resolved 'license-api.json'
$configUrl = ''
$configKey = ''
$configJsonValid = $true
if (Test-Path -LiteralPath $configPath -PathType Leaf) {
    try {
        $config = Get-Content -LiteralPath $configPath -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($config.supabaseUrl) { $configUrl = [string]$config.supabaseUrl }
        if ($config.anonKey) { $configKey = [string]$config.anonKey }
    } catch {
        $configJsonValid = $false
    }
}

$effectiveUrl = $env:WAS_LICENSE_SUPABASE_URL
$effectiveKey = $env:WAS_LICENSE_SUPABASE_ANON_KEY
if ([string]::IsNullOrWhiteSpace($effectiveUrl)) { $effectiveUrl = $configUrl }
if ([string]::IsNullOrWhiteSpace($effectiveKey)) { $effectiveKey = $configKey }
Write-Result 'api_config_file_present' (Test-Path -LiteralPath $configPath -PathType Leaf)
Write-Result 'api_config_json_valid' $configJsonValid
Write-Result 'api_url_source' $(if (![string]::IsNullOrWhiteSpace($env:WAS_LICENSE_SUPABASE_URL)) { 'environment' } elseif (![string]::IsNullOrWhiteSpace($configUrl)) { 'license-api.json' } else { 'missing' })
Write-Result 'api_project_ref' (Get-ProjectRef $effectiveUrl)
Write-Result 'public_api_key_present' (![string]::IsNullOrWhiteSpace($effectiveKey))
Write-Result 'api_url_env_present' (![string]::IsNullOrWhiteSpace($env:WAS_LICENSE_SUPABASE_URL))
Write-Result 'api_key_env_present' (![string]::IsNullOrWhiteSpace($env:WAS_LICENSE_SUPABASE_ANON_KEY))

$statePath = Join-Path (Join-Path $env:LOCALAPPDATA 'WAS A SENDER') 'license.dat'
$statePresent = Test-Path -LiteralPath $statePath -PathType Leaf
Write-Result 'local_state_present_for_current_user' $statePresent
if ($statePresent) {
    $stateFile = Get-Item -LiteralPath $statePath
    Write-Result 'local_state_bytes' $stateFile.Length
    Write-Result 'local_state_modified_utc' $stateFile.LastWriteTimeUtc.ToString('yyyy-MM-ddTHH:mm:ssZ')
} else {
    Write-Result 'local_state_bytes' '0'
}

if (Test-Path -LiteralPath $gatePath -PathType Leaf) {
    try {
        $assembly = [Reflection.Assembly]::LoadFrom($gatePath)
        $gateType = $assembly.GetType('WasLicensing.LicenseGate', $false)
        if ($null -eq $gateType) {
            Write-Result 'license_gate_type' 'missing'
        } else {
            $planMethod = $gateType.GetMethod('PlanFromKey', [Reflection.BindingFlags]::NonPublic -bor [Reflection.BindingFlags]::Static)
            if ($null -eq $planMethod) {
                Write-Result 't7_parser' 'missing'
            } else {
                $probe = 'WAST7' + ('A' * 20)
                $parsedPlan = [string]$planMethod.Invoke($null, [object[]]@($probe))
                Write-Result 't7_parser' $(if ($parsedPlan -eq 'T7') { 'pass' } else { 'fail' })
            }

            $manifest = $assembly.GetManifestResourceStream('WasLicensing.Manifest')
            if ($null -eq $manifest) {
                Write-Result 'legacy_manifest' 'missing'
            } else {
                $manifestReader = New-Object IO.StreamReader($manifest, [Text.Encoding]::UTF8)
                try {
                    $count = 0
                    $valid = $true
                    while (($line = $manifestReader.ReadLine()) -ne $null) {
                        $line = $line.Trim()
                        $count++
                        if ($line -notmatch '^[0-9a-f]{64}$') { $valid = $false }
                    }
                } finally {
                    $manifestReader.Dispose()
                }
                Write-Result 'legacy_manifest_count' $count
                Write-Result 'legacy_manifest_valid' $valid
            }

            if ($statePresent) {
                try {
                    $loadMethod = $gateType.GetMethod('Load', [Reflection.BindingFlags]::NonPublic -bor [Reflection.BindingFlags]::Static)
                    if ($null -eq $loadMethod) { throw 'state_loader_missing' }
                    $state = $loadMethod.Invoke($null, [object[]]@())
                    $stateType = $state.GetType()
                    foreach ($fieldName in @('Online', 'PlanCode', 'Status', 'StartUtc', 'ExpiresUtc', 'Used')) {
                        $field = $stateType.GetField($fieldName, [Reflection.BindingFlags]::Public -bor [Reflection.BindingFlags]::Instance)
                        if ($null -eq $field) { continue }
                        $value = $field.GetValue($state)
                        if ($fieldName -eq 'Used') {
                            Write-Result 'local_used_history_count' $value.Count
                        } elseif ($value -is [DateTime]) {
                            Write-Result ('local_' + $fieldName.ToLowerInvariant() + '_utc') $value.ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
                        } else {
                            Write-Result ('local_' + $fieldName.ToLowerInvariant()) $value
                        }
                    }
                    Write-Result 'local_state_read' 'ok'
                } catch {
                    $errorType = $_.Exception.GetType().Name
                    if ($_.Exception.InnerException) { $errorType = $_.Exception.InnerException.GetType().Name }
                    Write-Result 'local_state_read' ('error:' + $errorType)
                }
            }
        }
    } catch {
        Write-Result 'license_dll_load' ('error:' + $_.Exception.GetType().Name)
    }
} else {
    Write-Result 't7_parser' 'not-checked-no-dll'
    Write-Result 'legacy_manifest' 'not-checked-no-dll'
}

Write-Result 'network_requests_made' 'false'
Write-Result 'files_created_or_changed' 'false'
Write-Result 'secret_values_printed' 'false'
