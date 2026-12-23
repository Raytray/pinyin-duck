# @pinyinduck/rime

The Rime files PinyinDuck installs on Windows (Weasel) and macOS (Squirrel). Both are frontends for the same librime, so they read the same schemas, the same dictionary format and the same Lua filter. This package holds one copy of each and renders it into each platform's `rime/` folder. The platform packages, [`packages/windows`](../windows/README.md) and [`packages/macos`](../macos/README.md), hold only their installers.

## Layout

| Path | What it is |
| --- | --- |
| `templates/` | The schemas, `default.custom.yaml` and the Lua gloss filter, with `{{HOST}}`, `{{OS}}`, `{{PLATFORM}}` and `{{INSTALL_COMMAND}}` placeholders. |
| `src/rime-platform.ts` | The platform table those placeholders are filled from. This is the only place the two platforms differ. |
| `src/rime-dict.ts` | The dictionary emitter: codes, weights, comments and row order. |
| `scripts/build-rime-dict.ts` | `npm run build:rime`. Renders the templates and writes the dictionaries and gloss sidecar into `packages/<platform>/rime/`. |
| `scripts/rime-install.ts` | Installs into a Rime user folder, and uninstalls. All three installers run it. |
| `scripts/install-default-custom.ts` | The part of that which merges `default.custom.yaml` into the user's own, and undoes it. |
| `scripts/rime-install.sh` | What the two bash installers share around it. |
| `scripts/verify-rime.ts`, `tools/` | `npm run setup:rime` builds librime and a small harness without sudo; `npm run test:rime` types into it for each platform. |

## Commands

From the repository root:

```bash
npm run build:dict                       # the dictionary asset everything reads
npm run build:rime                       # both platforms
npm run build:rime -- --platform macos   # one platform
npm test -w @pinyinduck/rime
npm run setup:rime                       # once
npm run test:rime
```

`build:rime` also writes `manifest.txt` in each platform folder: the files the installer copies. It is built from what the build wrote, so a new file needs no change in any installer. The install records what it copied, and uninstalling removes that.

Everything under `packages/windows/rime/` and `packages/macos/rime/` is generated and gitignored. Edit the templates, not those files; `scripts/generated-dicts.test.ts` fails when a built folder no longer matches its template.

## Where the definition comes from

librime's dictionary format has no field for a definition. A `.dict.yaml` row is text, code and weight; `EntryCollector` never reads a comment column, so the definition column the emitter writes is dropped at compile time. It is still written, so a librime that grows a definition field would deliver it without a rebuild.

What actually puts the English on each candidate is the Lua filter. The build also writes `lua/pinyinduck_gloss.lua`, which maps candidate text and toneless code (ü written as v) to definition and builds its table one first letter at a time, as that letter is first typed, and the schema's `lua_filter@*pinyinduck_gloss_filter` looks every candidate up in it. Without librime-lua, or without the sidecar, the filter passes candidates through unchanged and each shows its spelling instead.

## Sentence candidates

librime's `script_translator` ignores `enable_sentence: false` and offers a sentence of its own, ranked first and unglossed (for `woxianghekafei`, 我祥和咖啡). The same Lua filter drops every candidate whose type is `sentence` before it looks up glosses, and does so even when the sidecar failed to load, so Rime stays one word at a time. `npm run test:rime` pins this: 我 first with its gloss, 我祥和咖啡 absent, and `nihao` still giving 你好 first.
