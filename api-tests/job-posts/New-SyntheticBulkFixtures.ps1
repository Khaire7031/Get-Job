[CmdletBinding()]
param(
    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
if (!$OutputDirectory) {
    $OutputDirectory = Join-Path $PSScriptRoot '../../.codex-evidence-local/job-ingestion-fixtures'
}
$null = New-Item -ItemType Directory -Force -Path $OutputDirectory

foreach ($size in 1, 10, 50, 100, 101) {
    $rows = for ($number = 1; $number -le $size; $number++) {
        $position = $number % 10
        $sourceNumber = $number
        if ($position -eq 9) {
            $sourceNumber = $number - 2
        } elseif ($position -eq 0) {
            $sourceNumber = $number - 3
        }
        $row = [ordered]@{
            companyName = 'Synthetic Platform Labs'
            postUrl = "https://example.com/jobs/bulk-fixture-$sourceNumber"
            location = 'Pune'
            keySkills = @('Java', 'Spring Boot')
        }
        if ($position -ne 8) {
            $row.jobTitle = 'Platform Engineer'
        }
        $row
    }
    @{ jobs = @($rows) } | ConvertTo-Json -Depth 5 -Compress |
        Set-Content -Encoding ascii -LiteralPath (Join-Path $OutputDirectory "batch-$size.json")
}
$oversized = '{"jobs":[{"companyName":"Example Labs","jobTitle":"Engineer","originalPostText":"' +
    ('a' * (2 * 1024 * 1024)) + '"}]}'
Set-Content -Encoding ascii -LiteralPath (Join-Path $OutputDirectory 'body-over-2mib.json') -Value $oversized
