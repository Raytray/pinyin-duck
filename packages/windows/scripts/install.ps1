<#
.SYNOPSIS
  Installs the PinyinDuck Rime schemas into the Weasel user folder.

.DESCRIPTION
  Copies the two schemas, the Lua gloss filter and the generated dictionaries into
  %APPDATA%\Rime, and adds the two schemes to the user's default.custom.yaml, then makes
  Weasel rebuild them. Everything is copied from this
  repository's packages\windows\rime folder, so run `npm run build:rime` first: every
  file in it is generated (the schemas from packages\rime\templates, the dictionaries
  from the shared CC-CEDICT asset) and none is committed.

  Weasel recompiles a dictionary whenever the .dict.yaml file changes, so reinstalling
  after a rebuild is just this script again.

  The user's own files are left alone. Every file copied has a PinyinDuck name, and
  default.custom.yaml, which holds the user's scheme list and hotkeys, is merged rather
  than replaced: an existing one is backed up and gets only the entries it is missing,
  and one that already has them is not written at all. rime.lua is never touched; the
  filter is the lua\pinyinduck_gloss_filter.lua module, which the schema loads by name.
  The steps are in packages\rime\scripts\rime-install.ts, shared with the other
  installers. It runs on Node, which `npm run build:rime` needs anyway.

.PARAMETER Uninstall
  Remove the installed files and PinyinDuck's entries in default.custom.yaml, and leave the
  rest of the folder, learned words (*.userdb) included.

.PARAMETER Deploy
  Try to run Rime's command line deployer if the installed Weasel ships one. Older
  builds do, newer ones drive deployment from the tray menu, so this is best-effort and
  the script always prints the manual step as well.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File packages\windows\scripts\install.ps1

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File packages\windows\scripts\install.ps1 -Uninstall
#>
[CmdletBinding()]
param(
  [switch]$Deploy,
  [switch]$Uninstall
)

$ErrorActionPreference = 'Stop'

$SourceDir = Join-Path $PSScriptRoot '..\rime'
$RepoRoot = Join-Path $PSScriptRoot '..\..\..'
$InstallScript = Join-Path $PSScriptRoot '..\..\rime\scripts\rime-install.ts'
$RimeDir = Join-Path $env:APPDATA 'Rime'

Write-Host 'PinyinDuck -> Rime (Weasel)' -ForegroundColor Cyan
Write-Host ''

if (-not (Get-Command npx -ErrorAction SilentlyContinue)) {
  Write-Error ('npx was not found. The installer runs on Node; it is the same Node that ran ' +
    '`npm run build:rime`, so put it on PATH and run this again.')
}
if (-not (Test-Path (Join-Path $RepoRoot 'node_modules\tsx'))) {
  Write-Error "The repository's dependencies are missing. Run `"npm install`" in $RepoRoot first."
}

Write-Host "  source  $SourceDir"
Write-Host "  target  $RimeDir"
Write-Host ''

# The steps themselves are shared with the other installers.
$mode = if ($Uninstall) { 'uninstall' } else { 'install' }
$hadRimeDir = Test-Path $RimeDir
Push-Location $RepoRoot
try {
  & npx --no-install tsx $InstallScript $mode --source $SourceDir --target $RimeDir --host Weasel
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
  Pop-Location
}

if ($Uninstall) {
  if ($hadRimeDir) {
    Write-Host 'Make Weasel forget PinyinDuck:' -ForegroundColor Yellow
    Write-Host '  Right-click the Weasel tray icon -> 用户资料 -> 重新部署'
    Write-Host '  (User data -> Deploy)'
  }
  exit 0
}

$deployed = $false
if ($Deploy) {
  $deployers = @(
    (Join-Path $env:ProgramFiles 'Rime\rime_deployer.exe'),
    (Join-Path ${env:ProgramFiles(x86)} 'Rime\rime_deployer.exe'),
    (Join-Path $env:LOCALAPPDATA 'Programs\Rime\rime_deployer.exe')
  ) | Where-Object { $_ -and (Test-Path $_) }

  foreach ($deployer in $deployers) {
    Write-Host "  deploying with $deployer"
    & $deployer --build pinyinduck --build pinyinduck_trad deploy | Out-Null
    if ($LASTEXITCODE -eq 0) {
      $deployed = $true
      break
    }
  }
}

if (-not $deployed) {
  Write-Host 'Make Weasel rebuild the dictionaries:' -ForegroundColor Yellow
  Write-Host '  Right-click the Weasel tray icon -> 用户资料 -> 重新部署'
  Write-Host '  (User data -> Deploy)'
}
Write-Host ''
Write-Host 'Then add it to Windows:'
Write-Host '  1. Settings -> Time & language -> Language & region'
Write-Host '  2. Add a language -> 中文(中国) -> 拼音Duck is a Rime scheme, so it appears'
Write-Host '     under the Rime input once Weasel has been installed and deployed'
Write-Host '  3. Switch to it with Win+Space, and between the simplified and traditional'
Write-Host '     schemes with F4 or Ctrl+`'
Write-Host ''
Write-Host 'The first deploy compiles 122k rows and takes a few seconds. The second'
Write-Host 'scheme switch is instant.'
