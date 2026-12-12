# RK Buy – Phase 3 test (Catalog & Dry Runs)

Phase 3 loads the exact Section 6 `assets/catalog.json` (Telecel `Night data`, `Daily data (M4M)`,
`Voice only (Flexi)`, and MTN `Data bundle`) and runs **Catalog-Driven Dry Runs**.

Every dry run navigates all menus up to the **payment / confirmation screen**, logs the full raw screen
text (`DRY RUN REACHED PAYMENT SCREEN`), pauses ~1.5 seconds so you can see it, and **taps Cancel
automatically** — **zero payments are ever made** and **no PIN is ever entered**.

---

## 1. Run the offline JUnit unit tests (PC)

From `c:\Users\rocks\Documents\RK Bots\RKBuy`:

```powershell
.\gradlew.bat testDebugUnitTest
```

This runs `ScreenParserTest`, `MatcherTest`, `CatalogTest` (against the real `assets/catalog.json`), and
`DryRunRunnerTest`.

---

## 2. Install the Phase 3 update on your Galaxy A25 5G

Connect the phone over USB and run:

```powershell
.\gradlew.bat installDebug
```

*(Or with direct `adb.exe` path in PowerShell:)*

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

Your saved Telecel and MTN SIM mappings carry over automatically.

---

## 3. Check Accessibility & clear old logs

1. Open **RK Buy** (`RK Buy - Phase 3 Catalog & Dry Runs`). Confirm the green banner at the top reads:
   **`Dry run · No payment will be made`**.
2. In **1. Setup status**, verify **Accessibility service enabled** and
   **RK Buy USSD service (Phase 3) running** both say **`yes`**. (If `running` says `NO`, toggle
   **RK Buy USSD service (Phase 3)** off and back on once in Accessibility settings.)
3. Tap **Clear log** in the Live log card at the bottom.

---

## 4. Dry-run all 4 catalog flows

For each flow card, tap **`Dry Run (stops before payment & cancels)`** and watch without touching the
USSD dialog (use the red **`Stop / Cancel Now`** button if you ever want to abort early):

1. **Telecel · Night data (`*700#`)**
   - Pick either `10.03GB (GHS 3)` or `4.02GB (GHS 2)` chip and tap **Dry Run**.
   - Navigates `Buy Data` -> `Night King` -> your chosen bundle (paging forward up to 3 pages if needed),
     reaches the payment screen, logs it, pauses ~1.5 s, and taps **Cancel**.
2. **Telecel · Daily data (M4M) (`*530#`)**
   - Tap **Dry Run**.
   - Dials `*530#` and filters options by `include=["GB"], exclude=["mins"]`:
     - If exactly one data-only `GB` offer exists, selects it, reaches the payment screen, and cancels.
     - If multiple `GB` offers exist on your SIM today, safely stops with `MENU_CHANGED (MULTIPLE_MATCHES)`,
       logs the full real `*530#` menu and candidate options, and cancels.
3. **Telecel · Voice only (Flexi) (`*200#`)**
   - Enter an amount between `0.07` and `29.99` (e.g. `1` or `0.50`) and tap **Dry Run**.
   - Navigates `Flexi` -> enters the amount -> filters by `include=["Mins only"], exclude=["MB", "GB"]` ->
     reaches payment screen (or logs `MENU_CHANGED` with the real `*200#` menu if multiple/zero match) and
     cancels.
4. **MTN · Data bundle (`*170#`)**
   - With `GHS 3 (GHS 3)` selected, tap **Dry Run**.
   - Navigates `Airtime&Bundles` -> `Internet Bundles` (excluding `Airtime`, `Fixed Broadband`,
     `Schedule Airtime`) -> `GHS 3` (paging forward up to 3 pages if `# for next` is shown), reaches the
     payment/PIN confirmation screen (or logs `MENU_CHANGED` with the real MTN sub-menu if MTN has an extra
     category screen before `GHS 3`), and taps **Cancel** without ever typing a PIN.

---

## 5. Share the log back

Tap **Share log** (or **Copy log**) and send `rkbuy-phase3-log.txt` back.

---

## What a PASS looks like

1. **Unit tests:** `.\gradlew.bat testDebugUnitTest` passes 100% (`ScreenParserTest`, `MatcherTest`,
   `CatalogTest`, `DryRunRunnerTest`).
2. **Every flow dry-runs safely with zero money spent:**
   - Flows whose menus match all the way through log `DRY RUN REACHED PAYMENT SCREEN (...)` followed by
     `DRIVER dismiss() -> true` and `DRY RUN COMPLETE`.
   - Any flow whose live carrier menu has multiple candidates or an extra submenu (such as M4M or MTN
     sub-categories) stops cleanly with `DRY RUN STOPPED WITH MENU_CHANGED`, logs the full raw screen text,
     and taps **Cancel** (`dismiss()=true`).
3. **Safety & privacy:** zero purchases made, zero PINs typed or read, zero editable-field contents read,
   and only `pkg=com.android.phone` events logged.
