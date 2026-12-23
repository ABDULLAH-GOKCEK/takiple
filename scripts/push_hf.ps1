<#
.SYNOPSIS
Hugging Face Spaces (hf remote) uzerine Android ikili dosyalarini (.ttf, .png, .apk)
karistirmadan yalnizca Space calisma dosyalarini temiz tek commit ile gonderir.
#>
param(
    [string]$Message = "chore(hf): sync EvlatGuvende server and landing page"
)

$ErrorActionPreference = "Continue"
$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repoRoot
$tmpIdx = Join-Path $env:TEMP ("hf_idx_" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds())
$env:GIT_INDEX_FILE = $tmpIdx
try {
    git add README.md app.py packages.txt requirements.txt server/server.js server/version.json server/package.json server/test_server.js server/Dockerfile server/render.yaml
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $tree = git write-tree
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $commit = git commit-tree $tree -m $Message
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $output = (git push hf "${commit}:refs/heads/main" --force 2>&1) -replace 'hf_[^@\s]+', 'hf_***'
    Write-Output $output
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    Write-Output "HF push completed: $commit"
} finally {
    Remove-Item Env:GIT_INDEX_FILE -ErrorAction SilentlyContinue
    Remove-Item $tmpIdx -ErrorAction SilentlyContinue
    Pop-Location
}
