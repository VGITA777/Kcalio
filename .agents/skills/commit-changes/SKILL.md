---
name: commit-changes
description: >-
  Groups changed files into logical commits with Kcalio's commit message format
  (feat:, fix:, ref:, <type>(<scope>):) while keeping CHANGELOG.md written in
  plain, non-technical language for everyday app users and aligned with
  docs/changelog-and-release-guide.md for automated GitHub Release notes
  (.github/workflows/release.yml). Use whenever the user asks to commit changes,
  prepare or split commits, track recent updates in CHANGELOG.md, or cut a
  release commit. Do not use for general code edits when the user has not asked
  to commit or update release notes.
---

# Commit Changes & Update Kcalio Release Notes

Use this workflow whenever committing changes in Kcalio so user-facing updates
are accurately tracked in [`CHANGELOG.md`](../../../CHANGELOG.md) in **plain,
non-technical language that everyday Kcalio users can easily understand**, and
extracted cleanly by [`.github/workflows/release.yml`](../../../.github/workflows/release.yml).

> **Two different audiences:**
> - **Git commit messages** are for developers — put technical details (classes, libraries, flags, build/test internals) there.
> - **`CHANGELOG.md` (and GitHub Releases)** is for non-technical people using Kcalio on their phone — write only about what changed for them in clear, everyday words.

## Step 1: Read Authoritative Docs & Inspect Repository State

Before modifying `CHANGELOG.md` or staging files, read and inspect:

1. **Authoritative changelog & release rules:**
   [`docs/changelog-and-release-guide.md`](../../../docs/changelog-and-release-guide.md)
   Always defer to this file for structural formatting and release extraction rules, and apply Step 3 below for Kcalio's plain-language writing standard.
2. **Current changelog & app version:**
   [`CHANGELOG.md`](../../../CHANGELOG.md) and [`app/build.gradle.kts`](../../../app/build.gradle.kts) (`versionCode` and `versionName`).
3. **Current branch, changes, and recent commit style:**
   Run in the repo root:
   ```powershell
   git branch --show-current
   git status -s
   git diff --stat
   git diff --cached --stat
   git log -n 20 --oneline
   ```
   Inspect the full diff (`git diff`, `git diff --cached`, and any newly created files belonging to the task) so both commit grouping and changelog bullets reflect what actually changed.

## Step 2: Plan Logical Commit Groups & Commit Mode

1. **Group changed files into cohesive, logical commits:**
   - Do **not** dump unrelated edits into one monolithic commit. Partition changed and untracked files by concern/responsibility so each commit is self-contained and easy to review:
     - Keep a feature or fix together with its directly tied resources (`strings.xml`, drawables), navigation wiring, docs, and targeted unit tests (e.g. a new settings screen + its parity test + strings in one `feat(settings):` or `feat(privacy):` commit).
     - Split distinct concerns into separate commits: e.g. `chore:` / `chore(deps):` / `build:` / `.gitignore` changes separate from `feat:`/`fix:`/`ref:` changes; `fix(core):` separate from `fix(ui):`; standalone doc updates (`docs:`) or broad test overhauls (`test(unit):`, `test(androidTest):`) separate from feature commits.
     - Order commits cleanly (prerequisites like dependencies, build config, or `.gitignore` first; then `feat`/`fix`/`perf`/`ref`; then standalone `test`/`docs`/`chore`; release version bump + changelog cut last if releasing).
   - **Exclude** files that must never be committed unless explicitly requested:
     - Release secrets or local configs (`*.jks`, `*.keystore`, `keystore.properties`, `local.properties`)
     - IDE workspace noise (`.idea/*`)
     - Unrelated work-in-progress files outside the user's request
   - If a single file mixes two unrelated changes, note it and either separate the hunks carefully or confirm with the user before committing.

2. **Determine commit mode:**
   - **Development commit(s) (default):**
     - Keep `versionCode` and `versionName` in `app/build.gradle.kts` untouched unless the user explicitly asks to cut a release.
     - Update `## [Unreleased]` in `CHANGELOG.md` **only** for commit groups that change something an everyday Kcalio user will notice or benefit from (see Step 3's User-Impact Gate), and stage `CHANGELOG.md` together with that commit. Leave `CHANGELOG.md` untouched for non-user-facing commits (skills, GitHub Actions, `.gitignore`, repo docs/license/README, test-only, or pure refactors).
   - **Release commit** *(only when the user asks to prepare/cut a release, OR `app/build.gradle.kts` already has a newly bumped `versionName` without an existing `v<versionName>` release)*:
     - Follow the **Step-by-Step Release Checklist** in [`docs/changelog-and-release-guide.md`](../../../docs/changelog-and-release-guide.md) (Section 4):
       1. Verify `versionName` uses only `[A-Za-z0-9._+-]` without a leading `v` (note: a `-` marks a GitHub Pre-release) and `versionCode` is strictly greater than the previous release's `versionCode`.
       2. Move all items under `## [Unreleased]` (plus any new user-facing changes in this commit) into `## [<versionName>] - YYYY-MM-DD` directly below `## [Unreleased]`, where `<versionName>` matches `app/build.gradle.kts` **literally** (e.g. `1.1`, not `1.1.0`).
       3. Review every bullet in `## [<versionName>]` against Step 3's plain-language rules and rewrite anything that still reads too technical for non-technical app users.
       4. Leave `## [Unreleased]` empty at the top with no dangling empty `###` subheadings.
       5. Ensure `## [<versionName>]` is **non-empty** (an empty matching version section makes `release.yml` fall back to GitHub auto-generated notes instead of `[Unreleased]`).
       6. Update the bottom reference links (`[Unreleased]` and `[<versionName>]`) using full `https://github.com/VGITA777/Kcalio/...` URLs.

## Step 3: Update `CHANGELOG.md` (Plain-Language, User-Facing Changes Only)

Follow [`docs/changelog-and-release-guide.md`](../../../docs/changelog-and-release-guide.md) Sections 1, 2, and 5, plus Kcalio's plain-language rules below:

1. **Apply the User-Impact Gate before touching `CHANGELOG.md`:**
   - **Update `CHANGELOG.md` ONLY when a non-technical person using Kcalio will notice or benefit from the change:**
     - New or updated features, screens, buttons, themes, settings, bundled foods, or in-app info/legal pages (e.g. **Privacy policy**, **Terms of use & disclaimer**).
     - Bug fixes that stop crashes, correct calorie/macro/weight numbers, fix search, prevent lost entries, or resolve visual/layout issues.
     - Noticeable speed, smoothness, battery, or app-size improvements (e.g. faster startup, smaller download, smoother scrolling).
     - Privacy or security improvements that better protect the user's diary data, backups, or Gemini API key.
     - Compatibility or behavior changes users should know about (e.g. minimum Android version changed, permission changes, backup/export changes).
   - **Do NOT update `CHANGELOG.md` for developer-only, repo, CI, or behind-the-scenes changes** (unless the user explicitly asks to log them):
     - Creating or editing agent skills, rules, or `.agents/` config
     - Adding or updating GitHub Actions workflows (`.github/workflows/*`), CI, release automation, or changelog tooling
     - `.gitignore`, IDE files, local scripts, or repo-only files (`README.md`, `LICENSE`, badges, `docs/*`, guides)
     - Formatting tweaks, comment-only changes, logging cleanup, dependency bumps with no visible app effect, pure internal refactors (`ref:`), or test-only changes (`test:`)
     - *Build/dependency exception:* If a build, dependency, or database change genuinely improves what users experience (such as a smaller/faster app or fixing a crash), log **only** that user-facing outcome in plain words — never mention the underlying tool, library, or build setting.
   - If a commit has no user-facing impact, **skip Steps 3 and 4** for that commit and briefly note in your summary that `CHANGELOG.md` was left unchanged.

2. **Place bullets under the right Keep a Changelog category** (standard order; omit empty headings):
   - `### Added` — New things users can do or see
   - `### Changed` — Improvements or updates to existing features, speed, or design
   - `### Deprecated` — Features planned for removal in a future update
   - `### Removed` — Features or options that were removed
   - `### Fixed` — Crashes, glitches, or incorrect behavior that were resolved
   - `### Security` — Improvements that keep user data, privacy, or API keys safer

3. **Write in plain, non-technical language for everyday Kcalio users:**
   - **Pass the "friend test":** Write as if explaining the update to a non-technical friend who uses Kcalio on their phone to track calories. Explain **what changed for them** (what they can now do, what got faster/safer, or what problem was fixed), not *how* it was implemented.
   - **Never include developer jargon, library names, or implementation details:**
     - *No code or architecture terms:* class/method/function names, `ViewModel`, `Room`, `SQLite`, `FTS` / `FTS5`, `SavedStateHandle`, `Compose`, `Coroutines`, `FLAG_SECURE`, `recomposition`, `serialization`, `reconciliation`, `fail closed`, `bounded state`, `warm-up`, `Markdown-driven reader`, `lifecycle`, `exception`, `stack trace`.
     - *No build, tooling, or library names:* `R8`, `ProGuard`, `Gradle`, `Kotlin`, `Ktor`, `Tink`, `Android Keystore`, `ML Kit`, `GenAI`, `SDK`, `minSdk`/`targetSdk`, `APK` (say "app" or "app download"), `SHA-256`, `CI`, `GitHub Actions`, `GitHub Releases`, `build time`, `release builds`, `debug/verbose logs`, `HTTP redirects`.
     - *No repo filenames, paths, or inline code spans (`` `...` ``):* Never reference repo files (`TERMS_OF_USE.md`, `PRIVACY_POLICY.md`, `README.md`, `CHANGELOG.md`, `LICENSE`, `strings.xml`, `build.gradle.kts`) or wrap terms in backticks inside changelog bullets.
     - *No developer acronyms:* Avoid `BYOK` (write "your own Gemini API key"), `UI`/`UX` (write "screen", "layout", or "design"), `HTTP`/`SSL`/`TLS`, `REST`, `SQL`, `NPE`, `ANR`, `OOM`. Only use technical-sounding words if they appear literally in Kcalio's own screens (such as **Gemini API key**, **CSV**, **JSON**, **Android**, **Dark mode**).
   - **Use Kcalio's in-app screen and button labels in bold:** e.g. **Settings → About**, **Privacy policy**, **Terms of use & disclaimer**, **Copy yesterday**, **Diary**, **Stats**.
   - **Keep bullets short, simple, and scannable:**
     - Aim for **one clear sentence (~10–25 words)** per bullet. Avoid long run-on sentences packed with multiple technical clauses.
     - When several internal hardenings or tweaks serve one user goal, summarize them into a single plain, reassuring sentence describing the user benefit.
     - Start with simple everyday verbs ("Added...", "Made...", "Fixed an issue where...", "Improved...", "Protected...").
   - **Before → After Translation Examples:**
     - ❌ *"Enabled full-app R8 optimization for smaller, faster release builds while preserving ML Kit GenAI and Ktor serialization support and stripping verbose/debug log calls."*
       ✅ *"Made the app smaller to download and faster to run."*
     - ❌ *"Bounded food search queries and guarded catalog, custom food, diary, and AI reconciliation searches against SQLite full-text errors so unusual or very long search input never breaks search results."*
       ✅ *"Fixed an issue where typing very long text or unusual symbols into food search could stop search from working."*
     - ❌ *"Hardened AI meal estimation by disabling HTTP redirects on cloud Gemini requests, enforcing response size and item/field caps for both cloud Gemini and on-device Gemini Nano, failing closed if AI preferences fail to load, and bounding saved meal review state."*
       ✅ *"Made AI meal estimation safer and more reliable when scanning meal descriptions and photos."*
     - ❌ *"Protected the Gemini API key settings screen from screenshots and app-switcher previews, masked key input completely with autocorrect disabled, reset visibility on pause or navigation, and wiped unsaved key drafts and undo history on save, clear, or exit."*
       ✅ *"Added stronger privacy protections for your Gemini API key: the key screen blocks screenshots and recent-apps previews, hides typed characters, and clears unsaved text when you leave."*
     - ❌ *"Unified the in-app **Privacy policy** and **Terms of use & disclaimer** screens on a shared Markdown-driven reader generated from `PRIVACY_POLICY.md` and `TERMS_OF_USE.md` at build time, with background warm-up when opening Settings."*
       ✅ *"Made the **Privacy policy** and **Terms of use & disclaimer** pages load faster with a cleaner, consistent layout."*
     - ❌ *"Added `CHANGELOG.md` and automated GitHub Release notes extraction..."* / *"Linked `README.md` directly to GitHub Releases..."*
       ✅ *(Omit completely — repo/automation change, not a change inside the app.)*
   - **Deduplicate & keep `release.yml` formatting clean:**
     - Check existing bullets under `## [Unreleased]` first so you refine or merge overlapping items instead of duplicating them.
     - Inside bullets, use inline full `https://...` URLs only — never bottom reference links or repo-relative paths (bottom link definitions are stripped by `release.yml`, and relative paths break on GitHub Releases).
     - Do not add a manual `**Full Changelog**` line; `release.yml` appends it automatically when publishing.

## Step 4: Validate Changelog & Preview Extracted Release Notes

Whenever `CHANGELOG.md` was modified (or when cutting a release), run the local validation helper ([`validate-changelog.cjs`](./scripts/validate-changelog.cjs)), which mirrors `.github/workflows/release.yml`'s exact extraction rules and checks `[Unreleased]` / the upcoming release section for plain-language readability:

```powershell
# For regular development commits:
node .agents/skills/commit-changes/scripts/validate-changelog.cjs

# For release commits (strict check on version bump, exact section, empty [Unreleased], and compare links):
node .agents/skills/commit-changes/scripts/validate-changelog.cjs --release
```

Optional flags:
- `--version <X.Y>`: preview extraction for a planned target version before bumping `app/build.gradle.kts`.
- `--check-all-readability`: also run plain-language readability checks across older historical release sections.

Fix any reported errors or warnings — including empty `###` headings, relative/reference links inside bullets, version mismatch, missing compare links, non-incremented `versionCode`, **and any `[plain-language]` warnings** (inline code spans, filenames, technical jargon, or overly dense bullets) — and re-run until clean.

## Step 5: Verify Build/Tests & Stage One Group at a Time

1. **Tests (when app code changed):**
   - If Kotlin/Android code changed and unit tests were not already run in the current session, run `.\gradlew.bat :app:testDebugUnitTest` (or confirm with the user if skipping). Always run unit tests before a release commit, as `release.yml` executes `:app:testDebugUnitTest` on CI.
2. **Stage only the current logical commit group explicitly:**
   - Repeat Steps 3–6 for each planned logical commit group in order.
   - Use explicit paths (`git add <file1> <file2> CHANGELOG.md ...`). Never run blind `git add -A` or `git add -f`.
   - Double-check `git status -s` and `git diff --cached --stat` before every commit to confirm only that group's files are staged (no secrets, `.idea/*`, or files belonging to another commit group).

## Step 6: Commit & Report

1. **Format every commit message to match Kcalio's history:**
   - **Keep technical details in commits, not `CHANGELOG.md`:** Commit subjects and bodies are for developers and should concisely capture technical changes (class/method names, flags, build/test details), whereas `CHANGELOG.md` stays plain and non-technical for app users.
   - **Header formats** (check `git log -n 20 --oneline` to stay consistent with existing scopes and phrasing):
     - Unscoped: `<type>: <imperative lowercase summary>` (e.g. `feat: ...`, `ref: ...`, `fix: ...`, `docs: ...`, `chore: ...`)
     - Scoped: `<type>(<scope>): <imperative lowercase summary>` (e.g. `feat(privacy): ...`, `fix(core): ...`, `perf(diary): ...`, `ref(settings): ...`)
   - **Types:**
     - `feat` — new user-facing feature or screen
     - `fix` — bug fix or hardening fix
     - `ref` — code refactoring without changing external behavior
     - `perf` — performance or startup/render optimization
     - `docs` — documentation updates (`README.md`, `docs/*`, guides)
     - `test` — unit or instrumented test additions/fixes
     - `chore` — maintenance, `.gitignore`, dependency updates, cleanup
     - `ci` / `build` — GitHub Actions workflows, Gradle/signing/release build config
   - **Common scopes in Kcalio** (omit scope when the change is repo-wide or self-evident):
     `diary`, `stats`, `catalog`, `settings`, `goal`, `nav`, `privacy`, `ai`, `core`, `ui`, `platform`, `release`, `deps`, `unit`, `androidTest`.
   - **Reference examples from Kcalio's `git log`:**
     - `feat(privacy): add Privacy Policy document, in-app screen, and parity tests`
     - `fix(core): guard zero-kcal weekly buckets, portion validation, and Nano error codes`
     - `perf(diary): optimize mount cost and cache wavy ring paths`
     - `ref(settings): extract shared external link row component`
     - `docs: link README to GitHub Releases`
     - `chore(deps): add androidx.exifinterface and update navigation3 and test libs`
     - `ci(release): extract release notes from CHANGELOG.md and add release guide`
     - `chore: ignore .scratch directory`
   - Keep the subject concise (~50–72 chars), imperative mood, lowercase start, no trailing period. For multi-part commits, add a concise `- ` bulleted body.
   - In Windows PowerShell 5.1, pass multi-line messages using repeated `-m` flags (avoid bash heredocs):
     ```powershell
     git commit -m "feat(diary): add quick portion presets" -m "- Add quick-select gram presets in the meal sheet`n- Update CHANGELOG.md under [Unreleased]"
     ```
2. **Verify every commit (and final state after all groups):**
   ```powershell
   git log -n <commit-count> --stat
   git status -s
   ```
   Report each created commit hash, subject, grouped files, and any `CHANGELOG.md` updates (or why `CHANGELOG.md` was skipped for non-user-facing commits).
3. **Do not push unless explicitly requested:**
   - Pushing a bumped `versionName` + `versionCode` to `master` immediately triggers `.github/workflows/release.yml` to build, sign, and publish a live GitHub Release.
   - When preparing a release, remind the user they can run **Actions -> Release APK -> Run workflow (`workflow_dispatch`)** first for a dry-run APK build and release-notes preview without publishing.
