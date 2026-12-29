# Kcalio — Android App Requirements Specification (Agent-Ready)

> **Purpose:** Single source of truth for building **Kcalio**, an offline-first Android calorie & macro tracker in **Kotlin + Jetpack Compose** supporting **Android 11+ (`minSdk = 30`)** with **zero backend**, local **SQLite (Room 3.0)**, **BYOK (Bring Your Own Key) Gemini REST API**, and **On-Device Gemini Nano (ML Kit GenAI)** as an automatic offline fallback.

---

## 1. Hard Constraints & Non-Negotiables (READ FIRST)

### DO
* **Zero Backend:** All user data MUST be stored locally on-device (SQLite + local DataStore preferences). No cloud database, no user accounts, no developer-hosted proxy server.
* **Strict Stable Dependencies:** Pin ONLY the exact stable versions listed in Section 2. Do not upgrade to `-alpha`, `-beta`, or `-rc` artifacts.
* **AGP 9.x Built-in Kotlin:** Use AGP `9.5.3` with built-in Kotlin support.
* **Android 11+ Support (`minSdk = 30`):** Compile against `compileSdk = 37.1` (required by Compose BOM `2026.12.00`) while keeping `minSdk = 30` and guarding API 31+ features (Dynamic Color, `dataExtractionRules`).
* **Strict BYOK:** The user supplies their own Gemini API key in Settings. Store it ONLY in **Jetpack DataStore (`1.3.0`) encrypted with Google Tink (`1.24.0`, AEAD + Android Keystore)**.
* **Direct REST for Cloud AI:** Call the Gemini Developer REST API directly via **Ktor Client (`3.6.3`)** + `kotlinx.serialization` with the user's key in the `x-goog-api-key` header.
* **On-Device Fallback:** Use **ML Kit GenAI Prompt API (`1.0.0`)** for local Gemini Nano inference when offline, unconfigured, or when Cloud BYOK fails.
* **Bundled SQLite:** Use `androidx.sqlite:sqlite-bundled:2.7.1` (`BundledSQLiteDriver`) with **Room `3.0.3`** so `@Fts5` works identically on all devices.
* **Immutable Log Snapshots:** Always copy resolved `foodName`, `grams`, `kcal`, `proteinG`, `carbsG`, `fatG`, and `aiSource` onto every `food_logs` row at insert time.
* **ISO Local Dates:** Store diary, goal, and weight dates as `YYYY-MM-DD` strings (`java.time.LocalDate.toString()`), never Unix epoch timestamps.

### DO NOT
* **DO NOT** apply the legacy `org.jetbrains.kotlin.android` Gradle plugin (AGP 9.x includes built-in Kotlin and fails if applied).
* **DO NOT** hardcode any API key in `BuildConfig`, `../gradle.properties`, or source code.
* **DO NOT** use deprecated `EncryptedSharedPreferences` (`androidx.security:security-crypto`).
* **DO NOT** use the deprecated `com.google.ai.client.generativeai` Android SDK or Firebase AI Logic.
* **DO NOT** use deprecated Compose value-based `BasicTextField` + `VisualTransformation` or stateless `Slider` (use `TextFieldState` and `SliderState` per Compose BOM `2026.12.00`).
* **DO NOT** export the BYOK API key in `.sqlite`, JSON, or CSV backups, and never log keys or `x-goog-api-key` headers to Logcat.
* **DO NOT** auto-insert raw AI estimates into `food_logs` without showing the editable **Review & Confirm** UI first.
* **DO NOT** request legacy external storage permissions (`READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE`). Use System Photo Picker (`PickVisualMedia`) and Storage Access Framework (SAF).

---

## 2. Target Platform & Pinned Stable Tech Stack

| Layer | Pinned Stable Version | Notes |
| :--- | :--- | :--- |
| **Build JDK** | **JDK 21 LTS** (minimum JDK 17) | Recommended LTS toolchain for AGP 9.5.x |
| **AGP & Gradle** | **AGP `9.5.3`** · **Gradle `9.6.0+`** | Built-in Kotlin enabled; do not add `kotlin-android` plugin |
| **Language & KSP** | **Kotlin `2.5.0`** (fallback: `2.4.21`) + KSP `2.3.6+` | `2.5.0` has security support through June 2028 |
| **Android SDK** | **`minSdk = 30`** (Android 11), **`compileSdk = 37.1`**, **`targetSdk = 37`** | Supports Android 11 through Android 17 |
| **UI & Material 3** | **Compose BOM `2026.12.00`** (UI `1.13.1`, Material 3 `1.5.0`) | Gate Dynamic Color to `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` |
| **Navigation** | **Navigation 3 `1.2.1`** (`androidx.navigation3`) | `NavDisplay`, `entryProvider`, `NavKey`, `rememberNavBackStack` |
| **Database** | **Room `3.0.3`** (`androidx.room3:room3-*`, `androidx.room3` plugin) + **`sqlite-bundled:2.7.1`** | `BundledSQLiteDriver()` + `@Fts5` |
| **Secret & Pref Storage** | **DataStore `1.3.0`** (`datastore`, `datastore-preferences`, `datastore-tink`) + **Tink `1.24.0`** | AEAD encryption backed by Android Keystore |
| **Networking & Serialization** | **Ktor Client `3.6.3`** (`okhttp`, `content-negotiation`, `kotlinx-json`) + **`kotlinx-serialization-json:1.13.0`** | Direct Gemini Developer REST API calls & JSON backups |
| **On-Device AI** | **ML Kit GenAI `1.0.0`** (`genai-prompt`, `genai-schema`, `genai-schema-compiler`) | Stable 1.0.0; `@Generable` typed structured output |
| **Async & DI** | Kotlin Coroutines + `StateFlow` / `Flow`; Hilt (or Koin / manual `AppContainer`) | Unidirectional Data Flow (UDF) |
| **Media & Files** | `PickVisualMedia`, `TakePicture` + `FileProvider`, `CreateDocument`, `OpenDocument` | Zero storage permissions on Android 11+ |

---

## 3. Recommended Package Architecture

```text
com.kcalio.app/
├── data/
│   ├── local/
│   │   ├── Fts5QuerySanitizer.kt   # NFC-safe FTS5 query sanitizer shared by catalog, user, and AI reconciliation
│   │   ├── catalog/         # CatalogDatabase (read-only), CatalogFoodEntity, CatalogFoodFts, CatalogDao
│   │   ├── user/            # UserDatabase (read-write), UserDatabaseHolder, Entities, CustomFoodFts, DAOs, Migrations
│   │   ├── preferences/     # UserPreferencesStore (DataStore Preferences 1.3.0 — non-secret settings & profile)
│   │   ├── security/        # TinkKeyStoreManager, EncryptedApiKeyStore (DataStore 1.3.0 + Tink 1.24.0)
│   │   └── backup/          # WalSafeSqliteBackupManager (VACUUM INTO + SAF), JsonCsvExporter
│   ├── ai/
│   │   ├── AiFoodEstimator.kt        # Common interface
│   │   ├── ByokGeminiRestClient.kt   # Ktor REST client + JSON Schema + Bitmap downscaler
│   │   ├── GeminiNanoClient.kt       # ML Kit GenAI Prompt 1.0.0 + @Generable + status/download
│   │   ├── AiRoutingEngine.kt        # Auto (BYOK -> Nano), BYOK_ONLY, NANO_ONLY, DISABLED
│   │   └── NetworkMonitor.kt         # ConnectivityManager.NetworkCallback StateFlow<Boolean>
│   └── repository/          # DiaryRepository, FoodCatalogRepository, GoalRepository, WeightRepository, AiUsageRepository
├── domain/
│   ├── model/               # ParsedMealResult, ParsedFoodItem, AiSource, ConfidenceLevel, GoalPlan
│   └── usecase/             # CalculateGoalPlanUseCase, ReconcileAiItemsWithCatalogUseCase
└── ui/
    ├── navigation/          # AppNavDisplay, Route (NavKey sealed interface)
    ├── theme/               # Material 3 Theme (Light/Dark + API 31+ Dynamic Color)
    ├── diary/               # DiaryScreen, DiaryViewModel, QuickAddSheet, AddFoodSheet
    ├── catalog/             # CatalogSearchScreen, CustomFoodSheet
    ├── ai/                  # AiEstimatorSheet, AiReviewConfirmSheet, AiViewModel
    └── settings/            # SettingsScreen, SettingsViewModel, GoalCalculatorSheet, NanoDownloadCard
```

---

## 4. Database Schema (Room `3.0.3` + `BundledSQLiteDriver`)

Use **two separate `RoomDatabase` instances**, both initialized with `.setDriver(BundledSQLiteDriver())`:

### 4.1 `CatalogDatabase` (`catalog.db` — Read-Only, Version 2, `exportSchema = true`)
Pre-packaged USDA FoodData Central (*Foundation Foods* + *SR Legacy*) and curated Philippine foods in `assets/databases/catalog.db`.
* `catalog_foods`: `id` (PK, stable USDA `fdc_id` or curated ID `>= 90000000`), `name` (`COLLATE NOCASE`), `brand` (`""`), `kcalPer100g`, `proteinPer100g`, `carbsPer100g`, `fatPer100g`
* `catalog_food_portions`: `id` (PK), `catalogFoodId` (FK -> `catalog_foods.id` `ON DELETE CASCADE`), `unitLabel` (singular, non-`'g'`), `gramsPerUnit`, `defaultQuantity` (`1.0`), `sortOrder` (`0`, `UNIQUE(catalog_food_id, sort_order)`)
* `catalog_foods_fts` (`CatalogFoodFts`, `@Fts5(contentEntity = CatalogFoodEntity::class, contentRowId = "id", tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics", "2"])`): indexes `name`, `brand` (SQLite FTS5 ``tokenize=`unicode61 remove_diacritics 2` ``).

### 4.2 `UserDatabase` (`user.db` — Read-Write, Version 2, `exportSchema = true`)
1. **`custom_foods`** (+ `@Fts5` virtual table `custom_foods_fts` / `CustomFoodFts` with `contentRowId = "id"`, `unicode61 remove_diacritics 2`):
   * `id: Long` (PK, autoGenerate)
   * `name: String` (`COLLATE NOCASE`), `brand: String = ""`
   * `kcalPer100g: Double`, `proteinPer100g: Double`, `carbsPer100g: Double`, `fatPer100g: Double`
   * `isFavorite: Boolean = false`
   * `createdAt: Long`, `updatedAt: Long`, `deletedAt: Long? = null`
2. **`custom_food_portions`** (normalized 1:0..N portions; `sort_order = 0` is default serving):
   * `id: Long` (PK, autoGenerate), `customFoodId: Long` (FK -> `custom_foods.id` `ON DELETE CASCADE`)
   * `unitLabel: String` (singular, non-`'g'`), `gramsPerUnit: Double`, `defaultQuantity: Double = 1.0`, `sortOrder: Int = 0` (`UNIQUE(custom_food_id, sort_order)`)
3. **`catalog_favorites`** (stores favorited USDA `fdc_id` keys since `catalog.db` is strictly read-only):
   * `catalogFoodId: Long` (PK, logical reference to `catalog_foods.id`)
   * `createdAt: Long`
4. **`food_logs`** (Snapshotted nutrition — immune to future food edits; optional provenance/portion normalized into 1:0..1 subtype tables below):
   * `id: Long` (PK, autoGenerate)
   * `dateIso: String` (Indexed, `YYYY-MM-DD`)
   * `mealSlot: String` (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACKS`)
   * `foodName: String`, `grams: Double`
   * `kcal: Double`, `proteinG: Double`, `carbsG: Double`, `fatG: Double`
   * `aiSource: String` (`MANUAL`, `CATALOG`, `CLOUD_BYOK`, `ON_DEVICE_NANO`)
   * `notes: String = ""`
   * `createdAt: Long`, `updatedAt: Long`, `deletedAt: Long? = null`
5. **`food_log_catalog_sources`** (1:0..1 subtype, `foodLogId` PK/FK -> `food_logs.id` `ON DELETE CASCADE`, `catalogFoodId: Long`)
6. **`food_log_custom_sources`** (1:0..1 subtype, `foodLogId` PK/FK -> `food_logs.id` `ON DELETE CASCADE`, `customFoodId: Long` FK -> `custom_foods.id` `ON DELETE CASCADE`)
7. **`food_log_portions`** (1:0..1 subtype for non-gram logged display units, `foodLogId` PK/FK -> `food_logs.id` `ON DELETE CASCADE`, `quantity: Double > 0.0`, `unitLabel: String` singular non-`'g'`)
8. **`daily_goals`** (Effective-dated):
   * `effectiveDateIso: String` (PK, `YYYY-MM-DD`)
   * `goalMode: String` (`TIMEFRAME_PLAN`, `MANUAL`)
   * `goalDirection: String` (`LOSE`, `MAINTAIN`, `GAIN`; defaults to `MAINTAIN` in `MANUAL` mode while permitting any direction)
   * `kcalTarget: Int`, `proteinTargetG: Int`, `carbsTargetG: Int`, `fatTargetG: Int`
   * `updatedAt: Long`
9. **`daily_goal_timeframe_plans`** (1:0..1 subtype for `TIMEFRAME_PLAN` `LOSE`/`GAIN`, `effectiveDateIso` PK/FK -> `daily_goals.effectiveDateIso` `ON DELETE CASCADE`, `targetWeightChangeKg: Double > 0.0`, `timeframeWeeks: Int >= 1`)
10. **`weight_logs`**:
   * `dateIso: String` (PK, `YYYY-MM-DD`)
   * `weightKg: Double`, `updatedAt: Long`, `deletedAt: Long? = null`
11. **`ai_usage_logs`**:
   * `id: Long` (PK, autoGenerate)
   * `timestampEpochMs: Long`, `engine: String` (`CLOUD_BYOK` | `ON_DEVICE_NANO`), `success: Boolean`

---

## 5. Goal Calculation & Daily Targets (`CalculateGoalPlanUseCase`)

Support **two goal-setting modes** in Settings (and onboarding), both saving an effective-dated row into `daily_goals` so historical days retain the goal that was active on that date:

### 5.1 Mode A — Timeframe Goal Calculator ("Lose/Gain $N$ kg in $N$ weeks")
* **Inputs:**
  * User stats: `sex` (`MALE` | `FEMALE`), `ageYears`, `weightKg`, `heightCm`, `activityLevel` (`SEDENTARY = 1.2`, `LIGHT = 1.375`, `MODERATE = 1.55`, `ACTIVE = 1.725`). Persist `sex`, `ageYears`, `heightCm`, and `activityLevel` in `UserPreferencesStore`; pre-fill `weightKg` from the latest active `weight_logs` entry on or before today, and upsert today's `weight_logs` row when saving a `TIMEFRAME_PLAN` goal so entered weight is retained.
  * Goal target: `goalDirection` (`LOSE`, `MAINTAIN`, `GAIN`), `targetWeightChangeKg` ($N$ kg, e.g., `5.0`), and `timeframeWeeks` ($N$ weeks, e.g., `10`). (`targetWeightChangeKg` and `timeframeWeeks` are `null` for `MAINTAIN`.)
* **Formulas:**
  * **BMR (Mifflin-St Jeor):**
    $$\text{BMR} = (10 \times \text{weightKg}) + (6.25 \times \text{heightCm}) - (5 \times \text{ageYears}) + s$$
    where $s = +5$ for `MALE` and $s = -161$ for `FEMALE`.
  * **Maintenance (TDEE):**
    $$\text{TDEE} = \text{BMR} \times \text{activityMultiplier}$$
  * **Daily Calorie Adjustment** (using $1\text{ kg} \approx 7700\text{ kcal}$):
    $$\text{dailyDelta} = \frac{\text{targetWeightChangeKg} \times 7700}{\text{timeframeWeeks} \times 7}$$
    * For `LOSE`: $\text{kcalTarget} = \text{round}(\text{TDEE} - \text{dailyDelta})$
    * For `GAIN`: $\text{kcalTarget} = \text{round}(\text{TDEE} + \text{dailyDelta})$
    * For `MAINTAIN`: $\text{kcalTarget} = \text{round}(\text{TDEE})$
  * **Projected Finish Date & Rate:** Display `weeklyRateKg = targetWeightChangeKg / timeframeWeeks`. In the live calculator preview, display `projectedDate = LocalDate.now().plusWeeks(timeframeWeeks.toLong())`; for an already-saved `TIMEFRAME_PLAN` goal (where `timeframeWeeks != null`), anchor to `goal.timeframeWeeks?.let { LocalDate.parse(goal.effectiveDateIso).plusWeeks(it.toLong()) }` so the target date does not slide forward every day.
  * **Default Macro Split (Editable):**
    * Protein: $1.8\text{ g/kg}$ of current body weight (capped at 40% of total kcal).
    * Fat: $27\%$ of `kcalTarget` divided by $9\text{ kcal/g}$.
    * Carbs: remaining calories divided by $4\text{ kcal/g}$ (clamped at `>= 0`).
* **Safety Guardrails (Non-Blocking Warnings):**
  * Require a valid positive target (`kcalTarget >= 1`) to save — block save only if `kcalTarget <= 0` (prompting the user to extend the timeframe or adjust target), never silently clamping positive targets.
  * Show a clear Material 3 warning banner if `kcalTarget < 1200` (`FEMALE`) or `kcalTarget < 1500` (`MALE`), OR if `weeklyRateKg > 1.0` kg/week during weight loss.
  * Suggest a safer timeframe (e.g., *"Consider extending to X weeks to stay above 1,500 kcal/day"*), while still allowing the user to adjust or apply.

### 5.2 Mode B — Manual Daily Calorie Target ("$N$ kcal per day")
* **Inputs:**
  * Direct numeric entry for `kcalTarget` (`>= 1`, e.g., `1800` kcal/day).
  * Optional manual entry for `proteinTargetG`, `carbsTargetG`, `fatTargetG` (or auto-fill from a quick macro preset like *Balanced 30/40/30* or *High Protein 35/35/30*).
* **Behavior:** Immediately overrides the active daily target from `LocalDate.now()` onward without requiring user stats or a timeframe. Persists `goalMode = MANUAL`, `targetWeightChangeKg = null`, `timeframeWeeks = null`, and defaults `goalDirection` to `MAINTAIN` (while permitting `LOSE`, `MAINTAIN`, or `GAIN`).

---

## 6. AI Engine Specification (BYOK Primary + Gemini Nano Backup)

### 6.1 Shared Data Contracts
```kotlin
@Serializable
data class ParsedMealResult(
    val items: List<ParsedFoodItem>
)

@Serializable
data class ParsedFoodItem(
    val name: String,
    val estimatedGrams: Double,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val assumptions: String = "",
    val confidence: ConfidenceLevel = ConfidenceLevel.MEDIUM
)

enum class ConfidenceLevel { HIGH, MEDIUM, LOW }
enum class AiSource { MANUAL, CATALOG, CLOUD_BYOK, ON_DEVICE_NANO }
enum class AiRoutingMode { AUTO, BYOK_ONLY, NANO_ONLY, DISABLED }
```

### 6.2 Routing State Machine (`AiRoutingEngine`)
* **`AUTO` (Default):**
  1. Check `NetworkMonitor.isOnline` AND `EncryptedApiKeyStore.hasKey()`.
  2. If both true → call `ByokGeminiRestClient`.
  3. On HTTP `401`/`403` (invalid/revoked key) → log `(CLOUD_BYOK, success = false)` in `ai_usage_logs` and surface an actionable key error prompting Settings check, with a one-tap option to fall back to Nano (logged separately as `ON_DEVICE_NANO` if tapped) or manual entry.
  4. On offline, missing key, HTTP `429`, HTTP `5xx`, or timeout → automatically fall back to `GeminiNanoClient` and record the fallback reason for UI display.
  5. If Nano is also unavailable → return a structured error prompting manual logging.
* **`BYOK_ONLY`:** Call `ByokGeminiRestClient` only; do not invoke Nano.
* **`NANO_ONLY`:** Call `GeminiNanoClient` only; zero network calls.
* **`DISABLED`:** Hide/disable AI entry points.

### 6.3 Cloud BYOK Client (`ByokGeminiRestClient`)
* **Endpoint:** `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
* **Headers:** `Content-Type: application/json`, `x-goog-api-key: <decrypted-user-key>`
* **Default Model Presets:** `gemini-helium` (default), `gemini-3.5-flash-lite`, `gemini-3.6-flash`, plus a custom model ID text field.
* **Structured Output:** Set `generationConfig.responseMimeType = "application/json"` and pass `responseJsonSchema` matching `ParsedMealResult`.
* **Optional Grounding:** Support a Settings toggle to enable Google Search grounding for packaged/restaurant meals.
* **Photo Handling:** Downscale selected/captured `Bitmap` on `Dispatchers.Default` to max `1024 px` on the longest edge and JPEG-compress (~80% quality) before Base64 encoding into `inlineData`.

### 6.4 On-Device Gemini Nano Backup (`GeminiNanoClient`)
* **Lifecycle:** Obtain client via `Generation.getClient()`; call `generativeModel.close()` in `ViewModel.onCleared()` or app teardown.
* **Status & Download:** Expose `generativeModel.checkStatus()` (`AVAILABLE`, `DOWNLOADABLE`, `DOWNLOADING`, `UNAVAILABLE`). When `DOWNLOADABLE`, provide an explicit user-triggered download button in Settings that collects `generativeModel.download()` progress events.
* **Warmup:** Call `generativeModel.warmup()` when opening the AI Estimator sheet if status is `AVAILABLE`.
* **Structured Output:** Check `generativeModel.getAvailableFeatures().contains(Feature.STRUCTURED_OUTPUT)`. If supported, use `generateTypedContentRequest` with `@Generable` / `@Guide` annotated classes; otherwise fall back to text JSON prompting with regex `{...}` extraction and `kotlinx.serialization` parsing.
* **Android 11+ Graceful Degradation:** Older Android 11–13 devices, unsupported hardware, or unlocked bootloaders return `UNAVAILABLE` — surface a clear status pill in Settings and fall back cleanly to BYOK Cloud or manual SQLite tracking without crashing. Restrict Nano calls to foreground UI interactions.

### 6.5 Hybrid Catalog Reconciliation & Mandatory Review
1. After receiving `ParsedMealResult`, run `ReconcileAiItemsWithCatalogUseCase` to optionally match simple whole foods against `CatalogDatabase` FTS5.
2. Present the **Review & Confirm** bottom sheet showing:
   * Provenance badge (`Cloud BYOK`, `On-Device Nano`, or `Catalog Match`) + fallback notice if triggered.
   * Editable fields per item: `name`, `estimatedGrams`, `kcal`, `proteinG`, `carbsG`, `fatG`, `assumptions`, `confidence`.
   * Checkbox to include/exclude each item and a **"Save to My Foods"** toggle to cache confirmed AI items into `custom_foods` (plus `custom_food_portions`) for future 100% offline logging. Hide/disable **"Save to My Foods"** for unmodified `Catalog Match` items (already stored offline in `catalog.db`) and when `estimatedGrams < 0.1` (preventing per-100g scaling overflow). If the user edits macros on a Catalog-reconciled item, log it under the originating AI engine (`CLOUD_BYOK` / `ON_DEVICE_NANO`), inserting a `food_log_custom_sources` link row when saved to My Foods (or omitting it when not saved) and an optional `food_log_portions` row for non-gram units.

---

## 7. Security, Backup & Android 11+ Manifest Rules

1. **Android Auto Backup Exclusion (`AndroidManifest.xml`):**
   * Configure **both** `android:fullBackupContent` (for Android 11 / API 30) and `android:dataExtractionRules` (for Android 12+ / API 31+, covering both `<cloud-backup>` and `<device-transfer>`) to **exclude** all Room database files (`database/.`, covering `user.db*`, `catalog.db*`, and restore temp/rollback files), the Tink-encrypted DataStore + keyset files (`datastore/encrypted_api_key.pb`, `kcalio_tink_keyset_prefs.xml`), and the user preferences/profile DataStore (`datastore/kcalio_preferences.preferences_pb`) so zero user data or secrets leave the device via cloud Auto Backup.
2. **WAL-Safe `.sqlite` Backup (`CreateDocument`):**
   * Execute `VACUUM INTO ?` targeting a temporary cache file on `UserDatabase` (outside any transaction) to produce a single consistent `.sqlite` file free of `-wal`/`-shm` sidecars, stream it to the user's SAF `Uri` using `"wt"` truncate mode, and delete the temp file (plus sweep orphans on startup).
3. **WAL-Safe `.sqlite` Restore (`OpenDocument`):**
   * Copy the selected SAF `Uri` to a same-filesystem staging file (`user.db.staging`), validate the 16-byte SQLite header (rejecting uncheckpointed raw WAL files where header byte `18 == 2 || byte 19 == 2`), `PRAGMA integrity_check == "ok"`, `user_version == SCHEMA_VERSION` (`2`), and all 11 required base tables + FTS5/metadata tables (`food_logs`, `food_log_catalog_sources`, `food_log_custom_sources`, `food_log_portions`, `custom_foods`, `custom_food_portions`, `custom_foods_fts`, `catalog_favorites`, `daily_goals`, `daily_goal_timeframe_plans`, `weight_logs`, `ai_usage_logs`, `room_master_table`, plus FTS5 shadow tables and `sqlite_sequence`) per `database-schema.md` §7.3 Check #1–#5.
   * Create a WAL-complete rollback snapshot (`VACUUM INTO user.db.rollback`) and write a `user.db.restore_in_progress` marker, close `UserDatabase`, delete `-wal`/`-shm`/`-journal`, atomically replace `user.db` via `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` (never deleting `user.db` before moving), reopen Room, verify Room identity/migrations + FTS5 `'rebuild'` & `'integrity-check'`, and delete the marker and rollback file only after verification succeeds (rolling back automatically on any error or mid-restore crash restart).
4. **JSON & CSV Exports:**
   * Export full re-importable JSON (`kotlinx.serialization`, Replace-All re-import semantics) covering all active `UserDatabase` tables plus non-secret `UserPreferencesStore` settings/profile, and spreadsheet-ready RFC 4180 CSV diary/weight logs via SAF (`"wt"` mode). Never include the BYOK API key or Tink keysets.

---

## 8. UI & UX Requirements (Simple v1 — 4 Destinations)

* **State Management:** Unidirectional Data Flow (Room `Flow` → `ViewModel` `StateFlow` → stateless `@Composable`). Preserve draft forms and AI review state across rotation/process death via `SavedStateHandle`.
* **Theming:** Material 3 Light and Dark themes on Android 11+; gate `dynamicLightColorScheme` / `dynamicDarkColorScheme` behind `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`.
* **Edge-to-Edge & IME:** Enable edge-to-edge display; apply `imePadding()` on all bottom sheets and forms. Use `TextFieldState` with `KeyboardType.Decimal` for numeric inputs and provide quick-increment chips (`+50g`, `+100g`, `1 serving`).
* **Destinations (Navigation 3 `1.2.1`):**
  1. **`Diary` (Home):** Date switcher (`LocalDate`), calorie progress ring + Protein/Carbs/Fat bars, meal slots (*Breakfast, Lunch, Dinner, Snacks*), **Copy Yesterday**, **Quick Add**, **Add Food**, and **AI Estimate** actions.
  2. **`Catalog`:** Debounced (`200 ms`) FTS5 search across `catalog_foods` + `custom_foods`, **Recent** & **Favorites** filters, gram/serving logging sheet, and **Create Custom Food** form.
  3. **`AiEstimator`:** Text prompt + `PickVisualMedia` / `TakePicture` photo attachment, active engine pill, and the **Review & Confirm** staging list.
  4. **`Settings`:** **Goal Calculator** (Timeframe Plan: Lose/Gain $N$ kg in $N$ weeks + Manual $N$ kcal/day override), BYOK API key management + Test Connection + Model selector + usage counter, Gemini Nano status & download card, and `.sqlite` / JSON / CSV backup & restore.

---

## 9. Out of Scope for v1 (Defer to v2)
* Multi-serving recipe builder with raw-to-cooked yield math and meal combos.
* Barcode scanner (ML Kit Barcode) and Open Food Facts online lookup.
* Adaptive TDEE engine and weekday/weekend calorie cycling.
* Water tracker, fasting timer, and micronutrient tracking.
* Multi-month custom `Canvas` overlay charts and calendar heatmaps.
* Cross-device file sync (Syncthing merge logic).

---

## 10. Implementation Milestones & Acceptance Criteria

### Milestone 1 — Local Room 3.0 Core & Goal Calculator
- [x] Configure Gradle with JDK 21 LTS, AGP `9.5.3` (built-in Kotlin, no `kotlin-android` plugin), Kotlin `2.5.0`, KSP, `minSdk = 30`, `compileSdk = 37.1`, `targetSdk = 37`, Compose BOM `2026.12.00`, Navigation 3 `1.2.1`, Room `3.0.3`, and `sqlite-bundled:2.7.1`.
- [x] Implement `UserDatabase` with `BundledSQLiteDriver()`, entities, DAOs, and `exportSchema = true`.
- [x] Implement `CalculateGoalPlanUseCase` supporting both **Lose/Gain $N$ kg in $N$ weeks** (with safety warnings) and **Manual $N$ kcal/day** mode, persisted to effective-dated `daily_goals`.
- [x] Build `Diary` screen with date navigation (`LocalDate`), calorie/macro summary, meal slots, Quick-Add, Custom Food creation, and API 31+ gated Dynamic Color.
- [x] Verify snapshotted `food_logs` remain unchanged when a `custom_foods` row is edited or deleted.

### Milestone 2 — Offline Catalog & Fast Logging
- [x] Bundle trimmed USDA `catalog.db` in `assets/databases/` and wire read-only `CatalogDatabase` with `@Fts5`.
- [x] Implement debounced unified search (`catalog_foods` + `custom_foods`), Recents/Favorites, gram/serving chips, Copy Yesterday, and basic weight log with 7-day rolling average.

### Milestone 3 — BYOK Gemini Cloud Estimator
- [x] Implement DataStore `1.3.0` + Tink `1.24.0` encrypted storage for the BYOK API key and add both `fullBackupContent` (API 30) and `dataExtractionRules` (API 31+) exclusions in `AndroidManifest.xml`.
- [x] Build `ByokGeminiRestClient` (Ktor `3.6.3` + JSON Schema) with `Dispatchers.Default` bitmap downscaling (`<= 1024px`).
- [x] Build `AiEstimator` + mandatory **Review & Confirm** bottom sheet with **Save to My Foods** caching and Settings **Test Connection**.

### Milestone 4 — Gemini Nano Backup & SQLite Vault
- [ ] Integrate ML Kit GenAI `1.0.0` (`genai-prompt`, `genai-schema`, `genai-schema-compiler`) with `checkStatus()`, `download()` progress UI, `warmup()`, `@Generable` structured output, and clean `UNAVAILABLE` degradation on older Android 11+ hardware.
- [ ] Wire `NetworkMonitor` + `AiRoutingEngine` so `AUTO` fails over seamlessly from BYOK to Nano when offline or on HTTP `429`/`5xx`/timeout (and surfaces actionable errors on `401`/`403`).
- [ ] Implement WAL-safe `.sqlite` backup (`VACUUM INTO`) and restore via SAF, plus key-free JSON and CSV exports.