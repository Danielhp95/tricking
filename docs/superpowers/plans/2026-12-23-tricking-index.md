# Tricking Index Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An offline Android app that finds any of Loopkicks' 568 tricks by a rough name and shows its clip, prerequisites and editable greenlights, plus a glossary.

**Architecture:** Small Python tools turn the website and hand-written content files into one `index.json` and a folder of clips, both bundled in the app. The app reads them, searches in memory, and keeps only the edited greenlights on the phone.

**Tech Stack:** Kotlin 2.2.21, Jetpack Compose (Material 3), Media3 ExoPlayer, kotlinx.serialization, AGP 8.13.2, Gradle 8.14, JDK 17, Android SDK 36 from a Nix flake. Python 3 standard library and ffmpeg for the tools.

**Spec:** `docs/superpowers/specs/2026-12-23-tricking-index-design.md`

## Global Constraints

- Package `dev.dani.tricking`, minSdk 26, compileSdk and targetSdk 36.
- No internet permission. Nothing is downloaded after install; tutorial links open in YouTube.
- Clips: H.265, 720p at most, no sound; 150-250 MB in total.
- Greenlights: three to six per trick, under ten words each, in the order they happen.
- Category names and order: Vertical Kicks, Backward Tricks, Forward Tricks, Inside Tricks, Outside Tricks.
- Clips stay out of git: they belong to Loopkicks.
- No commits until asked for.

## Review Focus

1. A query of spaces, punctuation or a long paste: the full list or "no match", never a crash or a stall. (Task 5)
2. A search inside a category that only matches elsewhere: say so and offer all categories. (Task 7)
3. Leaving the edit screen by Back, or the app being killed there: typed text is not lost. (Tasks 6, 7)
4. Visiting many tricks through prerequisites, then Back: each step returns to the last page, and clips keep playing. (Task 7)
5. Large system text on a small phone: category names and tricks stay readable. (Task 7)

---

### Task 1: Site data

**Files:** Create `tools/loopkicks.py`, `tools/test_tools.py`, `content/fixes.toml`; generates `content/site.json`

**Interfaces:** Produces `parse_trick(slug, html) -> dict` with `id, name, category, group, aka: [str], needs: [str], clip_url`; `split_names(text) -> [str]`; `content/site.json` as a list of those.

- [ ] Write failing tests: `parse_trick` on a saved Butterfly Twist page gives category `Inside Tricks`, group `Butterfly`, needs `["Butterfly Kick"]`; `split_names("Aerial, Skip Hook") == ["Aerial", "Skip Hook"]`; `split_names("None") == []`.
- [ ] Implement, with `fixes.toml` holding the site's misspelt prerequisites and the three clip addresses that differ only in capitals.
- [ ] Run `python3 -m unittest tools/test_tools.py`; then `python3 tools/loopkicks.py` reports 568 tricks.

### Task 2: Clips

**Files:** Create `tools/clips.py`; generates `app/src/main/assets/clips/<id>.mp4`, `content/clips.json`

**Interfaces:** Produces `content/clips.json`: `{"<id>": {"w": int, "h": int, "seconds": float}}`, holding only clips that exist and decode.

- [ ] Download, re-encode and probe each clip, several at a time, skipping ones already done. A clip counts only if ffmpeg decodes it to the end.
- [ ] Run it; expect 559 trick clips, nine reported missing, total under 250 MB with the glossary's.

### Task 3: Greenlights, nicknames, glossary

**Files:** Create `content/greenlights/<group>.txt`, `content/nicknames.toml`, `content/glossary.toml`, `tools/build_index.py`; generates `app/src/main/assets/index.json`

**Interfaces:** Produces `index.json`:
`{"categories": [{"name", "groups": [str]}], "tricks": [{"id", "name", "category", "group", "aka", "needs": [{"name", "id"|null}], "base": id|null, "greenlights": [str], "clip": {"w","h"}|null, "builtOn": int}], "shorthand": {word: words}, "glossary": [{"section", "terms": [{"id", "term", "text", "clip"}]}]}`

Greenlight files hold a block per trick: `butterfly-twist-hyper < butterfly-twist`, then `- cue` lines.

- [ ] Write failing tests: a block parses to id, base and cues; the check rejects two cues, seven cues, a ten-word cue, an unknown trick, an unknown base, a base loop and a missing trick.
- [ ] Implement `parse_greenlights(text) -> dict` and `check(index) -> [str]`.
- [ ] Write the content: base tricks from the research notes, variations as what changes.
- [ ] Run `python3 tools/build_index.py`; expect 568 tricks and no problems.

### Task 3b: Tutorials

**Files:** Create `tools/tutorials.py`, `content/tutorials.toml`

**Interfaces:** Adds to each trick in `index.json`: `"tutorials": [{"title", "channel", "seconds", "id"}]`, best first, at most three. The app adds the search link itself: `https://www.youtube.com/results?search_query=<name> tricking tutorial`.

- [ ] Write failing tests: a title counts only if it names the trick (or one of its other names) and no longer trick that contains it ("Butterfly Twist Hyperhook tutorial" is not a Butterfly Twist tutorial), and reads as teaching rather than as a sampler.
- [ ] Search YouTube for every trick, keep the matches, read the kept titles, and correct them by hand in `tutorials.toml`.
- [ ] Confirm every kept video still exists.

### Task 4: App shell and catalogue

**Files:** Create `flake.nix`, `.gitignore`, Gradle files, `AndroidManifest.xml`, `Catalogue.kt`; Test `CatalogueTest.kt`

**Interfaces:** Produces `Trick`, `Need`, `Term`, `Section`, `Category`, and `Catalogue.parse(json: String): Catalogue` with `tricks: List<Trick>`, `byId: Map<String, Trick>`, `categories`, `glossary`, `shorthand`.

- [ ] Write failing tests on the real `index.json`: 568 tricks; the five categories in order; every linked prerequisite and base exists; Butterfly Twist needs `butterfly-kick`.
- [ ] Implement; run `gradle :app:testDebugUnitTest`.

### Task 5: Fuzzy search

**Files:** Create `Search.kt`; Test `SearchTest.kt`, `SearchRobustnessTest.kt`

**Interfaces:** Produces `class Search(catalogue: Catalogue)` with `fun find(query: String, category: String? = null): List<Trick>`, best first.

```
Ignore case, accents, punctuation and spaces. Walk a name's words in order; each
explains the next piece of the query or is skipped.
piece vs word:  exact > prefix > first letter > typo (1 per 4 letters) > letters in order (bfly)
digits:         exact or prefix only (9 -> 900), never a typo
penalties:      small per name word unexplained, large per query letter unexplained
best over:      the name, its other names, and the query with shorthand expanded
other order:    same score, small penalty
ties:           fewer words, then the trick more others build on
```

- [ ] Write failing tests, first result: `b twist`, `btwist`, `b-twist`, `bfly twist`, `buterfly twist`, `twist butterfly` → Butterfly Twist; `cork` → Corkscrew; `dub cork`, `doublecork` → Double Corkscrew; `gms` → Grand Master Swipe; `snappu` → Snapu; `back flip` → Back Tuck; `cheat 7` → Cheat 720; `tdr` → Touchdown Raiz; and about a hundred more.
- [ ] Write a failing sweep over all 568 names with a dropped, doubled, swapped or wrong letter, no spaces, reversed words, or an initial for the first word: the trick is in the first three at least 97% of the time.
- [ ] Write failing tests for Review Focus 1, and that a search takes under 10 ms on this machine.
- [ ] Implement until all pass.

### Task 6: Greenlight edits

**Files:** Create `GreenlightStore.kt`; Test `GreenlightStoreTest.kt`

**Interfaces:** Produces `class GreenlightStore(file: File)` with `val edits: StateFlow<Map<String, List<String>>>`, `fun save(id: String, lines: List<String>, draft: List<String>)`, `fun reset(id: String)`.

- [ ] Write failing tests: a saved edit is there after reopening; blank lines are dropped; saving the draft unchanged stores nothing; reset removes the edit; a damaged file is set aside rather than overwritten.
- [ ] Implement with a write to a temporary file, then a rename.

### Task 7: Screens

**Files:** Create `MainActivity.kt`, `ui/Theme.kt`, `ui/TricksScreen.kt`, `ui/TrickScreen.kt`, `ui/EditScreen.kt`, `ui/GlossaryScreen.kt`, `ui/Clip.kt`; Test `androidTest/FlowTest.kt`

- [ ] Write failing device tests: searching `b twist` and tapping the first result shows Butterfly Twist with its greenlights; tapping Butterfly Kick opens it and Back returns; the Inside category lists Butterfly tricks and no Corkscrew; `cork` inside Inside offers all categories; an edited cue is shown after Back and after a restart; the glossary shows Hyper.
- [ ] Implement the screens as sketched in the spec.
- [ ] Look at every screen on the emulator, light and dark, and at the largest text size.

### Task 8: Release

**Files:** Create `README.md`, signing setup from `keystore.properties`

- [ ] Build the minified release, install it over an earlier build with an edited greenlight, and check the edit is kept.
- [ ] Check the APK's permissions, its size, and that clips play with the network off.
