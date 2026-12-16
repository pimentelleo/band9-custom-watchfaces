param(
    [string]$Version = "",
    [string]$OutDir = ""
)

$ErrorActionPreference = "Stop"
$msixDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$pcBridgeDir = Split-Path -Parent $msixDir
$repoRoot = Split-Path -Parent $pcBridgeDir

if (-not $Version) {
    $cfgText = Get-Content (Join-Path $pcBridgeDir "config.go") -Raw
    if ($cfgText -match 'AppVersion\s*=\s*"([^"]+)"') {
        $Version = $Matches[1]
    } else {
        throw "Could not parse AppVersion from pc-bridge/config.go"
    }
}
$Version = $Version.TrimStart('v', 'V')
$parts = $Version.Split('.')
while ($parts.Count -lt 3) { $parts += "0" }
$msixVersion = "$($parts[0]).$($parts[1]).$($parts[2]).0"

if (-not $OutDir) {
    $OutDir = Join-Path $pcBridgeDir "dist"
}
$stageDir = Join-Path $OutDir "msix-stage"
$assetsDir = Join-Path $stageDir "Assets"

if (Test-Path $stageDir) { Remove-Item -Recurse -Force $stageDir }
New-Item -ItemType Directory -Force -Path $assetsDir | Out-Null

# 1. Build Windows x64 GUI binary (CGO_ENABLED=0)
$exePath = Join-Path $stageDir "band9-pc-bridge.exe"
Push-Location $pcBridgeDir
try {
    $env:CGO_ENABLED = "0"
    $env:GOOS = "windows"
    $env:GOARCH = "amd64"
    & go build -trimpath -ldflags="-s -w -H=windowsgui" -o $exePath .
    if ($LASTEXITCODE -ne 0) { throw "go build failed" }
} finally {
    Pop-Location
    Remove-Item Env:CGO_ENABLED -ErrorAction SilentlyContinue
    Remove-Item Env:GOOS -ErrorAction SilentlyContinue
    Remove-Item Env:GOARCH -ErrorAction SilentlyContinue
}

# 2. Generate crisp Store PNG assets directly from the compiled binary
& $exePath --generate-msix-assets $assetsDir
if ($LASTEXITCODE -ne 0) { throw "asset generation failed" }

# 3. Copy & stamp AppxManifest.xml (Version MUST be Major.Minor.Build.0 for Microsoft Store)
# Match whitespace-preceded Version="..." on <Identity> only (never MinVersion / MaxVersionTested!)
$manifestRaw = Get-Content (Join-Path $msixDir "AppxManifest.xml") -Raw -Encoding UTF8
$verRegex = [regex]::new('(?<=\s)Version="[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+"')
$manifestStamped = $verRegex.Replace($manifestRaw, "Version=`"$msixVersion`"", 1)
if ($manifestStamped -notmatch 'MinVersion="10\.0\.(17763|1[89]\d{3}|2\d{4})\.0"') {
    throw "AppxManifest.xml TargetDeviceFamily MinVersion validation failed"
}
[System.IO.File]::WriteAllText((Join-Path $stageDir "AppxManifest.xml"), $manifestStamped, [System.Text.UTF8Encoding]::new($false))

# 4. Locate Windows SDK tools (makepri.exe + makeappx.exe)
$makeappx = Get-ChildItem "C:\Program Files (x86)\Windows Kits\10\bin\*\x64\makeappx.exe" -ErrorAction SilentlyContinue |
    Sort-Object FullName -Descending |
    Select-Object -First 1
if (-not $makeappx) {
    throw "makeappx.exe not found - install Windows 10/11 SDK"
}
$sdkBin = Split-Path -Parent $makeappx.FullName
$makepri = Join-Path $sdkBin "makepri.exe"

# 5. Generate resources.pri so Windows 11 & Microsoft Store index scale-200 / unplated icon qualifiers cleanly
if (Test-Path $makepri) {
    $priCfg = Join-Path $OutDir "priconfig.xml"
    $priOut = Join-Path $stageDir "resources.pri"
    & $makepri createconfig /cf $priCfg /dq "pt-BR_scale-200" /o | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "makepri createconfig failed" }
    & $makepri new /pr $stageDir /cf $priCfg /mn (Join-Path $stageDir "AppxManifest.xml") /of $priOut /o | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "makepri new failed" }
    Remove-Item -Force -ErrorAction SilentlyContinue $priCfg
}

# 6. Pack official unsigned .msix (ready for upload to Microsoft Store Partner Center)
$msixFile = Join-Path $OutDir "band9-pc-bridge-v$Version-windows-x64.msix"
if (Test-Path $msixFile) { Remove-Item -Force $msixFile }
& $makeappx.FullName pack /d $stageDir /p $msixFile /o
if ($LASTEXITCODE -ne 0) { throw "makeappx pack failed" }

# 7. Also bundle unpacked folder + register-local.ps1 into a .zip for immediate Developer Mode install
Copy-Item (Join-Path $msixDir "register-local.ps1") (Join-Path $stageDir "register-local.ps1")
$zipFile = Join-Path $OutDir "band9-pc-bridge-v$Version-msix-unpacked.zip"
if (Test-Path $zipFile) { Remove-Item -Force $zipFile }
Compress-Archive -Path (Join-Path $stageDir "*") -DestinationPath $zipFile

Write-Output "Built MSIX (Partner Center): $msixFile"
Write-Output "Built Unpacked ZIP (Dev Mode): $zipFile"
