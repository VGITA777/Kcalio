package com.kcalio.app.ui.settings

import androidx.annotation.DrawableRes
import com.kcalio.app.R

/**
 * External HTTPS links referenced by `PRIVACY_POLICY.md`.
 */
object PrivacyPolicyLinks {
    const val ONLINE_POLICY_URL: String = KcalioProjectLinks.PRIVACY_POLICY_URL
    const val ONLINE_POLICY_DISPLAY_HOST: String = KcalioProjectLinks.PRIVACY_POLICY_DISPLAY_HOST

    const val GITHUB_REPO_URL: String = KcalioProjectLinks.GITHUB_REPO_URL
    const val GITHUB_REPO_DISPLAY_HOST: String = KcalioProjectLinks.GITHUB_REPO_DISPLAY_HOST

    const val GITHUB_ISSUES_URL: String = "https://github.com/VGITA777/Kcalio/issues"
    const val GITHUB_ISSUES_DISPLAY_HOST: String = "github.com/VGITA777/Kcalio/issues"

    const val AI_STUDIO_API_KEYS_URL: String = GoogleAiStudioLinks.API_KEYS_URL
    const val AI_STUDIO_API_KEYS_DISPLAY_HOST: String = GoogleAiStudioLinks.API_KEYS_DISPLAY_HOST

    const val GEMINI_MODEL_IDS_URL: String = GoogleAiStudioLinks.MODEL_IDS_URL
    const val GEMINI_MODEL_IDS_DISPLAY_HOST: String = GoogleAiStudioLinks.MODEL_IDS_DISPLAY_HOST

    const val GOOGLE_PRIVACY_POLICY_URL: String = "https://policies.google.com/privacy"
    const val GOOGLE_PRIVACY_POLICY_DISPLAY_HOST: String = "policies.google.com/privacy"

    const val GEMINI_API_TERMS_URL: String = "https://ai.google.dev/gemini-api/terms"
    const val GEMINI_API_TERMS_DISPLAY_HOST: String = "ai.google.dev/gemini-api/terms"

    const val ML_KIT_DATA_DISCLOSURE_URL: String =
        "https://developers.google.com/ml-kit/guides/play-data-disclosure"
    const val ML_KIT_DATA_DISCLOSURE_DISPLAY_HOST: String =
        "developers.google.com/ml-kit/guides/play-data-disclosure"
}

/**
 * Ordered 1-to-1 section identifiers matching `PRIVACY_POLICY.md` Sections 1–13.
 */
enum class PrivacyPolicySectionId(
    val numberLabel: String,
    val shortTocTitle: String,
    val title: String,
) {
    OVERVIEW(
        numberLabel = "01",
        shortTocTitle = "Overview",
        title = "Overview",
    ),
    LOCAL_STORAGE(
        numberLabel = "02",
        shortTocTitle = "Local data",
        title = "Data stored locally on your device",
    ),
    NOT_COLLECTED(
        numberLabel = "03",
        shortTocTitle = "Not collected",
        title = "Data we do not collect",
    ),
    AI_ESTIMATION(
        numberLabel = "04",
        shortTocTitle = "AI estimation",
        title = "Optional AI meal estimation",
    ),
    PHOTOS_EXIF(
        numberLabel = "05",
        shortTocTitle = "Photos & EXIF",
        title = "Meal photos, camera capture, and EXIF metadata",
    ),
    PERMISSIONS(
        numberLabel = "06",
        shortTocTitle = "Permissions",
        title = "Android permissions",
    ),
    SECURITY_BACKUPS(
        numberLabel = "07",
        shortTocTitle = "Security & backups",
        title = "Data security, encryption, and backups",
    ),
    EXTERNAL_LINKS(
        numberLabel = "08",
        shortTocTitle = "External links",
        title = "External links",
    ),
    RETENTION_DELETION(
        numberLabel = "09",
        shortTocTitle = "Control & deletion",
        title = "Data retention, control, and deletion",
    ),
    HEALTH_NOTICE(
        numberLabel = "10",
        shortTocTitle = "Health notice",
        title = "Health & nutrition information notice",
    ),
    CHILDRENS_PRIVACY(
        numberLabel = "11",
        shortTocTitle = "Children's privacy",
        title = "Children's privacy",
    ),
    CHANGES(
        numberLabel = "12",
        shortTocTitle = "Changes",
        title = "Changes to this privacy policy",
    ),
    CONTACT(
        numberLabel = "13",
        shortTocTitle = "Contact",
        title = "Contact",
    ),
}

internal data class PrivacyPillar(
    val title: String,
    val summary: String,
    @param:DrawableRes val iconRes: Int,
)

internal data class LabeledDetail(
    val title: String,
    val body: String,
)

internal data class LocalStorageEntry(
    val category: String,
    val storageLocation: String,
    val fileTokens: List<String>,
    val fieldsStored: String,
    val purpose: String,
)

internal data class PermissionDisclosureEntry(
    val permissionName: String,
    val sourceLabel: String?,
    val purpose: String,
)

internal data class PolicyExternalLinkItem(
    val title: String,
    val url: String,
    val displayHost: String,
    @param:DrawableRes val iconRes: Int,
    val supportingLabel: String? = null,
)

/**
 * Structured offline representation of `PRIVACY_POLICY.md` (single source of truth).
 * Parity against the repository `PRIVACY_POLICY.md` is verified by `PrivacyPolicyContentParityTest`.
 */
internal object PrivacyPolicyDocument {
    const val EFFECTIVE_DATE: String = "December 29, 2026"
    const val LAST_UPDATED: String = "December 29, 2026"
    const val LAST_UPDATED_SHORT: String = "Dec 29, 2026"
    const val APP_NAME: String = "Kcalio"
    const val PACKAGE_NAME: String = "com.kcalio.app"
    const val MAINTAINER_HANDLE: String = "VGITA777"

    val sections: List<PrivacyPolicySectionId> = PrivacyPolicySectionId.entries

    // Section 1 — Overview
    const val overviewIntro: String =
        "Kcalio is an offline-first, open-source Android nutrition and calorie tracking application. Privacy is a core architectural principle of Kcalio."

    val corePillars: List<PrivacyPillar> = listOf(
        PrivacyPillar(
            title = "Zero developer backend",
            summary = "Kcalio does not operate any remote servers, cloud databases, or sync services.",
            iconRes = R.drawable.ic_privacy_tip,
        ),
        PrivacyPillar(
            title = "No user accounts",
            summary = "No account creation, sign-in, email address, phone number, or name is required.",
            iconRes = R.drawable.ic_check,
        ),
        PrivacyPillar(
            title = "No ads, cross-app tracking, or developer analytics",
            summary = "No advertising SDKs, behavioral analytics, crash-reporting telemetry, or cross-app tracking operated by the developer. (For Google ML Kit technical diagnostics, see Section 04.)",
            iconRes = R.drawable.ic_visibility_off,
        ),
        PrivacyPillar(
            title = "Local-first storage",
            summary = "Your food diary, custom foods, weight history, goals, body metrics, and settings stay on your device.",
            iconRes = R.drawable.ic_archive,
        ),
    )

    const val egressIntro: String = "Data leaves your device only in the following circumstances:"

    val egressCircumstances: List<LabeledDetail> = listOf(
        LabeledDetail(
            title = "Optional Cloud BYOK estimation or connection test",
            body = "You explicitly use Cloud BYOK (Bring Your Own Key) AI meal estimation or tap Test connection in Settings, sending requests directly from your device to Google's Gemini API with your own API key.",
        ),
        LabeledDetail(
            title = "Manual Gemini Nano model download",
            body = "You explicitly tap Download Gemini Nano in Settings to download optional on-device model weights via Android AICore / Google Play services.",
        ),
        LabeledDetail(
            title = "Bundled ML Kit GenAI Prompt SDK technical diagnostics",
            body = "Google's bundled ML Kit GenAI Prompt SDK (com.google.mlkit:genai-prompt) initializes locally on process start and, when AI routing mode includes on-device Gemini Nano (Auto or On-device Nano only), performs availability checks and may transmit limited technical SDK diagnostics (device/OS/hardware info, app package/version, per-installation ML Kit identifier, and SDK status/latency/error metrics — never meal prompts, photos, nutrition logs, or AI outputs) over HTTPS to Google (see Section 04).",
        ),
        LabeledDetail(
            title = "Manual user-selected backups and exports",
            body = "You manually export a backup or spreadsheet (.sqlite, .json, or .csv) to a storage location you choose.",
        ),
        LabeledDetail(
            title = "External links tapped in Settings or this policy",
            body = "You explicitly tap an external link in Settings or in the in-app Privacy Policy screen to open a website in your browser.",
        ),
    )

    // Section 2 — Data Stored Locally on Your Device
    const val localStorageIntro: String =
        "All personal nutrition and fitness data you enter in Kcalio is stored locally inside the app's private storage on your Android device."

    val localStorageEntries: List<LocalStorageEntry> = listOf(
        LocalStorageEntry(
            category = "Food diary logs",
            storageLocation = "Local SQLite database",
            fileTokens = listOf("user.db"),
            fieldsStored = "Entry date (YYYY-MM-DD), meal slot (Breakfast, Lunch, Dinner, Snacks), food name, grams, calories, protein, carbs, fat, portion quantity and unit, optional notes (including AI portion/preparation assumptions for confirmed AI entries), provenance source (MANUAL, CATALOG, CLOUD_BYOK, ON_DEVICE_NANO), optional source links (catalog_food_id or custom_food_id), creation/update timestamps, and soft-deletion timestamps (deleted_at).",
            purpose = "Track daily nutrition intake, history, Undo support, and statistics.",
        ),
        LocalStorageEntry(
            category = "Custom foods & favorites",
            storageLocation = "Local SQLite database",
            fileTokens = listOf("user.db"),
            fieldsStored = "Custom food name (including any confirmed AI items you choose to Save to My Foods), optional brand, per-100g nutrition values, custom serving units, favorite status, creation/update/archive (deleted_at) timestamps, and IDs + timestamps of favorited items from the bundled food catalog.",
            purpose = "Offline food search and fast meal logging.",
        ),
        LocalStorageEntry(
            category = "Daily goals & weight history",
            storageLocation = "Local SQLite database",
            fileTokens = listOf("user.db"),
            fieldsStored = "Effective-dated calorie and macronutrient targets, goal mode (Timeframe Plan or Manual), goal direction (Lose, Maintain, Gain), optional target weight change (kg) and timeframe (weeks), body weight entries (weight_kg, date), update timestamps, and weight soft-deletion timestamps (deleted_at).",
            purpose = "Calculate progress rings, 7-day rolling weight averages, and trend charts.",
        ),
        LocalStorageEntry(
            category = "Goal calculator body metrics",
            storageLocation = "Local Jetpack DataStore",
            fileTokens = listOf("kcalio_preferences"),
            fieldsStored = "Optional biological sex, age (years), height (cm), and activity level.",
            purpose = "Pre-fill and compute Mifflin-St Jeor BMR and TDEE calorie targets locally on-device.",
        ),
        LocalStorageEntry(
            category = "App preferences",
            storageLocation = "Local Jetpack DataStore",
            fileTokens = listOf("kcalio_preferences"),
            fieldsStored = "Theme mode (System/Light/Dark), color palette, AI routing mode, selected Gemini model preset or custom model ID, and Google Search grounding toggle.",
            purpose = "Customize app appearance and AI behavior.",
        ),
        LocalStorageEntry(
            category = "Local AI usage counters",
            storageLocation = "Local SQLite database",
            fileTokens = listOf("user.db", "ai_usage_logs"),
            fieldsStored = "Timestamp, AI engine (CLOUD_BYOK or ON_DEVICE_NANO), and success/failure flag. Prompts, photos, and raw AI responses are not stored in ai_usage_logs (only meal items you explicitly confirm are logged to food_logs and, if toggled, custom_foods).",
            purpose = "Display local request counts in Settings.",
        ),
        LocalStorageEntry(
            category = "Gemini BYOK API key & keyset (optional)",
            storageLocation = "Encrypted DataStore & SharedPreferences",
            fileTokens = listOf("encrypted_api_key.pb", "kcalio_tink_keyset_prefs", "kcalio_byok_keyset"),
            fieldsStored = "User-provided Google Gemini API key (encrypted at rest in encrypted_api_key.pb) and the Tink AEAD keyset (kcalio_byok_keyset, wrapped by Android Keystore).",
            purpose = "Authenticate direct Cloud BYOK requests to Google's Gemini API.",
        ),
    )

    val nonPersonalLocalFiles: List<LocalStorageEntry> = listOf(
        LocalStorageEntry(
            category = "Offline food catalog",
            storageLocation = "Read-only SQLite & noBackupFilesDir",
            fileTokens = listOf("catalog.db", "catalog_asset_revision.txt"),
            fieldsStored = "Bundled read-only food database built from USDA FoodData Central Foundation & SR Legacy datasets and curated Philippine foods, plus a single-integer revision marker in Android's noBackupFilesDir.",
            purpose = "Contains no personal user data; powers offline nutrition lookup.",
        ),
        LocalStorageEntry(
            category = "Google ML Kit SDK local storage",
            storageLocation = "Bundled SDK SharedPreferences & SQLite queue",
            fileTokens = listOf("com.google.mlkit.internal", "com.google.android.datatransport.events"),
            fieldsStored = "Per-installation ML Kit diagnostic identifier, local model state, and a SQLite queue buffering technical SDK diagnostic events prior to HTTPS upload.",
            purpose = "Managed internally by Google's ML Kit GenAI Prompt and datatransport libraries.",
        ),
    )

    // Section 3 — Data We Do Not Collect
    const val notCollectedIntro: String =
        "The Kcalio developer does not collect, receive, sell, rent, or have access to any of your personal data. Specifically, Kcalio does not collect or integrate:"

    val notCollectedItems: List<String> = listOf(
        "Account credentials, names, email addresses, or phone numbers.",
        "Advertising IDs or advertising networks.",
        "First-party or third-party behavioral analytics, marketing/advertising telemetry, or automated crash-reporting SDKs (see Section 04 regarding limited technical diagnostics transmitted directly to Google by the bundled ML Kit GenAI Prompt SDK).",
        "Precise or approximate device location (GPS, Wi-Fi, or cell tower location).",
        "Contacts, call logs, SMS, microphone/audio recordings, or calendar data.",
        "Health Connect or third-party wearable/fitness platform data.",
    )

    // Section 4 — Optional AI Meal Estimation
    const val aiIntro: String =
        "Kcalio includes an optional AI Meal Estimator that estimates calories and macronutrients from a meal description and/or meal photo. You control how AI runs through Settings → AI meal estimator → AI routing mode."

    val aiNanoPoints: List<LabeledDetail> = listOf(
        LabeledDetail(
            title = "Local foreground inference",
            body = "On supported Android devices, Kcalio uses Google's ML Kit GenAI Prompt API (com.google.mlkit:genai-prompt) backed by Android AICore (Gemini Nano) to run meal estimation locally while Kcalio is open in the foreground.",
        ),
        LabeledDetail(
            title = "On-device Nano only mode",
            body = "Meal estimation runs 100% locally and never transmits your meal prompts, meal photos, nutrition data, or generated outputs over the network.",
        ),
        LabeledDetail(
            title = "Auto (BYOK → Nano) fallback",
            body = "Automatically falls back to on-device Gemini Nano if your device is offline, if no BYOK API key is configured, or if a Cloud BYOK request fails due to rate limiting (HTTP 429), server error (HTTP 5xx or another unexpected server status), or network timeout/error — and offers a manual fallback option if your API key is rejected with HTTP 401 or 403.",
        ),
        LabeledDetail(
            title = "Model download",
            body = "If Gemini Nano is supported but not yet downloaded, you may manually tap Download Gemini Nano in Settings. Model weights are downloaded by Android AICore / Google Play services, which requires network access and is governed by Google's terms and privacy policy.",
        ),
    )

    const val mlKitDiagnosticsHeading: String = "ML Kit SDK technical diagnostics"
    const val mlKitDiagnosticsIntro: String =
        "The bundled ML Kit SDK runs its standard library initializer on process start (MlKitInitProvider). Kcalio only invokes Gemini Nano availability checks (checkStatus()) when your AI routing mode is set to Auto (BYOK → Nano) or On-device Nano only (and skips those checks in Disabled and Cloud BYOK only modes). As part of Google's standard ML Kit Android SDK architecture (com.google.android.datatransport / Firelog), ML Kit may transmit limited technical diagnostics over HTTPS to Google (firebaselogging.googleapis.com), including:"

    val mlKitDiagnosticFields: List<String> = listOf(
        "Application package name (com.kcalio.app) and app version.",
        "Device manufacturer, model, Android OS version/build, and available ML hardware accelerators.",
        "A per-installation ML Kit identifier stored locally in com.google.mlkit.internal (used by Google solely for SDK diagnostics and usage metrics, not to identify you personally or track you across apps).",
        "Operational SDK metrics (initialization/availability checks, download events, latency, and error codes).",
    )

    const val mlKitDiagnosticsAssurance: String =
        "Your meal descriptions, meal photos, diary entries, body metrics, and AI estimation outputs are never included in ML Kit telemetry."

    val mlKitExternalLinks: List<PolicyExternalLinkItem> = listOf(
        PolicyExternalLinkItem(
            title = "Google Privacy Policy",
            url = PrivacyPolicyLinks.GOOGLE_PRIVACY_POLICY_URL,
            displayHost = PrivacyPolicyLinks.GOOGLE_PRIVACY_POLICY_DISPLAY_HOST,
            iconRes = R.drawable.ic_public,
        ),
        PolicyExternalLinkItem(
            title = "ML Kit Data Disclosure Guide",
            url = PrivacyPolicyLinks.ML_KIT_DATA_DISCLOSURE_URL,
            displayHost = PrivacyPolicyLinks.ML_KIT_DATA_DISCLOSURE_DISPLAY_HOST,
            iconRes = R.drawable.ic_privacy_tip,
        ),
    )

    const val byokEndpointToken: String =
        "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"

    val aiByokPoints: List<LabeledDetail> = listOf(
        LabeledDetail(
            title = "Direct device-to-Google HTTPS",
            body = "If you supply your own Google Gemini API key and run a meal estimate (or tap Test connection in Settings), Kcalio sends requests directly from your device over HTTPS (TLS) to Google's Gemini Developer REST API with your key in the x-goog-api-key header. Kcalio has no intermediary server and never sees your API key or request contents.",
        ),
        LabeledDetail(
            title = "Sent during meal estimation",
            body = "Your meal text description (or a generic identification prompt if you submit only a photo), system formatting instructions with a JSON nutrition schema, and if attached, a resized JPEG image encoded as Base64.",
        ),
        LabeledDetail(
            title = "Sent during Test connection",
            body = "A minimal \"ping\" message (maxOutputTokens = 8) with your selected model ID and either the unsaved key entered in the field or your previously saved API key to verify that the key works.",
        ),
        LabeledDetail(
            title = "Optional Google Search grounding (off by default)",
            body = "If you explicitly turn on Google Search grounding in Settings, Kcalio enables Google's google_search tool on Cloud BYOK requests so Gemini can look up packaged or restaurant nutrition facts based on your meal prompt.",
        ),
        LabeledDetail(
            title = "Third-party terms",
            body = "Data transmitted directly to Google's Gemini API under your own API key is processed by Google according to your Google AI Studio / Google Cloud account tier, the Google Privacy Policy, and the Gemini API Additional Terms of Service.",
        ),
    )

    val byokExternalLinks: List<PolicyExternalLinkItem> = listOf(
        PolicyExternalLinkItem(
            title = "Gemini API Additional Terms of Service",
            url = PrivacyPolicyLinks.GEMINI_API_TERMS_URL,
            displayHost = PrivacyPolicyLinks.GEMINI_API_TERMS_DISPLAY_HOST,
            iconRes = R.drawable.ic_menu_book,
        ),
    )

    val aiDisabledPoints: List<String> = listOf(
        "Selecting Disabled in AI routing mode hides AI meal estimation entry points across the app (including Diary AI actions and Cloud/Nano controls in Settings) and blocks all AI meal estimation inference and Cloud BYOK network requests.",
        "In both Disabled and Cloud BYOK only modes, Kcalio skips all Gemini Nano availability checks (checkStatus()), warmups, downloads, and on-device inference. Although the ML Kit SDK's bundled Android ContentProvider (MlKitInitProvider) still runs standard local library initialization at process start, Kcalio does not invoke ML Kit GenAI APIs or send any meal descriptions, photos, or nutrition data.",
    )

    const val aiReviewNote: String =
        "AI outputs are never automatically saved to your diary. All estimated items are presented in an editable Review & Confirm sheet where you can edit names, portions, macros, and assumptions, uncheck or discard items, or optionally toggle Save to My Foods before logging."

    // Section 5 — Meal Photos, Camera Capture, and EXIF Metadata
    val photoLifecycleItems: List<LabeledDetail> = listOf(
        LabeledDetail(
            title = "System Photo Picker (PickVisualMedia)",
            body = "When you tap Pick photo, Kcalio uses Android's System Photo Picker. Kcalio receives temporary read-only content:// access only to the single image you select, keeps that URI only in transient screen state, never copies it to permanent storage, and cannot browse your photo library.",
        ),
        LabeledDetail(
            title = "System camera delegation (TakePicture)",
            body = "When you tap Take photo, Kcalio launches your device's camera app using Android's TakePicture contract and an app-private FileProvider cache URI (cacheDir/ai_images/). Kcalio does not request the CAMERA permission.",
        ),
        LabeledDetail(
            title = "EXIF metadata stripping",
            body = "Before sending a photo to Cloud BYOK, Kcalio decodes the image into a bitmap on-device, applies orientation rotation, downscales it to a maximum of 1024 px on the longest edge, and re-encodes it as a new JPEG (80% quality). This re-encoding strips original EXIF metadata (GPS coordinates, device model, and capture timestamps) before transmission. For on-device Gemini Nano, the decoded ARGB_8888 bitmap stays strictly in memory and is recycled immediately after inference.",
        ),
        LabeledDetail(
            title = "No permanent photo storage & orphan cleanup",
            body = "Kcalio does not store meal photos in your diary database. Temporary camera capture files in cacheDir/ai_images/ are automatically deleted when you remove the photo, attach a different photo, cancel capture, confirm and log the meal, or navigate away from the AI Estimator screen (onCleared()). If the app crashes or is force-stopped first, Kcalio automatically sweeps orphaned files in cacheDir/ai_images/ older than 1 hour on startup (preserving recent captures during active camera handoffs).",
        ),
    )

    // Section 6 — Android Permissions
    const val permissionsIntro: String =
        "Kcalio follows the principle of least privilege and declares only two standard network permissions in its app AndroidManifest.xml."

    val declaredPermissions: List<PermissionDisclosureEntry> = listOf(
        PermissionDisclosureEntry(
            permissionName = "android.permission.INTERNET",
            sourceLabel = null,
            purpose = "Required for optional Cloud BYOK meal estimation, testing your Gemini API key, downloading Gemini Nano weights via AICore, and ML Kit's HTTPS diagnostic transport. Never used for ads or any Kcalio developer backend.",
        ),
        PermissionDisclosureEntry(
            permissionName = "android.permission.ACCESS_NETWORK_STATE",
            sourceLabel = null,
            purpose = "Used locally via Android's ConnectivityManager to detect whether the device is online or offline so Auto mode can seamlessly route to on-device Gemini Nano when offline.",
        ),
    )

    const val mergedManifestIntro: String =
        "Dependencies compiled into Kcalio's release APK merge the following standard Android/library entries into the final manifest:"

    val mergedManifestEntries: List<PermissionDisclosureEntry> = listOf(
        PermissionDisclosureEntry(
            permissionName = "com.google.android.apps.aicore.service.BIND_SERVICE",
            sourceLabel = "com.google.mlkit:genai-prompt",
            purpose = "Allows Kcalio to bind to Android's on-device AICore system service for Gemini Nano availability checks, model downloads, and local inference.",
        ),
        PermissionDisclosureEntry(
            permissionName = "<queries> com.google.android.aicore",
            sourceLabel = "com.google.mlkit:genai-prompt",
            purpose = "Package visibility declaration allowing Kcalio to detect whether Android AICore is installed on the device.",
        ),
        PermissionDisclosureEntry(
            permissionName = "com.kcalio.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            sourceLabel = "androidx.core",
            purpose = "Internal signature-level permission protecting non-exported dynamic broadcast receivers within the app.",
        ),
    )

    val neverRequestedPermissions: List<String> = listOf(
        "CAMERA",
        "READ_EXTERNAL_STORAGE",
        "WRITE_EXTERNAL_STORAGE",
        "READ_MEDIA_IMAGES",
        "MANAGE_EXTERNAL_STORAGE",
        "ACCESS_FINE_LOCATION",
        "ACCESS_COARSE_LOCATION",
        "RECORD_AUDIO",
        "READ_CONTACTS",
        "QUERY_ALL_PACKAGES",
        "USE_EXACT_ALARM",
        "FOREGROUND_SERVICE",
        "SMS / Call Log",
    )

    // Section 7 — Data Security, Encryption, and Backups
    val apiKeySecurityPoints: List<String> = listOf(
        "Your optional Gemini API key is encrypted at rest using Google Tink (AES256-GCM AEAD) inside Jetpack DataStore (encrypted_api_key.pb), with its encrypted keyset (kcalio_byok_keyset) stored in kcalio_tink_keyset_prefs and wrapped by a master key in Android Keystore (android-keystore://kcalio_byok_master_key).",
        "Kcalio contains zero android.util.Log calls in app code, intentionally omits HTTP header/body logging in its Ktor network client, and redacts API keys from network and UI error messages so keys are not leaked to Android Logcat.",
        "Only a masked preview (the last 4 characters for keys of 8+ characters, or •••• for shorter keys) is displayed in Settings after saving, and the input field is cleared immediately upon save.",
    )

    val autoBackupPoints: List<String> = listOf(
        "Kcalio explicitly sets android:allowBackup=\"false\" in AndroidManifest.xml and configures both backup_rules.xml (Android 11) and data_extraction_rules.xml (Android 12+) to exclude all Android backup domains (root, file including datastore/., database, sharedpref, and external) from both Android Cloud Backup and Device-to-Device transfer.",
        "As a result, your nutrition logs (user.db), preferences and body metrics (kcalio_preferences), encrypted API key and Tink keyset (encrypted_api_key.pb, kcalio_tink_keyset_prefs), bundled catalog.db, and ML Kit local files are never automatically uploaded to Google Drive backup or copied via Android device-to-device transfer.",
    )

    const val manualExportIntro: String =
        "In Settings → Data & backup, you may manually export or restore your local data using Android's Storage Access Framework (SAF):"

    val manualExportItems: List<LabeledDetail> = listOf(
        LabeledDetail(
            title = "SQLite backup (.sqlite)",
            body = "Creates a standalone snapshot of user.db via VACUUM INTO. Your encrypted BYOK API key, Tink keysets, and DataStore preferences are excluded. Temporary snapshot files in cacheDir/backup_tmp/ are deleted immediately after export (and any orphans are cleaned up on startup). Because removed diary entries, weight logs, and archived custom foods are soft-deleted for Undo and history integrity, a raw .sqlite snapshot may still include soft-deleted rows.",
        ),
        LabeledDetail(
            title = "SQLite restore (.sqlite)",
            body = "Stages, strictly validates (schema, triggers, indexes, foreign keys, integrity, and domain checks), and atomically replaces user.db from a .sqlite file you select. Your locally stored BYOK API key is separate and is never overwritten or restored from a database backup.",
        ),
        LabeledDetail(
            title = "Key-free JSON export (.json)",
            body = "Exports active food logs, active custom foods (with portions), catalog favorites, daily goals (with timeframe plans), active weight logs, local AI usage counters, and non-secret settings/body metrics. Strictly excludes your BYOK API key and Tink keysets.",
        ),
        LabeledDetail(
            title = "Diary CSV & Weight CSV (.csv)",
            body = "Exports active food diary entries or active body weight logs in RFC 4180 CSV format.",
        ),
    )

    const val unencryptedExportWarning: String =
        "Exported .sqlite, .json, and .csv files are written directly to the destination you choose and are not encrypted by Kcalio. Protecting exported files (such as copies saved to shared storage or a third-party cloud drive) is your responsibility."

    // Section 8 — External Links
    const val externalLinksIntro: String =
        "Settings and the in-app Privacy Policy screen provide optional links that open in your device's web browser only when you tap them. The in-app Privacy Policy screen also includes optional reference links to third-party Google documentation (Section 04) and the Kcalio GitHub Issue Tracker (Section 13). These external websites are operated by third parties (Google and GitHub) and are governed by their own privacy policies."

    val settingsExternalLinks: List<PolicyExternalLinkItem> = listOf(
        PolicyExternalLinkItem(
            title = "Google AI Studio API keys",
            supportingLabel = "Settings → AI meal estimator",
            url = PrivacyPolicyLinks.AI_STUDIO_API_KEYS_URL,
            displayHost = PrivacyPolicyLinks.AI_STUDIO_API_KEYS_DISPLAY_HOST,
            iconRes = R.drawable.ic_key,
        ),
        PolicyExternalLinkItem(
            title = "Google Gemini API model documentation",
            supportingLabel = "Settings → AI meal estimator",
            url = PrivacyPolicyLinks.GEMINI_MODEL_IDS_URL,
            displayHost = PrivacyPolicyLinks.GEMINI_MODEL_IDS_DISPLAY_HOST,
            iconRes = R.drawable.ic_auto_awesome,
        ),
        PolicyExternalLinkItem(
            title = "Kcalio GitHub repository",
            supportingLabel = "Settings → About",
            url = PrivacyPolicyLinks.GITHUB_REPO_URL,
            displayHost = PrivacyPolicyLinks.GITHUB_REPO_DISPLAY_HOST,
            iconRes = R.drawable.ic_github,
        ),
        PolicyExternalLinkItem(
            title = "Kcalio Privacy Policy (online copy)",
            supportingLabel = "In-app Privacy policy screen",
            url = PrivacyPolicyLinks.ONLINE_POLICY_URL,
            displayHost = PrivacyPolicyLinks.ONLINE_POLICY_DISPLAY_HOST,
            iconRes = R.drawable.ic_privacy_tip,
        ),
    )

    // Section 9 — Data Retention, Control, and Deletion
    const val retentionIntro: String =
        "Because Kcalio stores your data locally on your device without any developer server, you have direct control over retention and deletion:"

    val retentionControls: List<LabeledDetail> = listOf(
        LabeledDetail(
            title = "Modify or remove individual records",
            body = "Delete diary entries or body weight logs inside the app (soft-deleted in user.db to support Undo and history integrity until permanently removed via Clear storage or uninstall), archive (soft-delete) or permanently delete (hard-delete) custom foods, unfavorite catalog foods, or update your daily calorie/macro goals at any time.",
        ),
        LabeledDetail(
            title = "Body metrics, historical goals & AI counters",
            body = "Saved Goal Calculator body metrics (sex, age, height, activity level), historical daily_goals rows, and local AI usage counters (ai_usage_logs) do not have separate per-record delete buttons inside the app; body metrics and active targets can be overwritten at any time, and all of these records can be permanently erased via Clear storage or uninstall.",
        ),
        LabeledDetail(
            title = "Clear your API key",
            body = "Go to Settings → AI meal estimator and tap Clear key to immediately erase your saved Gemini API key from encrypted storage (encrypted_api_key.pb).",
        ),
        LabeledDetail(
            title = "Turn off AI estimation",
            body = "Set AI routing mode to Disabled (to hide AI entry points and block all AI meal estimation inference and Cloud BYOK calls) or On-device Nano only (to keep all meal prompts and photos on-device).",
        ),
        LabeledDetail(
            title = "Delete all local app data permanently",
            body = "Clear Kcalio's storage in Android system settings (Settings → Apps → Kcalio → Storage & cache → Clear storage) or uninstall Kcalio. This permanently deletes user.db (including soft-deleted rows), kcalio_preferences, encrypted_api_key.pb, kcalio_tink_keyset_prefs, cached temporary files (cacheDir/ai_images/ and cacheDir/backup_tmp/), and local ML Kit SDK files (com.google.mlkit.internal and com.google.android.datatransport.events, resetting the per-installation ML Kit identifier).",
        ),
        LabeledDetail(
            title = "Data processed by Google",
            body = "If you used your own Gemini API key via Cloud BYOK, retention or deletion of requests processed by Google is controlled through your Google AI Studio / Google Cloud account settings under Google's policies. Technical diagnostics sent by Google's ML Kit SDK are governed by the Google Privacy Policy.",
        ),
    )

    // Section 10 — Health & Nutrition Information Notice
    const val healthNoticeBody: String =
        "Kcalio processes self-entered nutrition, calorie, body metric, and body weight information solely to provide personal dietary tracking on your device. Kcalio is not a medical device and does not provide medical advice. Except for meal descriptions or downscaled meal photos you explicitly choose to send to Google's Gemini API via Cloud BYOK, your health, nutrition, body metric, and weight data is never transmitted off-device or shared with any third party (including Google ML Kit diagnostics)."

    // Section 11 — Children's Privacy
    const val childrenPrivacyBody: String =
        "Kcalio is not directed to children under the age of 13 (or the minimum age required for digital consent in your jurisdiction). While the local Goal Calculator accepts numeric age inputs (1–120) purely for on-device calorie calculations, Kcalio operates without user accounts or developer-hosted servers and never transmits age or body metrics off your device; the developer does not knowingly collect personal information from children."

    // Section 12 — Changes to This Privacy Policy
    const val changesPolicyBody: String =
        "This Privacy Policy may be updated from time to time to reflect changes in Kcalio's features, dependencies, or legal requirements. Any updates will be published in PRIVACY_POLICY.md in the Kcalio repository (and synced to the in-app Privacy Policy screen in subsequent app releases) with a revised Last Updated date."

    // Section 13 — Contact
    const val contactBody: String =
        "If you have questions about this Privacy Policy, Kcalio's privacy architecture, or wish to report a privacy or security concern, please open an issue or reach out via the official open-source repository maintained by VGITA777:"

    val contactLinks: List<PolicyExternalLinkItem> = listOf(
        PolicyExternalLinkItem(
            title = "GitHub Repository",
            url = PrivacyPolicyLinks.GITHUB_REPO_URL,
            displayHost = PrivacyPolicyLinks.GITHUB_REPO_DISPLAY_HOST,
            iconRes = R.drawable.ic_github,
        ),
        PolicyExternalLinkItem(
            title = "GitHub Issue Tracker",
            url = PrivacyPolicyLinks.GITHUB_ISSUES_URL,
            displayHost = PrivacyPolicyLinks.GITHUB_ISSUES_DISPLAY_HOST,
            iconRes = R.drawable.ic_public,
        ),
    )

    /**
     * All interactive external URLs exposed by the Privacy Policy screen (used by parity tests).
     */
    val allInteractiveUrls: Set<String> = (
        mlKitExternalLinks +
            byokExternalLinks +
            settingsExternalLinks +
            contactLinks
        ).mapTo(linkedSetOf()) { it.url } + PrivacyPolicyLinks.ONLINE_POLICY_URL
}
