# Terms of Use & Health Disclaimer for Kcalio

**Effective Date:** December 30, 2026  
**Last Updated:** December 31, 2026  
**Application:** Kcalio (`com.kcalio.app`)  
**Source Repository:** [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)  
**Software License:** [GNU General Public License v3.0 (GPLv3)](https://github.com/VGITA777/Kcalio/blob/master/LICENSE)

---

Kcalio is a free, open-source personal nutrition diary. Please understand these key boundaries before relying on calorie targets, catalog data, or AI estimates:

- **Not medical advice:** Kcalio is not a medical device and never replaces a physician, registered dietitian, or clinical care.
- **Estimates, barcodes & OCR require your review:** Catalog values, Open Food Facts crowd-sourced entries, Nutrition Label OCR readings, Mifflin-St Jeor formulas, and AI meal estimates are approximations—always verify against packaging before logging.
- **Use at your own risk — no liability:** You assume full risk for dietary and health decisions. To the maximum extent permitted by law, the developer is not liable for health issues, data loss, or API fees.

---

## 1. Acceptance of These Terms

By downloading, installing, or using **Kcalio** (`com.kcalio.app`, in either its **`foss`** or **`full`** distribution flavor), you agree to be bound by these Terms of Use & Health Disclaimer. If you do not agree to these terms, do not use Kcalio and uninstall it from your device.

- **Personal offline-first tool:** Kcalio is a free, open-source Android nutrition and calorie tracking application maintained by **VGITA777**. It operates locally on your device with no user accounts, no subscriptions, and no developer-operated backend servers.
- **Related documents:** Your privacy and local data handling are described in the [Privacy Policy](https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md). Source code rights, redistribution, and modification freedoms are governed by the [GNU General Public License v3.0](https://github.com/VGITA777/Kcalio/blob/master/LICENSE).

---

## 2. Health, Medical & Nutrition Disclaimer

**Kcalio is not a medical device and does not provide medical, clinical, diagnostic, therapeutic, or professional dietetic advice.** All calorie targets, macronutrient breakdowns, weight trends, food entries, and optional AI estimates in Kcalio are provided strictly for general personal informational and self-tracking purposes.

- **Consult a qualified healthcare professional:** Always consult a licensed physician, registered dietitian, or other qualified healthcare provider before starting or changing any diet, calorie deficit or surplus, macronutrient target, weight-management plan, or exercise routine. This is especially important if you are under 18, pregnant or nursing, taking prescription medications, managing a medical condition (such as diabetes, kidney disease, cardiovascular disease, metabolic disorders, or severe food allergies), or have a history of disordered eating.
- **General population equations & non-clinical alerts:** Kcalio's Goal Calculator applies standard population-level formulas (Mifflin-St Jeor BMR, TDEE activity multipliers, and a `7,700 kcal/kg` body-mass approximation) and displays general non-clinical threshold warnings (for example, targets below `1,200 kcal/day` for female or `1,500 kcal/day` for male, or weight-loss rates exceeding `1.0 kg/week`). These formulas and alerts are rough mathematical heuristics—they cannot evaluate your individual health status, clinical safety, or nutritional adequacy.
- **Allergies, intolerances & ingredients:** Kcalio does **not** track allergens, ingredient lists, food safety, cross-contamination risks, or drug-nutrient interactions. Never rely on Kcalio to determine whether a food is safe for you to consume.
- **Medical emergencies:** Never disregard professional medical advice or delay seeking medical attention because of any calculation, target, chart, or estimate displayed in Kcalio. If you experience a medical emergency, contact emergency services immediately.

---

## 3. Accuracy of Nutrition Data, Calculations & AI Estimates

Nutrition values and estimates in Kcalio are approximations and may contain errors, omissions, or outdated figures.

### 3.1 Offline Food Catalog & Custom Foods
- Kcalio bundles a read-only offline food database (`catalog.db`) compiled from public reference datasets (USDA FoodData Central Foundation & SR Legacy) and curated Philippine food entries.
- Reference nutrition values represent general averages and can differ substantially from the specific food you eat due to brand reformulations, regional recipes, preparation methods, moisture loss, or measurement inaccuracies.
- Any custom foods, quick-add entries, or manual edits you create are solely your responsibility to verify against packaging labels or authoritative nutrition sources.

### 3.2 Optional AI Meal Estimation (Multi-Provider BYOK, Local Endpoints & On-Device Gemini Nano)
- Optional AI meal estimation—whether powered by a cloud BYOK provider (Google Gemini, OpenAI, Anthropic Claude, OpenRouter, Groq), a local/self-hosted endpoint (Ollama or Custom endpoint), or on-device Gemini Nano (`com.google.mlkit:genai-prompt`, available in the `full` build flavor only and omitted from the `foss` build)—produces **rough automated estimates only**.
- AI models can misidentify dishes, miss hidden ingredients (such as cooking oils, sauces, dressings, or sugars), misjudge portion weights from text or photos, or generate inaccurate calorie and macronutrient values.
- Kcalio never logs AI outputs automatically: every result opens in an editable **Review & Confirm** sheet. You are solely responsible for reviewing, correcting, or discarding any AI estimate before logging or relying on it.

### 3.3 Barcode Scanning & Open Food Facts Crowd-Sourced Data
- Optional online barcode lookup queries [Open Food Facts](https://world.openfoodfacts.org/) (`world.openfoodfacts.org`, [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/)), a **crowd-sourced**, community-maintained food database.
- Because Open Food Facts records are contributed and edited by volunteers worldwide, product entries may be incomplete, outdated, misentered, vary across regional SKUs or manufacturer reformulations, or contain mismatched serving weights and per-100g values.
- You must verify scanned product names, serving sizes, calories, and macronutrients against the physical nutrition label on your food packaging before logging or saving to My Foods.

### 3.4 On-Device Nutrition Label OCR (Mandatory User Review)
- On-device **Nutrition Label OCR** (powered by ONNX Runtime using the optional Apache-2.0 PP-OCRv5 Mobile Latin model pack `ch_PP-OCRv5_det_mobile.onnx` + `latin_PP-OCRv5_rec_mobile.onnx`, plus optional AI label enhancement) attempts to read nutrition facts panels from camera captures or selected photos.
- Optical character recognition can misread curved or glossy packaging, shadows, glare, small print, decimal points, fractions, serving units, or dual-column tables (`per serving` vs. `per 100g`).
- Kcalio never saves or logs Nutrition Label OCR results automatically: **mandatory user review** is required in the editable review sheet before saving a food to My Foods or logging it to your diary. You are solely responsible for checking and correcting every parsed field before confirming.

### 3.5 Goal Formulas & Weight Trends
- Calculated BMR, TDEE, daily calorie and macro targets, 7-day rolling weight averages, streaks, and projected finish dates are simplified mathematical projections based on self-entered data.
- Individual metabolism, body composition, hydration, and health factors vary widely. Kcalio does not guarantee any weight loss, weight gain, body-composition change, or health outcome.

---

## 4. Assumption of Risk & Limitation of Liability

- **Assumption of risk:** You expressly acknowledge and agree that your use of Kcalio—and any dietary, nutritional, calorie-restriction, weight-management, or health-related decision you make based on information, formulas, catalog data, or AI estimates in the app—is **entirely at your own risk**.
- **Limitation of liability:** To the maximum extent permitted by applicable law, in no event shall the developer (**VGITA777**), copyright holders, or contributors to Kcalio be liable to you or any third party for any direct, indirect, incidental, special, consequential, exemplary, or punitive damages—including, without limitation, any **personal injury, illness, adverse health effect, nutritional deficiency, allergic reaction, eating-disorder harm, medical complication, loss of data, device failure, or third-party API billing charges**—arising out of or in any way connected with your access to, use of, inability to use, or reliance on Kcalio, even if advised of the possibility of such damages.
- **Mandatory statutory rights:** Some jurisdictions do not allow the exclusion or limitation of certain warranties or liability (such as liability for death or personal injury resulting from gross negligence, willful misconduct, or non-waivable consumer rights). In such jurisdictions, the developer's liability is limited to the fullest extent permitted by applicable law.

---

## 5. Disclaimer of Warranties ("As Is")

Consistent with Sections 15–17 of the [GNU General Public License v3.0](https://github.com/VGITA777/Kcalio/blob/master/LICENSE), Kcalio is provided **"AS IS"** and **"AS AVAILABLE"**, without warranty of any kind, whether express, implied, or statutory, including without limitation implied warranties of merchantability, fitness for a particular purpose, accuracy, reliability, uninterrupted availability, or non-infringement.

The developer makes no guarantee that Kcalio will be free of bugs or calculation defects, remain compatible with every Android device or OS update, or continue working with third-party APIs, external food databases, self-hosted endpoints, or system services (such as Open Food Facts, upstream RapidOCR PP-OCRv5 model hosts, Google Gemini, OpenAI, Anthropic, OpenRouter, Groq, Ollama, or Android AICore in the `full` build).

---

## 6. Third-Party Services, BYOK API Keys, Local Endpoints & External Links

- **Multi-Provider BYOK (Bring Your Own Key) & Local Endpoints:** If you choose to supply an API key or configure a local/custom endpoint, Kcalio sends meal estimation requests directly from your device using pure open-source Ktor and OkHttp (with HTTP redirects disabled) to your selected provider—such as Google's Gemini API (`generativelanguage.googleapis.com`), OpenAI (`api.openai.com/v1`), Anthropic (`api.anthropic.com`), OpenRouter (`openrouter.ai/api/v1`), Groq (`api.groq.com/openai/v1`), Ollama (Local), or a Custom endpoint. API keys are stored per provider in `keysByProvider` inside `encrypted_api_key.pb`. Remote endpoints must use `https://`; cleartext `http://` is permitted solely for verified local or private LAN hosts when **Allow local HTTP** is enabled (`network_security_config.xml` paired with fail-closed endpoint and socket validation). You are solely responsible for safeguarding your API keys, securing any local/custom server you operate, complying with your chosen provider's terms (including Google's [Gemini API Additional Terms of Service](https://ai.google.dev/gemini-api/terms), [Google Privacy Policy](https://policies.google.com/privacy), [OpenAI Terms of Use](https://openai.com/policies/terms-of-use), [Anthropic Commercial/Consumer Terms](https://www.anthropic.com/legal/consumer-terms), [OpenRouter Terms of Service](https://openrouter.ai/terms), and [Groq Terms of Use](https://groq.com/terms-of-use)), and paying any usage fees, billing charges, or quota overages incurred on your provider accounts.
- **On-device Gemini Nano & Android AICore (`full` build only):** In the `full` build flavor, optional on-device AI inference depends on Android AICore and Google Play services (`com.google.mlkit:genai-prompt`), which are operated and updated by Google and your device manufacturer under their respective terms. The **`foss`** build flavor excludes ML Kit, GMS, Firebase, and DataTransport entirely and does not support on-device Gemini Nano.
- **Open Food Facts & Optional OCR Model Pack:** When **Online barcode lookup** is enabled in Settings, barcode queries are sent to [Open Food Facts](https://world.openfoodfacts.org/) (`world.openfoodfacts.org`), whose database is licensed under the [Open Database License (ODbL 1.0)](https://opendatacommons.org/licenses/odbl/1-0/) (see Open Food Facts' [Terms of Use](https://world.openfoodfacts.org/terms-of-use)). Optional one-time downloads of the Apache-2.0 PP-OCRv5 Mobile Latin ONNX models (`ch_PP-OCRv5_det_mobile.onnx` and `latin_PP-OCRv5_rec_mobile.onnx`) are fetched over HTTPS from RapidOCR's upstream ModelScope release (with fallback to a pinned Hugging Face mirror) and verified by SHA-256 checksum.
- **External links:** Kcalio includes optional links to third-party websites (such as GitHub, Open Food Facts, and supported AI provider portals/documentation). The developer does not control and is not responsible for the content, availability, policies, or practices of any external website.

---

## 7. Local Data, Backups & User Responsibility

- **No developer cloud backup:** Kcalio stores your diary, custom foods, goals, and weight logs exclusively on your device (`user.db` and `kcalio_preferences`) and explicitly disables Android Cloud Auto Backup and Device-to-Device transfer (`android:allowBackup="false"`).
- **Your responsibility to back up:** You are solely responsible for creating and maintaining your own backups through **Settings → Data & backup** (`.sqlite`, `.json`, or `.csv` exports). Uninstalling Kcalio, clearing app storage, losing or resetting your device, or restoring an older or invalid `.sqlite` snapshot will permanently erase or overwrite local data, and the developer cannot recover lost data.
- **Unencrypted exports:** Manually exported `.sqlite`, `.json`, and `.csv` files are not encrypted by Kcalio. Protecting those files once saved to device storage or a third-party cloud service is solely your responsibility.

---

## 8. Eligibility & Acceptable Use

- **Minimum age:** Kcalio is intended for personal, lawful use by individuals who are at least 13 years old (or the minimum age required in their jurisdiction, with parent or guardian permission where required by law).
- **Acceptable use:** You agree not to use Kcalio's optional third-party AI integrations to submit unlawful, abusive, or policy-violating content, and not to misrepresent modified or third-party builds as official releases published by **VGITA777**.

---

## 9. Open-Source License (GNU GPL v3.0)

Kcalio's source code is free software licensed under the [GNU General Public License v3.0 (GPLv3)](https://github.com/VGITA777/Kcalio/blob/master/LICENSE).

Nothing in these Terms of Use & Health Disclaimer restricts the rights granted to you under the GPLv3 to run, study, copy, modify, or redistribute the software in accordance with that license. If any provision of these Terms conflicts with your source-code licensing freedoms under the GPLv3, the GPLv3 controls with respect to those software licensing rights.

---

## 10. Changes to These Terms & Contact

These Terms of Use & Health Disclaimer may be updated from time to time to reflect changes in Kcalio's features, third-party dependencies, or legal requirements. Updates will be published in `TERMS_OF_USE.md` in the Kcalio repository (and synced to the in-app Terms of Use & Disclaimer screen in subsequent app releases) with a revised **Last Updated** date. Your continued use of Kcalio after changes are published indicates your acceptance of the updated terms.

If you have questions about these Terms of Use & Health Disclaimer, please open an issue or reach out via the official open-source repository maintained by **VGITA777**:

- **GitHub Repository:** [https://github.com/VGITA777/Kcalio](https://github.com/VGITA777/Kcalio)
- **Issue Tracker:** [https://github.com/VGITA777/Kcalio/issues](https://github.com/VGITA777/Kcalio/issues)
- **Online Copy:** [https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md](https://github.com/VGITA777/Kcalio/blob/master/TERMS_OF_USE.md)
