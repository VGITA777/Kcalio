# Changelog

All notable changes to **Kcalio** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

<!--
Formatting guide for automated GitHub Release notes (.github/workflows/release.yml):
- Log upcoming user-facing changes under `## [Unreleased]` using `### Added`, `### Changed`, `### Fixed`, `### Removed`, etc.
- Before releasing, move items into `## [X.Y] - YYYY-MM-DD` matching `versionName` in `app/build.gradle.kts`, and update the bottom compare links.
- Full rules & release checklist: docs/changelog-and-release-guide.md
-->

## [Unreleased]

## [1.0.2] - 2026-12-30

### Fixed
- Fixed an issue where supported Android devices could incorrectly report that on-device Gemini Nano is not supported.

## [1.0.1] - 2026-12-30

### Added
- Added an in-app **Terms of use & disclaimer** screen under **Settings → About** (`TERMS_OF_USE.md`) covering health disclaimers, nutrition and AI accuracy limits, assumption of risk, local backups, and GPLv3 licensing, with cross-navigation to and from the **Privacy policy** screen.
- Licensed Kcalio under the GNU General Public License v3.0 (`LICENSE`).
- Added `CHANGELOG.md` and automated GitHub Release notes extraction from the matching changelog section.

### Changed
- Unified the in-app **Privacy policy** and **Terms of use & disclaimer** screens on a shared Markdown-driven reader generated from `PRIVACY_POLICY.md` and `TERMS_OF_USE.md` at build time, with background warm-up when opening Settings and updated cross-references in `PRIVACY_POLICY.md` and `README.md`.
- Linked `README.md` directly to GitHub Releases and added a GPLv3 license badge and section.
- Enabled full-app R8 optimization for smaller, faster release builds while preserving ML Kit GenAI and Ktor serialization support and stripping verbose/debug log calls.

### Fixed
- Bounded food search queries and guarded catalog, custom food, diary, and AI reconciliation searches against SQLite full-text errors so unusual or very long search input never breaks search results.

### Security
- Hardened AI meal estimation by disabling HTTP redirects on cloud Gemini requests, enforcing response size and item/field caps for both cloud Gemini and on-device Gemini Nano, failing closed if AI preferences fail to load, and bounding saved meal review state.
- Protected the Gemini API key settings screen from screenshots and app-switcher previews, masked key input completely with autocorrect disabled, reset visibility on pause or navigation, and wiped unsaved key drafts and undo history on save, clear, or exit.

## [1.0] - 2026-12-30

### Added
- Offline-first daily nutrition diary across Breakfast, Lunch, Dinner, and Snacks with a live calorie progress ring, quick-add entry, one-tap *Copy yesterday*, and daily body weight logging with 7-day rolling averages.
- Bundled offline food catalog with 8,400+ USDA and Philippine foods, favorites, recents, and custom foods with custom serving units.
- Statistics and trend charts across 7D, 14D, 30D, and 90D timeframes for calories, streaks, macro splits, meal distribution, and body weight.
- Optional AI meal estimation from text or meal photos using your own Gemini API key (BYOK, encrypted at rest with Android Keystore + Tink) with on-device Gemini Nano fallback and mandatory review before logging.
- Flexible daily calorie and macro goals (Mifflin-St Jeor timeframe calculator or manual targets) and Material 3 themes (Light/Dark mode, Dynamic Color on Android 12+, and curated palettes).
- Local SQLite database backup and restore alongside key-free JSON and CSV exports.
- In-app Privacy Policy viewer and automated signed APK release workflow.

[Unreleased]: https://github.com/VGITA777/Kcalio/compare/v1.0.2...HEAD
[1.0.2]: https://github.com/VGITA777/Kcalio/compare/v1.0.1...v1.0.2
[1.0.1]: https://github.com/VGITA777/Kcalio/compare/v1.0...v1.0.1
[1.0]: https://github.com/VGITA777/Kcalio/releases/tag/v1.0
