<#
.SYNOPSIS
  Builds the app with sample data, opens every section and saves a picture of each.
.DESCRIPTION
  Fails when the app does not start, hangs, or logs an error on the way.
#>
param(
    [string]$OutputDir = "$PSScriptRoot/../artifacts/ui-tour",
    [string]$Language = "es",
    [int]$TimeoutSeconds = 300
)

$ErrorActionPreference = "Stop"
$project = "$PSScriptRoot/../Pepinillo.WinUI/Pepinillo.WinUI.csproj"
$build = "$PSScriptRoot/../artifacts/ui-tour-app"
New-Item -ItemType Directory -Force $OutputDir | Out-Null
# An old result would hide an app that no longer starts.
Remove-Item "$OutputDir/result.txt" -ErrorAction SilentlyContinue
$OutputDir = (Resolve-Path $OutputDir).Path

dotnet publish $project -c Release -r win-x64 --self-contained -o $build `
    -p:UiTour=true -p:WindowsAppSDKSelfContained=true -p:Platform=x64 -v:m
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Remove-Item -Recurse -Force "$env:TEMP/PepinilloTour" -ErrorAction SilentlyContinue
$env:PEPINILLO_TOUR_OUTPUT = $OutputDir
$env:PEPINILLO_TOUR_LANGUAGE = $Language
$app = Start-Process "$build/Pepinillo.WinUI.exe" -WorkingDirectory $build -PassThru
if (-not $app.WaitForExit($TimeoutSeconds * 1000)) {
    $app.Kill()
    Write-Host "The tour did not finish in $TimeoutSeconds s."
}

Get-ChildItem $OutputDir | ForEach-Object { $_.Name }
Get-Content "$env:TEMP/PepinilloTour/errors.log" -ErrorAction SilentlyContinue
$result = Get-Content "$OutputDir/result.txt" -ErrorAction SilentlyContinue
if ($result -ne "ok") {
    Get-WinEvent -LogName Application -MaxEvents 8 -ErrorAction SilentlyContinue |
        Where-Object LevelDisplayName -eq "Error" | ForEach-Object { $_.Message }
    exit 1
}
