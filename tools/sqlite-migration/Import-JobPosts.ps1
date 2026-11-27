param(
    [Parameter(Mandatory)]
    [ValidateSet('DryRun', 'Import', 'SelfTest', 'RegressionTest')]
    [string]$Mode,
    [string]$Backup,
    [string]$Baseline,
    [string]$EnvFile = (Join-Path $PSScriptRoot '../../.env'),
    [string]$MavenRepository = (Join-Path $env:USERPROFILE '.m2/repository')
)

$ErrorActionPreference = 'Stop'
if ($Mode -in 'DryRun', 'Import' -and (-not $Backup -or -not $Baseline)) {
    throw 'Provide the verified SQLite backup and its private API baseline.'
}

$dependencies = @(
    'org/xerial/sqlite-jdbc/3.50.3.0/sqlite-jdbc-3.50.3.0.jar',
    'org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar',
    'org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar',
    'tools/jackson/core/jackson-core/3.1.8/jackson-core-3.1.8.jar',
    'tools/jackson/core/jackson-databind/3.1.8/jackson-databind-3.1.8.jar',
    'com/fasterxml/jackson/core/jackson-annotations/2.21/jackson-annotations-2.21.jar'
)
$classpath = foreach ($dependency in $dependencies) {
    $path = Join-Path $MavenRepository $dependency
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "Missing Maven dependency $dependency. See the README setup instructions."
    }
    $path
}
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java.exe' }
$java = (Get-Command $java -CommandType Application).Source
if ($Mode -eq 'RegressionTest') {
    $javac = Join-Path (Split-Path $java) 'javac.exe'
    $scratch = New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) ("gjn-regression-" + [guid]::NewGuid()))
    try {
        $cp = $classpath -join [IO.Path]::PathSeparator
        & $javac --release 17 -cp $cp -d $scratch.FullName (Join-Path $PSScriptRoot 'ImportJobPosts.java') (Join-Path $PSScriptRoot 'ImportJobPostsRegressionTest.java')
        if ($LASTEXITCODE) { exit $LASTEXITCODE }
        $ErrorActionPreference = 'Continue'
        & $java -cp ($scratch.FullName + [IO.Path]::PathSeparator + $cp) ImportJobPostsRegressionTest $scratch.FullName (Join-Path $PSScriptRoot '../../src/main/resources/db/migration/V1__initial_schema.sql')
        exit $LASTEXITCODE
    } finally {
        Get-ChildItem -LiteralPath $scratch.FullName -File | ForEach-Object { Remove-Item -LiteralPath $_.FullName }
        Remove-Item -LiteralPath $scratch.FullName
    }
}
$options = @('--source', '17', '-cp', ($classpath -join [IO.Path]::PathSeparator),
    (Join-Path $PSScriptRoot 'ImportJobPosts.java'), $Mode, (Resolve-Path -LiteralPath $EnvFile).Path)
if ($Mode -ne 'SelfTest') {
    $options += (Resolve-Path -LiteralPath $Backup).Path, (Resolve-Path -LiteralPath $Baseline).Path
}
$ErrorActionPreference = 'Continue'
& $java @options
exit $LASTEXITCODE
