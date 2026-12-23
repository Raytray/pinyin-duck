#!/usr/bin/env bash
#
# install.sh — Installs the PinyinDuck Rime schemas into the Squirrel user folder.
#
# Copies the two schemas, the Lua gloss filter and the generated dictionaries into
# ~/Library/Rime, and adds the two schemes to the user's default.custom.yaml, then makes
# Squirrel rebuild them. Everything is copied from this
# repository's packages/macos/rime folder, so run `npm run build:rime` first: every file
# in it is generated (the schemas from packages/rime/templates, the dictionaries from the
# shared CC-CEDICT asset) and none is committed.
#
# Squirrel recompiles a dictionary whenever the .dict.yaml file changes, so reinstalling
# after a rebuild is just this script again.
#
# The user's own files are left alone. Every file copied has a PinyinDuck name, and
# default.custom.yaml, which holds the user's scheme list and hotkeys, is merged rather
# than replaced: an existing one is backed up and gets only the entries it is missing,
# and one that already has them is not written at all. rime.lua is never touched; the
# filter is the lua/pinyinduck_gloss_filter.lua module, which the schema loads by name.
# The install runs on Node, which `npm run build:rime` needs anyway.
#
# --uninstall removes the installed files and PinyinDuck's entries in default.custom.yaml,
# and leaves the rest of the folder, learned words (*.userdb) included. The steps themselves
# are in packages/rime/scripts/rime-install.ts, shared with the Windows installers.
#
# Usage:
#   bash packages/macos/scripts/install.sh
#   bash packages/macos/scripts/install.sh --uninstall
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
# shellcheck disable=SC2034 # read by rime-install.sh
SOURCE_DIR="$(cd "$SCRIPT_DIR/../rime" && pwd)"
# shellcheck disable=SC2034
HOST='Squirrel'
# shellcheck source=packages/rime/scripts/rime-install.sh
source "$SCRIPT_DIR/../../rime/scripts/rime-install.sh"

rime_dir() {
  echo "${HOME}/Library/Rime"
}

print_title() {
  echo ''
  echo 'PinyinDuck -> Rime (Squirrel)'
  echo ''
}

print_install_next_steps() {
  echo 'Make Squirrel rebuild the dictionaries:'
  echo '  Right-click the Squirrel tray icon -> Deploy'
  echo ''
  echo 'Then add it to macOS:'
  echo '  1. System Settings -> Keyboard -> Input Sources'
  echo '  2. Click + and add "PinyinDuck" under Chinese'
  echo '  3. Switch to it with Ctrl+Space, and between the simplified and traditional'
  echo '     schemes with F4 or Ctrl+`'
  echo ''
  echo 'The first deploy compiles 122k rows and takes a few seconds. The second'
  echo 'scheme switch is instant.'
}

print_uninstall_next_steps() {
  echo 'Make Squirrel forget PinyinDuck: right-click the Squirrel tray icon -> Deploy.'
  echo 'If you added it under System Settings -> Keyboard -> Input Sources only for'
  echo 'PinyinDuck, remove it there.'
}

rime_install_main "$@"
