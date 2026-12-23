import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { RECORD_NAME, install, main, uninstall } from './rime-install';
import { MANIFEST_NAME, renderTemplate } from '../src/rime-platform';

const OURS = renderTemplate(
  'default.custom.yaml',
  fs.readFileSync(path.resolve(__dirname, '../templates/default.custom.yaml'), 'utf8'),
  'windows'
);
const NOW = new Date(2026, 10, 6, 13, 45, 2);
const LATER = new Date(2026, 10, 7);
const FILES = ['pinyinduck.schema.yaml', 'pinyinduck.dict.yaml', 'lua/gloss.lua'];

let tmp: string;
let sourceDir: string;
let rimeDir: string;
let target: string;
let printed: string[];

const out = { log: (line: string) => printed.push(line), warn: (line: string) => printed.push(line) };

/** Writes a built source folder holding `files`, as `build:rime` would. */
function build(files: string[]): void {
  fs.rmSync(sourceDir, { recursive: true, force: true });
  for (const name of [...files, 'default.custom.yaml', MANIFEST_NAME]) {
    fs.mkdirSync(path.dirname(path.join(sourceDir, name)), { recursive: true });
  }
  for (const name of files) fs.writeFileSync(path.join(sourceDir, name), `ours: ${name}\n`);
  fs.writeFileSync(path.join(sourceDir, 'default.custom.yaml'), OURS);
  fs.writeFileSync(path.join(sourceDir, MANIFEST_NAME), `${files.join('\r\n')}\r\n`);
}

const options = () => ({ sourceDir, targetDir: rimeDir, host: 'Weasel' });
const add = (now = NOW) => install(options(), out, now);
const remove = (now = NOW) => uninstall(options(), out, now);
const read = () => fs.readFileSync(target, 'utf8');
const write = (name: string, text: string) => {
  fs.mkdirSync(path.dirname(path.join(rimeDir, name)), { recursive: true });
  fs.writeFileSync(path.join(rimeDir, name), text);
};
const has = (name: string) => fs.existsSync(path.join(rimeDir, name));
const listing = () => (fs.readdirSync(rimeDir, { recursive: true }) as string[]).sort();

/**
 * Runs `action` while `name` cannot be deleted. A folder stands in for the file: a read-only
 * parent folder would not stop root, which CI runs as.
 */
function undeletable(name: string, action: () => void): void {
  const file = path.join(rimeDir, name);
  fs.renameSync(file, `${tmp}/aside`);
  fs.mkdirSync(file);
  try {
    action();
  } finally {
    fs.rmdirSync(file);
    fs.renameSync(`${tmp}/aside`, file);
  }
}

beforeEach(() => {
  tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'rime-install-'));
  sourceDir = path.join(tmp, 'source');
  rimeDir = path.join(tmp, 'Rime');
  target = path.join(rimeDir, 'default.custom.yaml');
  printed = [];
  build(FILES);
});

afterEach(() => {
  vi.restoreAllMocks();
  process.exitCode = undefined;
  fs.rmSync(tmp, { recursive: true, force: true });
});

describe('install', () => {
  it('copies the files, merges, records them, and clears build/', () => {
    write('build/stale.bin', 'x');
    expect(add()).toBe(0);
    for (const name of FILES) expect(has(name)).toBe(true);
    expect(read()).toBe(OURS);
    expect(has('build')).toBe(false);
    const record = JSON.parse(fs.readFileSync(path.join(rimeDir, RECORD_NAME), 'utf8'));
    expect(record.files).toEqual(FILES);
    expect(record.made).toEqual(['lua']);
  });

  it('removes files an earlier install had that the manifest no longer lists', () => {
    add();
    build(['pinyinduck.schema.yaml']);
    write('mine.yaml', 'x');
    expect(add()).toBe(0);
    expect(has('pinyinduck.dict.yaml')).toBe(false);
    expect(has('lua/gloss.lua')).toBe(false);
    expect(has('mine.yaml')).toBe(true);
    expect(printed.join('\n')).toContain('removed lua/gloss.lua, which this version no longer installs');
  });

  it('keeps a dropped file it cannot delete in the record, for later', () => {
    add();
    build(['pinyinduck.schema.yaml']);
    undeletable('lua/gloss.lua', () => expect(add()).toBe(0));
    expect(printed.join('\n')).toContain('could not delete');
    remove();
    expect(fs.existsSync(rimeDir)).toBe(false);
  });

  it('reports missing built files and writes nothing', () => {
    fs.rmSync(path.join(sourceDir, 'lua/gloss.lua'));
    expect(add()).toBe(1);
    expect(printed.join('\n')).toContain('Missing file(s): lua/gloss.lua');
    fs.rmSync(path.join(sourceDir, MANIFEST_NAME));
    expect(remove()).toBe(1);
    expect(printed.join('\n')).toContain(`Missing file(s): ${MANIFEST_NAME}`);
    expect(fs.existsSync(rimeDir)).toBe(false);
  });

  it('notes an old rime.lua', () => {
    write('rime.lua', 'pinyinduck_gloss_filter = 1\n');
    add();
    expect(printed.join('\n')).toContain('still defines pinyinduck_gloss_filter');
  });
});

describe('uninstall', () => {
  const mine = '# mine\r\npatch:\r\n    schema_list:\r\n    - {schema: luna_pinyin}\r\n';

  it('puts the user file back byte for byte, and removes its backup and the record', () => {
    write('default.custom.yaml', mine);
    add();
    // A reinstall, which changes nothing, must not lose the way back.
    add(LATER);
    expect(remove()).toBe(0);
    expect(read()).toBe(mine);
    expect(listing()).toEqual(['default.custom.yaml']);
  });

  it('removes everything, and the folders the install created', () => {
    add();
    add();
    expect(remove()).toBe(0);
    expect(fs.existsSync(rimeDir)).toBe(false);
  });

  it('removes what Rime compiled from our files, and nothing else in build/', () => {
    add();
    write('build/pinyinduck.table.bin', 'x');
    write('build/pinyinduck.schema.yaml', 'x');
    write('build/luna.table.bin', 'x');
    remove();
    expect(listing()).toEqual(['build', path.join('build', 'luna.table.bin')]);
  });

  it('removes what the record lists, not what a newer manifest does', () => {
    add();
    build(['other.yaml']);
    remove();
    expect(fs.existsSync(rimeDir)).toBe(false);
  });

  it('falls back to the manifest when there is no record', () => {
    for (const name of FILES) write(name, 'x');
    write('default.custom.yaml', OURS);
    write('mine.yaml', 'x');
    expect(remove()).toBe(0);
    expect(listing()).toEqual(['lua', 'mine.yaml']);
  });

  it('never deletes a recorded name outside the Rime folder', () => {
    add();
    const outside = path.join(tmp, 'outside');
    fs.writeFileSync(outside, 'x');
    const record = path.join(rimeDir, RECORD_NAME);
    const json = JSON.parse(fs.readFileSync(record, 'utf8'));
    fs.writeFileSync(record, JSON.stringify({ ...json, files: [...FILES, '../outside', outside] }));
    remove();
    expect(fs.existsSync(outside)).toBe(true);
  });

  it('keeps a created folder that has something else in it by then', () => {
    add();
    write('user.yaml', 'x');
    remove();
    expect(listing()).toEqual(['user.yaml']);
  });

  it('removes the folders when the run that made them failed at the merge', () => {
    fs.mkdirSync(target, { recursive: true });
    expect(() => add()).toThrow(/EISDIR/);
    fs.rmdirSync(target);
    add();
    remove();
    expect(listing()).toEqual([]);
  });

  it('names a file it cannot delete, and finishes when run again', () => {
    write('default.custom.yaml', mine);
    add();
    write('build/pinyinduck.table.bin', 'x');
    undeletable('build/pinyinduck.table.bin', () => expect(remove()).toBe(1));
    expect(printed.join('\n')).toContain('pinyinduck.table.bin');
    expect(printed.join('\n')).toContain('Quit Weasel and run this again');
    expect(read()).toBe(mine);
    expect(remove()).toBe(0);
    expect(read()).toBe(mine);
    expect(has('build/pinyinduck.table.bin')).toBe(false);
    expect(has(RECORD_NAME)).toBe(false);
  });

  it('keeps edits made after installing, removing only our entries', () => {
    write('default.custom.yaml', 'patch:\n  schema_list:\n    - schema: luna_pinyin\n');
    add();
    fs.writeFileSync(target, `${read()}  menu/page_size: 9 # later\n`);
    // Reinstalling over the edit must not bring back the old file on uninstall.
    add();
    remove(LATER);
    expect(read()).toContain('menu/page_size: 9 # later');
    expect(read()).toContain('luna_pinyin');
    expect(read()).not.toContain('pinyinduck');
    expect(read()).not.toContain('full_shape');
  });

  it.each([
    ['an entry', '  menu/page_size: 9\n'],
    ['a comment', '# keep me\n'],
  ])('keeps a file it created once the user adds %s', (_, addition) => {
    add();
    fs.writeFileSync(target, `${read()}${addition}`);
    add();
    remove();
    expect(read()).toContain(addition.trim());
    expect(read()).not.toContain('pinyinduck');
  });

  it('keeps a comment the user added before a reinstall merged into the file it created', () => {
    add();
    fs.writeFileSync(target, `# keep me\n${read().replace('    - full_shape\n', '')}`);
    add();
    remove();
    expect(read()).toContain('# keep me');
  });

  it('keeps a comment written above our last entry in a list', () => {
    write('default.custom.yaml', 'patch:\n  schema_list:\n    - schema: a\n');
    add();
    fs.writeFileSync(target, read().replace('    - schema: pinyinduck_trad', '    # about mine\n    - schema: pinyinduck_trad'));
    remove();
    expect(read()).toContain('# about mine');
    expect(read()).not.toContain('pinyinduck');
  });

  it('handles an install from before there was a record', () => {
    write('default.custom.yaml', OURS);
    remove();
    expect(listing()).toEqual([]);

    write('default.custom.yaml', `${OURS}  menu/page_size: 9\n`);
    remove();
    expect(printed.join('\n')).toContain('left any switcher/save_options');
    expect(read()).not.toContain('pinyinduck');
    expect(read()).toContain('full_shape');
  });

  it('still says save options were left once a newer installer has run over an old install', () => {
    write('default.custom.yaml', `${OURS}  menu/page_size: 9\n`);
    add();
    remove();
    expect(printed.join('\n')).toContain('left any switcher/save_options');
  });

  it('removes the schemes an older install added when a newer one found them there', () => {
    write('default.custom.yaml', 'patch:\n  schema_list/+:\n    - schema: pinyinduck\n');
    add();
    remove();
    expect(read()).not.toContain('pinyinduck');
  });

  it('removes nothing when default.custom.yaml cannot be read, and keeps the record', () => {
    write('default.custom.yaml', 'patch: [broken\n');
    add();
    expect(remove()).toBe(1);
    expect(printed.join('\n')).toContain('incomplete: nothing was removed');
    expect(read()).toBe('patch: [broken\n');
    for (const name of [...FILES, RECORD_NAME]) expect(has(name)).toBe(true);
  });

  it('does nothing when there is nothing of ours', () => {
    expect(remove()).toBe(0);
    expect(printed.join('\n')).toContain('nothing to uninstall');
    write('default.custom.yaml', 'patch: {}\n');
    write(RECORD_NAME, 'not json');
    expect(remove()).toBe(0);
    expect(read()).toBe('patch: {}\n');
  });
});

describe('main', () => {
  const flags = () => ['--source', sourceDir, '--target', rimeDir, '--host', 'Weasel'];

  it('installs and uninstalls', () => {
    vi.spyOn(console, 'log').mockImplementation(() => {});
    main(['install', ...flags()]);
    main(['uninstall', ...flags()]);
    expect(process.exitCode).toBeUndefined();
    expect(fs.existsSync(rimeDir)).toBe(false);
  });

  it('exits non-zero when the run does', () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    fs.rmSync(sourceDir, { recursive: true });
    main(['install', ...flags()]);
    expect(process.exitCode).toBe(1);
  });

  it.each([[[]], [['remove']], [['install', '--source', 'a', '--target', 'b', '--host', 'Vim']]])(
    'rejects %j',
    (args) => {
      main(args, out);
      expect(process.exitCode).toBe(2);
      expect(printed.join('\n')).toContain('Usage:');
    }
  );
});
