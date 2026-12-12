# RK Buy – Phase 1 test (USSD driver)

Phase 1 adds automatic menu selection and cancellation on top of Phase 0, restricted **strictly to
`com.android.phone`** (so RK Buy never reads or logs any other app, keyboard, or settings screen).

It still **never buys anything**, **never reads editable input fields**, and **refuses to type if `"pin"`
appears anywhere on a USSD screen**.

---

## 1. Install the Phase 1 update over Phase 0

Connect your Galaxy A25 5G over USB (with USB debugging on, and Samsung Auto Blocker off if needed) and open
a terminal in the project folder (`c:\Users\rocks\Documents\RK Bots\RKBuy`).

### Option A – One-step Gradle install (easiest)

```powershell
.\gradlew.bat installDebug
```

### Option B – Direct `adb.exe` install (using full SDK path, since `adb` is not on global PATH)

**PowerShell:**

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

**Command Prompt (cmd.exe):**

```cmd
"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" devices
"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

Installing with `-r` / `installDebug` keeps your saved Telecel and MTN SIM mappings from Phase 0.

---

## 2. Check Accessibility after updating

1. Open **RK Buy** (`RK Buy - Phase 1 USSD Driver Test`).
2. Look at **1. Setup status**:
   - **Accessibility service enabled:** `yes`
   - **RK Buy USSD service (Phase 1) running:** `yes`
3. If `enabled` says `yes` but `running` says `NO` (or if Samsung turned it off during the update):
   - Tap **Open Accessibility settings** > **Installed apps** > **RK Buy USSD service (Phase 1)**.
   - Toggle it **off** and back **on** once, then return to RK Buy and confirm both lines say `yes`.
4. Confirm **2. Which SIM is which?** still shows your **TELECEL** and **MTN** SIMs assigned.
5. Optional: tap **Clear log** in section 5 before starting so the log only contains Phase 1 runs.

---

## 3. Run the Telecel Phase 1 test (primary goal)

1. In **3. Telecel Phase 1 Driver Test (\*700#)**, tap:
   **`Test Phase 1 (Telecel): Dial *700# -> pick 'Buy Data' -> Cancel`**
2. **Don't touch the USSD dialog** — watch it work automatically (the app keeps the screen awake while this
   test runs):
   - Dials `*700#` on your Telecel SIM.
   - Waits through `USSD code running…`.
   - Reads Screen 1, finds **`Buy Data`** by its label, enters its option number, and taps **Send**.
   - Waits for Screen 2 (e.g. `1. Flexi` … `7. Night King`), pauses ~1.2 seconds so you can see it, then taps
     **Cancel** automatically.
3. If anything ever looks stuck, tap the red **Stop / Cancel Now** button at the top of RK Buy.

---

## 4. Run the MTN Phase 1 test (zero-cost check + captures MTN Screen 2)

1. In **4. MTN Phase 1 Driver Test (\*170#)**, tap:
   **`Test Phase 1 (MTN): Dial *170# -> pick 'Airtime&Bundles' -> Cancel`**
2. Watch it automatically:
   - Dials `*170#` on your MTN SIM.
   - Finds **`Airtime&Bundles`** by its label, enters its number, and taps **Send**.
   - Logs MTN Screen 2 (which we also need for Phase 2!), pauses ~1.2 seconds, then taps **Cancel**.

---

## 5. Optional: Screen-off test (with screen actually locked)

In Phase 0 the screen was still unlocked when the 15 s timer fired. If you want to test whether full USSD
navigation works with the phone locked:

1. In section 3, tap **`Run after 15 s delay (screen-off test)`**.
2. **Immediately press the side (power) key** to lock and turn off the screen within 2–3 seconds.
3. Wait ~30 seconds without waking the phone, then unlock and check the log in RK Buy.
   - If `ACTION_CALL intent` didn't launch while locked, select **`TelecomManager.placeCall`** in section 3
     and try once more.

---

## 6. Send the log back

In **5. Live log**, tap **Share log** (or **Copy log**) and send `rkbuy-phase1-log.txt` back.

---

## What a PASS looks like

1. **Telecel automatic navigation & cancel:**
   - You saw `*700#` open, automatically advance to the `Buy Data` submenu, and close itself without you
     touching the dialog.
   - The log shows:
     - `PHASE 1 TEST: SCREEN 1 RECEIVED (Telecel)`
     - `PHASE 1 TEST: matched label 'Buy Data' -> option '1' ('Buy Data')`
     - `DRIVER reply('1') -> true (setText=true, clickSend=true)`
     - `SCREEN 2 RECEIVED (Telecel, ...)` with the submenu lines (`Flexi`, `Night King`, etc.)
     - `DRIVER dismiss() -> true (clicked 'Cancel')`
     - `PHASE 1 TEST PASSED (Telecel)`
2. **MTN automatic navigation & cancel:**
   - Same automatic sequence for `*170#`: matched `'Airtime&Bundles'`, `DRIVER reply(...) -> true`,
     `SCREEN 2 RECEIVED (MTN, ...)` with the MTN submenu lines, `DRIVER dismiss() -> true`, and
     `PHASE 1 TEST PASSED (MTN)`.
3. **Privacy check:**
   - Every `USSD event=` line in the log has `pkg=com.android.phone` — no keyboard, launcher, Settings, or
     other app text appears anywhere in the log.
