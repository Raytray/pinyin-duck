# shellcheck shell=bash
#
# rime-install.sh — what the two bash installers, packages/macos/scripts/install.sh and
# packages/windows/scripts/install-from-wsl.sh, share. The install and uninstall steps
# themselves are in rime-install.ts, which packages/windows/scripts/install.ps1 runs too.
#
# Sourced, not run. The caller sets SOURCE_DIR (its built rime/ folder) and HOST, and
# defines rime_dir, print_title, print_install_next_steps and print_uninstall_next_steps,
# then calls `rime_install_main "$@"`.
#
# Has to run on macOS's bash 3.2 and BSD tools.

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

rime_install_main() {
  local mode=install had_dir=1 target
  if [[ $# -eq 1 && "$1" == '--uninstall' ]]; then
    mode=uninstall
  elif [[ $# -gt 0 ]]; then
    echo "Unknown option: $* (the only one is --uninstall)" >&2
    exit 2
  fi

  print_title

  if ! command -v npx >/dev/null 2>&1; then
    echo 'npx was not found. The installer runs on Node; it is the same Node that ran' >&2
    # shellcheck disable=SC2016 # the backticks are text
    echo '`npm run build:rime`, so put it on PATH and run this again.' >&2
    exit 1
  fi
  if [[ ! -d "$REPO_ROOT/node_modules/tsx" ]]; then
    echo "The repository's dependencies are missing. Run \"npm install\" in $REPO_ROOT first." >&2
    exit 1
  fi

  target="$(rime_dir)"
  # Node runs from the repository root, so a relative folder has to be made absolute here.
  [[ "$target" == /* ]] || target="$PWD/$target"
  echo "  source  $SOURCE_DIR"
  echo "  target  $target"
  echo ''

  [[ -d "$target" ]] || had_dir=0
  # `|| exit`: bash 3.2's `set -e` carries on after a failed subshell.
  (cd "$REPO_ROOT" && npx --no-install tsx packages/rime/scripts/rime-install.ts "$mode" \
    --source "$SOURCE_DIR" --target "$target" --host "$HOST") || exit $?

  if [[ "$mode" == install ]]; then
    print_install_next_steps
  elif [[ $had_dir -eq 1 ]]; then
    print_uninstall_next_steps
  fi
}
