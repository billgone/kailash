#Requires -Version 5.1
<#
.SYNOPSIS
    Install the kailash agent skill (Windows).

.DESCRIPTION
    Downloads the kailash-skill-<version>.zip asset from the kailash GitHub releases
    (or uses a local zip via -FromFile), keeps a canonical copy under
    ~\.kailash\skill\kailash (single source of truth), and wires it into your AI
    agents' skill directories:

    - codex / gemini / cursor / openclaw share ~\.agents\skills\kailash
      (or <repo>\.agents\skills\kailash for project scope) - the shared ".agents"
      convention directory; one target covers all four agents.
    - claude gets ~\.claude\skills\kailash; zcode gets ~\.zcode\skills\kailash.

    User scope (default) creates a directory junction per agent pointing at the
    canonical copy - junctions, unlike symlinks, need no administrator rights.
    When a junction cannot be created (non-NTFS / network-drive home), the script
    falls back to a plain copy. Project scope always copies (targets live inside
    the repo, meant to be committed and shared; links are meaningless there).

    Updating is a re-run: the script compares the release version against the
    manifest at ~\.kailash\install-manifest.json - same version means already up
    to date, a different version replaces the canonical copy while junctions stay
    in place (zero relink cost).

    Same CLI semantics as install.py (Linux/macOS). No Python required.

.EXAMPLE
    .\install.ps1                                          # latest release, all agents, user scope
.EXAMPLE
    .\install.ps1 -Agents claude,zcode                     # only Claude and ZCode
.EXAMPLE
    .\install.ps1 -Scope project -RepoRoot C:\src\myrepo   # project scope (copies into the repo)
.EXAMPLE
    .\install.ps1 -FromFile C:\temp\kailash-skill-1.2.3.zip  # install a local zip (offline / CI)
.EXAMPLE
    .\install.ps1 -Uninstall                               # remove junctions + canonical copy
#>
[CmdletBinding()]
param(
    [ValidateSet("user", "project")]
    [string]$Scope = "user",

    [string]$Agents = "all",

    [string]$Version = "latest",

    [string]$FromFile,

    [switch]$Copy,

    [switch]$Uninstall,

    [string]$RepoRoot
)

$ErrorActionPreference = "Stop"
# Suppress the progress bar: WinPS 5.1's Invoke-WebRequest is extremely slow when it renders progress.
$ProgressPreference = "SilentlyContinue"

# WinPS 5.1 negotiates TLS 1.0 by default; GitHub requires TLS 1.2+ (no-op on PowerShell 7+).
try {
    [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
} catch { }

$GitHubRepo = "billgone/kailash"
$SkillName = "kailash"
$CanonicalSkillDir = Join-Path (Join-Path $HOME ".kailash") "skill\$SkillName"
$ManifestPath = Join-Path (Join-Path $HOME ".kailash") "install-manifest.json"
$AllAgents = @("claude", "codex", "gemini", "openclaw", "cursor", "zcode")
$SharedDotdirAgents = @("codex", "gemini", "cursor", "openclaw")

# ── Small print helpers ──────────────────────────────────────────────────────

function Write-Info([string]$Message) {
    Write-Host "==> $Message"
}

function Write-Warn2([string]$Message) {
    Write-Host "[warn] $Message" -ForegroundColor Yellow
}

function Exit-Fail([string]$Message) {
    Write-Host "[error] $Message" -ForegroundColor Red
    exit 1
}

# ── Target path resolution ───────────────────────────────────────────────────

function Resolve-AgentList([string]$Spec) {
    $tokens = @($Spec -split "," | ForEach-Object { $_.Trim().ToLower() } | Where-Object { $_ -ne "" })
    if ($tokens.Count -eq 0) {
        Exit-Fail "-Agents is empty; valid values: $($AllAgents -join ',') or all"
    }
    if ($tokens -contains "all") {
        if ($tokens.Count -gt 1) {
            Exit-Fail '"all" must be the only value of -Agents'
        }
        return , $AllAgents
    }
    foreach ($token in $tokens) {
        if ($AllAgents -notcontains $token) {
            Exit-Fail "unknown agent '$token'; valid values: $($AllAgents -join ',') or all"
        }
    }
    $ordered = @()
    foreach ($token in $tokens) {
        if ($ordered -notcontains $token) { $ordered += $token }
    }
    return , $ordered
}

function Get-DotDir([string]$Agent) {
    if ($SharedDotdirAgents -contains $Agent) { return ".agents" }
    return ".$Agent"
}

function Resolve-Targets([string[]]$AgentList, [string]$ScopeName, [string]$Root) {
    if ($ScopeName -eq "project" -and [string]::IsNullOrEmpty($Root)) {
        Exit-Fail "project scope requires -RepoRoot (or run inside a git repository)"
    }
    $prefix = if ($ScopeName -eq "project") { $Root } else { $HOME }
    $grouped = [ordered]@{}
    foreach ($agent in $AgentList) {
        $path = Join-Path (Join-Path (Join-Path $prefix (Get-DotDir $agent)) "skills") $SkillName
        if (-not $grouped.Contains($path)) { $grouped[$path] = @() }
        $grouped[$path] = @($grouped[$path]) + $agent
    }
    return $grouped
}

function Get-GitRepoRoot {
    try {
        $root = & git rev-parse --show-toplevel 2>$null
        if ($LASTEXITCODE -eq 0 -and $root) {
            return [System.IO.Path]::GetFullPath((Join-Path (Get-Location) ([string]$root)))
        }
    } catch { }
    return $null
}

function Resolve-RepoRoot {
    if ($RepoRoot) {
        if (-not (Test-Path -LiteralPath $RepoRoot -PathType Container)) {
            Exit-Fail "-RepoRoot is not a directory: $RepoRoot"
        }
        return [System.IO.Path]::GetFullPath($RepoRoot)
    }
    return Get-GitRepoRoot
}

# ── Link / path helpers ──────────────────────────────────────────────────────

function Test-LinkTo([string]$Path, [string]$ExpectedTarget) {
    # True when Path is a junction/symlink pointing at ExpectedTarget.
    $item = $null
    try { $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop } catch { }
    if (-not $item) { return $false }
    if ($item.LinkType -ne "Junction" -and $item.LinkType -ne "SymbolicLink") { return $false }
    $linkTarget = [string]$item.Target
    if ([string]::IsNullOrEmpty($linkTarget)) { return $false }
    if ($linkTarget.StartsWith("\??\")) {
        $linkTarget = $linkTarget.Substring(4)  # strip the \??\ device-path prefix some versions return
    }
    try {
        $a = [System.IO.Path]::GetFullPath($linkTarget).TrimEnd("\")
        $b = [System.IO.Path]::GetFullPath($ExpectedTarget).TrimEnd("\")
        return ($a -ieq $b)
    } catch {
        return $false
    }
}

function Remove-SkillPath([string]$Path) {
    # Remove a link or directory owned by this script. Junctions/symlinks are removed via
    # "cmd /c rmdir" (removes only the reparse point) - Remove-Item -Recurse on a junction
    # can follow into the target and delete its content on older Windows PowerShell.
    $item = $null
    try { $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop } catch { }
    if (-not $item) { return }
    if ($item.LinkType -eq "Junction" -or $item.LinkType -eq "SymbolicLink") {
        cmd /c rmdir "$($item.FullName)" | Out-Null
    } elseif ($item.PSIsContainer) {
        Remove-Item -LiteralPath $Path -Recurse -Force
    } else {
        Remove-Item -LiteralPath $Path -Force
    }
}

# ── Zip validation + extraction ──────────────────────────────────────────────

function Test-SkillZipLayout([string]$ZipPath) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($ZipPath)
    try {
        $names = @($zip.Entries | ForEach-Object { $_.FullName -replace "\\", "/" })
        foreach ($name in $names) {
            $parts = $name -split "/"
            if ($name.StartsWith("/") -or ($name -match "^[A-Za-z]:") -or ($parts -contains "..")) {
                Exit-Fail "unsafe entry '$name' in zip; refusing to extract"
            }
        }
        if ($names -notcontains "$SkillName/SKILL.md") {
            Exit-Fail "$([System.IO.Path]::GetFileName($ZipPath)) does not contain $SkillName/SKILL.md at the zip root; not a kailash skill asset"
        }
    } finally {
        $zip.Dispose()
    }
}

function Get-VersionFromZipName([string]$ZipPath) {
    $name = [System.IO.Path]::GetFileName($ZipPath)
    if ($name -match "^kailash-skill-(.+)\.zip$") { return $Matches[1] }
    Exit-Fail "cannot derive the version from '$name'; expected kailash-skill-<version>.zip (keep the name produced by package.py)"
}

# ── GitHub download ──────────────────────────────────────────────────────────

function Get-ReleaseJson([string]$Tag) {
    $base = "https://api.github.com/repos/$GitHubRepo"
    $url = if ($Tag -eq "latest") { "$base/releases/latest" } else { "$base/releases/tags/$Tag" }
    Write-Info "fetching release info from https://github.com/$GitHubRepo (tag: $Tag)"
    try {
        return Invoke-RestMethod -Uri $url -Headers @{
            "User-Agent" = "kailash-skill-installer"
            "Accept" = "application/vnd.github+json"
        } -ErrorAction Stop
    } catch {
        Exit-Fail ("cannot reach the GitHub API: " + $_.Exception.Message +
            ". Check your network; if you are behind a proxy, configure the system proxy or `$env:HTTPS_PROXY, or use -FromFile")
    }
}

function Get-SkillAssetUrl($Release) {
    foreach ($asset in @($Release.assets)) {
        if ($asset.name -match "^kailash-skill-(.+)\.zip$") {
            return @{ Version = $Matches[1]; Url = [string]$asset.browser_download_url }
        }
    }
    Exit-Fail "release '$($Release.tag_name)' of $GitHubRepo has no kailash-skill-<version>.zip asset; use -FromFile to install a local zip instead"
}

function Save-Download([string]$Url, [string]$Dest) {
    Write-Info "downloading $Url"
    try {
        Invoke-WebRequest -Uri $Url -OutFile $Dest -UseBasicParsing -ErrorAction Stop
    } catch {
        Exit-Fail ("download failed: " + $_.Exception.Message +
            ". Check your network; if you are behind a proxy, configure the system proxy or `$env:HTTPS_PROXY, or use -FromFile")
    }
    Write-Info ("downloaded {0} bytes -> {1}" -f (Get-Item -LiteralPath $Dest).Length, $Dest)
}

# ── Extraction ───────────────────────────────────────────────────────────────

function Expand-Canonical([string]$ZipPath) {
    # Replace the canonical copy with the zip contents via a staging-directory swap
    # (extracts kailash\ under ~\.kailash\skill\). The zip is extracted into a staging
    # directory on the same volume as the canonical copy; only after a complete
    # extraction is the live directory swapped in via a same-volume rename. Readers
    # following junctions never see a half-written skill directory -- content is always
    # the complete old or the complete new tree (the two adjacent renames leave a
    # microsecond gap in which a reader can get one transient not-found error; there is
    # no single-syscall directory swap on Windows to avoid it). On failure the staging
    # tree is removed and the previous copy stays in place (or is restored).
    $skillRoot = Split-Path -Parent $CanonicalSkillDir
    if (-not (Test-Path -LiteralPath $skillRoot)) {
        New-Item -ItemType Directory -Path $skillRoot -Force | Out-Null
    }
    $staging = Join-Path $skillRoot (".kailash-staging-" + [guid]::NewGuid().ToString("N"))
    $backup = "$staging-old"
    $keepBackup = $false
    New-Item -ItemType Directory -Path $staging -Force | Out-Null
    try {
        Expand-Archive -LiteralPath $ZipPath -DestinationPath $staging -Force
        $extracted = Join-Path $staging $SkillName
        if (-not (Test-Path -LiteralPath $extracted -PathType Container)) {
            Exit-Fail "$([System.IO.Path]::GetFileName($ZipPath)) has no '$SkillName' directory after extraction"
        }
        # Rename the live copy aside instead of deleting it: the canonical path is then
        # absent only for the duration of one rename, and the previous copy can be
        # restored if the swap below fails.
        $movedAside = $false
        if (Test-Path -LiteralPath $CanonicalSkillDir) {
            Move-Item -LiteralPath $CanonicalSkillDir -Destination $backup
            $movedAside = $true
        }
        try {
            Move-Item -LiteralPath $extracted -Destination $CanonicalSkillDir
        } catch {
            if ($movedAside) {
                try {
                    Move-Item -LiteralPath $backup -Destination $CanonicalSkillDir -ErrorAction Stop
                } catch {
                    $keepBackup = $true
                    Write-Warn2 "canonical swap failed and the previous copy could not be restored; it is left at $backup"
                }
            }
            throw
        }
    } finally {
        if (Test-Path -LiteralPath $staging) { Remove-Item -LiteralPath $staging -Recurse -Force }
        if ((Test-Path -LiteralPath $backup) -and -not $keepBackup) { Remove-SkillPath $backup }
    }
    Write-Info "canonical copy installed: $CanonicalSkillDir"
}

function Expand-ToTemp([string]$ZipPath) {
    # Extract the skill into a fresh temp dir (project-scope copies); caller cleans the parent.
    $tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("kailash-skill-" + [guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Path $tmp -Force | Out-Null
    Expand-Archive -LiteralPath $ZipPath -DestinationPath $tmp -Force
    return (Join-Path $tmp $SkillName)
}

# ── Manifest ─────────────────────────────────────────────────────────────────

function Load-Manifest {
    if (-not (Test-Path -LiteralPath $ManifestPath)) { return $null }
    try {
        $raw = Get-Content -LiteralPath $ManifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    } catch {
        Write-Warn2 "manifest $ManifestPath is unreadable ($($_.Exception.Message)); treating it as absent"
        return $null
    }
    if (-not $raw.installedVersion) {
        Write-Warn2 "manifest $ManifestPath has no installedVersion; treating it as absent"
        return $null
    }
    return $raw
}

function Find-RecordedTarget($Manifest, [string]$Path) {
    if (-not $Manifest) { return $null }
    foreach ($t in @($Manifest.targets)) {
        if ([string]$t.path -eq $Path) { return $t }
    }
    return $null
}

function Save-ManifestJson([ordered]$ManifestObj) {
    $dir = Split-Path -Parent $ManifestPath
    if (-not (Test-Path -LiteralPath $dir)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
    # WriteAllText + UTF8Encoding($false) = UTF-8 WITHOUT BOM (PS 5.1's Out-File -Encoding utf8
    # writes a BOM that breaks json.loads in install.py).
    [System.IO.File]::WriteAllText($ManifestPath, ($ManifestObj | ConvertTo-Json -Depth 8), (New-Object System.Text.UTF8Encoding($false)))
}

function Save-UpdatedManifest($Manifest, [string]$SkillVersion, $GroupedTargets, $KindByPath, [string]$Source) {
    # Merge the install result into the manifest and persist it.
    $entries = @{}
    if ($Manifest) {
        foreach ($t in @($Manifest.targets)) {
            $entries[[string]$t.path] = @{ scope = [string]$t.scope; kind = [string]$t.kind; agents = @([string[]]$t.agents) }
        }
    }
    $currentScope = if ($Scope -eq "project") { "project" } else { "user" }
    foreach ($path in $GroupedTargets.Keys) {
        $kind = [string]$KindByPath[$path]
        if ($entries.ContainsKey($path)) {
            $entries[$path].kind = $kind
            $entries[$path].scope = $currentScope
            foreach ($agent in @($GroupedTargets[$path])) {
                if ($entries[$path].agents -notcontains $agent) {
                    $entries[$path].agents = @($entries[$path].agents) + $agent
                }
            }
        } else {
            $entries[$path] = @{ scope = $currentScope; kind = $kind; agents = @($GroupedTargets[$path]) }
        }
    }
    $canonicalPath = $null
    $targetsList = @()
    foreach ($path in ($entries.Keys | Sort-Object)) {
        $e = $entries[$path]
        if ($e.kind -eq "link" -and -not $canonicalPath) { $canonicalPath = $CanonicalSkillDir }
        $targetsList += [ordered]@{ path = $path; scope = $e.scope; kind = $e.kind; agents = @($e.agents) }
    }
    Save-ManifestJson ([ordered]@{
        schema = 1
        installedVersion = $SkillVersion
        installedAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
        source = $Source
        canonicalPath = $canonicalPath
        targets = $targetsList
    })
}

function Save-PrunedManifest($Manifest, $GroupedTargets) {
    # Remove the uninstall-selected agents from manifest entries; drop entries left without
    # agents. Returns the persisted manifest object, or $null when the manifest was removed.
    $entries = @()
    foreach ($t in @($Manifest.targets)) {
        $path = [string]$t.path
        $agents = @([string[]]$t.agents)
        if (@($GroupedTargets.Keys) -icontains $path) {
            $agents = @($agents | Where-Object { @($GroupedTargets[$path]) -notcontains $_ })
            if ($agents.Count -eq 0) { continue }
        }
        $entries += [ordered]@{ path = $path; scope = [string]$t.scope; kind = [string]$t.kind; agents = $agents }
    }
    if ($entries.Count -eq 0) {
        Remove-Item -LiteralPath $ManifestPath -Force -ErrorAction SilentlyContinue
        Write-Host "    manifest removed: $ManifestPath"
        return $null
    }
    $canonicalPath = $null
    foreach ($e in $entries) {
        if ($e.kind -eq "link") { $canonicalPath = [string]$Manifest.canonicalPath; break }
    }
    $manifestObj = [ordered]@{
        schema = 1
        installedVersion = [string]$Manifest.installedVersion
        installedAt = [string]$Manifest.installedAt
        source = [string]$Manifest.source
        canonicalPath = $canonicalPath
        targets = $entries
    }
    Save-ManifestJson $manifestObj
    return $manifestObj
}

# ── Target state helpers ─────────────────────────────────────────────────────

function Test-SameSkillContent([string]$DirA, [string]$DirB) {
    $fileA = Join-Path $DirA "SKILL.md"
    $fileB = Join-Path $DirB "SKILL.md"
    if ((-not (Test-Path -LiteralPath $fileA)) -or (-not (Test-Path -LiteralPath $fileB))) { return $false }
    return (Get-FileHash -LiteralPath $fileA -Algorithm SHA256).Hash -eq (Get-FileHash -LiteralPath $fileB -Algorithm SHA256).Hash
}

function Get-Classification([string]$Path, $Manifest, [string]$SourceSkillDir) {
    # "ours" = recorded in the manifest, or a link to the canonical copy, or a copy whose
    # SKILL.md matches the source. "foreign" = user-owned content; never touched.
    $exists = $false
    try { $exists = $null -ne (Get-Item -LiteralPath $Path -Force -ErrorAction Stop) } catch { }
    if (-not $exists) { return "absent" }
    if (Find-RecordedTarget $Manifest $Path) { return "ours" }
    $canonical = $CanonicalSkillDir
    if ($Manifest -and $Manifest.canonicalPath) { $canonical = [string]$Manifest.canonicalPath }
    if (Test-LinkTo $Path $canonical) { return "ours" }
    if ($SourceSkillDir -and (Test-SameSkillContent $Path $SourceSkillDir)) { return "ours" }
    return "foreign"
}

function Ensure-Target([string]$Path, [string]$DesiredKind, [string]$SourceSkillDir, $Manifest) {
    # Make Path match the desired kind ("link"|"copy"); returns Result ("created"|"kept"|"skipped")
    # and the actually-created Kind ("copy" when the junction fell back). An existing junction
    # that already points at the canonical copy is kept untouched - updates replace the copy
    # underneath the link (zero relink cost).
    $state = Get-Classification $Path $Manifest $SourceSkillDir
    if ($state -eq "foreign") {
        Write-Warn2 "skip $Path`: it already exists and was not installed by this script (remove it manually, or run -Uninstall, if you want it replaced)"
        return @{ Result = "skipped"; Kind = $DesiredKind }
    }
    if ($state -eq "ours") {
        if ($DesiredKind -eq "link" -and (Test-LinkTo $Path $CanonicalSkillDir)) {
            return @{ Result = "kept"; Kind = $DesiredKind }
        }
        Remove-SkillPath $Path
    }
    $parent = Split-Path -Parent $Path
    if (-not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    $actualKind = $DesiredKind
    if ($DesiredKind -eq "link") {
        try {
            New-Item -ItemType Junction -Path $Path -Target $CanonicalSkillDir -ErrorAction Stop | Out-Null
        } catch {
            Write-Warn2 "junction creation for $Path failed ($($_.Exception.Message)); falling back to a plain copy"
            Copy-Item -Path $SourceSkillDir -Destination $Path -Recurse -Force
            $actualKind = "copy"
        }
    } else {
        Copy-Item -Path $SourceSkillDir -Destination $Path -Recurse -Force
    }
    return @{ Result = "created"; Kind = $actualKind }
}

function Test-UpToDate([string]$SkillVersion, $GroupedTargets, [string]$DesiredKind, $Manifest) {
    # True when the manifest records this version and every target is already in place.
    if (-not $Manifest) { return $false }
    if ([string]$Manifest.installedVersion -ne $SkillVersion) { return $false }
    if ($DesiredKind -eq "link" -and -not (Test-Path -LiteralPath $CanonicalSkillDir)) { return $false }
    foreach ($path in $GroupedTargets.Keys) {
        $item = $null
        try { $item = Get-Item -LiteralPath $path -Force -ErrorAction Stop } catch { }
        if (-not $item) { return $false }
        if ($DesiredKind -eq "link") {
            if (-not (Test-LinkTo $path $CanonicalSkillDir)) { return $false }
        } else {
            if (-not (Test-Path -LiteralPath (Join-Path $path "SKILL.md"))) { return $false }
        }
    }
    return $true
}

# ── Install / uninstall ──────────────────────────────────────────────────────

function Invoke-Install {
    $agentList = Resolve-AgentList $Agents
    $repoRoot = Resolve-RepoRoot
    $grouped = Resolve-Targets $agentList $Scope $repoRoot
    $desiredKind = if ($Scope -eq "project" -or $Copy) { "copy" } else { "link" }

    $manifest = Load-Manifest

    # Resolve the version and where the zip comes from (local file or GitHub release).
    $zipPath = $null
    $downloadUrl = $null
    $tempDownload = $false
    if ($FromFile) {
        if (-not (Test-Path -LiteralPath $FromFile -PathType Leaf)) {
            Exit-Fail "-FromFile zip not found: $FromFile"
        }
        $zipPath = [System.IO.Path]::GetFullPath($FromFile)
        $skillVersion = Get-VersionFromZipName $zipPath
    } else {
        $release = Get-ReleaseJson $Version
        $asset = Get-SkillAssetUrl $release
        $skillVersion = [string]$asset.Version
        $downloadUrl = [string]$asset.Url
    }

    if (Test-UpToDate $skillVersion $grouped $desiredKind $manifest) {
        Write-Info "kailash skill is already up to date (version $skillVersion); nothing to do"
        return
    }

    if ($downloadUrl) {
        # GUID-named temp file (not a predictable fixed name) in the shared temp directory.
        $zipPath = Join-Path ([System.IO.Path]::GetTempPath()) ("kailash-skill-" + [guid]::NewGuid().ToString("N") + ".zip")
        $tempDownload = $true
        Save-Download $downloadUrl $zipPath
    }
    Test-SkillZipLayout $zipPath

    # Refresh/repair the canonical copy whenever the recorded version differs or the copy
    # is missing -- regardless of this run's target kind. Gating the refresh on the link
    # kind would let a -Copy run after a link install of an older version copy the stale
    # canonical content while recording the new version, after which every re-run would
    # wrongly report "already up to date".
    $needRefresh = $true
    if ($manifest -and ([string]$manifest.installedVersion -eq $skillVersion) -and (Test-Path -LiteralPath $CanonicalSkillDir)) {
        $needRefresh = $false
    }
    if ($needRefresh) { Expand-Canonical $zipPath }

    # Source directory for copies: the canonical dir (user scope, refreshed above when it
    # was stale) or a temp extraction (project scope).
    $tempSource = $null
    if ($desiredKind -eq "copy" -and $Scope -eq "project") {
        $sourceSkillDir = Expand-ToTemp $zipPath
        $tempSource = Split-Path -Parent $sourceSkillDir
    } else {
        $sourceSkillDir = $CanonicalSkillDir
    }

    $created = 0
    $kept = 0
    $kindByPath = @{}
    foreach ($path in $grouped.Keys) {
        $result = Ensure-Target $path $desiredKind $sourceSkillDir $manifest
        $kindByPath[$path] = $result.Kind
        if ($result.Result -eq "created") {
            $created++
            $agentNames = (@($grouped[$path]) -join ", ")
            Write-Host ("    installed ({0}): {1} ({2})" -f $result.Kind, $path, $agentNames)
        } elseif ($result.Result -eq "kept") {
            $kept++
        }
    }

    if ($tempSource) { Remove-Item -LiteralPath $tempSource -Recurse -Force -ErrorAction SilentlyContinue }
    if ($tempDownload) { Remove-Item -LiteralPath $zipPath -Force -ErrorAction SilentlyContinue }

    if ($created -eq 0 -and $kept -eq 0) {
        Write-Warn2 "no targets were installed (every existing target is foreign; see warnings above)"
        exit 1
    }

    $sourceLabel = if ($FromFile) { "local file $FromFile" } else { "github $GitHubRepo release $Version" }
    Save-UpdatedManifest $manifest $skillVersion $grouped $kindByPath $sourceLabel
    Write-Info "kailash skill $skillVersion installed ($Scope scope, $desiredKind)"
}

function Invoke-Uninstall {
    $agentList = Resolve-AgentList $Agents
    $repoRoot = Resolve-RepoRoot
    $grouped = Resolve-Targets $agentList $Scope $repoRoot
    $manifest = Load-Manifest
    $hadManifest = $null -ne $manifest

    $removedAny = $false
    foreach ($path in $grouped.Keys) {
        $state = Get-Classification $path $manifest $null
        if ($state -eq "absent") {
            Write-Host "    already absent: $path"
            continue
        }
        if ($state -eq "foreign") {
            Write-Warn2 "skip $path`: not installed by this script; leaving it untouched"
            continue
        }
        Remove-SkillPath $path
        $removedAny = $true
        $agentNames = (@($grouped[$path]) -join ", ")
        Write-Host "    removed: $path ($agentNames)"
    }

    $manifestAfter = $manifest
    if ($manifest) {
        $manifestAfter = Save-PrunedManifest $manifest $grouped
    }

    if ($Scope -eq "user" -and ($hadManifest -or $removedAny)) {
        # Remove the canonical copy when no link target remains. Without a manifest record
        # and without having removed a target this run, a canonical directory on disk was
        # not installed by this tool -- never delete it.
        $remainingLinks = $false
        if ($manifestAfter) {
            foreach ($t in @($manifestAfter.targets)) {
                if ($t.kind -eq "link") { $remainingLinks = $true; break }
            }
        }
        $canonical = $CanonicalSkillDir
        if ($manifest -and $manifest.canonicalPath) { $canonical = [string]$manifest.canonicalPath }
        if (-not $remainingLinks -and (Test-Path -LiteralPath (Join-Path $canonical "SKILL.md"))) {
            Remove-SkillPath $canonical
            $removedAny = $true
            Write-Host "    removed canonical copy: $canonical"
        }
    }

    if (-not $removedAny) {
        if ($hadManifest) {
            Write-Info "nothing to uninstall (targets were already absent or foreign)"
        } else {
            Write-Warn2 "nothing installed by this tool (no manifest record and nothing was removed)"
        }
    } else {
        Write-Info "kailash skill uninstalled"
    }
}

# ── Main ─────────────────────────────────────────────────────────────────────

if ($Uninstall) {
    Invoke-Uninstall
} else {
    Invoke-Install
}
