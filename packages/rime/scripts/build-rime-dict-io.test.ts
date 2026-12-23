/**
 * Covers the file-writing half of the Rime dictionary build.
 *
 * The pure format logic is pinned in `src/rime-dict.test.ts`; what is left here is the
 * part that touches disk, which is driven against injected fakes so the test does not
 * need the real 9MB asset or a Windows filesystem.
 */

import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { buildBTree } from '@pinyinduck/core/build';
import {
  DICT_NAMES,
  DICT_VERSION,
  buildRimeDictionaries,
  main,
  parseArgs,
  platformRimeDir,
  renderGlossSidecar,
  renderPlatformFiles,
  type RimeBuildDeps,
  type RimeFileSink,
} from './build-rime-dict';
import { DATA_CREDIT_LINES } from '../src/rime-dict';
import { TEMPLATE_FILES } from '../src/rime-platform';

/** One dictionary row as the dictionary builder takes it. */
type DictRow = [string, string, string, string, number, number];

const CORPUS: DictRow[] = [
  ['你好', '你好', 'ni3 hao3', 'hello / how are you', 50000, 1],
  ['中国', '中國', 'zhong1 guo2', 'China', 40000, 1],
  ['你', '你', 'ni3', 'you (singular)', 90000, 1],
  // 干 and 乾 share a traditional form, so the traditional dictionary must dedupe them.
  ['干', '乾', 'gan1', 'dry', 1000, 2],
  ['乾', '乾', 'gan1', 'qian (surname)', 500, 3],
];

interface FakeFs {
  deps: RimeBuildDeps;
  files: Map<string, string>;
  dirs: Set<string>;
  closed: string[];
}

function fakeFs(asset: Uint8Array | null): FakeFs {
  const files = new Map<string, string>();
  const dirs = new Set<string>();
  const closed: string[] = [];

  const openFile = (p: string): RimeFileSink => {
    files.set(p, '');
    return {
      write(chunk) {
        const existing = files.get(p) ?? '';
        files.set(p, existing.length === 0 ? chunk : `${existing}\n${chunk}`);
      },
      close() {
        closed.push(p);
      },
    };
  };

  return {
    files,
    dirs,
    closed,
    deps: {
      exists: (p) => (p.endsWith('.btree') ? asset !== null : files.has(p) || dirs.has(p)),
      readAsset: () => {
        if (!asset) throw new Error(`ENOENT: no asset`);
        return asset;
      },
      ensureDir: (p) => {
        dirs.add(p);
      },
      openFile,
      copyFile: (from, to) => {
        const text = files.get(from);
        if (text === undefined) throw new Error(`ENOENT: ${from}`);
        files.set(to, text);
      },
    },
  };
}

/** The rows of a written dictionary, below its header. */
function bodyOf(fs: FakeFs, name: string): string[] {
  const text = fs.files.get(name);
  if (text === undefined) throw new Error(`missing dictionary: ${name}`);
  const lines = text.split('\n');
  const end = lines.indexOf('...');
  return lines.slice(end + 1).filter((line) => line.length > 0);
}

const OUT_DIR = '/out';
const asset = (): Uint8Array => buildBTree(CORPUS.map((row) => [...row] as never));

let fsState: FakeFs;

beforeEach(() => {
  fsState = fakeFs(asset());
});

describe('buildRimeDictionaries', () => {
  it('writes one dictionary per script, named for the schema that reads it', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );

    expect(Object.keys(stats.files)).toEqual(['simplified', 'traditional']);
    for (const script of ['simplified', 'traditional'] as const) {
      expect(fsState.files.has(stats.files[script])).toBe(true);
    }
    expect(stats.files.simplified).toContain(`${DICT_NAMES.simplified}.dict.yaml`);
    expect(stats.files.traditional).toContain(`${DICT_NAMES.traditional}.dict.yaml`);
  });

  it('creates the output directory and closes every file it opened', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );

    expect(fsState.dirs.has(OUT_DIR)).toBe(true);
    // Two dictionaries plus the Lua gloss sidecar, which lives in its own subdirectory.
    expect(fsState.dirs.has(path.join(OUT_DIR, 'lua'))).toBe(true);
    expect(fsState.closed.sort()).toEqual(
      [stats.files.simplified, stats.files.traditional, stats.glossFile].sort()
    );
  });

  it('starts each file with a header the writer can consume', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );
    const text = fsState.files.get(stats.files.simplified) ?? '';

    expect(text.startsWith('#')).toBe(true);
    expect(text).toContain(`name: ${DICT_NAMES.simplified}`);
    expect(text).toContain(`version: "${DICT_VERSION}"`);
    expect(text).toContain('columns:');
  });

  it('emits a four-column TSV row for every entry', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );
    const body = bodyOf(fsState, stats.files.simplified);

    expect(body).toHaveLength(CORPUS.length);
    for (const line of body) {
      expect(line.split('\t')).toHaveLength(4);
    }
    expect(body.find((line) => line.startsWith('你好'))).toContain('ni hao');
  });

  it('writes the Lua gloss sidecar the schema filter reads', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );
    const sidecar = fsState.files.get(stats.glossFile);
    if (sidecar === undefined) throw new Error('missing sidecar');

    // The shape the filter's `require` returns: delimited strings per first letter, a
    // parser and a lazily filled table. A table literal would exceed Lua's 65536-constant
    // limit at corpus scale.
    expect(sidecar).toContain('parts["n"] = "');
    expect(sidecar).toContain('data:gmatch');
    expect(sidecar).toContain('return function(text, code)');
    // 你好 carries its definition, keyed by the toneless code.
    expect(sidecar).toContain('你好\\tni hao\\tnǐ hǎo · hello / how are you\\n');
    // Every definition came from a dictionary row, so the sidecar is never larger than the
    // rows that carry a gloss.
    expect(stats.glossEntries).toBeGreaterThan(0);
  });

  it('deduplicates the traditional dictionary, which CC-CEDICT collapses', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );
    const trad = bodyOf(fsState, stats.files.traditional);

    // 干 and 乾 are both 乾 in traditional, so four distinct entries become three rows.
    expect(trad.filter((line) => line.startsWith('乾'))).toHaveLength(1);
    // The surviving row is the higher weighted one, so 干's gloss is kept.
    expect(trad.find((line) => line.startsWith('乾'))).toContain('dry');
    expect(stats.scripts.traditional.duplicates).toBe(1);
    expect(stats.scripts.simplified.duplicates).toBe(0);
  });

  it('reports what it read so a truncated build is visible', async () => {
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fsState.deps
    );

    expect(stats.entryCount).toBe(CORPUS.length);
    expect(stats.scripts.simplified).toEqual({
      rows: 5,
      skipped: 0,
      unencodable: 0,
      duplicates: 0,
      otherScript: 0,
    });
    expect(stats.scripts.traditional).toEqual({
      rows: 4,
      skipped: 0,
      unencodable: 0,
      duplicates: 1,
      otherScript: 0,
    });
  });

  it('counts an unreadable reading separately from a missing text', async () => {
    // The two are reported apart because they are different problems: one is junk in the
    // source that cannot be encoded as a syllable-aligned code, the other is an entry that has
    // no form in the script being written. A single "unusable" number hides which.
    //
    // `bai3ke4` is two syllables fused with no space; stripping the trailing digit leaves
    // `bai3ke`, which is not letters, so the reading is unencodable.
    const rows: DictRow[] = [
      ['你好', '妳好', 'ni3 hao3', 'hello', 50000, 1],
      ['兡', '兡', 'bai3ke4', 'decawatt', 500, 0],
    ];
    const stats = await buildRimeDictionaries(
      { btreePath: '/asset.btree', outDir: OUT_DIR },
      fakeFs(buildBTree(rows.map((row) => [...row] as never))).deps
    );

    expect(stats.scripts.simplified.unencodable).toBe(1);
    expect(stats.scripts.simplified.skipped).toBe(0);
    expect(stats.scripts.simplified.rows).toBe(1);
  });

  it('explains how to regenerate a missing asset instead of failing on a read', async () => {
    const missing = fakeFs(null);
    await expect(
      buildRimeDictionaries({ btreePath: '/asset.btree', outDir: OUT_DIR }, missing.deps)
    ).rejects.toThrow(/npm run build:dict/);
  });

  it('surfaces a corrupt asset rather than writing a partial dictionary', async () => {
    const corrupt = fakeFs(new Uint8Array([1, 2, 3, 4]));
    await expect(
      buildRimeDictionaries({ btreePath: '/asset.btree', outDir: OUT_DIR }, corrupt.deps)
    ).rejects.toThrow();
  });
});

describe('the real filesystem adapter', () => {
  // The rest of this file injects fakes, which leaves the `fs` implementation — the
  // only code in the package that touches real files — unexercised. Running it against
  // a temp directory is what covers its buffering and its final flush, which is where a
  // "writes the last 4,000 rows" bug would hide.
  let dir: string;

  beforeEach(() => {
    dir = fs.mkdtempSync(path.join(os.tmpdir(), 'pinyinduck-rime-'));
  });

  afterEach(() => {
    fs.rmSync(dir, { recursive: true, force: true });
  });

  it('writes both dictionaries, creates the directory, and flushes every row', async () => {
    // More rows than the flush interval, so both the periodic write and the final one
    // in close() run.
    const rows: DictRow[] = Array.from({ length: 9000 }, (_, index) => [
      `字${index}`,
      `字${index}`,
      `zi${(index % 5) + 1}`,
      `gloss ${index}`,
      index,
      0,
    ]);
    const assetPath = path.join(dir, 'dictionary.btree');
    fs.writeFileSync(assetPath, buildBTree(rows.map((row) => [...row] as never)));

    const outDir = path.join(dir, 'rime', 'nested');
    const stats = await buildRimeDictionaries({ btreePath: assetPath, outDir });

    expect(stats.entryCount).toBe(9000);
    for (const script of ['simplified', 'traditional'] as const) {
      const lines = fs.readFileSync(stats.files[script], 'utf8').split('\n');
      const body = lines.slice(lines.indexOf('...') + 1).filter(Boolean);
      expect(body).toHaveLength(9000);
      // Every row is four tab-separated columns and ends with a newline.
      expect(body[0].split('\t')).toHaveLength(4);
      expect(lines.at(-1)).toBe('');
    }
  });

  it('reports a missing asset before it creates anything', async () => {
    const outDir = path.join(dir, 'rime');
    await expect(
      buildRimeDictionaries({ btreePath: path.join(dir, 'absent.btree'), outDir })
    ).rejects.toThrow(/npm run build:dict/);
    expect(fs.existsSync(outDir)).toBe(false);
  });
});

describe('renderGlossSidecar', () => {
  it('credits the data sources and states the CC BY-SA license in its header', () => {
    const lua = renderGlossSidecar(new Map());
    for (const line of DATA_CREDIT_LINES) expect(lua).toContain(`-- ${line}`);
    // Comments only, ahead of the code the filter runs.
    expect(lua.indexOf('CC BY-SA 4.0')).toBeLessThan(lua.indexOf('local parts = '));
  });

  /** The sidecar's strings, decoded from their Lua literals, by first letter. */
  function partsOf(lua: string): Record<string, string> {
    const escapes: Record<string, string> = { t: '\t', n: '\n', r: '\r' };
    return Object.fromEntries(
      [...lua.matchAll(/^parts\["(.)"\] = "(.*)"$/gm)].map(([, letter, body]) => [
        letter,
        body.replace(/\\(.)/g, (_, c: string) => escapes[c] ?? c),
      ])
    );
  }

  it('splits the data by first letter, sorted for reproducibility, with ü written as v', () => {
    const gloss = new Map([
      ['你好', new Map([['ni hao', 'nǐ hǎo · hello']])],
      ['绿', new Map([['lü', 'lǜ · green'], ['lu', 'lù · used in names']])],
    ]);
    const lua = renderGlossSidecar(gloss);
    // 你好 sorts before 绿, and within 绿 the codes sort lu before lv.
    expect(partsOf(lua)).toEqual({
      l: '绿\tlu\tlù · used in names\n绿\tlv\tlǜ · green\n',
      n: '你好\tni hao\tnǐ hǎo · hello\n',
    });
    expect(lua.indexOf('parts["l"]')).toBeLessThan(lua.indexOf('parts["n"]'));
  });

  it('keeps the ü gloss when a text has both a ü and a v spelling of one code', () => {
    for (const codes of [['lü', 'lv'], ['lv', 'lü']]) {
      const byCode = new Map(codes.map((code) => [code, `gloss of ${code}`]));
      const lua = renderGlossSidecar(new Map([['绿', byCode]]));
      expect(partsOf(lua)).toEqual({ l: '绿\tlv\tgloss of lü\n' });
    }
  });

  it('escapes quotes and backslashes so a definition can never break the Lua string', () => {
    const gloss = new Map([['say', new Map([['shuo', 'he said "hi" \\ twice']])]]);
    const lua = renderGlossSidecar(gloss);
    expect(lua).toContain('parts["s"] = "say\\tshuo\\the said \\"hi\\" \\\\ twice\\n"');
  });

  it('emits no data string when no entry carries a definition', () => {
    const lua = renderGlossSidecar(new Map());
    expect(partsOf(lua)).toEqual({});
    expect(lua).toContain('return function(text, code)');
  });
});

describe('parseArgs', () => {
  it('defaults to the shared asset and every platform', () => {
    const options = parseArgs([]);
    expect(options.btreePath).toContain(path.join('web', 'public', 'dictionary.btree'));
    expect(options.platforms).toEqual(['windows', 'macos']);
    expect(options.outDir).toBeUndefined();
  });

  it('accepts one platform, an explicit output directory and an asset', () => {
    const options = parseArgs([
      '--platform',
      'macos',
      '--out',
      '/tmp/rime',
      '--btree',
      '/tmp/other.btree',
    ]);
    expect(options).toEqual({
      btreePath: '/tmp/other.btree',
      platforms: ['macos'],
      outDir: '/tmp/rime',
    });
  });

  it('refuses an unknown platform', () => {
    expect(() => parseArgs(['--platform', 'linux'])).toThrow(/Unknown platform "linux"/);
  });

  it('refuses one output directory for several platforms', () => {
    // Both would write the same file names into it, and the second would win silently.
    expect(() => parseArgs(['--out', '/tmp/rime'])).toThrow(/--platform/);
  });

  it('ignores a flag with no value rather than writing to undefined', () => {
    expect(parseArgs(['--out'])).toEqual(parseArgs([]));
    expect(parseArgs(['--btree'])).toEqual(parseArgs([]));
    expect(parseArgs(['--platform'])).toEqual(parseArgs([]));
  });

  it('does not take the next flag as a value', () => {
    // `--out --platform macos` once set the output directory to the literal "--platform".
    expect(() => parseArgs(['--out', '--platform', 'macos'])).not.toThrow();
    expect(parseArgs(['--out', '--platform', 'macos']).outDir).toBeUndefined();
    expect(parseArgs(['--platform=macos', '--out=/tmp/rime'])).toMatchObject({
      platforms: ['macos'],
      outDir: '/tmp/rime',
    });
  });
});

describe('platformRimeDir', () => {
  it('is the rime folder of the platform package', () => {
    expect(platformRimeDir('windows')).toMatch(/packages[\\/]windows[\\/]rime$/);
    expect(platformRimeDir('macos')).toMatch(/packages[\\/]macos[\\/]rime$/);
  });
});

describe('renderPlatformFiles', () => {
  it('renders every template into the output directory', () => {
    const written = renderPlatformFiles('macos', OUT_DIR, fsState.deps);
    expect(written.map((file) => path.relative(OUT_DIR, file))).toEqual(
      TEMPLATE_FILES.map((name) => path.join(...name.split('/')))
    );
    const schema = fsState.files.get(path.join(OUT_DIR, 'pinyinduck.schema.yaml'))!;
    expect(schema).toContain('bash scripts/install.sh');
    expect(schema).not.toContain('{{');
    expect(fsState.dirs.has(path.join(OUT_DIR, 'lua'))).toBe(true);
  });
});

describe('cli output', () => {
  it('says where the files went and what to do next', async () => {
    const logs: string[] = [];
    vi.spyOn(console, 'log').mockImplementation((...args: unknown[]) => {
      logs.push(args.join(' '));
    });

    await main(
      ['--platform', 'windows', '--out', OUT_DIR, '--btree', '/asset.btree'],
      fsState.deps
    );

    const output = logs.join('\n');
    expect(output).toContain('pinyinduck.dict.yaml');
    expect(output).toContain('pinyinduck.schema.yaml');
    expect(output).toContain('install.ps1');
    expect(output).not.toContain('install.sh');
    vi.restoreAllMocks();
  });

  it('builds every platform when none is named', async () => {
    const logs: string[] = [];
    vi.spyOn(console, 'log').mockImplementation((...args: unknown[]) => {
      logs.push(args.join(' '));
    });

    await main(['--btree', '/asset.btree'], fsState.deps);

    const output = logs.join('\n');
    expect(output).toContain('[windows] Weasel');
    expect(output).toContain('[macos] Squirrel');
    for (const platform of ['windows', 'macos'] as const) {
      expect(fsState.files.get(path.join(platformRimeDir(platform), 'manifest.txt'))).toBe(
        [
          'pinyinduck.schema.yaml',
          'pinyinduck_trad.schema.yaml',
          'lua/pinyinduck_gloss_filter.lua',
          'pinyinduck.dict.yaml',
          'pinyinduck_trad.dict.yaml',
          'lua/pinyinduck_gloss.lua',
        ].join('\n')
      );
    }
    // Walked once: the second platform gets copies, not a second pass over the asset.
    expect(logs.filter((line) => line.includes('source ')).length).toBe(1);
    for (const name of ['pinyinduck.dict.yaml', 'pinyinduck_trad.dict.yaml', 'lua/pinyinduck_gloss.lua']) {
      const win = fsState.files.get(path.join(platformRimeDir('windows'), name));
      const mac = fsState.files.get(path.join(platformRimeDir('macos'), name));
      expect(win, name).toBeDefined();
      expect(mac, name).toBe(win);
    }
    vi.restoreAllMocks();
  });
});
