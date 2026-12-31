# Privacy Policy for Kcalio

**Effective Date:** December 29, 2026  
**Last Updated:** December 31, 2026  
**Application:** Kcalio (`com.kcalio.app`)  
**Source Repository:** [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)

---

Kcalio is an offline-first, open-source Android nutrition and calorie tracking application. Privacy is a core architectural principle of Kcalio:

- **Zero developer backend:** Kcalio does not operate any remote servers, cloud databases, or sync services.
- **No user accounts:** You do not need to create an account, sign in, or provide an email address, phone number, or name.
- **No ads, cross-app tracking, or developer analytics:** Kcalio contains no advertising SDKs, behavioral analytics, crash-reporting telemetry, or cross-app tracking operated by the developer. *(In the `full` build flavor only, Google's bundled ML Kit GenAI Prompt SDK may send limited technical diagnostics; the `foss` build flavor omits ML Kit, GMS, Firebase, and DataTransport entirely — see Section 4.1.)*
- **Local-first storage:** Your food diary, custom foods, body weight history, goals, body metrics, and settings are stored exclusively on your device.

---

## 1. Overview

Kcalio is distributed in two build flavors sharing `com.kcalio.app`: **`foss`** (100% open-source build for F-Droid and IzzyOnDroid, omitting Google ML Kit, GMS, Firebase, DataTransport, and on-device Gemini Nano) and **`full`** (includes optional on-device Gemini Nano via ML Kit GenAI Prompt API).

Data leaves your device **only** in the following circumstances:
1. You explicitly choose to use the optional **Cloud BYOK (Bring Your Own Key)** or self-hosted **AI meal estimation** feature (or tap **Test connection** in Settings), which sends requests directly from your device to the AI provider or local endpoint you select (Google Gemini, OpenAI, Anthropic Claude, OpenRouter, Groq, Ollama Local, or a Custom endpoint);
2. You scan a barcode that is not already in your local cache while **Online barcode lookup** is enabled in Settings, which queries [Open Food Facts](https://world.openfoodfacts.org/) (`world.openfoodfacts.org`, ODbL 1.0) over HTTPS sending **only** the scanned barcode digits and a non-identifying `User-Agent` header;
3. You explicitly trigger the optional one-time download of the **PP-OCRv5 Latin** on-device OCR model pack (`ch_PP-OCRv5_det_mobile.onnx` and `latin_PP-OCRv5_rec_mobile.onnx`, Apache 2.0, ~12.1 MB) from `www.modelscope.cn` (or its verified `huggingface.co` mirror, over HTTPS with allowlisted-host redirects and SHA-256 verification) in the label scanner or Settings;
4. *(In the `full` build only)* You explicitly tap **Download Gemini Nano** in Settings to download optional on-device **Gemini Nano** model weights via Android's AICore / Google Play services;
5. *(In the `full` build only)* Google's bundled **ML Kit GenAI Prompt SDK** (`com.google.mlkit:genai-prompt`) initializes locally on process start and, when AI routing mode includes on-device Gemini Nano (`Auto` or `On-device Nano only`), performs availability checks and may transmit limited technical SDK diagnostics (device/OS/hardware info, app package/version, per-installation ML Kit identifier, and SDK status/latency/error metrics — **never** meal prompts, photos, nutrition logs, or AI outputs) over HTTPS to Google (see Section 4.1). In the **`foss`** build, ML Kit, GMS, Firebase, and DataTransport are completely absent;
6. You manually export a backup or spreadsheet (`.sqlite`, `.json`, or `.csv`) to a storage location you select; or
7. You explicitly tap an external link in Settings, in the in-app Privacy Policy screen, or in the in-app Terms of Use & Disclaimer screen to open a website in your browser.

---

## 2. Data Stored Locally on Your Device

All personal nutrition and fitness data you enter in Kcalio is stored locally inside the app's private storage on your Android device:

| Data Category | Storage Location | Specific Fields Stored | Purpose |
| :--- | :--- | :--- | :--- |
| **Food Diary Logs** | Local SQLite database (`user.db`) | Entry date (`YYYY-MM-DD`), meal slot (Breakfast, Lunch, Dinner, Snacks), food name, grams, calories, protein, carbs, fat, portion quantity and unit, optional notes (including AI portion/preparation assumptions for confirmed AI entries), provenance source (`MANUAL`, `CATALOG`, `CLOUD_BYOK`, `ON_DEVICE_NANO`, `BARCODE`, `LABEL_OCR`), optional source links (`catalog_food_id` or `custom_food_id`), creation/update timestamps, and soft-deletion timestamps (`deleted_at`) | Track daily nutrition intake, history, Undo support, and statistics |
| **Custom Foods & Favorites** | Local SQLite database (`user.db`) | Custom food name (including any confirmed AI items you choose to **Save to My Foods** and nutrition-label OCR foods), optional brand, per-100g nutrition values, custom serving units, favorite status, creation/update/archive (`deleted_at`) timestamps, and IDs + timestamps of favorited items from the bundled food catalog | Offline food search and fast meal logging |
| **Scanned Barcode Cache** | Local SQLite database (`user.db`, table `barcode_products`) | Normalized barcode (`barcode`), product `name`, `brand`, per-100g nutrition values (`kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`), provenance source (`OPEN_FOOD_FACTS`, `LABEL_OCR`, `USER_MANUAL`), `cached_at`, and `last_scanned_at` | Instant offline barcode lookups and recent-scan history without repeating network requests |
| **Barcode Serving Portions** | Local SQLite database (`user.db`, table `barcode_product_portions`) | Foreign key `barcode`, `unit_label`, `grams_per_unit`, `default_quantity`, and `sort_order` | Store serving units (such as bottle, bar, scoop, or serving) for cached barcode products |
| **Barcode–Custom Food Links** | Local SQLite database (`user.db`, table `barcode_custom_food_links`) | Normalized `barcode` and linked `custom_food_id` | Connect scanned barcodes to your saved My Foods entries when you save a scanned or OCR-created product |
| **Daily Goals & Weight History** | Local SQLite database (`user.db`) | Effective-dated calorie and macronutrient targets, goal mode (Timeframe Plan or Manual), goal direction (Lose, Maintain, Gain), optional target weight change (kg) and timeframe (weeks), body weight entries (`weight_kg`, date), update timestamps, and weight soft-deletion timestamps (`deleted_at`) | Calculate progress rings, 7-day rolling weight averages, and trend charts |
| **Goal Calculator Body Metrics** | Local Jetpack DataStore (`kcalio_preferences`) | Optional biological sex, age (years), height (cm), and activity level | Pre-fill and compute Mifflin-St Jeor BMR and TDEE calorie targets locally on-device |
| **App Preferences** | Local Jetpack DataStore (`kcalio_preferences`) | Theme mode (System/Light/Dark), color palette, AI routing mode, AI provider preset (`ai_provider_preset`), custom protocol (`ai_provider_protocol`), custom/local base URL (`ai_provider_base_url`), local HTTP opt-in (`ai_allow_local_http`), selected model ID (`ai_selected_model_id`), custom model ID, Google Search grounding toggle (Gemini protocol only), and online Open Food Facts barcode lookup toggle (`barcode_online_lookup_enabled`, default `true`) | Customize app appearance, AI provider behavior, and barcode lookup network policy |
| **Local AI Usage Counters** | Local SQLite database (`user.db`) | Timestamp, AI engine (`CLOUD_BYOK` or `ON_DEVICE_NANO`), and success/failure flag | Display local request counts in Settings. Prompts, photos, and raw AI responses are **not** stored in `ai_usage_logs` (only meal items you explicitly confirm are logged to `food_logs` and, if toggled, `custom_foods`) |
| **Per-Provider BYOK API Keys & Encryption Keyset (Optional)** | Encrypted Jetpack DataStore (`encrypted_api_key.pb`) & SharedPreferences (`kcalio_tink_keyset_prefs`) | User-provided AI provider API keys stored per preset in `keysByProvider` inside `encrypted_api_key.pb` (transparently migrating any legacy single-key Gemini slot into `GEMINI`) and the Tink AEAD keyset (`kcalio_byok_keyset`, wrapped by Android Keystore) | Authenticate direct Cloud BYOK or custom endpoint requests to your chosen AI provider |

**Non-Personal & Bundled SDK Local Files:**
- **Offline Food Catalog:** Kcalio bundles a read-only offline food database (`catalog.db`, built from USDA FoodData Central Foundation & SR Legacy datasets and curated Philippine foods) along with a single-integer revision marker (`catalog_asset_revision.txt` in Android's `noBackupFilesDir`). These files contain no personal user data.
- **Optional On-Device OCR Model Pack:** If you explicitly initiate the one-time download for Nutrition Label OCR, Kcalio stores the Apache-2.0 **PP-OCRv5 Mobile Latin** ONNX model pack (`ch_PP-OCRv5_det_mobile.onnx` and `latin_PP-OCRv5_rec_mobile.onnx`, run locally via MIT-licensed ONNX Runtime) in app-private storage at `filesDir/ocr_models/ppocr_v5_latin/`. It contains no personal user data and can be deleted anytime in **Settings → Barcode & label scanner**.
- **Google ML Kit SDK Local Storage (`full` build only):** In the `full` build flavor, the bundled Google ML Kit GenAI Prompt SDK and its `com.google.android.datatransport` library store local technical metadata in SharedPreferences (`com.google.mlkit.internal`, containing a per-installation ML Kit diagnostic identifier and model state) and a local SQLite queue (`com.google.android.datatransport.events`) used to buffer technical SDK diagnostic events prior to HTTPS upload. In the **`foss`** build flavor, these libraries and files are not present.

---

## 3. Data We Do Not Collect

The Kcalio developer does **not** collect, receive, sell, rent, or have access to any of your personal data. Specifically, Kcalio does not collect or integrate:

- Account credentials, names, email addresses, or phone numbers
- Advertising IDs or advertising networks
- First-party or third-party behavioral analytics, marketing/advertising telemetry, or automated crash-reporting SDKs *(see Section 4.1 regarding limited technical diagnostics transmitted directly to Google by the bundled ML Kit GenAI Prompt SDK in the `full` build only)*
- Precise or approximate device location (GPS, Wi-Fi, or cell tower location)
- Contacts, call logs, SMS, microphone/audio recordings, or calendar data
- Health Connect or third-party wearable/fitness platform data

---

## 4. Optional AI Meal Estimation

Kcalio includes an optional **AI Meal Estimator** that estimates calories and macronutrients from a meal description and/or meal photo. You control how AI runs through **Settings → AI meal estimator**:

### 4.1 On-Device Gemini Nano (`full` Build Only; Omitted in `foss`)
- **`foss` vs `full` builds:** The **`foss`** flavor omits `com.google.mlkit:*`, `com.google.android.gms:*`, `com.google.android.datatransport:*`, and `com.google.firebase:*`, and hides all on-device Gemini Nano controls. In `foss`, any stored `Auto` routing preference behaves as `Cloud BYOK only`, and `On-device Nano only` behaves as `Disabled`.
- **On-device inference (`full` build):** On supported Android devices running the `full` build, Kcalio uses Google's **ML Kit GenAI Prompt API** (`com.google.mlkit:genai-prompt`) backed by **Android AICore (Gemini Nano)** to run meal estimation locally on your device while Kcalio is open in the foreground.
- In **On-device Nano only** mode, meal estimation runs 100% locally and **never transmits your meal prompts, meal photos, nutrition data, or generated outputs over the network**.
- In **Auto (BYOK → Nano)** mode (`full` build), Kcalio automatically falls back to on-device Gemini Nano if your device is offline (for remote endpoints), if a required BYOK API key is missing, or if a Cloud BYOK request fails due to rate limiting (HTTP `429`), server error (HTTP `5xx` or `529` overloaded), or network timeout/error (and offers a manual fallback option if your API key is rejected with HTTP `401` or `403`).
- **Model Download (`full` build):** If Gemini Nano is supported but not yet downloaded, you may manually tap **Download Gemini Nano** in Settings. Downloading the model weights is handled by Android's AICore / Google Play services, which requires network access and is governed by Google's terms and privacy policy.
- **ML Kit SDK Technical Diagnostics (`full` build only):** In the `full` build, the bundled ML Kit SDK runs its standard library initializer on process start (`MlKitInitProvider`). Kcalio only invokes Gemini Nano availability checks (`checkStatus()`) when your AI routing mode is set to **Auto (BYOK → Nano)** or **On-device Nano only** (and skips those checks in **Disabled** and **Cloud BYOK only** modes). As part of Google's standard ML Kit Android SDK architecture (`com.google.android.datatransport` / Firelog), ML Kit may transmit limited technical diagnostics over HTTPS to Google (`firebaselogging.googleapis.com`), including:
  - Application package name (`com.kcalio.app`) and app version;
  - Device manufacturer, model, Android OS version/build, and available ML hardware accelerators;
  - A per-installation ML Kit identifier stored locally in `com.google.mlkit.internal` (used by Google solely for SDK diagnostics and usage metrics, not to identify you personally or track you across apps); and
  - Operational SDK metrics (such as initialization/availability checks, download events, latency, and error codes).
  
  **Your meal descriptions, meal photos, diary entries, body metrics, and AI estimation outputs are never included in ML Kit telemetry.** Technical data handled by Google ML Kit and Android AICore is governed by the [Google Privacy Policy](https://policies.google.com/privacy) and documented in Google's [ML Kit Data Disclosure Guide](https://developers.google.com/ml-kit/guides/play-data-disclosure).

### 4.2 Multi-Provider Cloud BYOK & Local Endpoints
- Kcalio performs all BYOK and local endpoint requests using pure open-source **Ktor** and **OkHttp** directly from your device with HTTP redirects disabled (`followRedirects = false`). Kcalio operates no intermediary proxy or server and never sees your API keys or request contents.
- **Supported Provider Presets:** You can choose from **Google Gemini** (`generativelanguage.googleapis.com`, key sent in `x-goog-api-key`), **OpenAI** (`api.openai.com/v1`, Bearer token), **Anthropic Claude** (`api.anthropic.com`, `x-api-key` and `anthropic-version: 2023-06-01`), **OpenRouter** (`openrouter.ai/api/v1`, Bearer token), **Groq** (`api.groq.com/openai/v1`, Bearer token), **Ollama (Local)** (default ``http://127.0.0.1:11434/v1``, optional API key), or a **Custom Endpoint** using Gemini, OpenAI-compatible, or Anthropic protocols.
- **What is sent during meal estimation:**
  - Your meal text description (or a generic identification prompt if you submit only a photo);
  - System formatting instructions and a JSON schema or structured prompt requesting nutrition output; and
  - If you attach a photo, a resized JPEG image encoded as Base64.
- **What is sent during Test connection:** A minimal `"ping"` message (`8` output tokens) with your selected model ID and either the unsaved key currently entered in the API key field or your previously saved key for the active provider preset (or keyless request for Ollama / Custom endpoints).
- **Optional Google Search Grounding (Gemini Only, Off by Default):** If you use the **Gemini** protocol and explicitly turn on **Google Search grounding** in Settings, Kcalio enables Google's `google_search` tool on Gemini requests. Grounding is automatically disabled for all non-Gemini protocols.
- **Fail-Closed Local / Private LAN HTTP Protection:** Although `network_security_config.xml` permits cleartext sockets so self-hosted LAN/loopback servers (such as Ollama) can work, Kcalio enforces fail-closed security in both `AiEndpointValidation` and its OkHttp network interceptor (`ByokEndpointNetworkInterceptor`). Cleartext `http://` requests are blocked unless **Allow local HTTP** is enabled **and** both the URL host and its DNS-resolved connected socket address are loopback (`127.0.0.0/8`, `localhost`, `[::1]`), RFC-1918 private LAN (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), IPv6 ULA (`fc00::/7`), or `.local` mDNS hostnames (explicitly blocking `0.0.0.0`, `::`, `169.254.0.0/16`, `fe80::/10`, non-canonical IPv4, DNS rebinding, redirects, embedded credentials, and query/fragment/path traversal). All remote endpoints must strictly use `https://`.
- **Third-Party Terms:** Data transmitted directly to a cloud AI provider under your own API key is processed by that provider under its own terms and privacy policies, including the [Google Privacy Policy](https://policies.google.com/privacy), [Gemini API Additional Terms of Service](https://ai.google.dev/gemini-api/terms), [OpenAI Privacy Policy](https://openai.com/policies/privacy-policy), [Anthropic Privacy Policy](https://www.anthropic.com/legal/privacy), [OpenRouter Privacy Policy](https://openrouter.ai/privacy), and [Groq Privacy Policy](https://groq.com/privacy-policy). Self-hosted Ollama or custom LAN endpoints transmit data only to the server you control.

### 4.3 Disabled Mode
- Selecting **Disabled** in AI routing mode hides AI meal estimation entry points across the app (including Diary AI actions and BYOK/Nano controls in Settings) and blocks all AI meal estimation inference and network requests.
- In both **Disabled** and **Cloud BYOK only** modes (including in the `full` build), Kcalio skips all Gemini Nano availability checks (`checkStatus()`), warmups, downloads, and on-device inference. Although the ML Kit SDK's bundled Android `ContentProvider` (`MlKitInitProvider`) in the `full` build still runs standard local library initialization at process start, Kcalio does not invoke ML Kit GenAI APIs or send any meal descriptions, photos, or nutrition data. In the `foss` build, `MlKitInitProvider` does not exist at all.

### 4.4 Mandatory Review Before Logging
- AI outputs are never automatically saved to your diary. All estimated items are presented in an editable **Review & Confirm** sheet where you can edit names, portions, macros, and assumptions, uncheck or discard items, or optionally toggle **Save to My Foods** before logging.

---

## 5. Meal Photos, Camera Capture, Barcode Scanning, Label OCR, and EXIF Metadata

- **System Photo Picker:** When you tap **Pick photo** (in the AI Estimator or Nutrition Label scanner), Kcalio uses Android's System Photo Picker (`PickVisualMedia`). Kcalio receives temporary read-only `content://` access only to the single image you select, keeps that URI only in transient screen state, never copies it to permanent storage, and cannot browse your photo library.
- **System Camera Delegation (AI Meal Estimator):** When you tap **Take photo** in the AI Estimator, Kcalio launches your device's camera app using Android's `TakePicture` contract and an app-private `FileProvider` cache URI (`cacheDir/ai_images/`).
- **In-App Barcode & Nutrition Label Scanner (`android.permission.CAMERA`):** When you open the in-app Barcode & Nutrition Label Scanner, Kcalio requests runtime `android.permission.CAMERA` permission solely to power the live Jetpack CameraX preview and frame analysis. Camera hardware features (`android.hardware.camera` and `android.hardware.camera.autofocus`) are declared optional (`android:required="false"`), so devices without cameras remain supported. If you decline `CAMERA` permission or lack camera hardware, you can still enter barcodes manually or pick a nutrition label photo via the System Photo Picker (`PickVisualMedia`) without granting `CAMERA`. Live camera frames for barcode decoding (ZXing-C++) and captured label crops for on-device OCR (ONNX Runtime + PP-OCRv5 Mobile) are processed strictly in device memory and are never saved permanently to disk.
- **Optional Open Food Facts API v2 Lookup:** When **Online barcode lookup** (`barcode_online_lookup_enabled`, enabled by default) is turned on in **Settings → Barcode & label scanner**, scanning a barcode that is not already in `barcode_products` triggers an HTTPS GET request (with HTTP redirects disabled) to `https://world.openfoodfacts.org/api/v2/product/{barcode}.json` (`world.openfoodfacts.org`, [Open Food Facts](https://world.openfoodfacts.org/), licensed under [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/)). Only the normalized barcode digits and a non-identifying custom `User-Agent` header (`Kcalio/<version> (https://github.com/VGITA777/Kcalio)`) are transmitted—no account identifiers, cookies, IP tracking wrappers, or food diary history are sent. Disabling **Online barcode lookup** keeps all barcode scans 100% offline against your local `user.db` cache.
- **Optional One-Time PP-OCRv5 Latin Model Pack Download:** Nutrition Label OCR runs 100% on-device via ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android`, MIT) without uploading label images. When you explicitly tap **Download** in the scanner or **Settings → Barcode & label scanner**, Kcalio performs a one-time HTTPS download (with strict allowlisted-host HTTPS-only redirects) of two Apache-2.0 RapidOCR `v3.10.0` PP-OCRv5 Mobile ONNX models from `www.modelscope.cn` (with fallback to the verified `huggingface.co` mirror): `ch_PP-OCRv5_det_mobile.onnx` (SHA-256 `4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae`) and `latin_PP-OCRv5_rec_mobile.onnx` (SHA-256 `b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a`). Both files are checksum-verified before atomic installation in `filesDir/ocr_models/ppocr_v5_latin/` and can be deleted anytime in Settings. If you explicitly tap **Enhance with AI** on the Nutrition Label Review sheet, only that cropped label image (and optional OCR text context) is sent through your configured AI routing mode (subject to Section 4).
- **EXIF Metadata Stripping:** Before sending a meal photo or optional AI-enhanced label crop to Cloud BYOK or a local endpoint, Kcalio decodes the image into a bitmap on-device, applies orientation rotation, downscales it to a maximum of `1024 px` on the longest edge, and re-encodes it as a new JPEG (80% quality). This re-encoding strips original EXIF metadata (such as GPS coordinates, device model, and capture timestamps) before transmission. For on-device Gemini Nano (`full` build), the decoded `ARGB_8888` bitmap stays strictly in device memory and is recycled immediately after inference.
- **No Permanent Photo Storage:** Kcalio does not store meal photos or scanned label images in your diary database. Temporary camera capture files in `cacheDir/ai_images/` are automatically deleted when you remove the photo, attach a different photo, cancel capture, confirm and log the meal, or navigate away from the AI Estimator screen (`onCleared()`). In addition, if the app crashes or is force-stopped before normal cleanup runs, Kcalio automatically sweeps orphaned files in `cacheDir/ai_images/` older than 1 hour on startup (preserving recent captures in case Android recreates Kcalio during an active camera handoff).

---

## 6. Android Permissions

Kcalio follows the principle of least privilege and declares only three standard permissions in its app `AndroidManifest.xml`:

| Permission | Why It Is Needed |
| :--- | :--- |
| `android.permission.INTERNET` | Required for optional Cloud BYOK / local AI meal estimation, testing your AI connection, optional Open Food Facts barcode lookup (`world.openfoodfacts.org`), optional one-time download of the PP-OCRv5 ONNX model pack for Nutrition Label OCR, and (in the `full` build only) downloading Gemini Nano weights via AICore and ML Kit's HTTPS diagnostic transport. Never used for ads or any Kcalio developer backend. |
| `android.permission.ACCESS_NETWORK_STATE` | Used locally via Android's `ConnectivityManager` to detect whether the device is online or offline before contacting remote cloud endpoints or Open Food Facts (local/private LAN endpoints bypass the internet requirement) and so `Auto` mode in the `full` build can route to on-device Gemini Nano when offline. |
| `android.permission.CAMERA` | Requested at runtime **only** when you open the in-app barcode & nutrition label scanner. Camera hardware features (`android.hardware.camera` and `android.hardware.camera.autofocus`) are declared optional (`android:required="false"`). Manual barcode entry and System Photo Picker (`PickVisualMedia`) label OCR work without granting `CAMERA`. |

### Library-Merged Manifest Entries (Compiled APK)
In addition to the three permissions above, dependencies compiled into Kcalio's release APKs merge the following standard Android/library entries:

| Merged Manifest Entry | Source Library & Flavor | Purpose |
| :--- | :--- | :--- |
| `com.google.android.apps.aicore.service.BIND_SERVICE` (`<uses-permission>`) | `com.google.mlkit:genai-prompt` (`full` build only; absent in `foss`) | Allows Kcalio to bind to Android's on-device AICore system service for Gemini Nano availability checks, model downloads, and local inference. |
| `<queries><package android:name="com.google.android.aicore" /></queries>` | `com.google.mlkit:genai-prompt` (`full` build only; absent in `foss`) | Package visibility declaration allowing Kcalio to detect whether Android AICore is installed on the device. |
| `com.kcalio.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (signature permission) | AndroidX Core (`androidx.core`) | Internal signature-level permission protecting non-exported dynamic broadcast receivers within the app. |

Kcalio does **not** request `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `MANAGE_EXTERNAL_STORAGE`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `RECORD_AUDIO`, `READ_CONTACTS`, `QUERY_ALL_PACKAGES`, `USE_EXACT_ALARM`, `FOREGROUND_SERVICE`, or any SMS/Call Log permissions.

---

## 7. Data Security, Encryption, and Backups

### 7.1 API Key Protection
- Your optional AI provider API keys are encrypted at rest per provider inside `keysByProvider` using **Google Tink (`AES256-GCM` AEAD)** in Jetpack DataStore (`encrypted_api_key.pb`), with its encrypted keyset (`kcalio_byok_keyset`) stored in `kcalio_tink_keyset_prefs` and wrapped by a master key in **Android Keystore** (`android-keystore://kcalio_byok_master_key`).
- Kcalio contains zero `android.util.Log` calls across all Kotlin source sets (`main`, `foss`, and `full`), intentionally omits HTTP header/body logging in its Ktor network client, and redacts API keys from network and UI error messages so keys are not leaked to Android Logcat.
- Only a masked preview (the last 4 characters for keys of 8+ characters, or `••••` for shorter keys) is displayed in Settings after saving, the input field is cleared immediately upon save or provider switch, and the API key entry view uses `FLAG_SECURE` and clears unsaved text on exit.

### 7.2 Exclusion from Android Cloud Auto Backup & Device Transfer
- Kcalio explicitly sets `android:allowBackup="false"` in `AndroidManifest.xml` and configures both `backup_rules.xml` (Android 11) and `data_extraction_rules.xml` (Android 12+) to **exclude** all Android backup domains (`root`, `file` including `datastore/.`, `database`, `sharedpref`, and `external`) from both Android Cloud Backup and Device-to-Device transfer.
- As a result, your nutrition logs (`user.db`), preferences and body metrics (`kcalio_preferences`), encrypted API keys and Tink keyset (`encrypted_api_key.pb`, `kcalio_tink_keyset_prefs`), bundled `catalog.db`, and (`full` build) ML Kit local files are never automatically uploaded to Google Drive backup or copied via Android device-to-device transfer.

### 7.3 Manual Backups and Exports (User-Controlled)
In **Settings → Data & backup**, you may manually export or restore your local data using Android's Storage Access Framework (SAF):

- **SQLite Backup (`.sqlite`):** Creates a standalone snapshot of `user.db` (via `VACUUM INTO`). Your encrypted BYOK API keys, Tink keysets, and DataStore preferences are **excluded**. Temporary snapshot files created in `cacheDir/backup_tmp/` are deleted immediately after export (and any orphaned temporary files in `cacheDir/backup_tmp/` are cleaned up on app startup). *Note:* Because removed diary entries, weight logs, and archived custom foods are soft-deleted in `user.db` to support Undo and history integrity, a raw `.sqlite` snapshot may still include soft-deleted rows.
- **SQLite Restore (`.sqlite`):** Stages, strictly validates (schema, triggers, indexes, foreign keys, integrity, and domain checks), and atomically replaces `user.db` from a `.sqlite` file you select. Your locally stored BYOK API keys are separate and are never overwritten or restored from a database backup.
- **Key-Free JSON Export (`.json`):** Exports active food logs, active custom foods (with portions), catalog favorites, cached barcode products (`barcode_products` and portions), daily goals (with timeframe plans), active weight logs, local AI usage counters, and non-secret settings/body metrics (including active AI provider preset, protocol, base URL, local HTTP flag, selected model ID, and `barcode_online_lookup_enabled`). Strictly excludes all BYOK API keys and Tink keysets.
- **Diary CSV & Weight CSV (`.csv`):** Exports active food diary entries or active body weight logs in RFC 4180 CSV format.

Exported `.sqlite`, `.json`, and `.csv` files are written directly to the destination you choose and are not encrypted by Kcalio. Once exported, protecting those files (for example, if you save them to shared storage or a third-party cloud drive) is your responsibility.

---

## 8. External Links

Settings, the in-app Privacy Policy screen, and the in-app Terms of Use & Disclaimer screen provide optional links that open in your device's web browser only when you tap them:

- Google AI Studio API Keys (**Settings → AI meal estimator**): [https://aistudio.google.com/apikey](https://aistudio.google.com/apikey)
- Google Gemini API Model Documentation (**Settings → AI meal estimator**): [https://ai.google.dev/gemini-api/docs/models](https://ai.google.dev/gemini-api/docs/models)
- OpenAI API Keys (**Settings → AI meal estimator**): [https://platform.openai.com/api-keys](https://platform.openai.com/api-keys)
- OpenAI Models Documentation (**Settings → AI meal estimator**): [https://platform.openai.com/docs/models](https://platform.openai.com/docs/models)
- Anthropic Console API Keys (**Settings → AI meal estimator**): [https://console.anthropic.com/settings/keys](https://console.anthropic.com/settings/keys)
- Anthropic Models Documentation (**Settings → AI meal estimator**): [https://docs.anthropic.com/en/docs/about-claude/models](https://docs.anthropic.com/en/docs/about-claude/models)
- OpenRouter API Keys (**Settings → AI meal estimator**): [https://openrouter.ai/settings/keys](https://openrouter.ai/settings/keys)
- OpenRouter Models Directory (**Settings → AI meal estimator**): [https://openrouter.ai/models](https://openrouter.ai/models)
- Groq Console API Keys (**Settings → AI meal estimator**): [https://console.groq.com/keys](https://console.groq.com/keys)
- Groq Models Documentation (**Settings → AI meal estimator**): [https://console.groq.com/docs/models](https://console.groq.com/docs/models)
- Kcalio GitHub Repository (**Settings → About**): [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)
- Kcalio Privacy Policy online copy (in-app **Privacy policy** screen via **Settings → About → Privacy policy**): [https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md](https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md)
- Kcalio Terms of Use & Health Disclaimer online copy (in-app **Terms of use & disclaimer** screen via **Settings → About → Terms of use & disclaimer**): [https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md](https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md)

The in-app Privacy Policy and Terms of Use & Disclaimer screens also include optional reference links to third-party AI provider documentation/policies (Section 4), the GNU GPL v3.0 license on GitHub, and the Kcalio GitHub Issue Tracker (Section 13). These external websites are operated by third parties and are governed by their own privacy policies.

---

## 9. Data Retention, Control, and Deletion

Because Kcalio stores your data locally on your device without any developer server, you have direct control over retention and deletion:

- **Modify or remove individual records:** Delete diary entries or body weight logs inside the app (soft-deleted in `user.db` to support Undo and history integrity until permanently removed via Clear storage or uninstall), archive (soft-delete) or permanently delete (hard-delete) custom foods, unfavorite catalog foods, or update your daily calorie/macro goals at any time.
- **Body metrics, historical goals, and AI usage counters:** Saved Goal Calculator body metrics (`sex`, `age`, `height`, `activity level`), historical `daily_goals` rows, and local AI usage counters (`ai_usage_logs`) do not have separate per-record delete buttons inside the app; body metrics and active targets can be overwritten at any time, and all of these records can be permanently erased via **Clear storage** or uninstall.
- **Clear your API key:** Go to **Settings → AI meal estimator**, select the provider preset, and tap **Clear key** to immediately erase that provider's saved API key from encrypted storage (`encrypted_api_key.pb`).
- **Turn off AI estimation or online barcode lookup:** Set **AI routing mode** to **Disabled** (to hide AI entry points and block all AI meal estimation inference and network calls) or, in the `full` build, **On-device Nano only** (to keep all meal prompts and photos on-device). Turn off **Online barcode lookup** in **Settings → Barcode & label scanner** to keep all barcode scans strictly offline.
- **Clear barcode cache or delete the OCR model:** In **Settings → Barcode & label scanner**, tap **Clear unlinked cache** to remove cached `barcode_products` that are not linked to your My Foods entries, or tap **Remove pack** to erase `filesDir/ocr_models/ppocr_v5_latin/`.
- **Delete all local app data permanently:** Clear Kcalio's storage in Android system settings (**Settings → Apps → Kcalio → Storage & cache → Clear storage**) or uninstall Kcalio. This permanently deletes `user.db` (including any soft-deleted rows and cached barcode products), `kcalio_preferences`, `encrypted_api_key.pb`, `kcalio_tink_keyset_prefs`, `filesDir/ocr_models/ppocr_v5_latin/`, cached temporary files (including `cacheDir/ai_images/` and `cacheDir/backup_tmp/`), and (`full` build) local ML Kit SDK files (`com.google.mlkit.internal` and `com.google.android.datatransport.events`, resetting the per-installation ML Kit identifier).
- **Data processed by third-party AI providers:** If you used your own API key via Cloud BYOK, any retention or deletion of requests processed by your chosen provider is controlled through that provider's account settings and privacy policies. Technical diagnostics sent by Google's ML Kit SDK in the `full` build are governed by the [Google Privacy Policy](https://policies.google.com/privacy).

---

## 10. Health & Nutrition Information Notice

Kcalio processes self-entered nutrition, calorie, body metric, and body weight information solely to provide personal dietary tracking on your device. Kcalio is not a medical device and does not provide medical advice. For Kcalio's full medical disclaimer, nutrition and AI accuracy disclosures, and limitation of liability, see the [Terms of Use & Health Disclaimer](https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md). Except for meal descriptions or downscaled meal photos you explicitly choose to send to an AI provider or local endpoint, your health, nutrition, body metric, and weight data is never transmitted off-device or shared with any third party (including Google ML Kit diagnostics in the `full` build).

---

## 11. Children's Privacy

Kcalio is not directed to children under the age of 13 (or the minimum age required for digital consent in your jurisdiction). While the local Goal Calculator accepts numeric age inputs (`1–120`) purely for on-device calorie calculations, Kcalio operates without user accounts or developer-hosted servers and never transmits age or body metrics off your device; the developer does not knowingly collect personal information from children.

---

## 12. Changes to This Privacy Policy

This Privacy Policy may be updated from time to time to reflect changes in Kcalio's features, dependencies, or legal requirements. Any updates will be published in this file (`PRIVACY_POLICY.md`) in the Kcalio repository (and synced to the in-app Privacy Policy screen in subsequent app releases) with a revised **Last Updated** date.

---

## 13. Contact

If you have questions about this Privacy Policy, Kcalio's privacy architecture, or wish to report a privacy or security concern, please open an issue or reach out via the official open-source repository maintained by **VGITA777**:

- **GitHub Repository:** [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)
- **Issue Tracker:** [https://github.com/VGITA777/Kcalio/issues](https://github.com/VGITA777/Kcalio/issues)
