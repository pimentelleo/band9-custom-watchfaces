<#
.SYNOPSIS
Registers the unpacked Band 9 PC Bridge MSIX package locally using Windows Developer Mode.
Enables official WinRT UserNotificationListener and StartupTask without needing a paid code-signing certificate.
#>
$ErrorActionPreference = "Stop"
$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
$manifest = Join-Path $dir "AppxManifest.xml"

if (-not (Test-Path $manifest)) {
    throw "AppxManifest.xml não encontrado em $dir"
}

# Check Windows Developer Mode
$devVal = (Get-ItemProperty "HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\AppModelUnlock" -ErrorAction SilentlyContinue).AllowDevelopmentWithoutDevLicense
if ($devVal -ne 1) {
    Write-Warning "O Modo de Desenvolvedor do Windows não está ativo."
    Write-Host "Abra Configurações → Sistema → Para desenvolvedores → ative 'Modo de desenvolvedor' e execute este script novamente." -ForegroundColor Yellow
    Start-Process "ms-settings:developers"
    exit 1
}

# Stop any running band9-pc-bridge instance before updating registration
Get-Process -Name "band9-pc-bridge*" -ErrorAction SilentlyContinue | ForEach-Object {
    try { Stop-Process -Id $_.Id -Force -ErrorAction SilentlyContinue } catch {}
}

# Remove previous registration if present
$existing = Get-AppxPackage -Name "LeonardoAraujoPimentel.Band9PCBridge" -ErrorAction SilentlyContinue
if ($existing) {
    Remove-AppxPackage -Package $existing.PackageFullName
}

# Register unpacked manifest in place (keep this folder in a permanent location!)
Add-AppxPackage -Register $manifest -DisableDevelopmentMode:$false

$pkg = Get-AppxPackage -Name "LeonardoAraujoPimentel.Band9PCBridge"
if (-not $pkg) {
    throw "Falha ao registrar pacote MSIX."
}

Write-Host "Band 9 PC Bridge registrado com sucesso ($($pkg.PackageFullName)) ✓" -ForegroundColor Green
Write-Host "Iniciando Band 9 PC Bridge via Package Identity..." -ForegroundColor Cyan
Start-Process "explorer.exe" "shell:AppsFolder\$($pkg.PackageFamilyName)!Band9PcBridge"
