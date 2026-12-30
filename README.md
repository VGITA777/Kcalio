![Kcalio](app/src/main/res/mipmap-xhdpi/ic_launcher_round.png)

# Kcalio

**A clean, private, offline-first calorie and macro tracker for Android.**

No accounts. No subscriptions. No ads. Your nutrition data stays on your device.

[![Latest Release](https://img.shields.io/github/v/release/VGITA777/Kcalio?label=Release&logo=github)](https://github.com/VGITA777/Kcalio/releases)
[![Android 11+](https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white)](https://github.com/VGITA777/Kcalio)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](https://github.com/VGITA777/Kcalio)
[![Offline First](https://img.shields.io/badge/Storage-100%25%20Local-2E6F40)](PRIVACY_POLICY.md)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

---

## Screenshots

| Daily Diary | Statistics | Food Catalog | Goals & Themes |
| :---: | :---: | :---: | :---: |
| ![Daily Diary](docs/screenshots/diary.png) | ![Statistics](docs/screenshots/stats.png) | ![Food Catalog](docs/screenshots/foods.png) | ![Goals and Themes](docs/screenshots/settings.png) |
| ![Daily Diary Dark](docs/screenshots/diary-dark.png) | ![Statistics Dark](docs/screenshots/stats-dark.png) | ![Food Catalog Dark](docs/screenshots/foods-dark.png) | ![Goals and Themes Dark](docs/screenshots/settings-dark.png) |

---

## Why Kcalio?

Most calorie trackers lock basic tools behind subscriptions, require an account, or clutter your day with ads. **Kcalio** is built to be fast, calm, and completely yours:

- **Fast Daily Diary** — Track calories, protein, carbs, and fat across Breakfast, Lunch, Dinner, and Snacks with a live progress ring, quick-add entry, one-tap *Copy yesterday*, and daily body weight logging with a 7-day rolling average.
- **8,400+ Offline Food Catalog** — Instantly search bundled USDA and Philippine foods with zero internet required. Save favorites, browse recents, and create custom foods with your own serving units.
- **Clear Trends & Charts** — Review 7D, 14D, 30D, and 90D calorie intake against your goal, streaks, macro splits, meal distribution, and body weight trends.
- **Optional AI Meal Estimation** — Describe a meal in plain text or attach a photo to estimate portions and macros using **your own Gemini API key (BYOK)** or **on-device Gemini Nano** fallback. You always review and edit every estimate before anything is logged.
- **Flexible Goals & Material 3 Themes** — Calculate daily targets with a Mifflin-St Jeor timeframe plan (lose, maintain, or gain) or set manual macros. Personalize the app with Light/Dark mode, Dynamic Color (Android 12+), and curated palettes (*Botanical Sage, Terracotta Harvest, Coastal Slate, Plum Orchard*).
- **True Data Ownership** — Zero backend servers. Back up and restore your full `.sqlite` database anytime, or export your diary and weight history to **JSON** and **CSV**.

---

## Privacy First

Kcalio has **no developer backend, no sign-up, and no ads**. Everything is stored locally on your device, and any optional Gemini API key is encrypted at rest using Android Keystore + Tink.

Read the full [Privacy Policy](PRIVACY_POLICY.md) and [Terms of Use & Health Disclaimer](TERMS_OF_USE.md) for complete details.

---

## Download

Get the latest signed Android APK (along with its SHA-256 checksum) from [GitHub Releases](https://github.com/VGITA777/Kcalio/releases).

**Requirements:** Android 11+ (API 30+).

---

## Build from Source

**Requirements:** Android 11+ (API 30+), JDK 21, Android Studio (or Gradle CLI).

```bash
git clone https://github.com/VGITA777/Kcalio.git
cd Kcalio
./gradlew :app:assembleDebug
```

---

## License

Copyright (C) 2026 VGITA777

Kcalio is free software licensed under the [GNU General Public License v3.0](LICENSE). See [LICENSE](LICENSE) for full details.
