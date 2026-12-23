# PinyinDuck for Android

PinyinDuck for Android is an on-screen keyboard (an Android input method) for Mandarin learners. It ranks candidates with the same rules as the web app and reads the same `dictionary.btree` and Candidate detail file (`detail.bin`), both mapped straight out of the APK, so it works offline.

## Requirements

- Android 8.0+ (API 26) on the device
- JDK 17 or newer
- Android SDK with platform 36
- Node.js, to generate the dictionary from the repo root

## Build

From the repository root:

```bash
npm install
npm run build:dict
npm run build:bigrams   # optional, ~2 minutes: the bigram table Sentence candidates score with
cd packages/android
./gradlew assembleDebug
```

`npm run build:dict` writes `packages/web/public/dictionary.btree` and `detail.bin` beside it, from the same build. Both are gitignored, and the Android build copies them into the APK, so Gradle stops with an error naming that command if either file is missing. At runtime the keyboard refuses a `detail.bin` whose build id differs from the dictionary's, and says to rebuild both.

`npm run build:bigrams` writes `bigrams.bin` to the same folder, and the build copies it too when it is there. It is optional: without it the keyboard still offers Sentence candidates, scored on unigram frequencies alone. A `bigrams.bin` that is there but unreadable fails the load, and a debug build says to rerun that command.

The APK is written to:

```text
packages/android/app/build/outputs/apk/debug/app-debug.apk
```

If Gradle can't find the Android SDK, set `ANDROID_HOME` or add `sdk.dir` to `packages/android/local.properties`.

## Release signing

`./gradlew assembleRelease` signs the APK only when `packages/android/key.properties` exists and names a keystore that is on disk. Without one it produces `app-release-unsigned.apk`.

Keep the keystore outside the repository folder and give its absolute path:

```properties
storeFile=/home/you/.android/keystores/pinyinduck-release.jks
storePassword=...
keyAlias=pinyinduck
keyPassword=...
```

`key.properties*`, `*.jks` and `*.keystore` are gitignored as a backstop, but a keystore in the working tree is still one `git add -f` or a missing ignore away from being committed.

## Install

```bash
adb install -r packages/android/app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK to the device and install it from there.

## Enable the keyboard

Open **PinyinDuck settings** from the launcher and follow the two steps at the top: **Turn on PinyinDuck** opens the system's keyboard list, and **Switch to PinyinDuck** opens the input method picker. Then try it in the field below them: type `nihao` and press `Space` for 你好.

Without the app: open Settings → System → Languages & input → On-screen keyboard (the exact path varies by manufacturer), turn on PinyinDuck, and switch to it with the keyboard switcher in any text field.

Below the steps, the app has the default script (Simplified or Traditional), the theme (follow the system, light or dark, and on Android 12 and later the wallpaper's colours), the keyboard height (Short, Normal or Tall), a number row, vibration and sound on key press, whether the dictionary loaded, and, on a screen of their own, the credits for the dictionary and the icons.

## Use

- Type letters to build pinyin. Candidates update as you type. A composition holds up to 60 characters (letters, tone digits and apostrophes); further ones are ignored with a short vibration, if touch feedback is on, and nothing is committed until you choose.
- Tap a candidate to commit it, or press `Space` to commit the highlighted one. With no candidates, `Space` commits the pinyin as typed.
- Picking a shorter match keeps the rest buffered: choosing 你 from `nihao` leaves `hao` to finish.
- While composing, `1`–`5` add a tone, so `shi4` shows only shì. Any other digit, or a digit when you're not composing, is typed as-is. This differs from the web app, where digits select candidates.
- Type `'` to split syllables: `xi'an` is 西安, not `xian`.
- Type ü as `v` (`lv` for 绿). `lue` and `nue` work for lüe and nüe, and `jv`, `qv`, `xv`, `yv` for `ju`, `qu`, `xu`, `yu`.
- Type several words at once and a Sentence candidate builds them from dictionary words in a row: `woxianghekafei` offers 我想喝咖啡. Pinyin it can't build yet stays to compose after it.
- In the Expanded candidate list (▴), the Sentence candidate's card shows each word with its reading and gloss. Tap a word to open its word menu: the other words for the same pinyin, and "Commit through". Tapping an alternative makes it a Fixed word, and the rest of the sentence is rebuilt around it. Back closes the menu.
- "Commit through" commits the sentence up to and including that word, and leaves the rest of the pinyin composing.
- In landscape, the keys are hidden while the Expanded candidate list is open, which leaves the list room; they come back when it closes.
- `Backspace` removes the last pinyin character, or deletes before the cursor when you're not composing.
- `↵` sends the field's action (Search, Send, Done) or a newline. It doesn't commit a candidate.
- In landscape the composition bar and the candidate strip share a row and the keys are lower, so that the keyboard takes at most 55% of the screen. The settings choose Short, Normal or Tall keys; in landscape they are never taller than that limit allows.
- Swipe the candidate strip to see more. The highlighted candidate stays on screen: an arrow key scrolls to it, and a swipe that leaves it behind moves the highlight along.
- The 简/繁 button switches between Simplified and Traditional without losing the composition. While composing on the letter page the tone keys take its place; ▴ expands the candidate strip into a full list, where the button is again.
- `，` and `。` are on the letter page, and `？！` opens the Chinese punctuation page (`？！、：；“”‘’《》（）【】「」……——·`). Punctuation while composing commits the highlighted candidate first, as `Space` does, so `nihao` then `。` types 你好。 Pinyin the candidate didn't cover is kept as text before the mark. To abandon the pinyin instead, use ✕ or `↵`.
- Long-press the space bar to switch between Chinese and English mode. The space bar names the mode (`中文` or `English`). In English mode letters and digits are typed as plain Latin text, case included, with no composition or candidates, and the letter page has ASCII `,` `.`; `Space` only inserts a space. Switching to English mode first commits the highlighted candidate, as punctuation does. Each new field starts in Chinese mode, and fields that are always Latin (password, email, URL) ignore the toggle.
- Slide along the space bar to move the cursor, a character at a time. A slide types no space. While pinyin is composing the slide does nothing: the composition has to stay at the cursor.
- Long-press `q` to `p` to type 1 to 0. This types the digit itself, not a tone number: while composing it commits the highlighted candidate first, as punctuation does.
- Long-press the comma or full stop for more marks, then slide to one, or lift and tap one.
- A screen reader offers the digits and marks as custom actions on their keys.
- The settings can add a number row above the letters, except on a phone in landscape, where there is no height for it. Its keys are the ones on `?123`, so while composing 1 to 5 are tone numbers.
- `?123` and `?#+=` switch to the number and symbol pages, which keep the ASCII punctuation (`, . ? ! ' "` and the rest). Those marks also commit the highlighted candidate first.

The keyboard skips pinyin in fields where it would get in the way. Password, email and URL fields get letters typed directly, with no composition or candidates. Number, phone and date fields open on the number page.

With a hardware keyboard, while pinyin is being composed the arrow keys move the highlighted candidate (up and down move by a page) and `Esc` cancels the composition; with nothing composed, both go to the app. Combinations with `Ctrl`, `Alt` or `Meta` always go to the app, and `Enter` behaves like `↵`.

## Development

This is a Gradle project, not an npm package. The `package.json` only makes it a member of the root workspace.

Unit tests run on the JVM with Robolectric, so no device or emulator is needed. They read the real `dictionary.btree`, `detail.bin` and `bigrams.bin`, so run `npm run build:dict` and `npm run build:bigrams` first (the parity golden is generated with the bigram table loaded).

```bash
cd packages/android
./gradlew ktlintCheck          # lint (ktlintFormat fixes most issues)
./gradlew testDebugUnitTest    # unit tests
./gradlew jacocoTestReport     # coverage report
./gradlew check                # lint, Android lint, tests and the coverage gate
```

The coverage report is written to `app/build/reports/jacoco/jacocoTestReport/html/index.html`. `check` fails when either floor is missed:

- **80% instruction coverage** across the whole module.
- **85% instruction and branch coverage** for each class in the code that runs without Android: the pinyin parser, the B-tree reader, ranking, search, the composition session and the key layouts. The list is `gatedClasses` in `app/build.gradle.kts`.

### Device tests

Six test classes in `app/src/androidTest` run the keyboard on an Android emulator and drive it with UI Automator, typing with PinyinDuck into Settings search:

- `SentenceCommitDeviceTest`, end to end: it types `woxianghekafei`, taps the Sentence candidate, and checks that 我想喝咖啡 was committed.
- `SentenceSlotDeviceTest` checks what Robolectric cannot, because it has no real CJK font metrics: in the Sentence candidate's strip slot, each chip sits inside the slot and nothing overlaps, for one chosen input per slot state (no chips, the leftover chip, the "+N" chip, both), and the keyboard keeps its height from before typing to a long sentence.
- `SentenceCardDeviceTest` opens the Sentence candidate's card in the Expanded candidate list with a long press on the slot, and checks that the card wraps its word blocks onto rows inside it, that a word's menu fits under the card with its "Commit through" chip in view while its alternatives overflow, that "Commit through" commits the words up to the chosen one and leaves the rest composing, and that Back closes the menu, then hides the keyboard without reaching the app.
- `WordCandidateDeviceTest` covers the ordinary strip with no Sentence slot, on `nihao`: tapping 你好 commits it into the field, ▴ opens the Expanded candidate list, and ✕ drops the composition with nothing committed.
- `SelectionDeviceTest` types over a selection in a field that already holds text (`abc123xyz` with `123` selected), and checks that the pinyin composes in place of the selection and that committing 你好 leaves `abc你好xyz`.
- `KeyboardSwitchDeviceTest` switches to another keyboard (`ime set`) while PinyinDuck is shown with a composition, and checks that the keyboard hides, logcat has no `FATAL EXCEPTION`, and PinyinDuck's process keeps its pid. It guards the crash where `onFinishInputView` ran after `onDestroy`.

The layout checks of `SentenceSlotDeviceTest` and `SentenceCardDeviceTest` also run in landscape, as `inLandscape...` twins. The test calls `DeviceOrientationRule.landscape()` first, which rotates the same emulator with `UiDevice.setOrientationLandscape()`; the rule puts the device back to portrait after every test, pass or fail.

Landscape differs from portrait in three ways:

- The strip shares the composition bar's row in landscape, so the landscape slot state has its own input.
- The landscape card check does not require the word blocks to wrap, because they fit one row at 2400 px.
- The keyboard hides its keys while the Expanded candidate list is open, which leaves the card and its word menu room.

The "+N chip only" state has no landscape check.

Each test first checks that its input still gives the sentence it expects (and, for the slot, the chips of its state), so a dictionary or ranking change fails with a hint to pick a new input rather than with a bounds diff.

The tests find tagged elements by resource id (`By.res("sentenceSlot")`): `KeyboardWindow` turns on `testTagsAsResourceId`, so every `testTag` in the keyboard is also its accessibility resource id. Shared setup lives in `PinyinDuckImeRule` (selecting and restoring the keyboard), `KeyboardDriver` (opening the field, typing, and every search on the keyboard, scoped to PinyinDuck's package) and `BoundsAssertions` (checks on on-screen bounds).

Prerequisites:

- KVM, with your user allowed to open `/dev/kvm` (`emulator -accel-check` says whether it is).
- `npm run build:dict` and `npm run build:bigrams` at the repository root. Without the bigram table the tests stop at once and say to build it, because the keyboard would offer 我想和咖啡 instead.

Run them on an emulator that Gradle creates, boots and shuts down for you (a Gradle Managed Device, `pixel6api36`: a Pixel 6 on the API 36 AOSP image, downloaded on first use):

```bash
npm run test:device -w @pinyinduck/android
```

Or against your own phone or a running emulator over adb:

```bash
cd packages/android
./gradlew connectedDebugAndroidTest
```

Each test makes PinyinDuck the selected keyboard while it runs and puts back the keyboard, the enabled list and the "show with a hardware keyboard" setting afterwards. Reports and logcat are written under `app/build/outputs/androidTest-results/` and `app/build/reports/androidTests/`. CI runs them as the `android-device` job, report-only for now: a failure shows as a red check but does not block a merge.

### Parity with the web engine

The search engine in `engine/` is a Kotlin port of `packages/core/src/index/lazy-search.ts`. `PinyinEngineParityTest` compares it to the TypeScript engine's output, which is recorded in `app/src/test/resources/engine-parity.tsv`. If you change ranking, tie-breaking or search in core, regenerate that file and commit it with the change. The same command writes `detail-parity.tsv`, the Candidate detail view for every entry those queries reach, which the Kotlin detail view is pinned to; regenerate it when the detail file or the detail view in core changes:

```bash
npm run build:parity -w @pinyinduck/core
```

## Icons

The keyboard's icons (`res/drawable/ic_*.xml`, apart from the launcher's) are [Material Symbols](https://fonts.google.com/icons) by Google, converted to vector drawables, under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). The "About and credits" screen credits them.

## Troubleshooting

- `Missing …/dictionary.btree` or `Missing …/detail.bin` during the build: run `npm run build:dict` at the repo root.
- PinyinDuck isn't in the keyboard list: reinstall the APK, then enable it again under On-screen keyboard.
- The candidate strip shows a dictionary error: a debug build names the cause and the fix; a release build says to reinstall the app and logs the cause (`adb logcat -s PinyinDuckIme`). Usually the APK was built without the dictionary, so run `npm run build:dict` and rebuild.
- `check` fails on coverage: open the HTML report, find the class named in the error and add tests for its uncovered branches.
