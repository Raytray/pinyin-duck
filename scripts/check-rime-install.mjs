#!/usr/bin/env node
/**
 * Runs a platform's real Rime installer against a temporary user folder and checks what it
 * wrote.
 *
 *   node scripts/check-rime-install.mjs windows   # install.ps1, on Windows
 *   node scripts/check-rime-install.mjs macos     # install.sh, on macOS
 *   node scripts/check-rime-install.mjs wsl       # install-from-wsl.sh, on Linux
 *
 * The unit tests cover the default.custom.yaml merge, and `npm run test:rime` proves librime
 * accepts the files, but neither runs install.ps1 or install.sh. Those are only ever
 * executed on their own OS, so a path, a quoting rule or a BSD-vs-GNU flag can break them
 * without anything on Linux noticing. This is that missing run, in CI, on the real OS.
 *
 * The installer is pointed at a scratch folder by overriding the variable it derives the
 * Rime folder from: APPDATA on Windows, HOME on macOS, and PINYINDUCK_RIME_DIR for the WSL
 * installer, which otherwise asks Windows for APPDATA through powershell.exe. Nothing is
 * installed for real, and Weasel or Squirrel need not be present: this checks the files,
 * not a deploy.
 *
 * Each step checks one promise the installer makes:
 *   1. a fresh install copies every file in the manifest byte for byte and creates
 *      default.custom.yaml;
 *   2. running it again changes nothing and makes no backup;
 *   3. uninstalling that leaves no Rime folder, as before;
 *   4. over a user's own files it backs default.custom.yaml up, keeps the user's entries,
 *      adds PinyinDuck's, and clears a stale build/ folder;
 *   5. uninstalling that leaves every file as it was, byte for byte;
 *   6. the same in a folder that had no default.custom.yaml;
 *   7. a folder made by a run whose merge failed is still removed by a later uninstall;
 *   8. uninstalling with a default.custom.yaml that cannot be parsed fails and removes
 *      nothing;
 *   9. a file that cannot be deleted, as when Weasel has it open, is named, our entries are
 *      still taken out, and running the uninstaller again finishes.
 *
 * Needs `npm run build:dict && npm run build:rime` (or their output) first.
 */

import { spawn, spawnSync } from 'child_process';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { fileURLToPath, pathToFileURL } from 'url';

const REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

/**
 * `source` is the packages/<source>/rime folder an installer copies from: the WSL
 * installer installs the Windows files, from the Linux side.
 */
const PLATFORMS = {
  windows: {
    source: 'windows',
    command: 'powershell',
    args: [
      '-NoProfile',
      '-ExecutionPolicy',
      'Bypass',
      '-File',
      path.join(REPO_ROOT, 'packages', 'windows', 'scripts', 'install.ps1'),
    ],
    uninstall: '-Uninstall',
    /** The installer writes to `$env:APPDATA\Rime`. */
    env: (scratch) => ({ APPDATA: scratch }),
    rimeDir: (scratch) => path.join(scratch, 'Rime'),
  },
  macos: {
    source: 'macos',
    command: 'bash',
    args: [path.join(REPO_ROOT, 'packages', 'macos', 'scripts', 'install.sh')],
    uninstall: '--uninstall',
    /** The installer writes to `$HOME/Library/Rime`. */
    env: (scratch) => ({ HOME: scratch }),
    rimeDir: (scratch) => path.join(scratch, 'Library', 'Rime'),
  },
  wsl: {
    source: 'windows',
    command: 'bash',
    args: [path.join(REPO_ROOT, 'packages', 'windows', 'scripts', 'install-from-wsl.sh')],
    uninstall: '--uninstall',
    /** The installer writes to `$PINYINDUCK_RIME_DIR` when it is set. */
    env: (scratch) => ({ PINYINDUCK_RIME_DIR: path.join(scratch, 'Rime') }),
    rimeDir: (scratch) => path.join(scratch, 'Rime'),
  },
};

/** CRLF and odd spacing, which a YAML round trip would not give back. */
const USER_DEFAULT_CUSTOM = [
  '# The user\'s own scheme list, which the installer must keep.',
  'patch:',
  '  schema_list:',
  '    - schema: luna_pinyin   # my favourite',
  '  switcher/save_options/+: [ascii_mode]',
  '  menu/page_size:   9',
  '',
].join('\r\n');

/** Files a user can have in their Rime folder, none of which an uninstall may touch. */
const USER_FILES = {
  'rime.lua': '-- my own Lua components\n',
  'lua/mine.lua': 'return {}\n',
  'weasel.custom.yaml': 'patch:\n  style/horizontal: true\n',
  'luna_pinyin.userdb/000003.log': 'learned words\n',
  'pinyinduck.userdb/000003.log': 'learned words\n',
};

let failures = 0;
/** What the last installer run printed. */
let lastOutput = '';

function check(ok, message) {
  console.log(`  ${ok ? 'ok  ' : 'FAIL'}  ${message}`);
  if (!ok) failures++;
}

/** A file's text, or null when the installer did not write it. */
function read(file) {
  return fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : null;
}

function backups(rimeDir) {
  if (!fs.existsSync(rimeDir)) return [];
  return fs.readdirSync(rimeDir).filter((name) => /^default\.custom\.yaml\..+\.bak$/.test(name));
}

/**
 * Makes `file` impossible to delete until the returned function is called: on Windows by
 * holding it open with no sharing, as Weasel does, elsewhere by putting a folder in its
 * place, which works for root too.
 */
async function lock(file) {
  if (process.platform !== 'win32') {
    const text = fs.readFileSync(file);
    fs.rmSync(file);
    fs.mkdirSync(file);
    return async () => {
      fs.rmdirSync(file);
      fs.writeFileSync(file, text);
    };
  }
  const holder = spawn(
    'powershell',
    [
      '-NoProfile',
      '-Command',
      `$f = [IO.File]::Open('${file}', 'Open', 'Read', 'None'); 'locked'; [Console]::In.ReadLine(); $f.Close()`,
    ],
    { stdio: ['pipe', 'pipe', 'inherit'] }
  );
  await new Promise((resolve, reject) => {
    holder.stdout.once('data', resolve);
    holder.once('exit', () => reject(new Error(`could not lock ${file}`)));
  });
  return () =>
    new Promise((resolve) => {
      holder.once('exit', resolve);
      holder.stdin.end('\n');
    });
}

/** Every folder and file under `dir`, with each file's bytes, so two states can be compared. */
function snapshot(dir) {
  if (!fs.existsSync(dir)) return null;
  return fs
    .readdirSync(dir, { recursive: true })
    .map((name) => {
      const full = path.join(dir, name);
      const bytes = fs.statSync(full).isDirectory() ? 'folder' : fs.readFileSync(full, 'base64');
      return `${name.split(path.sep).join('/')} ${bytes}`;
    })
    .sort()
    .join('\n');
}

function write(dir, files) {
  for (const [name, text] of Object.entries(files)) {
    fs.mkdirSync(path.dirname(path.join(dir, name)), { recursive: true });
    fs.writeFileSync(path.join(dir, name), text, 'utf8');
  }
}

function runInstaller(platform, scratch, uninstall = false) {
  const spec = PLATFORMS[platform];
  const result = spawnSync(spec.command, uninstall ? [...spec.args, spec.uninstall] : spec.args, {
    cwd: REPO_ROOT,
    env: { ...process.env, ...spec.env(scratch) },
    encoding: 'utf8',
  });
  process.stdout.write(result.stdout ?? '');
  process.stderr.write(result.stderr ?? '');
  if (result.error) throw result.error;
  lastOutput = `${result.stdout}${result.stderr}`;
  return result.status;
}

export async function checkInstall(platform) {
  const spec = PLATFORMS[platform];
  const source = path.join(REPO_ROOT, 'packages', spec.source, 'rime');
  const scratch = fs.mkdtempSync(path.join(os.tmpdir(), `pinyinduck-install-${platform}-`));
  const rimeDir = spec.rimeDir(scratch);
  const target = path.join(rimeDir, 'default.custom.yaml');
  const ours = fs.readFileSync(path.join(source, 'default.custom.yaml'), 'utf8');
  const manifest = (read(path.join(source, 'manifest.txt')) ?? '').split(/\r?\n/).filter(Boolean);
  // macOS's HOME/Library exists whether or not Rime does; the installers only own Rime/.
  fs.mkdirSync(path.dirname(rimeDir), { recursive: true });

  try {
    console.log(`\n[1/9] fresh install into ${rimeDir}`);
    check(runInstaller(platform, scratch) === 0, 'installer exits 0');
    check(manifest.length > 0, 'the manifest lists the files');
    for (const name of manifest) {
      const installed = path.join(rimeDir, name);
      const same =
        fs.existsSync(installed) &&
        fs.readFileSync(installed).equals(fs.readFileSync(path.join(source, name)));
      check(same, `${name} is copied byte for byte`);
    }
    check(read(target) === ours, 'default.custom.yaml is created as ours');
    check(!fs.existsSync(path.join(rimeDir, 'rime.lua')), 'rime.lua is not written');
    check(backups(rimeDir).length === 0, 'no backup is made when there was nothing to back up');

    console.log('\n[2/9] the same install again');
    const before = read(target);
    check(runInstaller(platform, scratch) === 0, 'installer exits 0');
    check(before !== null && read(target) === before, 'default.custom.yaml is left as is');
    check(backups(rimeDir).length === 0, 'no backup is made');

    console.log('\n[3/9] uninstall');
    check(runInstaller(platform, scratch, true) === 0, 'uninstaller exits 0');
    check(!fs.existsSync(rimeDir), 'the Rime folder the install created is gone');

    console.log("\n[4/9] over the user's own files and a stale build/");
    write(rimeDir, { ...USER_FILES, 'default.custom.yaml': USER_DEFAULT_CUSTOM });
    const users = snapshot(rimeDir);
    write(rimeDir, { 'build/pinyinduck.table.bin': 'stale' });
    check(runInstaller(platform, scratch) === 0, 'installer exits 0');
    const merged = read(target) ?? '';
    check(merged.includes('schema: luna_pinyin'), "the user's scheme is kept");
    check(
      merged.includes('schema: pinyinduck') && merged.includes('schema: pinyinduck_trad'),
      'both PinyinDuck schemes are added'
    );
    const made = backups(rimeDir);
    check(
      made.length === 1 &&
        fs.readFileSync(path.join(rimeDir, made[0]), 'utf8') === USER_DEFAULT_CUSTOM,
      "the user's file is backed up unchanged"
    );
    check(!fs.existsSync(path.join(rimeDir, 'build')), 'the stale build/ folder is removed');
    check(runInstaller(platform, scratch) === 0, 'installer exits 0 again');

    console.log('\n[5/9] uninstall');
    check(runInstaller(platform, scratch, true) === 0, 'uninstaller exits 0');
    check(snapshot(rimeDir) === users, "the user's files are as they were, byte for byte");

    console.log('\n[6/9] install and uninstall with no default.custom.yaml');
    fs.rmSync(target);
    const withoutCustom = snapshot(rimeDir);
    check(runInstaller(platform, scratch) === 0, 'installer exits 0');
    check(runInstaller(platform, scratch, true) === 0, 'uninstaller exits 0');
    check(snapshot(rimeDir) === withoutCustom, 'the folder is as it was, byte for byte');

    console.log('\n[7/9] a failed merge, then a good install and an uninstall');
    fs.rmSync(path.join(rimeDir, 'lua'), { recursive: true });
    const withoutLua = snapshot(rimeDir);
    fs.mkdirSync(target); // A folder in the file's place, which the merge cannot read.
    check(runInstaller(platform, scratch) !== 0, 'installer fails');
    fs.rmdirSync(target);
    check(runInstaller(platform, scratch) === 0, 'installer exits 0 once it can');
    check(runInstaller(platform, scratch, true) === 0, 'uninstaller exits 0');
    check(snapshot(rimeDir) === withoutLua, 'the folders the failed run made are gone too');

    console.log('\n[8/9] uninstall over a default.custom.yaml that cannot be parsed');
    check(runInstaller(platform, scratch) === 0, 'installer exits 0');
    const good = fs.readFileSync(target, 'utf8');
    fs.writeFileSync(target, 'patch: [broken\n', 'utf8');
    const broken = snapshot(rimeDir);
    check(runInstaller(platform, scratch, true) !== 0, 'uninstaller fails');
    check(lastOutput.includes('incomplete'), 'it says the uninstall is incomplete');
    check(snapshot(rimeDir) === broken, 'nothing is removed');
    fs.writeFileSync(target, good, 'utf8');
    check(runInstaller(platform, scratch, true) === 0, 'uninstaller exits 0 once it parses');
    check(snapshot(rimeDir) === withoutLua, 'the folder is as it was, byte for byte');

    console.log('\n[9/9] uninstall while a compiled file cannot be deleted');
    check(runInstaller(platform, scratch) === 0, 'installer exits 0');
    const locked = path.join(rimeDir, 'build', 'pinyinduck.table.bin');
    write(rimeDir, { 'build/pinyinduck.table.bin': 'compiled' });
    const unlock = await lock(locked);
    try {
      check(runInstaller(platform, scratch, true) !== 0, 'uninstaller fails');
      check(lastOutput.includes('pinyinduck.table.bin'), 'it names the file');
      check(lastOutput.includes('run this again'), 'it says to run again');
      check(!fs.existsSync(target), 'our default.custom.yaml entries are gone');
      check(manifest.every((name) => !fs.existsSync(path.join(rimeDir, name))), 'the other files are gone');
    } finally {
      await unlock();
    }
    check(runInstaller(platform, scratch, true) === 0, 'uninstaller exits 0 once it is free');
    fs.rmSync(path.join(rimeDir, 'build'), { recursive: true, force: true });
    check(snapshot(rimeDir) === withoutLua, 'the folder is as it was, byte for byte');
  } finally {
    fs.rmSync(scratch, { recursive: true, force: true });
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const platform = process.argv[2];
  if (!(platform in PLATFORMS)) {
    console.error(`Usage: node scripts/check-rime-install.mjs <${Object.keys(PLATFORMS).join('|')}>`);
    process.exit(2);
  }
  await checkInstall(platform);
  if (failures > 0) {
    console.error(`\n${failures} check(s) failed.`);
    process.exit(1);
  }
  console.log(`\nThe ${platform} installer wrote what it promises.`);
}
