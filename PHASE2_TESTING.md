# RK Buy – Phase 2 test (Parser and Matcher)

Phase 2 builds `ScreenParser` and `Matcher`, verifies them with offline JUnit tests against your real
Galaxy A25 5G screen captures, and replaces the Phase 1 single-step test with **two-step menu navigation**
plus a **`MENU_CHANGED` safety drill**.

All 3 phone tests are **zero-cost and cancel-only**: they stop on Screen 3 (before any bundle or payment
is chosen) and tap **Cancel** automatically.

---

## 1. Run the offline JUnit unit tests (PC)

From the project folder (`c:\Users\rocks\Documents\RK Bots\RKBuy`):

```powershell
.\gradlew.bat testDebugUnitTest
```

`BUILD SUCCESSFUL` means all `ScreenParserTest` and `MatcherTest` checks passed.

---

## 2. Install the Phase 2 update on your Galaxy A25 5G

Connect the phone over USB and run:

```powershell
.\gradlew.bat installDebug
```

*(Alternative with direct `adb.exe` path in PowerShell:)*

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```

Your saved Telecel and MTN SIM assignments carry over automatically.

---

## 3. Check Accessibility & clear old logs

1. Open **RK Buy** (`RK Buy - Phase 2 Parser & Matcher Test`).
2. In **1. Setup status**, verify both **Accessibility service enabled** and
   **RK Buy USSD service (Phase 2) running** say **`yes`**. (If `running` says `NO`, tap
   **Open Accessibility settings** > **Installed apps** > **RK Buy USSD service (Phase 2)** and toggle it
   off and back on once.)
3. In **6. Live log**, tap **Clear log** so the log starts fresh for Phase 2.

---

## 4. Run the 3 Phase 2 phone buttons

### Button 1 – Telecel 2-step (captures the Night King bundle menu)
Tap **`Test Phase 2 (Telecel 2-step): *700# -> 'Buy Data' -> 'Night King' -> Cancel`** in section 3.
- Watch it automatically dial `*700#`, match `'Buy Data'` on Screen 1, match `'Night King'` on Screen 2,
  display **Screen 3 (the Night King bundle list)** for ~1.2 s, and tap **Cancel**.

### Button 2 – MTN 2-step (captures the Internet Bundles menu)
Tap **`Test Phase 2 (MTN 2-step): *170# -> 'Airtime&Bundles' -> 'Internet Bundles' -> Cancel`** in section 4.
- Watch it automatically dial `*170#`, match `'Airtime&Bundles'` on Screen 1, match `'Internet Bundles'`
  on Screen 2 (ignoring `"bonus airtime"` in the promo header and excluding `Airtime`, `Fixed Broadband`,
  and `Schedule Airtime`), display **Screen 3 (the MTN Internet Bundles menu)** for ~1.2 s, and tap **Cancel**.

### Button 3 – Safety drill (`MENU_CHANGED` on missing label)
Tap **`Test Phase 2 Safety Drill (Missing Label -> MENU_CHANGED -> Cancel)`** in section 5.
- Dials `*700#`, asks `Matcher` for `'NonExistentBundleXYZ'`, confirms `MenuChanged(NO_MATCH)` is returned
  with the raw screen text, and **immediately cancels** the USSD dialog without selecting anything.

*(Optional: you can also run the 15 s delayed screen-off test in section 3 by tapping
`Run after 15 s delay (screen-off test)` and locking the phone immediately with the side key.)*

---

## 5. Share the log back

In **6. Live log**, tap **Share log** (or **Copy log**) and send `rkbuy-phase2-log.txt`.
That log gives us the exact **Telecel Night King** and **MTN Internet Bundles** Screen 3 texts for Phase 3!

---

## What a PASS looks like

1. **Unit tests:** `.\gradlew.bat testDebugUnitTest` reports `BUILD SUCCESSFUL` with 0 failures.
2. **Telecel 2-step:** log shows `SCREEN 1 RECEIVED`, `SCREEN 2 RECEIVED`, and `SCREEN 3 RECEIVED (Telecel, ...)`
   with `parsed headers`, `parsed options`, `nextPageReply`, and the real Night King bundle lines, ending in
   `PHASE 2 TEST PASSED (Telecel)`.
3. **MTN 2-step:** log shows `SCREEN 1 RECEIVED`, `SCREEN 2 RECEIVED`, and `SCREEN 3 RECEIVED (MTN, ...)`
   with the real MTN Internet Bundles lines, ending in `PHASE 2 TEST PASSED (MTN)`.
4. **Safety drill:** log shows `SAFETY DRILL PASSED: stopped with MENU_CHANGED (reason=NO_MATCH, ...)` and
   `PHASE 2 SAFETY DRILL COMPLETE: MENU_CHANGED verified, dismiss()=true`.
5. **Privacy & safety:** only `pkg=com.android.phone` appears in USSD events; no editable field contents are
   read; nothing is purchased.
