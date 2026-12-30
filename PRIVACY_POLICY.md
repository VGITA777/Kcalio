# Privacy Policy for Kcalio

**Effective Date:** December 29, 2026  
**Last Updated:** December 30, 2026  
**Application:** Kcalio (`com.kcalio.app`)  
**Source Repository:** [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)

---

Kcalio is an offline-first, open-source Android nutrition and calorie tracking application. Privacy is a core architectural principle of Kcalio:

- **Zero developer backend:** Kcalio does not operate any remote servers, cloud databases, or sync services.
- **No user accounts:** You do not need to create an account, sign in, or provide an email address, phone number, or name.
- **No ads, cross-app tracking, or developer analytics:** Kcalio contains no advertising SDKs, behavioral analytics, crash-reporting telemetry, or cross-app tracking operated by the developer. *(For technical diagnostics collected directly by Google's bundled ML Kit GenAI Prompt SDK, see Section 4.1.)*
- **Local-first storage:** Your food diary, custom foods, body weight history, goals, body metrics, and settings are stored exclusively on your device.

---

## 1. Overview

Data leaves your device **only** in the following circumstances:
1. You explicitly choose to use the optional **Cloud BYOK (Bring Your Own Key)** AI meal estimation feature (or tap **Test connection** in Settings), which sends requests directly from your device to Google's Gemini API using your own API key;
2. You explicitly tap **Download Gemini Nano** in Settings to download optional on-device **Gemini Nano** model weights via Android's AICore / Google Play services;
3. Google's bundled **ML Kit GenAI Prompt SDK** (`com.google.mlkit:genai-prompt`) initializes locally on process start and, when AI routing mode includes on-device Gemini Nano (`Auto` or `On-device Nano only`), performs availability checks and may transmit limited technical SDK diagnostics (device/OS/hardware info, app package/version, per-installation ML Kit identifier, and SDK status/latency/error metrics — **never** meal prompts, photos, nutrition logs, or AI outputs) over HTTPS to Google (see Section 4.1);
4. You manually export a backup or spreadsheet (`.sqlite`, `.json`, or `.csv`) to a storage location you select; or
5. You explicitly tap an external link in Settings, in the in-app Privacy Policy screen, or in the in-app Terms of Use & Disclaimer screen to open a website in your browser.

---

## 2. Data Stored Locally on Your Device

All personal nutrition and fitness data you enter in Kcalio is stored locally inside the app's private storage on your Android device:

| Data Category | Storage Location | Specific Fields Stored | Purpose |
| :--- | :--- | :--- | :--- |
| **Food Diary Logs** | Local SQLite database (`user.db`) | Entry date (`YYYY-MM-DD`), meal slot (Breakfast, Lunch, Dinner, Snacks), food name, grams, calories, protein, carbs, fat, portion quantity and unit, optional notes (including AI portion/preparation assumptions for confirmed AI entries), provenance source (`MANUAL`, `CATALOG`, `CLOUD_BYOK`, `ON_DEVICE_NANO`), optional source links (`catalog_food_id` or `custom_food_id`), creation/update timestamps, and soft-deletion timestamps (`deleted_at`) | Track daily nutrition intake, history, Undo support, and statistics |
| **Custom Foods & Favorites** | Local SQLite database (`user.db`) | Custom food name (including any confirmed AI items you choose to **Save to My Foods**), optional brand, per-100g nutrition values, custom serving units, favorite status, creation/update/archive (`deleted_at`) timestamps, and IDs + timestamps of favorited items from the bundled food catalog | Offline food search and fast meal logging |
| **Daily Goals & Weight History** | Local SQLite database (`user.db`) | Effective-dated calorie and macronutrient targets, goal mode (Timeframe Plan or Manual), goal direction (Lose, Maintain, Gain), optional target weight change (kg) and timeframe (weeks), body weight entries (`weight_kg`, date), update timestamps, and weight soft-deletion timestamps (`deleted_at`) | Calculate progress rings, 7-day rolling weight averages, and trend charts |
| **Goal Calculator Body Metrics** | Local Jetpack DataStore (`kcalio_preferences`) | Optional biological sex, age (years), height (cm), and activity level | Pre-fill and compute Mifflin-St Jeor BMR and TDEE calorie targets locally on-device |
| **App Preferences** | Local Jetpack DataStore (`kcalio_preferences`) | Theme mode (System/Light/Dark), color palette, AI routing mode, selected Gemini model preset or custom model ID, and Google Search grounding toggle | Customize app appearance and AI behavior |
| **Local AI Usage Counters** | Local SQLite database (`user.db`) | Timestamp, AI engine (`CLOUD_BYOK` or `ON_DEVICE_NANO`), and success/failure flag | Display local request counts in Settings. Prompts, photos, and raw AI responses are **not** stored in `ai_usage_logs` (only meal items you explicitly confirm are logged to `food_logs` and, if toggled, `custom_foods`) |
| **Gemini BYOK API Key & Encryption Keyset (Optional)** | Encrypted Jetpack DataStore (`encrypted_api_key.pb`) & SharedPreferences (`kcalio_tink_keyset_prefs`) | User-provided Google Gemini API key (encrypted at rest in `encrypted_api_key.pb`) and the Tink AEAD keyset (`kcalio_byok_keyset`, wrapped by Android Keystore) | Authenticate direct Cloud BYOK requests to Google's Gemini API |

**Non-Personal & Bundled SDK Local Files:**
- **Offline Food Catalog:** Kcalio bundles a read-only offline food database (`catalog.db`, built from USDA FoodData Central Foundation & SR Legacy datasets and curated Philippine foods) along with a single-integer revision marker (`catalog_asset_revision.txt` in Android's `noBackupFilesDir`). These files contain no personal user data.
- **Google ML Kit SDK Local Storage:** The bundled Google ML Kit GenAI Prompt SDK and its `com.google.android.datatransport` library store local technical metadata in SharedPreferences (`com.google.mlkit.internal`, containing a per-installation ML Kit diagnostic identifier and model state) and a local SQLite queue (`com.google.android.datatransport.events`) used to buffer technical SDK diagnostic events prior to HTTPS upload.

---

## 3. Data We Do Not Collect

The Kcalio developer does **not** collect, receive, sell, rent, or have access to any of your personal data. Specifically, Kcalio does not collect or integrate:

- Account credentials, names, email addresses, or phone numbers
- Advertising IDs or advertising networks
- First-party or third-party behavioral analytics, marketing/advertising telemetry, or automated crash-reporting SDKs *(see Section 4.1 regarding limited technical diagnostics transmitted directly to Google by the bundled ML Kit GenAI Prompt SDK)*
- Precise or approximate device location (GPS, Wi-Fi, or cell tower location)
- Contacts, call logs, SMS, microphone/audio recordings, or calendar data
- Health Connect or third-party wearable/fitness platform data

---

## 4. Optional AI Meal Estimation

Kcalio includes an optional **AI Meal Estimator** that estimates calories and macronutrients from a meal description and/or meal photo. You control how AI runs through **Settings → AI meal estimator → AI routing mode**:

### 4.1 On-Device Gemini Nano (`On-device Nano only` or `Auto` Fallback)
- On supported Android devices, Kcalio uses Google's **ML Kit GenAI Prompt API** (`com.google.mlkit:genai-prompt`) backed by **Android AICore (Gemini Nano)** to run meal estimation locally on your device while Kcalio is open in the foreground.
- In **On-device Nano only** mode, meal estimation runs 100% locally and **never transmits your meal prompts, meal photos, nutrition data, or generated outputs over the network**.
- In **Auto (BYOK → Nano)** mode, Kcalio automatically falls back to on-device Gemini Nano if your device is offline, if no BYOK API key is configured, or if a Cloud BYOK request fails due to rate limiting (HTTP `429`), server error (HTTP `5xx` or another unexpected server status), or network timeout/error (and offers a manual fallback option if your API key is rejected with HTTP `401` or `403`).
- **Model Download:** If Gemini Nano is supported but not yet downloaded, you may manually tap **Download Gemini Nano** in Settings. Downloading the model weights is handled by Android's AICore / Google Play services, which requires network access and is governed by Google's terms and privacy policy.
- **ML Kit SDK Technical Diagnostics:** The bundled ML Kit SDK runs its standard library initializer on process start (`MlKitInitProvider`). Kcalio only invokes Gemini Nano availability checks (`checkStatus()`) when your AI routing mode is set to **Auto (BYOK → Nano)** or **On-device Nano only** (and skips those checks in **Disabled** and **Cloud BYOK only** modes). As part of Google's standard ML Kit Android SDK architecture (`com.google.android.datatransport` / Firelog), ML Kit may transmit limited technical diagnostics over HTTPS to Google (`firebaselogging.googleapis.com`), including:
  - Application package name (`com.kcalio.app`) and app version;
  - Device manufacturer, model, Android OS version/build, and available ML hardware accelerators;
  - A per-installation ML Kit identifier stored locally in `com.google.mlkit.internal` (used by Google solely for SDK diagnostics and usage metrics, not to identify you personally or track you across apps); and
  - Operational SDK metrics (such as initialization/availability checks, download events, latency, and error codes).
  
  **Your meal descriptions, meal photos, diary entries, body metrics, and AI estimation outputs are never included in ML Kit telemetry.** Technical data handled by Google ML Kit and Android AICore is governed by the [Google Privacy Policy](https://policies.google.com/privacy) and documented in Google's [ML Kit Data Disclosure Guide](https://developers.google.com/ml-kit/guides/play-data-disclosure).

### 4.2 Cloud BYOK — Bring Your Own Key (`Auto` or `Cloud BYOK only`)
- If you supply your own Google Gemini API key and run a meal estimate (or tap **Test connection** in Settings), Kcalio sends requests **directly from your device** over HTTPS (TLS) to Google's Gemini Developer REST API:  
  `https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
- Your API key is sent directly to Google in the `x-goog-api-key` HTTP header. Kcalio has no intermediary server and never sees your API key or request contents.
- **What is sent during meal estimation:**
  - Your meal text description (or a generic identification prompt if you submit only a photo);
  - System formatting instructions and a JSON schema requesting structured nutrition output; and
  - If you attach a photo, a resized JPEG image encoded as Base64.
- **What is sent during Test connection:** A minimal `"ping"` message (`maxOutputTokens = 8`) with your selected model ID and either the unsaved key currently entered in the API key field or your previously saved API key to verify that the key works.
- **Optional Google Search Grounding (Off by Default):** If you explicitly turn on **Google Search grounding** in Settings, Kcalio enables Google's `google_search` tool on Cloud BYOK requests so Gemini can look up packaged or restaurant nutrition facts based on your meal prompt.
- **Third-Party Terms:** Data transmitted directly to Google's Gemini API under your own API key is processed by Google according to your Google AI Studio / Google Cloud account tier, the [Google Privacy Policy](https://policies.google.com/privacy), and the [Gemini API Additional Terms of Service](https://ai.google.dev/gemini-api/terms).

### 4.3 Disabled Mode
- Selecting **Disabled** in AI routing mode hides AI meal estimation entry points across the app (including Diary AI actions and Cloud/Nano controls in Settings) and blocks all AI meal estimation inference and Cloud BYOK network requests.
- In both **Disabled** and **Cloud BYOK only** modes, Kcalio skips all Gemini Nano availability checks (`checkStatus()`), warmups, downloads, and on-device inference. Although the ML Kit SDK's bundled Android `ContentProvider` (`MlKitInitProvider`) still runs standard local library initialization at process start, Kcalio does not invoke ML Kit GenAI APIs or send any meal descriptions, photos, or nutrition data.

### 4.4 Mandatory Review Before Logging
- AI outputs are never automatically saved to your diary. All estimated items are presented in an editable **Review & Confirm** sheet where you can edit names, portions, macros, and assumptions, uncheck or discard items, or optionally toggle **Save to My Foods** before logging.

---

## 5. Meal Photos, Camera Capture, and EXIF Metadata

- **System Photo Picker:** When you tap **Pick photo**, Kcalio uses Android's System Photo Picker (`PickVisualMedia`). Kcalio receives temporary read-only `content://` access only to the single image you select, keeps that URI only in transient screen state, never copies it to permanent storage, and cannot browse your photo library.
- **System Camera Delegation:** When you tap **Take photo**, Kcalio launches your device's camera app using Android's `TakePicture` contract and an app-private `FileProvider` cache URI (`cacheDir/ai_images/`). Kcalio does not request the `CAMERA` permission.
- **EXIF Metadata Stripping:** Before sending a photo to Cloud BYOK, Kcalio decodes the image into a bitmap on-device, applies orientation rotation, downscales it to a maximum of `1024 px` on the longest edge, and re-encodes it as a new JPEG (80% quality). This re-encoding strips original EXIF metadata (such as GPS coordinates, device model, and capture timestamps) before transmission. For on-device Gemini Nano, the decoded `ARGB_8888` bitmap stays strictly in device memory and is recycled immediately after inference.
- **No Permanent Photo Storage:** Kcalio does not store meal photos in your diary database. Temporary camera capture files in `cacheDir/ai_images/` are automatically deleted when you remove the photo, attach a different photo, cancel capture, confirm and log the meal, or navigate away from the AI Estimator screen (`onCleared()`). In addition, if the app crashes or is force-stopped before normal cleanup runs, Kcalio automatically sweeps orphaned files in `cacheDir/ai_images/` older than 1 hour on startup (preserving recent captures in case Android recreates Kcalio during an active camera handoff).

---

## 6. Android Permissions

Kcalio follows the principle of least privilege and declares only two standard network permissions in its app `AndroidManifest.xml`:

| Permission | Why It Is Needed |
| :--- | :--- |
| `android.permission.INTERNET` | Required for optional Cloud BYOK meal estimation, testing your Gemini API key, downloading Gemini Nano weights via AICore, and ML Kit's HTTPS diagnostic transport. Never used for ads or any Kcalio developer backend. |
| `android.permission.ACCESS_NETWORK_STATE` | Used locally via Android's `ConnectivityManager` to detect whether the device is online or offline so `Auto` mode can seamlessly route to on-device Gemini Nano when offline. |

### Library-Merged Manifest Entries (Compiled APK)
In addition to the two permissions above, dependencies compiled into Kcalio's release APK merge the following standard Android/library entries into the final manifest:

| Merged Manifest Entry | Source Library | Purpose |
| :--- | :--- | :--- |
| `com.google.android.apps.aicore.service.BIND_SERVICE` (`<uses-permission>`) | `com.google.mlkit:genai-prompt` | Allows Kcalio to bind to Android's on-device AICore system service for Gemini Nano availability checks, model downloads, and local inference. |
| `<queries><package android:name="com.google.android.aicore" /></queries>` | `com.google.mlkit:genai-prompt` | Package visibility declaration allowing Kcalio to detect whether Android AICore is installed on the device. |
| `com.kcalio.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (signature permission) | AndroidX Core (`androidx.core`) | Internal signature-level permission protecting non-exported dynamic broadcast receivers within the app. |

Kcalio does **not** request `CAMERA`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `MANAGE_EXTERNAL_STORAGE`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `RECORD_AUDIO`, `READ_CONTACTS`, `QUERY_ALL_PACKAGES`, `USE_EXACT_ALARM`, `FOREGROUND_SERVICE`, or any SMS/Call Log permissions.

---

## 7. Data Security, Encryption, and Backups

### 7.1 API Key Protection
- Your optional Gemini API key is encrypted at rest using **Google Tink (`AES256-GCM` AEAD)** inside Jetpack DataStore (`encrypted_api_key.pb`), with its encrypted keyset (`kcalio_byok_keyset`) stored in `kcalio_tink_keyset_prefs` and wrapped by a master key in **Android Keystore** (`android-keystore://kcalio_byok_master_key`).
- Kcalio contains zero `android.util.Log` calls in app code, intentionally omits HTTP header/body logging in its Ktor network client, and redacts API keys from network and UI error messages so keys are not leaked to Android Logcat.
- Only a masked preview (the last 4 characters for keys of 8+ characters, or `••••` for shorter keys) is displayed in Settings after saving, and the input field is cleared immediately upon save.

### 7.2 Exclusion from Android Cloud Auto Backup & Device Transfer
- Kcalio explicitly sets `android:allowBackup="false"` in `AndroidManifest.xml` and configures both `backup_rules.xml` (Android 11) and `data_extraction_rules.xml` (Android 12+) to **exclude** all Android backup domains (`root`, `file` including `datastore/.`, `database`, `sharedpref`, and `external`) from both Android Cloud Backup and Device-to-Device transfer.
- As a result, your nutrition logs (`user.db`), preferences and body metrics (`kcalio_preferences`), encrypted API key and Tink keyset (`encrypted_api_key.pb`, `kcalio_tink_keyset_prefs`), bundled `catalog.db`, and ML Kit local files are never automatically uploaded to Google Drive backup or copied via Android device-to-device transfer.

### 7.3 Manual Backups and Exports (User-Controlled)
In **Settings → Data & backup**, you may manually export or restore your local data using Android's Storage Access Framework (SAF):

- **SQLite Backup (`.sqlite`):** Creates a standalone snapshot of `user.db` (via `VACUUM INTO`). Your encrypted BYOK API key, Tink keysets, and DataStore preferences are **excluded**. Temporary snapshot files created in `cacheDir/backup_tmp/` are deleted immediately after export (and any orphaned temporary files in `cacheDir/backup_tmp/` are cleaned up on app startup). *Note:* Because removed diary entries, weight logs, and archived custom foods are soft-deleted in `user.db` to support Undo and history integrity, a raw `.sqlite` snapshot may still include soft-deleted rows.
- **SQLite Restore (`.sqlite`):** Stages, strictly validates (schema, triggers, indexes, foreign keys, integrity, and domain checks), and atomically replaces `user.db` from a `.sqlite` file you select. Your locally stored BYOK API key is separate and is never overwritten or restored from a database backup.
- **Key-Free JSON Export (`.json`):** Exports active food logs, active custom foods (with portions), catalog favorites, daily goals (with timeframe plans), active weight logs, local AI usage counters, and non-secret settings/body metrics. Strictly excludes your BYOK API key and Tink keysets.
- **Diary CSV & Weight CSV (`.csv`):** Exports active food diary entries or active body weight logs in RFC 4180 CSV format.

Exported `.sqlite`, `.json`, and `.csv` files are written directly to the destination you choose and are not encrypted by Kcalio. Once exported, protecting those files (for example, if you save them to shared storage or a third-party cloud drive) is your responsibility.

---

## 8. External Links

Settings, the in-app Privacy Policy screen, and the in-app Terms of Use & Disclaimer screen provide optional links that open in your device's web browser only when you tap them:

- Google AI Studio API Keys (**Settings → AI meal estimator**): [https://aistudio.google.com/apikey](https://aistudio.google.com/apikey)
- Google Gemini API Model Documentation (**Settings → AI meal estimator**): [https://ai.google.dev/gemini-api/docs/models](https://ai.google.dev/gemini-api/docs/models)
- Kcalio GitHub Repository (**Settings → About**): [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)
- Kcalio Privacy Policy online copy (in-app **Privacy policy** screen via **Settings → About → Privacy policy**): [https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md](https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md)
- Kcalio Terms of Use & Health Disclaimer online copy (in-app **Terms of use & disclaimer** screen via **Settings → About → Terms of use & disclaimer**): [https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md](https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md)

The in-app Privacy Policy screen also includes optional reference links to third-party Google documentation (Section 4) and the Kcalio GitHub Issue Tracker (Section 13), and the in-app Terms of Use & Disclaimer screen also includes optional reference links to third-party Google terms and documentation, the GNU GPL v3.0 license on GitHub, and the Kcalio GitHub Repository and Issue Tracker. These external websites are operated by third parties (Google and GitHub) and are governed by their own privacy policies.

---

## 9. Data Retention, Control, and Deletion

Because Kcalio stores your data locally on your device without any developer server, you have direct control over retention and deletion:

- **Modify or remove individual records:** Delete diary entries or body weight logs inside the app (soft-deleted in `user.db` to support Undo and history integrity until permanently removed via Clear storage or uninstall), archive (soft-delete) or permanently delete (hard-delete) custom foods, unfavorite catalog foods, or update your daily calorie/macro goals at any time.
- **Body metrics, historical goals, and AI usage counters:** Saved Goal Calculator body metrics (`sex`, `age`, `height`, `activity level`), historical `daily_goals` rows, and local AI usage counters (`ai_usage_logs`) do not have separate per-record delete buttons inside the app; body metrics and active targets can be overwritten at any time, and all of these records can be permanently erased via **Clear storage** or uninstall.
- **Clear your API key:** Go to **Settings → AI meal estimator** and tap **Clear key** to immediately erase your saved Gemini API key from encrypted storage (`encrypted_api_key.pb`).
- **Turn off AI estimation:** Set **AI routing mode** to **Disabled** (to hide AI entry points and block all AI meal estimation inference and Cloud BYOK calls) or **On-device Nano only** (to keep all meal prompts and photos on-device).
- **Delete all local app data permanently:** Clear Kcalio's storage in Android system settings (**Settings → Apps → Kcalio → Storage & cache → Clear storage**) or uninstall Kcalio. This permanently deletes `user.db` (including any soft-deleted rows), `kcalio_preferences`, `encrypted_api_key.pb`, `kcalio_tink_keyset_prefs`, cached temporary files (including `cacheDir/ai_images/` and `cacheDir/backup_tmp/`), and local ML Kit SDK files (`com.google.mlkit.internal` and `com.google.android.datatransport.events`, resetting the per-installation ML Kit identifier).
- **Data processed by Google:** If you used your own Gemini API key via Cloud BYOK, any retention or deletion of requests processed by Google is controlled through your Google AI Studio / Google Cloud account settings under Google's policies. Technical diagnostics sent by Google's ML Kit SDK are governed by the [Google Privacy Policy](https://policies.google.com/privacy).

---

## 10. Health & Nutrition Information Notice

Kcalio processes self-entered nutrition, calorie, body metric, and body weight information solely to provide personal dietary tracking on your device. Kcalio is not a medical device and does not provide medical advice. For Kcalio's full medical disclaimer, nutrition and AI accuracy disclosures, and limitation of liability, see the [Terms of Use & Health Disclaimer](https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md). Except for meal descriptions or downscaled meal photos you explicitly choose to send to Google's Gemini API via Cloud BYOK, your health, nutrition, body metric, and weight data is never transmitted off-device or shared with any third party (including Google ML Kit diagnostics).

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
