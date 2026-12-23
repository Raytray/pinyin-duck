#!/usr/bin/env bash
#
# install-from-wsl.sh — Installs the PinyinDuck Rime schemas into the Weasel user folder
# from WSL, so Windows needs neither Node nor a copy of the repository.
#
# Does what install.ps1 does, but from the Linux side: copies the two schemas, the Lua
# gloss filter and the generated dictionaries from packages/windows/rime into the
# Windows user's %APPDATA%\Rime (reached through /mnt/c), and merges the two schemes into
# their default.custom.yaml, running on WSL's own Node. Run `npm run build:rime` first: every
# file in packages/windows/rime is generated and none is committed.
#
# The user's own files are left alone, exactly as with install.ps1: default.custom.yaml
# is merged rather than replaced (an existing one is backed up and gets only the entries
# it is missing; one that already has them is not written), and rime.lua is never
# touched.
#
# --uninstall removes the installed files and PinyinDuck's entries in default.custom.yaml,
# and leaves the rest of the folder, learned words (*.userdb) included. The steps themselves
# are in packages/rime/scripts/rime-install.ts, shared with the other installers.
#
# The Windows Rime folder is found by asking Windows for %APPDATA% through
# powershell.exe. Set PINYINDUCK_RIME_DIR to install somewhere else instead, such as a
# scratch folder for a test.
#
# Usage:
#   bash packages/windows/scripts/install-from-wsl.sh
#   bash packages/windows/scripts/install-from-wsl.sh --uninstall
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
# shellcheck disable=SC2034 # read by rime-install.sh
SOURCE_DIR="$(cd "$SCRIPT_DIR/../rime" && pwd)"
# shellcheck disable=SC2034
HOST='Weasel'
# shellcheck source=packages/rime/scripts/rime-install.sh
source "$SCRIPT_DIR/../../rime/scripts/rime-install.sh"

# The Windows user's Rime folder, as a WSL path. %APPDATA% is asked of Windows rather
# than guessed from /mnt/c/Users/$USER, because the Windows and WSL user names often
# differ and APPDATA can be redirected.
rime_dir() {
  if [[ -n "${PINYINDUCK_RIME_DIR:-}" ]]; then
    echo "$PINYINDUCK_RIME_DIR"
    return
  fi
  if ! command -v powershell.exe >/dev/null 2>&1 || ! command -v wslpath >/dev/null 2>&1; then
    echo 'powershell.exe or wslpath was not found, so this does not look like WSL with' >&2
    echo 'Windows interop on. Run it from WSL, or set PINYINDUCK_RIME_DIR to the Rime folder.' >&2
    exit 1
  fi
  local appdata
  # powershell.exe ends its output with \r\n.
  appdata="$(powershell.exe -NoProfile -NonInteractive -Command \
    '[Environment]::GetFolderPath("ApplicationData")' | tr -d '\r')"
  if [[ -z "$appdata" ]]; then
    echo 'Windows did not report an APPDATA folder. Set PINYINDUCK_RIME_DIR to the Rime folder.' >&2
    exit 1
  fi
  echo "$(wslpath -u "$appdata")/Rime"
}

print_title() {
  echo ''
  echo 'PinyinDuck -> Rime (Weasel, from WSL)'
  echo ''
}

print_install_next_steps() {
  echo 'Make Weasel rebuild the dictionaries:'
  echo '  Right-click the Weasel tray icon -> 用户资料 -> 重新部署'
  echo '  (User data -> Deploy)'
  echo ''
  echo 'Then add it to Windows:'
  echo '  1. Settings -> Time & language -> Language & region'
  echo '  2. Add a language -> 中文(中国) -> 拼音Duck is a Rime scheme, so it appears'
  echo '     under the Rime input once Weasel has been installed and deployed'
  echo '  3. Switch to it with Win+Space, and between the simplified and traditional'
  echo '     schemes with F4 or Ctrl+`'
  echo ''
  echo 'The first deploy compiles 122k rows and takes a few seconds. The second'
  echo 'scheme switch is instant.'
}

print_uninstall_next_steps() {
  echo 'Make Weasel forget PinyinDuck:'
  echo '  Right-click the Weasel tray icon -> 用户资料 -> 重新部署'
  echo '  (User data -> Deploy)'
}

rime_install_main "$@"
