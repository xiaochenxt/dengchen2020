param(
    [string]$Target
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

# Artifacts removed completely from the GraalVM reachability metadata repository zip.
# Add more groupId/artifactId prefixes here if needed.
$RemovePrefixes = @(
    'org.springframework.data/spring-data-redis/',
    'org.springframework.data/spring-data-commons/'
)

# spring-data-jpa 2.7.18 metadata is stale except HibernateProxy reflection,
# which Spring Data JPA HibernateProxyDetector loads via ClassUtils.forName.
$JpaMetadataPattern = '^org\.springframework\.data/spring-data-jpa/[^/]+/reachability-metadata\.json$'
$JpaMetadataContent = @'
{
  "reflection": [
    {
      "condition": {
        "typeReached": "org.springframework.data.jpa.util.HibernateProxyDetector"
      },
      "type": "org.hibernate.proxy.HibernateProxy"
    }
  ]
}
'@

function Get-LocalRepository {
    if (-not [string]::IsNullOrWhiteSpace($env:MAVEN_LOCAL_REPO)) {
        return $env:MAVEN_LOCAL_REPO
    }
    $mvn = Get-Command mvn.cmd -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -eq $mvn) {
        $mvn = Get-Command mvn -ErrorAction SilentlyContinue | Select-Object -First 1
    }
    if ($null -ne $mvn) {
        try {
            $output = @(& $mvn.Source -B -q '-Dstyle.color=never' help:evaluate '-Dexpression=settings.localRepository' '-DforceStdout' 2>$null)
            foreach ($line in $output) {
                $candidate = "$line".Trim()
                if (-not [string]::IsNullOrWhiteSpace($candidate) -and (Test-Path -LiteralPath $candidate)) {
                    return $candidate
                }
            }
        }
        catch {
        }
    }
    $settings = Join-Path $env:USERPROFILE '.m2\settings.xml'
    if (Test-Path -LiteralPath $settings) {
        try {
            [xml]$xml = Get-Content -LiteralPath $settings -Raw
            $node = $xml.SelectSingleNode("/*[local-name()='settings']/*[local-name()='localRepository']")
            if ($null -ne $node -and -not [string]::IsNullOrWhiteSpace($node.InnerText)) {
                return [Environment]::ExpandEnvironmentVariables($node.InnerText.Trim())
            }
        }
        catch {
        }
    }
    return (Join-Path $env:USERPROFILE '.m2\repository')
}

function Resolve-RepositoryZips {
    param([string]$LocalRepository, [string]$Selector)
    $base = Join-Path $LocalRepository 'org\graalvm\buildtools\graalvm-reachability-metadata'
    if (-not (Test-Path -LiteralPath $base)) {
        throw "Reachability metadata directory not found: $base"
    }
    if ([string]::IsNullOrWhiteSpace($Selector)) {
        $zips = @(Get-ChildItem -LiteralPath $base -Directory | ForEach-Object {
            Get-ChildItem -LiteralPath $_.FullName -Filter 'graalvm-reachability-metadata-*-repository.zip' -File -ErrorAction SilentlyContinue
        } | Sort-Object FullName)
        if ($zips.Count -eq 0) {
            throw "No repository zip found under: $base"
        }
        return $zips
    }
    if (Test-Path -LiteralPath $Selector) {
        return @(Get-Item -LiteralPath $Selector)
    }
    $direct = Join-Path $base (Join-Path $Selector "graalvm-reachability-metadata-$Selector-repository.zip")
    if (Test-Path -LiteralPath $direct) {
        return @(Get-Item -LiteralPath $direct)
    }
    throw "Repository zip not found for '$Selector'. Expected: $direct"
}

function Test-RemovableEntry {
    param([string]$Name)
    foreach ($prefix in $RemovePrefixes) {
        if ($Name.StartsWith($prefix, [System.StringComparison]::Ordinal) -or $Name -eq $prefix.TrimEnd('/')) {
            return $true
        }
    }
    return $false
}

function Get-PatchState {
    param([string]$ZipPath)
    $removed = 0
    $rewritten = 0
    $expected = $JpaMetadataContent.Trim()
    $archive = [System.IO.Compression.ZipFile]::OpenRead($ZipPath)
    try {
        foreach ($entry in $archive.Entries) {
            if (Test-RemovableEntry $entry.FullName) {
                $removed++
                continue
            }
            if ($entry.FullName -match $JpaMetadataPattern) {
                $reader = New-Object System.IO.StreamReader($entry.Open())
                try { $content = $reader.ReadToEnd() } finally { $reader.Close() }
                if ($content.Trim() -ne $expected) {
                    $rewritten++
                }
            }
        }
    }
    finally {
        $archive.Dispose()
    }
    return @{ Removed = $removed; Rewritten = $rewritten }
}

function Update-Sha1File {
    param([string]$ZipPath)
    $sha1Path = "$ZipPath.sha1"
    if (-not (Test-Path -LiteralPath $sha1Path)) {
        return
    }
    $sha1 = [System.Security.Cryptography.SHA1]::Create()
    $stream = [System.IO.File]::OpenRead($ZipPath)
    try {
        $hash = $sha1.ComputeHash($stream)
    }
    finally {
        $stream.Dispose()
        $sha1.Dispose()
    }
    $hex = ([System.BitConverter]::ToString($hash) -replace '-', '').ToLowerInvariant()
    [System.IO.File]::WriteAllText($sha1Path, $hex, (New-Object System.Text.UTF8Encoding($false)))
}

function Patch-RepositoryZip {
    param([System.IO.FileInfo]$ZipFile)
    Write-Host "== $($ZipFile.FullName)"
    $state = Get-PatchState -ZipPath $ZipFile.FullName
    if ($state.Removed -eq 0 -and $state.Rewritten -eq 0) {
        Write-Host '   already patched, no change'
        return
    }
    $backup = "$($ZipFile.FullName).bak"
    if (-not (Test-Path -LiteralPath $backup)) {
        Copy-Item -LiteralPath $ZipFile.FullName -Destination $backup
        Write-Host "   backup -> $backup"
    }
    $removed = 0
    $rewritten = 0
    $expected = $JpaMetadataContent.Trim()
    $newBytes = (New-Object System.Text.UTF8Encoding($false)).GetBytes($JpaMetadataContent)
    $temp = "$($ZipFile.FullName).tmp"
    if (Test-Path -LiteralPath $temp) {
        Remove-Item -LiteralPath $temp -Force
    }
    $source = [System.IO.Compression.ZipFile]::OpenRead($ZipFile.FullName)
    try {
        $dest = [System.IO.Compression.ZipFile]::Open($temp, [System.IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($entry in $source.Entries) {
                $name = $entry.FullName
                if (Test-RemovableEntry $name) {
                    $removed++
                    continue
                }
                if ($name.EndsWith('/')) {
                    [void]$dest.CreateEntry($name)
                    continue
                }
                if ($name -match $JpaMetadataPattern) {
                    $reader = New-Object System.IO.StreamReader($entry.Open())
                    try { $content = $reader.ReadToEnd() } finally { $reader.Close() }
                    if ($content.Trim() -ne $expected) {
                        $rewritten++
                    }
                    $newEntry = $dest.CreateEntry($name, [System.IO.Compression.CompressionLevel]::Optimal)
                    $stream = $newEntry.Open()
                    try {
                        $stream.Write($newBytes, 0, $newBytes.Length)
                    }
                    finally {
                        $stream.Close()
                    }
                    continue
                }
                $newEntry = $dest.CreateEntry($name, [System.IO.Compression.CompressionLevel]::Optimal)
                $inStream = $entry.Open()
                $outStream = $newEntry.Open()
                try {
                    $inStream.CopyTo($outStream)
                }
                finally {
                    $outStream.Close()
                    $inStream.Close()
                }
            }
        }
        finally {
            $dest.Dispose()
        }
    }
    finally {
        $source.Dispose()
    }
    Remove-Item -LiteralPath $ZipFile.FullName -Force
    Move-Item -LiteralPath $temp -Destination $ZipFile.FullName
    Update-Sha1File -ZipPath $ZipFile.FullName
    Write-Host "   removed $removed entries, rewrote $rewritten spring-data-jpa metadata file(s), updated .sha1"
}

$localRepo = Get-LocalRepository
Write-Host "Local Maven repository: $localRepo"
Write-Host ("Remove artifacts: " + (($RemovePrefixes | ForEach-Object { $_.TrimEnd('/') }) -join ', '))
Write-Host 'Keep in spring-data-jpa metadata: org.hibernate.proxy.HibernateProxy (condition: HibernateProxyDetector)'
$zips = @(Resolve-RepositoryZips -LocalRepository $localRepo -Selector $Target)
foreach ($zip in $zips) {
    Patch-RepositoryZip -ZipFile $zip
}
Write-Host ''
Write-Host 'Finished. Existing projects must run "mvn clean" (or delete target) before the next native build,'
Write-Host 'otherwise target\graalvm-reachability-metadata and target\classes caches still use the old repository data.'
