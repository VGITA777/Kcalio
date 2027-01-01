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
- **Optional Multi-Provider AI Meal Estimation (BYOK & Local)** — Describe a meal in plain text or attach a photo to estimate portions and macros using pure open-source Ktor + OkHttp with your choice of **Google Gemini**, **OpenAI**, **Anthropic Claude**, **OpenRouter**, **Groq**, **Ollama (Local)**, or any **Custom Endpoint** (Gemini, OpenAI-compatible, or Anthropic protocols). In the `full` build, you can also enable **on-device Gemini Nano** fallback. You always review and edit every estimate before anything is logged.
- **Flexible Goals & Material 3 Themes** — Calculate daily targets with a Mifflin-St Jeor timeframe plan (lose, maintain, or gain) or set manual macros. Personalize the app with Light/Dark mode, Dynamic Color (Android 12+), and curated palettes (*Botanical Sage, Terracotta Harvest, Coastal Slate, Plum Orchard*).
- **True Data Ownership** — Zero backend servers. Back up and restore your full `.sqlite` database anytime, or export your diary and weight history to **JSON** and **CSV** (always excluding API keys and Tink keysets).

---

## Build Flavors (`full` vs `foss`)

Kcalio ships in two flavors with identical core features (offline diary, food catalog, barcode & label scanner, charts, themes, backups, and multi-provider BYOK / local AI). The only difference is optional on-device **Gemini Nano** support:

- **`full`** (`Kcalio-v<version>.apk`) — The standard build for most Android users. Includes everything in `foss` **plus** optional on-device **Gemini Nano** meal estimation (with `Auto` fallback) powered by Google's ML Kit and Android AICore on supported devices.
- **`foss`** (`Kcalio-v<version>-foss.apk`) — The 100% open-source, Google-free build for privacy-focused or de-Googled devices. Contains zero proprietary Google libraries (no ML Kit, GMS, Firebase, or DataTransport) and omits on-device Gemini Nano, while keeping all cloud BYOK and local AI (such as Ollama) features.

Both flavors share `applicationId = "com.kcalio.app"` and the same release signing key, so they cannot be installed side-by-side and you can switch between official GitHub Release builds while keeping your data.

| Flavor | APK | Proprietary Google Dependencies | AI Capabilities |
| :--- | :--- | :--- | :--- |
| **`full`** | `Kcalio-v<version>.apk` | Includes `com.google.mlkit:genai-prompt` & `genai-schema` for Android AICore | All multi-provider BYOK & local AI **plus** optional on-device **Gemini Nano** inference and `Auto` failover |
| **`foss`** | `Kcalio-v<version>-foss.apk` | **None** (zero `com.google.mlkit`, `com.google.android.gms`, `com.google.android.datatransport`, or `com.google.firebase`; `DependencyInfoBlock` omitted) | Multi-provider BYOK (Gemini, OpenAI, Anthropic, OpenRouter, Groq, Ollama Local, Custom endpoints) over open-source Ktor + OkHttp |

---

## Privacy & Security First

Kcalio has **no developer backend, no sign-up, and no ads**. Everything is stored locally on your device, per-provider API keys are encrypted at rest in `encrypted_api_key.pb` using Android Keystore + Tink (`AES256-GCM`), HTTP redirects are disabled, and cleartext `http://` is blocked fail-closed unless **Allow local HTTP** is enabled for verified loopback/private LAN/ULA/`.local` endpoints.

Read the full [Privacy Policy](PRIVACY_POLICY.md) and [Terms of Use & Health Disclaimer](TERMS_OF_USE.md) for complete details.

---

## Download

Get the latest signed Android APKs (`Kcalio-v<version>.apk` for `full` and `Kcalio-v<version>-foss.apk` for `foss`, along with `.sha256` checksums) from [GitHub Releases](https://github.com/VGITA777/Kcalio/releases). See [Build Flavors](#build-flavors-full-vs-foss) above if you are unsure which APK to pick.

**Requirements:** Android 11+ (API 30+).

---

## Build & Verify from Source

**Requirements:** Android 11+ (API 30+), JDK 21+, Android Studio (or Gradle CLI).

```bash
git clone https://github.com/VGITA777/Kcalio.git
cd Kcalio

# Verify 100% FOSS dependency hygiene (zero ML Kit / GMS / Firebase / DataTransport)
./gradlew :app:verifyFossDependencies :app:dependencies --configuration fossReleaseRuntimeClasspath --console=plain

# Run unit tests for both flavors
./gradlew :app:testFossDebugUnitTest :app:testFullDebugUnitTest

# Build APKs (debug or release; release builds are unsigned by default when no keystore is configured)
./gradlew :app:assembleFossDebug :app:assembleFullDebug
./gradlew :app:assembleFossRelease :app:assembleFullRelease

# Optional: build a locally installable debug-signed release APK without keystore.properties
./gradlew :app:assembleFossRelease -PdebugSignRelease=true
```

---

## Data, Font & Reproducibility Licenses

See [docs/DATA_LICENSES.md](docs/DATA_LICENSES.md) for licensing and reproducibility details covering:
- **USDA FoodData Central** Foundation Foods & SR Legacy datasets (CC0 1.0)
- **Curated Philippine Foods** (`scripts/data/philippine-foods.json`, GPLv3)
- **Reproducible catalog builder** (`scripts/build-catalog-db.cjs`)
- **Bundled fonts** (`fraunces.ttf`, `google_sans_code.ttf`, `google_sans_flex.ttf` under SIL OFL 1.1)

---

## License

Copyright (C) 2026 VGITA777

Kcalio is free software licensed under the [GNU General Public License v3.0](LICENSE). See [LICENSE](LICENSE) for full details.
