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

## [1.1.0] - 2026-12-31

### Added
- Added support for more AI providers when estimating meals, including **Google Gemini**, **OpenAI**, **Anthropic Claude**, **OpenRouter**, **Groq**, **Ollama (Local)**, and custom servers.
- Added separate encrypted API key storage for each AI provider so switching providers keeps your saved keys intact.
- Added a fully open-source edition of Kcalio without Google AI components for privacy-focused installs.
- Added a **Scanner** for packaged food barcodes with manual entry, recent scans, optional Open Food Facts lookups, and offline caching.
- Added an offline **Nutrition label** scanner with crop and rotate controls, review before saving, and optional **Enhance with AI** when details are missing.
- Added **Scan barcode** and **Scan nutrition label** shortcuts in **Diary**, **Food catalog**, and custom foods.
- Added a **Barcode & label scanner** section in **Settings** to toggle online lookups, manage the offline label reader pack, and clear cached products.

### Changed
- Updated **Settings** so you can choose your AI provider, pick or enter a custom model, and optionally connect to a local network server.
- Updated JSON exports to include your saved barcode products and AI provider, model, and barcode lookup settings while keeping all API keys excluded.
- Updated the in-app **Privacy policy** and **Terms of use & disclaimer** pages to cover the new AI providers, barcode and label scanning, and open-source edition.

### Fixed
- Fixed an issue where reopening **Food catalog** after starring or unstarring a food could briefly flash a loading screen.

## [1.0.2] - 2026-12-30

### Fixed
- Fixed an issue where supported Android devices could incorrectly report that on-device Gemini Nano is not supported.

## [1.0.1] - 2026-12-30

### Added
- Added an in-app **Terms of use & disclaimer** page under **Settings → About**, with links to and from the **Privacy policy** page.

### Changed
- Made the **Privacy policy** and **Terms of use & disclaimer** pages load faster with a cleaner, consistent layout.
- Made the app smaller to download and faster to run.

### Fixed
- Fixed an issue where typing very long text or unusual symbols into food search could stop search from working.

### Security
- Made AI meal estimation safer and more reliable when scanning meal descriptions and photos.
- Added stronger privacy protections for your Gemini API key: the key screen blocks screenshots and recent-apps previews, hides typed characters, and clears unsaved text when you leave.

## [1.0] - 2026-12-30

### Added
- Added an offline daily **Diary** for Breakfast, Lunch, Dinner, and Snacks with a live calorie ring, **Quick add**, and one-tap **Copy yesterday**.
- Added daily **Body weight** logging with 7-day rolling averages.
- Added a built-in offline **Food catalog** with over 8,400 USDA and Philippine foods, favorites, recents, and custom foods with custom serving units.
- Added **Stats** charts across 7, 14, 30, and 90 days for calories, streaks, macros, meals, and body weight.
- Added an optional **AI meal estimator** for text or photos using your encrypted Gemini API key or on-device Gemini Nano, with review before logging.
- Added flexible daily calorie and macro goals with a guided goal calculator or manual targets.
- Added Light and Dark mode, Dynamic Color on Android 12+, and curated color themes.
- Added local backup and restore for your diary, plus JSON and CSV exports without your Gemini API key.
- Added an in-app **Privacy policy** page under **Settings → About**.

[Unreleased]: https://github.com/VGITA777/Kcalio/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/VGITA777/Kcalio/compare/v1.0.2...v1.1.0
[1.0.2]: https://github.com/VGITA777/Kcalio/compare/v1.0.1...v1.0.2
[1.0.1]: https://github.com/VGITA777/Kcalio/compare/v1.0...v1.0.1
[1.0]: https://github.com/VGITA777/Kcalio/releases/tag/v1.0
