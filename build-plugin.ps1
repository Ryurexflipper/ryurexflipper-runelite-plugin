<#
.SYNOPSIS
    Build the Ryurexflipper RuneLite plugin jar and (optionally) install it for your normal RuneLite client.

.EXAMPLE
    .\build-plugin.ps1              # build only -> build\libs\ryurex-flipper.jar
    .\build-plugin.ps1 -Install     # build, then copy the jar to %USERPROFILE%\.runelite\sideloaded-plugins
    .\build-plugin.ps1 -Run         # build, then launch the development client (same as gradlew run)

.NOTES
    Sideloaded plugins are loaded by RuneLite only when it is started with the --developer-mode flag
    (the Plugin Hub is the normal route for everyone else). Restart RuneLite after installing.
#>
param(
    [switch]$Install,
    [switch]$Run
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

# Gradle needs JDK 11. Use JAVA_HOME when it is set, otherwise look for an installed Temurin 11.
if (-not $env:JAVA_HOME) {
    $jdk = Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium" -Directory -Filter "jdk-11*" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
}

Write-Host "[build] compiling and running tests ..."
& .\gradlew.bat build --console=plain
if ($LASTEXITCODE -ne 0) { throw "[build] gradle build failed (exit $LASTEXITCODE)" }

$jar = Get-ChildItem -Path (Join-Path $root "build\libs") -Filter "*.jar" |
    Where-Object { $_.Name -notmatch "sources|javadoc" } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $jar) { throw "[build] no jar found under build\libs" }
Write-Host ("[build] ok: {0} ({1:N0} KB)" -f $jar.FullName, ($jar.Length / 1KB))

if ($Install) {
    $dest = Join-Path $env:USERPROFILE ".runelite\sideloaded-plugins"
    New-Item -ItemType Directory -Path $dest -Force | Out-Null
    # remove older copies so RuneLite does not load two versions of the same plugin
    Get-ChildItem -Path $dest -Filter "ryurex-flipper*.jar" -ErrorAction SilentlyContinue | Remove-Item -Force
    Copy-Item $jar.FullName (Join-Path $dest $jar.Name) -Force
    Write-Host "[install] copied to $dest"
    Write-Host "[install] start RuneLite with --developer-mode, then enable 'Ryurexflipper' in the plugin list"
}

if ($Run) {
    Write-Host "[run] launching the development client ..."
    & .\gradlew.bat run --console=plain
}
