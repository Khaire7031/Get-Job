[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$NeonCli,
    [Parameter(Mandatory)][string]$PostgresDriver,
    [string]$Maven = '.\mvnw.cmd',
    [ValidateSet('RotateMarker', 'Verify', 'Test', 'Benchmark')][string]$Mode = 'Test',
    [ValidatePattern('^[A-Za-z][A-Za-z0-9]*$')][string[]]$TestMethods
)

$ErrorActionPreference = 'Stop'
if ($Mode -eq 'Benchmark' -and $TestMethods) {
    throw 'Benchmark mode selects its dedicated scenario.'
}
$project = 'crimson-night-08574717'
$branch = 'br-crimson-art-be1p218h'
$endpoint = 'ep-wispy-lake-be5tqix0.c-9.us-east-2.aws.neon.tech'
$database = 'gjn_auth_integration'
$role = 'gjn_auth_it'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$privateParent = Join-Path $env:LOCALAPPDATA 'GetJobNow'
$privateDirectory = Join-Path $privateParent 'auth-integration'
$markerPath = Join-Path $privateDirectory 'neon-marker.uuid'
$owner = [Security.Principal.WindowsIdentity]::GetCurrent().User

function Assert-PrivatePath($Path) {
    if ((Get-Item -LiteralPath $Path -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'A private marker path is a reparse point.'
    }
    $acl = Get-Acl -LiteralPath $Path
    $rules = $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier])
    if ($acl.GetOwner([Security.Principal.SecurityIdentifier]) -ne $owner -or
            @($rules | Where-Object { $_.AccessControlType -eq 'Allow' -and $_.IdentityReference -ne $owner }).Count) {
        throw 'Private marker ACL verification failed.'
    }
}

if ($markerPath.StartsWith($root.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'The marker path must be outside the repository.'
}

Push-Location $root
try {
    # Neon CLI writes debug messages on native stderr. Capture stdout privately.
    $ErrorActionPreference = 'Continue'
    $branches = & $NeonCli branches list --project-id $project --output json 2>$null | ConvertFrom-Json
    if ($LASTEXITCODE -or @($branches | Where-Object {
        $_.project_id -eq $project -and $_.id -eq $branch -and $_.name -eq 'auth-integration-test'
    }).Count -ne 1) { throw 'Approved project and branch verification failed.' }
    foreach ($excluded in 'br-rapid-resonance-be8w29w7', 'br-broad-pine-bec1uzvl') {
        if ($excluded -eq $branch -or @($branches | Where-Object id -eq $excluded).Count -ne 1) {
            throw 'Excluded branch verification failed.'
        }
    }
    $scoped = @(& $NeonCli connection-string $branch --project-id $project --database-name $database --role-name $role 2>$null |
        Where-Object { $_ -match '^postgres(?:ql)?://' })
    $cliResult = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($cliResult -or $scoped.Count -ne 1) { throw 'Scoped connection metadata unavailable.' }
    $metadata = $null
    if (![uri]::TryCreate($scoped[0], [UriKind]::Absolute, [ref]$metadata) -or
            $metadata.Host -ne $endpoint -or $metadata.Port -notin -1,5432 -or
            $metadata.AbsolutePath -ne "/$database" -or $metadata.UserInfo -notmatch '^gjn_auth_it:.+') {
        throw 'Scoped connection metadata mismatch.'
    }
    $env:GJN_IT_MODE = 'neon-disposable'
    $env:GJN_IT_NEON_PROJECT = $project
    $env:GJN_IT_NEON_BRANCH = $branch
    $env:GJN_IT_NEON_HOST = $endpoint
    $env:GJN_IT_PG_PASSWORD = [uri]::UnescapeDataString(($metadata.UserInfo -split ':', 2)[1])
    $scoped = $null
    $metadata = $null
    Write-Output 'Authenticated project, branch, excluded branch IDs, direct endpoint, database and role metadata: PASS.'

    if ($Mode -eq 'RotateMarker') {
        [IO.Directory]::CreateDirectory($privateParent) | Out-Null
        if ((Get-Item -LiteralPath $privateParent -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'The private marker parent is a reparse point.'
        }
        if (!(Test-Path -LiteralPath $privateDirectory)) {
            $acl = [Security.AccessControl.DirectorySecurity]::new()
            $acl.SetOwner($owner)
            $acl.SetAccessRuleProtection($true, $false)
            $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
                $owner, 'FullControl', 'ContainerInherit, ObjectInherit', 'None', 'Allow'))
            [IO.Directory]::CreateDirectory($privateDirectory, $acl) | Out-Null
        }
        Assert-PrivatePath $privateDirectory
        $file = [IO.File]::Open($markerPath, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
        try {
            $bytes = [Text.Encoding]::ASCII.GetBytes([Guid]::NewGuid().ToString('D'))
            $file.Write($bytes, 0, $bytes.Length)
            $file.Flush($true)
        } finally { $file.Dispose() }
    }
    if ((Get-Item -LiteralPath $privateParent -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'The private marker parent is a reparse point.'
    }
    Assert-PrivatePath $privateDirectory
    Assert-PrivatePath $markerPath
    $expected = [Guid]::Empty
    if (![Guid]::TryParseExact((Get-Content -Raw -LiteralPath $markerPath).Trim(), 'D', [ref]$expected) -or
            $expected -eq [Guid]::Empty) { throw 'Private marker file is invalid.' }
    $env:GJN_IT_MARKER = $expected.ToString('D')
    $expected = $null
    Write-Output 'Private marker path and ACL: PASS.'

    $source = 'src/test/java/com/pdk/job/auth/service/NeonAuthIsolation.java'
    if ($Mode -eq 'RotateMarker') {
        & java -cp $PostgresDriver $source rotate
        if ($LASTEXITCODE) { throw 'Marker rotation did not report success.' }
    }
    & java -cp $PostgresDriver $source verify
    if ($LASTEXITCODE) { throw 'Independent read-only verification failed.' }
    if ($Mode -in 'Test', 'Benchmark') {
        $testSelector = 'AuthPostgresIT'
        $benchmarkOptions = @('-DexcludedGroups=ingestion-benchmark')
        if ($Mode -eq 'Benchmark') {
            $testSelector += '#measureBoundedSequentialIngestion'
            $benchmarkOptions = @('-Dgroups=ingestion-benchmark', '-Dgjn.jobs.benchmark=true')
        } elseif ($TestMethods) {
            $testSelector += '#' + ($TestMethods -join '+')
        }
        try {
            # Windows PowerShell can present redirected native stderr as a PowerShell error.
            $ErrorActionPreference = 'Continue'
            & $Maven -o -Pauth-postgres-integration "-Dtest=$testSelector" @benchmarkOptions test 2>&1 |
                ForEach-Object {
                    if ("$_" -notmatch '(?i)(?:jdbc:)?postgres(?:ql)?://') { $_ }
                }
            $testExit = $LASTEXITCODE
        } finally {
            & java -cp $PostgresDriver $source verify
            $inventoryExit = $LASTEXITCODE
            $ErrorActionPreference = 'Stop'
        }
        if ($testExit -or $inventoryExit) {
            throw "PostgreSQL integration status $testExit; final read-only verification status $inventoryExit."
        }
    }
} finally {
    Remove-Item Env:GJN_IT_MODE,Env:GJN_IT_NEON_PROJECT,Env:GJN_IT_NEON_BRANCH,Env:GJN_IT_NEON_HOST,
        Env:GJN_IT_PG_PASSWORD,Env:GJN_IT_MARKER -ErrorAction SilentlyContinue
    $scoped = $null
    $metadata = $null
    Pop-Location
}
