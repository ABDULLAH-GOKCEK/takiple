<#
.SYNOPSIS
Hugging Face Spaces (hf remote) uzerine Android ikili dosyalarini (.ttf, .png, .apk)
gondermeden yalnizca sunucu ve vitrin dosyalarini temiz bir yetim dal (hf-deploy)
uzerinden push eder.
#>
param(
    [string]$Message = "chore(hf): deploy EvlatGuvende server and landing page"
)

$ErrorActionPreference = "Continue"
$repoRoot = $PSScriptRoot
Push-Location $repoRoot

$originalBranch = (git rev-parse --abbrev-ref HEAD).Trim()
if ($originalBranch -eq "hf-deploy" -or -not $originalBranch) {
    $originalBranch = "master"
}

if (git status --porcelain) {
    Pop-Location
    Write-Error "Calisma dizininde commit edilmemis degisiklikler var. Once commit atin."
    exit 1
}

try {
    git branch -D hf-deploy 2>$null | Out-Null

    git checkout --orphan hf-deploy 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "hf-deploy dali olusturulamadi." }

    git rm -rf --cached . 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Index temizlenemedi." }

    git add README.md app.py packages.txt requirements.txt server/ 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Space dosyalari eklenemedi." }

    git commit -m $Message 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "hf-deploy commit basarisiz." }

    $pushOut = (git push hf hf-deploy:main --force 2>&1) -replace 'hf_[^@\s]+', 'hf_***'
    $pushExit = $LASTEXITCODE
    Write-Output $pushOut
    if ($pushExit -ne 0) { throw "Hugging Face push basarisiz (exit $pushExit)." }
} finally {
    git reset --hard 2>$null | Out-Null
    git checkout -f $originalBranch 2>$null | Out-Null
    git branch -D hf-deploy 2>$null | Out-Null
    Pop-Location
}

Write-Output "Hugging Face Spaces deploy tamamlandi (dal: $originalBranch)."
