# Requires PowerShell 7 and a trusted local HTTPS certificate. Uses no external URL.
# Run only after approval and after activating a fictional account on the disposable backend.
param([switch]$ApprovedLocalRun)

$ErrorActionPreference = 'Stop'
if (-not $ApprovedLocalRun) { throw 'Explicit approval for the disposable HTTPS run is required.' }
$base = [uri]'https://localhost:8443'
$email = Read-Host 'Activated fictional candidate address'
$password = Read-Host 'Original registration password' -AsSecureString

function Invoke-Auth($session, $method, $path, $expected, $headers = @{}, $body = $null) {
    $argsForRequest = @{
        Uri = [uri]::new($base, "/api/auth/$path")
        Method = $method
        WebSession = $session
        Headers = $headers
        SkipHttpErrorCheck = $true
        MaximumRedirection = 0
    }
    if ($null -ne $body) {
        $argsForRequest.ContentType = 'application/json'
        $argsForRequest.Body = $body | ConvertTo-Json -Compress
    }
    $result = Invoke-WebRequest @argsForRequest
    if ([int]$result.StatusCode -ne $expected) { throw "$path returned HTTP $($result.StatusCode); expected $expected." }
    if ($expected -eq 200) { return ($result.Content | ConvertFrom-Json) }
}

function New-Csrf($session) {
    $bootstrap = Invoke-Auth $session GET csrf 200
    return @{ 'X-CSRF-TOKEN' = $bootstrap.token }
}

function New-Login($session) {
    $clear = [System.Net.NetworkCredential]::new('', $password).Password
    try {
        return Invoke-Auth $session POST login 200 (New-Csrf $session) @{email = $email; password = $clear}
    } finally {
        $clear = $null
    }
}

function Copy-TestCookies($source) {
    $copy = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
    foreach ($cookie in $source.Cookies.GetCookies($base)) {
        $cloned = [System.Net.Cookie]::new($cookie.Name, $cookie.Value, $cookie.Path)
        $cloned.Secure = $cookie.Secure
        $cloned.HttpOnly = $cookie.HttpOnly
        $copy.Cookies.Add($base, $cloned)
    }
    return $copy
}

function Get-RefreshCookie($session) {
    return $session.Cookies.GetCookies($base)['__Host-gjn-refresh']
}

try {
    $jar = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
    $first = New-Login $jar
    $before = Get-RefreshCookie $jar
    if (-not $before -or -not $before.Secure -or -not $before.HttpOnly) { throw 'Expected secure HttpOnly refresh cookie.' }
    $null = Invoke-Auth $jar GET me 200 @{Authorization = "Bearer $($first.accessToken)"}
    $oldCookieValue = $before.Value
    $saved = Copy-TestCookies $jar
    $rotated = Invoke-Auth $jar POST refresh 200 (New-Csrf $jar)
    $after = Get-RefreshCookie $jar
    if (-not $after -or $oldCookieValue -eq $after.Value) { throw 'Refresh cookie did not rotate.' }
    $null = Invoke-Auth $jar GET me 200 @{Authorization = "Bearer $($rotated.accessToken)"}
    Invoke-Auth $saved POST refresh 401 (New-Csrf $saved)
    $null = Invoke-Auth $jar GET me 401 @{Authorization = "Bearer $($rotated.accessToken)"}
    Invoke-Auth $jar POST refresh 401 (New-Csrf $jar)
    Write-Output 'Rotation and replay family revocation passed.'

    $second = New-Login $jar
    $beforeLogout = Copy-TestCookies $jar
    Invoke-Auth $jar POST logout 204 (New-Csrf $jar)
    if (Get-RefreshCookie $jar) { throw 'Logout left a refresh cookie in the current jar.' }
    $null = Invoke-Auth $jar GET me 401 @{Authorization = "Bearer $($second.accessToken)"}
    Invoke-Auth $beforeLogout POST refresh 401 (New-Csrf $beforeLogout)
    Invoke-Auth $jar POST logout 204 (New-Csrf $jar)
    Write-Output 'Logout, bearer revocation and refresh rejection passed.'
} finally {
    $password.Dispose()
    $first = $second = $rotated = $jar = $saved = $beforeLogout = $before = $after = $oldCookieValue = $null
}
