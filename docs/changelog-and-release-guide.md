# Changelog & Automated Release Notes Guide

> **Purpose:** Reference guide for formatting [`CHANGELOG.md`](../CHANGELOG.md) so [`.github/workflows/release.yml`](../.github/workflows/release.yml) automatically extracts clean, accurate release notes whenever a new version of **Kcalio** is published on GitHub Releases.

---

## 1. Quick Copy-Paste Template

```markdown
## [Unreleased]

### Added
- Describe a new user-facing feature.

### Changed
- Describe a change to existing behavior.

### Fixed
- Describe a bug fix.

## [1.1] - 2027-01-15

### Added
- Feature shipped in v1.1.

### Fixed
- Bug fixed in v1.1.
```

And at the bottom of `CHANGELOG.md`, keep the reference links updated:

```markdown
[Unreleased]: https://github.com/VGITA777/Kcalio/compare/v1.1...HEAD
[1.1]: https://github.com/VGITA777/Kcalio/compare/v1.0...v1.1
[1.0]: https://github.com/VGITA777/Kcalio/releases/tag/v1.0
```

---

## 2. Formatting Rules for `release.yml`

### Version Headings (`## ...`)
The extractor looks for **level-2 Markdown headings (`## `)** outside fenced code blocks and HTML comments, and compares the heading's version token literally against `versionName` in [`app/build.gradle.kts`](../app/build.gradle.kts) (ignoring an optional leading `v`/`V` before a digit).

| Format | Example | Extracted for `versionName = "1.1"`? |
| :--- | :--- | :---: |
| Standard Keep a Changelog *(recommended)* | `## [1.1] - 2027-01-15` | Yes |
| With `v` / `V` prefix | `## [v1.1] - 2027-01-15` | Yes |
| With inline link | `## [1.1](https://github.com/VGITA777/Kcalio/compare/v1.0...v1.1) - 2027-01-15` | Yes |
| Without brackets | `## 1.1 - 2027-01-15` or `## v1.1 (2027-01-15)` | Yes |
| Prerelease / build metadata | `## [1.2.0-beta.1] - 2027-02-01` *(for `versionName = "1.2.0-beta.1"`)* | Yes |
| Unreleased section | `## [Unreleased]` or `## Unreleased` | Fallback only *(see Section 3)* |
| Different version string | `## [1.1.0] - 2027-01-15` *(when `versionName = "1.1"`)* | **No** *(exact literal match)* |
| Wrong heading level | `### [1.1] - 2027-01-15` or `# [1.1]` | **No** *(must be `## `)* |
| Extra word before version | `## Release 1.1 - 2027-01-15` | **No** *(version must be first token)* |

> **Tip on `versionName`:** Keep `versionName` in `app/build.gradle.kts` without a leading `v` using only `[A-Za-z0-9._+-]` characters (for example `"1.1"`, `"1.1.1"`, or `"1.2-beta.1"`). The workflow automatically creates tag `v${versionName}` (for example `v1.1`) and marks tags containing `-` as GitHub **Pre-releases**.

### Section Categories (`### ...`)
Inside a release section, group items with standard [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) level-3 headings (omit any heading that has no items):

- `### Added` — New features or capabilities.
- `### Changed` — Changes in existing behavior, UI, or defaults.
- `### Deprecated` — Features slated for removal in a future release.
- `### Removed` — Removed features or options.
- `### Fixed` — Bug fixes.
- `### Security` — Security or privacy hardening fixes.

### What `release.yml` Automatically Cleans & Appends
- **Section boundaries:** Everything from the matched `## ` heading up to the next `## ` (or `# `) heading is extracted. The `## [1.1] - ...` heading line itself is excluded because GitHub Releases already displays the title `Kcalio v1.1`.
- **Bottom reference links:** Trailing Markdown link definitions (`[Unreleased]: https://...`, `[1.0]: https://...`) at the bottom of the file are automatically stripped so they never leak into the oldest release's notes. Inside release bullets, use inline links with full URLs (`[label](https://...)`) rather than bottom reference links or repo-relative paths.
- **HTML comments:** `<!-- ... -->` comments outside fenced code blocks and inline code spans are stripped automatically.
- **Code fences:** Fenced code blocks (`` ``` `` or `~~~`) are preserved verbatim, even if they contain `##` lines or `<!-- ... -->`.
- **Full Changelog link:** If a previous published release exists and your section does not already mention `Full Changelog` or `/compare/`, the workflow automatically appends (comparing stable releases against the latest prior stable release when available, and pre-releases against the latest prior published release):
  ```markdown
  **Full Changelog**: https://github.com/VGITA777/Kcalio/compare/<prev_tag>...<release_tag>
  ```
- **Line endings & BOM:** Both LF (`\n`) and Windows CRLF (`\r\n`) line endings, as well as an optional UTF-8 BOM, are supported.

---

## 3. How `release.yml` Selects Release Notes

When `.github/workflows/release.yml` builds a release for `versionName` (e.g. `1.1` → tag `v1.1`), it resolves release notes in this exact priority order:

1. **Exact version section (`## [1.1]`)**
   - If found and non-empty, its contents are published via `gh release create --notes-file`.
   - If `## [1.1]` exists in `CHANGELOG.md` **but is empty** (or contains only HTML comments, horizontal rules, or empty `###` subheadings), the workflow logs a `::warning::` and falls back to GitHub's `--generate-notes` — it will **not** borrow from `[Unreleased]`.
2. **Non-empty `## [Unreleased]` fallback**
   - Only checked when **no** `## [1.1]` heading exists yet in `CHANGELOG.md`.
   - If `## [Unreleased]` has substantive notes, the workflow uses them and logs a `::warning::` noting that no `[1.1]` section was found and `[Unreleased]` is being used.
3. **GitHub auto-generated notes fallback (`--generate-notes`)**
   - Used if `CHANGELOG.md` is missing, or if neither a matching version section nor a non-empty `[Unreleased]` section exists.
   - The workflow will **never** republish an older release's section (e.g. `## [1.0]`) for a newer version.

*(Note: If a GitHub Release for `v1.1` already exists but was missing its `.apk`/`.sha256` assets, `release.yml` only uploads the missing assets and preserves the existing release notes.)*

---

## 4. Step-by-Step Release Checklist

1. **While developing:** Add short, user-facing bullets under `## [Unreleased]` in [`CHANGELOG.md`](../CHANGELOG.md).
2. **When ready to release (e.g. `1.1`):**
   - Move the items under `## [Unreleased]` into a new `## [1.1] - YYYY-MM-DD` section directly below `## [Unreleased]`.
   - Leave `## [Unreleased]` empty at the top for future changes.
   - Update the bottom comparison links (`[Unreleased]` and `[1.1]`).
3. **Bump Android version in [`app/build.gradle.kts`](../app/build.gradle.kts):**
   - Increment `versionCode` (must be strictly greater than the previous GitHub Release's `versionCode`).
   - Update `versionName` to match the `CHANGELOG.md` heading (e.g. `"1.1"`).
4. **(Optional) Dry-run preview:**
   - In GitHub → **Actions** → **Release APK** → **Run workflow** (`workflow_dispatch`), run a manual build.
   - It builds the signed APK artifact **without publishing a GitHub Release** and renders a **Release notes preview** right in the workflow summary so you can inspect the exact extracted Markdown.
5. **Publish:** Commit and push to `master`. The workflow runs unit tests, builds and signs both `full` and `foss` APKs with JDK 21, verifies package metadata and signing certificate parity, extracts your `CHANGELOG.md` section, and publishes `Kcalio v1.1` automatically.

---

## 5. Writing Good Release Notes

- **Write for Kcalio users, not git history:** Explain what changed for the person using the app (*"Fixed calorie ring rounding when logging fractional grams"*) rather than internal class names.
- **Skip invisible noise:** Formatting tweaks, test refactors, or CI adjustments don't need bullets unless they affect users or contributors downloading releases.
- **Keep bullets scannable:** One concise sentence per bullet; group related tweaks into a single bullet when appropriate.
