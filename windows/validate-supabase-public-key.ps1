function Test-SupabasePublicApiKey {
  param([Parameter(Mandatory=$true)][string]$Value)

  $key = $Value.Trim()
  if ([string]::IsNullOrWhiteSpace($key) -or $key.StartsWith('sb_secret_', [StringComparison]::Ordinal)) {
    return $false
  }

  if ($key.StartsWith('sb_publishable_', [StringComparison]::Ordinal)) {
    $suffix = $key.Substring('sb_publishable_'.Length)
    return $suffix.Length -gt 0 -and $suffix -cmatch '^[A-Za-z0-9_-]+$'
  }

  $parts = $key.Split('.')
  if ($parts.Length -ne 3 -or [string]::IsNullOrEmpty($parts[1])) { return $false }
  try {
    $payload = $parts[1].Replace('-', '+').Replace('_', '/')
    switch ($payload.Length % 4) {
      2 { $payload += '==' }
      3 { $payload += '=' }
      1 { return $false }
    }
    $json = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payload))
    $claims = ConvertFrom-Json -InputObject $json -ErrorAction Stop
    return [string]$claims.role -ceq 'anon'
  } catch {
    return $false
  }
}
