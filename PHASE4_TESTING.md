# RK Buy – Phase 4 test (Run Engine & Live Telecel Airtime)

Phase 4 replaces the Phase 3 dry-run runner with the unified **`RunEngine`** state machine and
**`RunService`** foreground service, updates `catalog.json` with your Phase 3 phone findings, and adds the
**`Confirm real purchase`** confirmation sheet for real Telecel Airtime purchases.

> **Default mode is still Dry Run ON (`Dry run · No payment will be made`).**
> Real money is spent **only** when you switch **Dry run mode** OFF, tap **Review & Buy**, tick the
> acknowledgement checkbox on the **Confirm real purchase** sheet, and tap **Start**.

---

## 1. Run the offline JUnit unit tests (PC)

From `c:\Users\rocks\Documents\RK Bots\RKBuy`:

```powershell
.\gradlew.bat testDebugUnitTest
```

Runs `ScreenParserTest`, `MatcherTest`, `CatalogTest`, `ResultClassifierTest`, and `RunEngineTest`.

---

## 2. Install the Phase 4 update on your Galaxy A25 5G

```powershell
.\gradlew.bat installDebug
```

*(Or with direct `adb.exe` path in PowerShell:)*

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

Open **RK Buy** (`RK Buy - Phase 4 Run Engine`), confirm **RK Buy USSD service (Phase 4) running** says
**`yes`** in section 2 (toggle off/on once in Accessibility settings if needed), and tap **Clear log**.

---

## 3. Phone checks while Dry Run is ON (no payment)

### Check A – MTN `*170#` with the new `Data Bundle` step 3
1. Make sure **Dry run mode** in section 1 is **ON** (`Dry run · No payment will be made`).
2. Scroll to **MTN Flows > Data bundle (`*170#`)** and tap **`Dry Run (stops before payment & cancels)`**.
3. Watch it navigate `Airtime&Bundles` -> `Internet Bundles` -> **`Data Bundle`** -> `GHS 3` (or log the
   screen inside `Data Bundle` if MTN has one more submenu before `GHS 3`) and cancel cleanly.

### Check B – Telecel M4M (`*530#`) interactive offer picker
1. Scroll to **Telecel Flows > Daily data (M4M) (`*530#`)** and tap **`Dry Run (stops before payment & cancels)`**.
2. Because `*530#` has multiple GB-only offers, the app captures them, cancels the dialog, and shows
   **`Which Daily data (M4M) offer do you want?`** with chips for your SIM's actual offers (e.g.
   `16.8GB @GHs26 5days`, `19.4GB @GHs30 7days`).
3. Tap one offer chip and tap **`Dry Run (stops before payment & cancels)`** again — it now selects that
   exact offer, reaches the `Pay with Airtime / Pay with Telecel Cash` screen, and cancels!

---

## 4. Live Telecel Airtime test (cheapest bundle: 1x, then 2x in a row)

1. In **1. Run Mode & Safety Limits**, switch **Dry run mode** **OFF**. The top banner changes to
   **`Real purchase`**.
2. Pick your **cheapest Telecel flow** with **Airtime** selected:
   - **Recommended cheapest test (GHS 0.07):** **Telecel > Voice only (Flexi) (`*200#`)**, amount **`0.07`**,
     payment **`Airtime`**, how many times **`1`**.
   - *(Or during night hours: **Night data (`*700#`)**, **`4.02GB (GHS 2)`**, payment **`Airtime`**, count **`1`**.)*
3. Tap **`Review & Buy`**.
   - The **`Confirm real purchase`** bottom sheet opens showing your SIM, flow, bundle/amount, count,
     payment method, and **Total price**.
   - Verify the **`Start`** button is **disabled** until you tick the confirmation checkbox.
   - Tick the checkbox and tap **`Start`**.
4. Watch **1 purchase** run hands-off through `DIALING -> NAVIGATING -> AT_PAYMENT -> SUBMITTING -> WAIT_RESULT -> DONE`
   (`1 of 1 confirmed`).
5. Now set **How many times** to **`2`** (e.g. `2 x GHS 0.07 = GHS 0.14`), tap **`Review & Buy`**, tick the
   checkbox, and tap **`Start`**.
   - Watch purchase 1 confirm (`1 of 2 confirmed`), pause ~4 seconds for cooldown, automatically dial and
     complete purchase 2, and finish at **`2 of 2 confirmed` (`DONE`)**!
6. Switch **Dry run mode** back **ON** when finished, and tap **Share log** to send `rkbuy-phase4-log.txt`.

---

## What a PASS looks like

1. **Unit tests:** `.\gradlew.bat testDebugUnitTest` passes 100% with 0 failures.
2. **MTN & M4M dry runs:** MTN steps into `Data Bundle` cleanly; M4M lists your GB-only offers as chips and
   navigates to the payment screen once you pick one, cancelling with zero money spent.
3. **Real-money confirmation gate:** `Start` stays disabled until the checkbox is ticked; total price matches.
4. **Live Telecel Airtime 1x & 2x:** `1 of 1 confirmed` succeeds, then `2 of 2 confirmed` completes two
   consecutive Airtime purchases end-to-end with confirmation notification and raw confirmation text logged.
5. **Safety:** red **Stop** button is always visible while running; no PIN is ever typed or read; any failed,
   unknown, or unconfirmed purchase stops immediately with zero automatic retry.
