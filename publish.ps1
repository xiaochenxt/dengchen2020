[CmdletBinding()]
param(
    [ValidateSet('Publish', 'Bundle', 'Stats', 'Install')]
    [string]$Action = 'Publish'
)

$ErrorActionPreference = 'Stop'

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$Pom = Join-Path $Root 'pom.xml'
$BundlePath = Join-Path $Root 'dc-dependencies\target\central-publishing\central-bundle.zip'

# Maven Central free-tier publishing limit baselines (90th percentile, monthly, per organization).
# Source: https://central.sonatype.org/publish/maven-central-publishing-limits/
# Current thresholds are defined in Central Portal Usage Center; these values are baselines.
$LimitFileCount = 1167
$LimitReleaseSizeBytes = 78 * 1MB
$LimitReleaseCount = 7

function Get-BundleStats {
    param([string]$Path)

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $files = @($zip.Entries | Where-Object { $_.FullName -notlike '*/' })
        $fileCount = $files.Count
        $sizeSum = ($files | Measure-Object -Property Length -Sum).Sum
        if ($null -eq $sizeSum) { $sizeSum = 0 }

        $signatureCount = @($files | Where-Object { $_.FullName -match '\.(asc|md5|sha1|sha256|sha512)$' }).Count
        $primaryCount = $fileCount - $signatureCount
        $artifactDirs = @($files | ForEach-Object {
            $parts = ($_.FullName -replace '\\', '/') -split '/'
            if ($parts.Length -ge 3) { ($parts[0..($parts.Length - 3)] -join '/') }
        } | Where-Object { $_ } | Sort-Object -Unique)
    }
    finally {
        $zip.Dispose()
    }

    return [pscustomobject]@{
        FileCount      = $fileCount
        PrimaryFiles   = $primaryCount
        SupportFiles   = $signatureCount
        Artifacts      = $artifactDirs.Count
        ReleaseSize    = [long]$sizeSum
        ReleaseCount   = 1
    }
}

function Get-UsageStatus {
    param([double]$Usage)
    if ($Usage -gt 1.0) { return 'OVER LIMIT' }
    if ($Usage -ge 0.9) { return 'CRITICAL' }
    if ($Usage -ge 0.75) { return 'APPROACHING' }
    return 'OK'
}

function Format-Row {
    param([string]$Metric, [string]$Value, [string]$Limit, [double]$Usage)
    $status = Get-UsageStatus $Usage
    return ('{0,-15} {1,-24} {2,-14} {3,7:P1}  {4}' -f $Metric, $Value, $Limit, $Usage, $status)
}

function Show-BundleStats {
    param([string]$Path)

    if (-not (Test-Path $Path)) {
        throw "Bundle not found: $Path"
    }

    $stats = Get-BundleStats -Path $Path
    $fileUsage = $stats.FileCount / $LimitFileCount
    $sizeUsage = $stats.ReleaseSize / $LimitReleaseSizeBytes
    $countUsage = $stats.ReleaseCount / $LimitReleaseCount

    $sizeDisplay = '{0:N2} MB ({1:N0} B)' -f ($stats.ReleaseSize / 1MB), $stats.ReleaseSize
    $limitSizeDisplay = '{0:N2} MB' -f ($LimitReleaseSizeBytes / 1MB)

    Write-Host ''
    Write-Host '=== Central Bundle Usage ==='
    Write-Host "Bundle: $Path"
    Write-Host ("Artifacts: {0} | Primary files: {1} | Signatures/checksums: {2}" -f $stats.Artifacts, $stats.PrimaryFiles, $stats.SupportFiles)
    Write-Host ''
    Write-Host 'Maven Central limits (free-tier baseline, monthly per organization)'
    Write-Host ('{0,-15} {1,-24} {2,-14} {3,7}  {4}' -f 'Metric', 'This deployment', 'Monthly limit', 'Usage', 'Status')
    Write-Host (Format-Row 'File Count' $stats.FileCount ('{0:N0}' -f $LimitFileCount) $fileUsage)
    Write-Host (Format-Row 'Release Size' $sizeDisplay $limitSizeDisplay $sizeUsage)
    Write-Host (Format-Row 'Release Count' $stats.ReleaseCount $LimitReleaseCount $countUsage)
    Write-Host ''
    $remainingReleases = [Math]::Max(0, $LimitReleaseCount - $stats.ReleaseCount)
    $remainingFiles = [Math]::Max(0, $LimitFileCount - $stats.FileCount)
    $remainingSize = [Math]::Max(0, [Math]::Floor(($LimitReleaseSizeBytes - $stats.ReleaseSize) / 1MB))
    Write-Host ("Headroom after this deployment: {0} files, {1} MB, {2} more releases of this size" -f $remainingFiles, $remainingSize, $remainingReleases)
    Write-Host 'Notes: one deployment counts as 1 Release Count regardless of module count;'
    Write-Host '       File Count includes every published file (jars, poms, sources, javadoc, .asc, checksums);'
    Write-Host '       Release Size is the sum of uncompressed file sizes; limits apply per calendar month.'
    Write-Host '       Usage Center is the source of truth: https://central.sonatype.com/publishing/usage'
    Write-Host ''
}

function Request-PublishConfirmation {
    Write-Host ''
    Write-Host '=== PUBLISH CONFIRMATION ==='
    Write-Host 'This will build and upload ALL modules to Maven Central and auto-publish them.'
    Write-Host 'The whole build is uploaded as ONE deployment (1 Release Count).'
    $answer = $null
    try {
        $answer = Read-Host 'Type YES to publish, anything else cancels'
    }
    catch {
        $answer = $null
    }
    if ($null -ne $answer -and $answer.Trim().ToUpperInvariant() -eq 'YES') {
        return
    }
    Write-Host 'Cancelled. Nothing was published.'
    exit 0
}

function Invoke-MavenBuild {
    param([string]$Goal, [bool]$LocalOnly)

    $mvn = Get-Command mvn.cmd -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -eq $mvn) {
        $mvn = Get-Command mvn -ErrorAction SilentlyContinue | Select-Object -First 1
    }
    if ($null -eq $mvn) {
        throw 'Maven not found. Install Maven 3.9.x and make sure mvn is on PATH.'
    }
    if ($mvn.Source -match 'mvnd\.exe$') {
        throw 'mvnd.exe is not supported for publishing: central-publishing-maven-plugin may bundle before all modules finish. Use Apache Maven (mvn.cmd).'
    }

    $mvnArgs = @('-f', $Pom, 'clean', $Goal, '-DskipTests')
    if ($LocalOnly) {
        $mvnArgs += '-DskipUpload=true'
    }

    Write-Host "Running: $($mvn.Source) $($mvnArgs -join ' ')"
    & $mvn.Source @mvnArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Maven build failed with exit code $LASTEXITCODE"
    }
}

if ($Action -eq 'Install') {
    Invoke-MavenBuild -Goal 'install' -LocalOnly $false
    Write-Host ''
    Write-Host 'All modules installed to the local Maven repository.'
}
else {
    if ($Action -ne 'Stats') {
        if ($Action -eq 'Publish') {
            Request-PublishConfirmation
        }
        Invoke-MavenBuild -Goal 'deploy' -LocalOnly ($Action -eq 'Bundle')
    }
    Show-BundleStats -Path $BundlePath
}
