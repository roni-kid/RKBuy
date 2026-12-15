# RK Buy v1.0.0 — End-to-End Phone Testing Guide (Phases 5, 6 & 7)

Target phone: **Samsung Galaxy A25 5G (Android 16, One UI 8.5, Dual SIM: Telecel + MTN)**.

> **Safety defaults on launch:**
> - **Dry run mode** starts **ON** (`Dry run · No payment will be made`).
> - Real purchases only start after you switch **Dry run mode** OFF, review the total price, tick the checkbox on the **Confirm real purchase** sheet, and tap **Start**.
> - **PIN safety:** RK Buy never shows a PIN text box and never reads, types, stores, or logs your PIN. You enter your PIN directly in the phone's system USSD dialog.
> - **Zero auto-retry:** Any failed, unknown, or unconfirmed response stops the run immediately.

---

## 1. Run Offline Unit Tests & Lint on PC

From `c:\Users\rocks\Documents\RK Bots\RKBuy`:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug
```

Expected: `BUILD SUCCESSFUL`, all unit tests pass (`0` failures), and APK is generated at:
`app\build\outputs\apk\debug\app-debug.apk`.

---

## 2. Install v1.0.0 on Samsung Galaxy A25 5G

1. Connect the phone over USB with **USB debugging** turned ON in **Developer options**.
   - *Samsung tip:* If `adb devices` does not see your phone or blocks install, open **Settings > Security and privacy > Auto Blocker** and turn **Auto Blocker** OFF during USB install.
2. Install from PowerShell:

```powershell
.\gradlew.bat installDebug
```

*(Or via direct `adb.exe`:)*

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

3. Open **RK Buy** on the phone. Accept the initial notification, phone, and SMS permission prompts.

---

## 3. Complete the 7-Item Setup Checklist (Settings Tab)

Tap **Settings** on the bottom navigation bar and verify all **7 rows** in **Setup checklist** show **Done** (`7 of 7 items complete` / `All ready`):

1. **Restricted settings allowed (do this first if Accessibility or SMS is greyed out on Android 16):**
   - Tap **2. Restricted settings allowed** to open RK Buy's **App Info** page.
   - Tap the **three dots (`⋮`)** in the top-right corner of App Info and tap **Allow restricted settings** (confirm with your phone lock PIN/fingerprint).
2. **Accessibility service on:**
   - Tap **1. Accessibility service on** -> **Installed apps** -> **RK Buy USSD service** -> switch **ON**.
   - *(If you upgraded over an older APK and it says enabled but not connected, toggle **RK Buy USSD service** OFF and back ON once.)*
3. **SMS permission:**
   - Tap **3. SMS permission** and grant `RECEIVE_SMS` (used only while waiting for a Telecel Cash or MTN MoMo confirmation SMS).
4. **Phone permission:**
   - Tap **4. Phone permission** and grant phone calls & SIM listing (`CALL_PHONE` + `READ_PHONE_STATE`).
5. **Notification permission:**
   - Tap **5. Notification permission** and ensure notifications are allowed (4 channels: *Run progress*, *PIN needed*, *Run stopped*, *Run complete*).
6. **Battery set to Unrestricted:**
   - Tap **6. Battery set to Unrestricted** (or in App Info -> **Battery** -> choose **Unrestricted**) so One UI never suspends an active foreground USSD run.
7. **Both SIMs mapped:**
   - Scroll down to **SIM slot mapping** and tap **Assign Telecel** on your Telecel SIM and **Assign MTN** on your MTN SIM.
   - Verify the top badge on **Setup checklist** now reads **All ready** (`7 of 7 items complete`).
   - Optional: toggle **Dark theme** OFF and back ON (or tap the Sun/Moon button at the top) to verify both Qwen Light (`#FAF6EE`) and Qwen Dark (`#110F0D`) palettes.

---

## 4. Phase 6 UI & Dry Run Tests (No Money Spent)

1. Go to **Home**. Verify:
   - The **Telecel** card (red `#E30613` accent) and **MTN** card (yellow `#FFCC00` accent) each display your mapped SIM slot.
   - The mode pill at the top reads **Dry run**.
2. **Telecel Night data Dry Run:**
   - Tap **Buy Telecel** -> verify the bottom navigation bar disappears on the wizard.
   - Pick **Night data (`*700#`)** -> **Continue** -> **4.02GB (`GHS 2`)** -> **Continue** -> **1×** -> **Continue** -> **Airtime** -> **Continue**.
   - On **Review & confirm**, confirm **Dry run · No payment will be made** is ON and tap **Start dry run (no payment)** (confirming it **skips** the real-money confirmation sheet).
   - On the **Run** screen, verify:
     - Top badge reads **`Dry run · No payment will be made`**.
     - **Stop run** button is visible at the bottom at all times.
     - App dials `*700#`, navigates `Buy Data` -> `Night King` -> `4.02GB`, stops at the payment menu, clicks **Cancel**, and shows **Dry run complete**.
3. **Telecel Daily data (M4M `*530#`) Dynamic Offer Discovery:**
   - Return **Home** -> **Buy Telecel** -> **Daily data (M4M) (`*530#`)** -> **Continue** -> tap **Discover offers now (Dry run)**.
   - When the dry run finishes reading `*530#`, tap **Choose offer in Buy wizard** on the Run screen, pick one of your SIM's discovered GB-only offers, step to **Review & confirm**, and run **Start dry run (no payment)** to verify it reaches the payment screen and cancels.
4. **MTN Data bundle (`*170#`) Dry Run:**
   - Return **Home** -> **Buy MTN** -> **Data bundle (`*170#`)** -> **`GHS 3`** -> step to **Review & confirm** -> **Start dry run (no payment)**.
   - Verify it navigates `Airtime&Bundles` -> `Internet Bundles` (never picking Airtime) -> `Data Bundle` -> `GHS 3`, reaches the MoMo PIN/payment prompt, and cancels without entering anything.

---

## 5. Phase 5 Live Purchase Tests (PIN Flows & SMS Confirmations)

### Test A — Real-Money Confirmation Gate & Live Telecel Airtime (Cheapest Bundle)
1. Tap **Buy Telecel** -> **Voice only (Flexi) (`*200#`)** -> enter **`0.07`** (or **Night data `4.02GB`**) -> **1×** -> **Airtime**.
2. On **Review & confirm**, toggle **Dry run** **OFF** (badge changes to **`Real purchase`**) and tap **Start real purchase · GHS 0.07**.
3. On the **Confirm real purchase** bottom sheet:
   - Verify **Total price**, **SIM**, and **Payment method** match.
   - Verify the **Start** button is **disabled** until you tick the acknowledgement checkbox.
   - Tick the checkbox and tap **Start**.
4. Verify the purchase completes hands-off to **`1 of 1 confirmed`** (`Complete`) and fires the **Run complete** notification.

### Test B — Live Telecel Cash (`HALT_FOR_PIN` + Interim `"processed shortly"` + Confirmation SMS)
1. Start a `1×` cheapest Telecel purchase (**Voice Flexi `GHS 0.07`** or **Night data `4.02GB`**) with payment method **Telecel Cash** and **Dry run OFF**.
2. Confirm on the **Confirm real purchase** sheet and tap **Start**.
3. Watch RK Buy select `Pay with Telecel Cash`, detect the PIN prompt, and enter **Waiting for PIN**:
   - A heads-up **"Enter your PIN now"** notification fires on the `PIN needed` channel.
   - The Run screen shows the amber **Enter your PIN in the phone's USSD dialog** banner (and **no** PIN input box inside RK Buy).
4. Type your Telecel Cash PIN into the **phone's system USSD popup** and tap **Send**.
5. When Telecel USSD displays *"Your request will be processed shortly"*, verify RK Buy **does NOT count that as success** — it dismisses the dialog and stays in **Waiting for purchase confirmation** (`0 of 1 confirmed`) waiting up to 90 s for the SMS.
6. When the Telecel confirmation SMS arrives (*"successfully bought"* / *"successfully subscribed"*), verify RK Buy immediately marks **`1 of 1 confirmed`** (`Complete`)!

### Test C — Live MTN MoMo (`HALT_FOR_PIN` + Safe `UNCONFIRMED` Capture of Raw MTN Receipt)
1. Because `mtn.patterns.success` in `catalog.json` is intentionally empty (`[]`) until real MTN confirmation text is captured, run **at most `1×`** of **MTN > Data bundle (`*170#`) > `GHS 3` > MoMo** with **Dry run OFF**.
2. When RK Buy pauses at **Waiting for PIN**, type your MoMo PIN in the system USSD dialog and tap **Send**.
3. Wait for the timer (default 90 s) to finish. Verify:
   - RK Buy **never guesses success** (`0 of 1 confirmed`) and **never retries**.
   - Run ends in the 5th **Unconfirmed** state showing:
     `No confirmation received. Check your SMS and balance before buying again.`
   - Open **History** -> expand the Unconfirmed MTN run -> copy the captured raw USSD/SMS confirmation text from **Purchase #1** (or tap **Settings > Share log**) so that exact phrase can be added to `mtn.patterns.success` in `catalog.json`.

---

## 6. History Filters & Phase 7 Failure Drills

### Check History & Filters
1. Open the **History** tab on the bottom navigation bar.
2. Tap each filter chip: **All**, **Confirmed**, **Failed**, **Unconfirmed**.
   - Verify **Unconfirmed** entries have their own shield-`?` icon (distinct from **Failed** `✕` and **Confirmed** `✓`).
   - Tap any run card to expand its per-purchase rows (`Purchase #1`, `Purchase #2`, ...) and verify the timestamp, bundle, price, payment method, stop reason, and monospace raw final USSD/SMS text are saved.

### Intentional Failure Drills (Section 12 Phase 7)
1. **Dialog dismissed mid-run:** Start a **Dry run**, and while RK Buy is navigating a USSD menu, manually tap **Cancel** on the phone's USSD dialog (or tap **Stop run**). Verify the run stops cleanly without retrying and logs the stop in **History**.
2. **Airplane mode mid-run:** Turn on **Airplane mode** during menu navigation (before payment). Verify RK Buy times out cleanly (`TIMEOUT`), sends a **Run stopped** notification, and records a **Failed** entry with zero retry. Turn Airplane mode back OFF.
3. **Insufficient balance:** If you test a bundle priced higher than your current airtime/wallet balance, verify RK Buy classifies `"not enough airtime"` / `"do not have enough money"` as **`INSUFFICIENT_BALANCE`**, stops immediately on attempt #1 with zero retry, and saves the raw carrier failure text in **History**.

---

## What a Complete PASS Looks Like

- **Build & tests:** `.\gradlew.bat clean testDebugUnitTest assembleDebug lintDebug` passes with 0 failures and 0 lint errors.
- **Qwen UI & navigation:** Warm Dark (`#110F0D`) and Light (`#FAF6EE`) themes toggle cleanly; bottom nav (`Home`, `History`, `Settings`) hides on Buy wizard, Review & confirm, and Run screens.
- **Setup checklist:** All 7 Settings rows open their matching Android screen/permission and turn green (`All ready`).
- **Safety gates:** Dry run skips the confirmation sheet and cancels at payment; Real purchase opens **Confirm real purchase** with **Start** disabled until the checkbox is ticked; Stop button is always visible on the Run screen; no PIN field ever appears in the app and no PIN is ever typed, read, or logged.
- **PIN & SMS confirmations:** Telecel Cash pauses for manual PIN, ignores *"processed shortly"*, and counts `1 of 1 confirmed` upon receiving the confirmation SMS; MTN MoMo captures raw receipt text and stops safely as `UNCONFIRMED` while `mtn.patterns.success` is `[]`.
- **History & failure drills:** All 4 History filters work, every purchase saves `rawFinalText` in Room, and every failure drill stops immediately with a notification and zero automatic retry.
