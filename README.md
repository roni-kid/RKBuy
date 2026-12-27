# RK Buy

Personal Android app (`com.rkbuy`) that automates **Telecel** and **MTN Ghana** USSD bundle purchases via Android's `AccessibilityService`, dual-SIM `TelecomManager` dialing, and SMS confirmation matching.

Built with **Kotlin** and **Jetpack Compose (Material 3)** for dual-SIM Android phones (tested on **Samsung Galaxy A25 5G, Android 16 / One UI 8.5**).

---

## Features

- **Dual-SIM support:** Explicitly map which SIM slot is Telecel and which is MTN in Settings (never guessed from carrier names).
- **Catalog-driven flows:** All USSD codes, menu labels, prices, exclude rules, and text patterns live in `app/src/main/assets/catalog.json` — the run engine contains zero hardcoded carrier specifics.
  - **Telecel:** Night data (`*700#`), Daily data M4M (`*530#`, with interactive offer picker when multiple GB-only offers exist), and Voice only Flexi (`*200#`).
  - **MTN:** Data bundle (`*170#`).
- **Two payment modes:**
  - **Telecel Airtime:** Runs hands-off through menu navigation and confirmation.
  - **Telecel Cash & MTN MoMo:** Pauses at `HALT_FOR_PIN` with a high-priority notification so you enter your PIN directly in the phone's system USSD dialog, then waits for confirmation SMS (up to 90 s, configurable).
- **Dry Run mode (ON by default):** Navigates all menus up to the payment screen and cancels automatically with zero spend.
- **Persistent history & filtering:** Saves every run and individual purchase (including raw final USSD/SMS text) in **Room**, with **All / Confirmed / Failed / Unconfirmed** filters.
- **4 notification channels:** *Run progress*, *PIN needed*, *Run stopped*, and *Run complete*.
- **Dark & Light themes:** Custom Material 3 design system with warm near-black (`#110F0D`) and cream (`#FAF6EE`) palettes.

---

## Safety Rules

- **Never types, stores, or logs a PIN.** All editable input fields (`EditText`) are ignored by `UssdAccessibilityService`.
- **Restricted strictly to `com.android.phone`** in both XML config and code.
- **No automatic retries.** Any failed, unknown, or unconfirmed purchase stops immediately and notifies you.
- **Positive match only:** A purchase is counted as confirmed only on a positive match against `patterns.success`. (`mtn.patterns.success` is intentionally kept empty `[]` until verified real MTN confirmation text is supplied.)
- **Real-money confirmation sheet:** Live runs require ticking an acknowledgement checkbox showing the total price, SIM, and payment method before **Start** is enabled.
- **Always-visible Stop button** and a configurable **max repeat cap** (default `5`).

---

## Tech Stack

| Layer | Technology |
| --- | --- |
| Language & Async | Kotlin (JVM 17), Coroutines & Flow (`1.9.0`) |
| UI | Jetpack Compose (`compose-bom:2024.10.01`), Material 3 |
| Lifecycle | `lifecycle-viewmodel-compose`, `lifecycle-runtime-compose` (`2.8.7`) |
| Storage | Room (`2.8.5`, KSP) for history; DataStore Preferences (`1.1.1`) for settings |
| Android APIs | `AccessibilityService`, `TelecomManager`, Foreground Service (`specialUse`), `SMS_RECEIVED` `BroadcastReceiver`, `NotificationManager` |
| Build & Test | Gradle Kotlin DSL (`9.5.0`), AGP (`9.3.1`), JUnit 4 (`4.13.2`) |
| SDK Levels | `minSdk = 26`, `targetSdk = 36`, `compileSdk = 37` |

---

## Project Structure

```text
app/src/main/
├── assets/
│   └── catalog.json                  # All carrier codes, labels, prices, and patterns
└── java/com/rkbuy/
    ├── RKBuyApp.kt                   # App entry point & notification channel registration
    ├── confirm/
    │   ├── ResultClassifier.kt       # PIN / failure / success / unknown classifier
    │   ├── SmsBus.kt                 # Confirmation SMS event bus (gated during WAIT_RESULT)
    │   └── SmsConfirmationReceiver.kt
    ├── data/
    │   ├── AppDatabase.kt            # Room database
    │   ├── RunDao.kt
    │   ├── RunEntity.kt
    │   ├── PurchaseEntity.kt
    │   ├── RunRepository.kt
    │   └── SettingsStore.kt          # DataStore preferences
    ├── engine/
    │   ├── RunEngine.kt              # Purchase state machine
    │   ├── RunState.kt               # Run phases, stop reasons, and UI snapshot
    │   └── RunService.kt             # Foreground service hosting active runs
    ├── flow/
    │   ├── Catalog.kt                # JSON catalog loader & models
    │   ├── ScreenParser.kt           # Parses USSD text into headers, options, and pagination
    │   └── Matcher.kt                # Label-based include/exclude matcher
    ├── log/
    │   └── AppLog.kt                 # Logcat, file, and in-app diagnostic log
    ├── notify/
    │   └── NotificationHelper.kt     # 4 notification channels
    ├── ui/
    │   ├── MainActivity.kt
    │   ├── RKBuyAppShell.kt          # Navigation & bottom bar
    │   ├── home/HomeScreen.kt
    │   ├── buy/BuyWizardScreen.kt, BuyViewModel.kt
    │   ├── run/RunScreen.kt, RunViewModel.kt
    │   ├── history/HistoryScreen.kt
    │   ├── settings/SettingsScreen.kt
    │   ├── components/RKBuyComponents.kt, RKBuyIcons.kt
    │   └── theme/RKBuyTheme.kt
    └── ussd/
        ├── Dialer.kt                 # Dual-SIM ACTION_CALL dialing
        ├── UssdAccessibilityService.kt
        ├── UssdBus.kt                # Event bus for parsed USSD screens
        └── UssdDriver.kt             # Driver interface for engine & unit tests
```

---

## Build, Test & Install

From the repository root in PowerShell:

```powershell
# Run unit tests, build debug APK, and run lint
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug

# Install directly onto a connected phone via USB debugging
.\gradlew.bat installDebug
```

If `adb` is not on your global `PATH`, use the SDK path:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

After installing, open **RK Buy → Settings** and complete the **7-row Setup checklist** (on Android 16 / One UI, enable **Allow restricted settings** from App Info → `⋮` if Accessibility or SMS is greyed out).

For the full end-to-end phone test plan (dry runs, live Telecel Airtime/Cash, MTN MoMo receipt capture, and failure drills), see [TESTING_GUIDE.md](TESTING_GUIDE.md).

---

## Milestones

| Tag | Summary |
| --- | --- |
| `v0.0.1-phase0` | Feasibility test app (SIM mapping, dialing, unfiltered USSD package discovery) |
| `v0.1.0-phase1` | Accessibility driver locked to `com.android.phone`, `UssdBus`, `reply()` / `dismiss()` |
| `v0.2.0-phase2` | `ScreenParser`, `Matcher`, and JUnit tests from real device screens |
| `v0.3.0-phase3` | `catalog.json`, `Catalog.kt`, and catalog-driven dry-run runner |
| `v0.4.0-phase4` | `RunEngine`, `RunService`, `ResultClassifier`, and confirmation sheet |
| `v0.5.0-phase5-7` | PIN flows, gated SMS confirmation receiver, Room history DB, and 4 notification channels |
| `v1.0.0` | Full Qwen dark/light multi-screen UI, 7-row setup checklist, history filters, and `TESTING_GUIDE.md` |
