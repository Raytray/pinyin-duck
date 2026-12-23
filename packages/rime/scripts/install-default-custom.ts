/**
 * Installs PinyinDuck's `default.custom.yaml` into a Rime user folder without replacing
 * the user's own, and takes it out again. `rime-install.ts` calls both.
 *
 * Installing:
 *
 * - No file at <target>: ours is copied as it is.
 * - A file that already has every PinyinDuck entry: nothing is written, so rerunning the
 *   installer changes nothing.
 * - A file missing some: it is backed up next to itself, then the missing entries are
 *   merged in (see `src/rime-user-config.ts`).
 * - A file that cannot be merged safely: it is left untouched, and the entries to add by
 *   hand are printed. The rest of the install still goes ahead.
 *
 * Uninstalling works from what installing recorded ({@link CustomState}):
 *
 * - <target> still as the install wrote it: the earlier file is restored byte for byte, and
 *   the backup of that file is deleted.
 * - Otherwise (the install created it, it was edited since, or there is no record because an
 *   older installer wrote it): only PinyinDuck's entries are removed (see
 *   `removeFromDefaultCustom`). A file the install created that then holds nothing else is
 *   deleted; any other is backed up first.
 */

import * as fs from 'fs';
import * as path from 'path';
import { mergeDefaultCustom, removeFromDefaultCustom, RimeUserConfigError } from '../src/rime-user-config.js';

export type InstallOutcome = 'created' | 'unchanged' | 'merged' | 'skipped';

export interface InstallResult {
  outcome: InstallOutcome;
  /** Where the user's previous file was copied before it was changed. */
  backup?: string;
  /** What was written in, as `path: identity` pairs. Absent when nothing was written. */
  added?: string[];
  /** One line per message for the installer to print. */
  messages: string[];
}

/** What installing did to default.custom.yaml, for uninstalling to work from. */
export interface CustomState {
  /** What was merged in, as `path: identity` pairs. */
  added: string[];
  /** True when there was no default.custom.yaml before. */
  created?: boolean;
  /** The file before PinyinDuck first changed it, when it can still be put back. */
  original?: string;
  /** The name of the backup holding `original`. */
  backup?: string;
  /** The file as the installer last wrote it. */
  written?: string;
}

export interface UninstallResult {
  /** False when our entries are still in default.custom.yaml. */
  ok: boolean;
  /** One line per message for the uninstaller to print. */
  messages: string[];
}

export function readIfThere(file: string): string | null {
  return fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : null;
}

/** `20261106-134502`, so backups sort by time and never overwrite each other. */
export function backupSuffix(now: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return (
    `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-` +
    `${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
  );
}

/** Copies `target` next to itself, then writes `content` over it. Returns the copy's path. */
function backUpAndWrite(target: string, content: string, now: Date): string {
  const backup = `${target}.${backupSuffix(now)}.bak`;
  fs.copyFileSync(target, backup);
  fs.writeFileSync(target, content, 'utf8');
  return backup;
}

export function installDefaultCustom(oursPath: string, targetPath: string, now = new Date()): InstallResult {
  const ours = fs.readFileSync(oursPath, 'utf8');
  const existing = readIfThere(targetPath);

  let merged;
  try {
    merged = mergeDefaultCustom(existing, ours);
  } catch (err) {
    if (!(err instanceof RimeUserConfigError)) throw err;
    return {
      outcome: 'skipped',
      messages: [
        `left ${targetPath} unchanged: ${err.message}`,
        'Add these to its patch: map by hand, then deploy:',
        ...ours.split('\n').filter((line) => line.startsWith('  ')).map((line) => `  ${line}`),
      ],
    };
  }

  if (!merged.changed) {
    return { outcome: 'unchanged', messages: ['default.custom.yaml already lists PinyinDuck; left as is'] };
  }
  if (existing === null) {
    fs.writeFileSync(targetPath, merged.content, 'utf8');
    return { outcome: 'created', added: merged.added, messages: ['created default.custom.yaml'] };
  }

  const backup = backUpAndWrite(targetPath, merged.content, now);
  return {
    outcome: 'merged',
    backup,
    added: merged.added,
    messages: [
      `added to your default.custom.yaml: ${merged.added.join(', ')}`,
      `your previous file is backed up at ${backup}`,
    ],
  };
}

/** {@link installDefaultCustom}, returning what to remember on top of `state`. */
export function mergeAndRemember(
  oursPath: string,
  targetPath: string,
  state: CustomState,
  now = new Date()
): { result: InstallResult; state: CustomState } {
  const before = readIfThere(targetPath);
  const result = installDefaultCustom(oursPath, targetPath, now);
  if (!result.added) return { result, state };

  const next = { ...state, added: [...new Set([...state.added, ...result.added])] };
  if (before === null) {
    next.created = true;
    delete next.original;
    delete next.backup;
  } else if (state.added.length === 0) {
    // A file that already named a PinyinDuck scheme is not one to put back.
    if (!removeFromDefaultCustom(before, fs.readFileSync(oursPath, 'utf8')).changed) {
      next.original = before;
      next.backup = path.basename(result.backup!);
    }
  } else if (before !== state.written) {
    // Edited since the last install: putting the original back would lose the edit.
    delete next.original;
    delete next.backup;
  }
  next.written = fs.readFileSync(targetPath, 'utf8');
  return { result, state: next };
}

/** Whether every comment in `text` is one of `ours`, so deleting it loses nothing of the user's. */
function onlyOurComments(text: string, ours: string): boolean {
  const comments = (value: string) => value.split('\n').flatMap((line) => line.match(/#.*/)?.[0].trim() ?? []);
  const seen = new Set(comments(ours));
  return comments(text).every((comment) => seen.has(comment));
}

/** Undoes the merge. `state` is undefined when nothing recorded the install. */
export function uninstallDefaultCustom(
  oursPath: string,
  targetPath: string,
  state: CustomState | undefined,
  now = new Date()
): UninstallResult {
  const ours = fs.readFileSync(oursPath, 'utf8');
  const current = readIfThere(targetPath);
  if (current === null) return { ok: true, messages: [] };

  if (current === state?.written && state.original !== undefined) {
    fs.writeFileSync(targetPath, state.original, 'utf8');
    if (state.backup) {
      const backup = path.join(path.dirname(targetPath), path.basename(state.backup));
      if (readIfThere(backup) === state.original) fs.rmSync(backup);
    }
    return { ok: true, messages: ['put your default.custom.yaml back as it was'] };
  }

  let result;
  try {
    result = removeFromDefaultCustom(current, ours, state?.added);
  } catch (err) {
    if (!(err instanceof RimeUserConfigError)) throw err;
    return {
      ok: false,
      messages: [
        `left ${targetPath} unchanged: ${err.message}`,
        'Fix it, or remove the pinyinduck and pinyinduck_trad schemes from it by hand.',
      ],
    };
  }

  // Ours to delete: exactly what an install writes into an empty folder, recorded or not, or
  // a file the install created that now holds nothing of the user's.
  if (current === ours || (state?.created && result.empty && onlyOurComments(current, ours))) {
    fs.rmSync(targetPath);
    return { ok: true, messages: ['removed default.custom.yaml, which only listed PinyinDuck'] };
  }
  if (!result.changed) return { ok: true, messages: [] };

  const backup = backUpAndWrite(targetPath, result.content, now);
  const messages = [
    `removed from your default.custom.yaml: ${result.removed.join(', ')}`,
    `your previous file is backed up at ${backup}`,
  ];
  // Schemes this record did not add were there before it: an older install's, which may
  // have added save options too.
  if (!state?.added.some((entry) => entry.includes('schema:'))) {
    messages.push('left any switcher/save_options entries: there is no record of who added them');
  }
  return { ok: true, messages };
}
