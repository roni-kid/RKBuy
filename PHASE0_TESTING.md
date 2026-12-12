# RK Buy – Phase 0 test (feasibility)

This first build answers two questions before anything else is built:

1. Can the app **read the USSD menu text** on your Samsung A25, and **which app package** shows that dialog?
2. Does a dial still work, and is the dialog still read, **with the screen off / locked**?

Phase 0 only dials `*700#` (Telecel) and `*170#` (MTN). It **never presses, types or chooses anything**, never
reads input boxes (so it can never see a PIN), and never buys anything. When a USSD menu appears, **cancel it
yourself** by tapping Cancel.

---

## 1. Turn on USB debugging (one time)

1. Phone: **Settings > About phone > Software information**, tap **Build number** 7 times until it says
   developer mode is on.
2. **Settings > Developer options**, turn on **USB debugging**.
3. Connect the phone to the PC with a USB cable. On the phone, tap **Allow** on the "Allow USB debugging?" prompt
   (tick "Always allow from this computer").

**If the PC does not see the phone:** Samsung **Auto Blocker** blocks USB commands. Turn it off in
**Settings > Security and privacy > Auto Blocker**, then reconnect the cable. (You can turn it back on after
testing.)

Check the connection on the PC (in the project folder or wherever `adb` is):

```
adb devices
```

You should see one device listed as `device` (not `unauthorized`).

## 2. Install the app

From the project folder on the PC:

```
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`Success` means it is installed. "RK Buy" appears in the app drawer.

## 3. First launch and permissions

1. Open **RK Buy**. Android asks for permissions: **allow** phone calls, notifications, and phone (SIM) access.
   If you missed one, tap **Grant permissions** in section 1 of the app.
2. **Allow restricted settings** (needed because the app was not installed from the Play Store):
   tap **Open app info (Allow restricted settings)** > tap the **three dots** (top right) >
   **Allow restricted settings** > confirm. (If you don't see that option yet, first try step 4 once; after
   Android shows "Restricted setting" the option appears.)
3. Optional but recommended for the screen-off test: tap **Open battery optimization settings** and set
   RK Buy to **Unrestricted** (or App info > Battery > Unrestricted).

## 4. Turn on the accessibility service

1. In the app tap **Open Accessibility settings**.
2. Go to **Installed apps** (sometimes "Downloaded apps") > **RK Buy USSD reader (Phase 0 test)**.
3. Switch it **on** and confirm. Android warns that the app can see the screen – that is how it reads the USSD
   menu. (It only logs text; it does not click or type.)
4. Go back to RK Buy. Section 1 should show **Accessibility service enabled: yes** and **running: yes**.

## 5. Tell the app which SIM is which

In section 2 the app lists your SIMs with the names the phone gives them (shown for information only).
Tap **This is Telecel** under the Telecel SIM and **This is MTN** under the MTN SIM. The choice is saved.

## 6. Telecel test

1. Section 3: tap **Dial \*700# on Telecel SIM**.
2. The Telecel menu should pop up. Wait 2–3 seconds, then tap **Cancel** on the menu yourself.
3. Go back to RK Buy and look at the log (section 6): there should be an entry starting with `A11Y event=`
   that lists the menu lines (for example `Buy Data`).

## 7. MTN test

1. Section 4: tap **Dial \*170# on MTN SIM**.
2. When the MTN menu appears, wait 2–3 seconds, then tap **Cancel**.
3. The log should show the MTN menu lines.

## 8. Screen-off test

1. Section 3: tap **Dial after 15 s delay (screen-off test)** for Telecel.
2. **Immediately press the side (power) key** to turn the screen off. Don't touch the phone.
3. Wait about 30 seconds. Then turn the screen on, unlock, and cancel the USSD menu if it is showing.
4. Repeat for MTN (section 4) if you like.
5. If the log says `DIAL handed to Android OK` but you saw no menu and no `A11Y event=` entries with
   `scr=OFF`, set section 5 to **TelecomManager.placeCall** and repeat step 1–3 once.

Every log entry shows `[scr=ON/OFF kg=LOCKED/UNLOCKED]` – whether the screen was on and whether the phone was
locked at that moment.

## 9. Send the log back

In section 6 tap **Share log** and send the file (WhatsApp, Gmail, etc.). If sharing doesn't work, tap
**Copy log** and paste it into a message.

---

## What a PASS looks like

The shared log contains:

- **Telecel:** a `DIAL Telecel *700#` line, followed by an `A11Y event=` entry whose lines show the Telecel menu
  text (e.g. `Buy Data`), and `pkg=` / `activeWindow pkg=` naming the app that shows the dialog
  (for example `com.android.phone` or a Samsung package).
- **MTN:** the same for `*170#`, showing the MTN menu text and its package.
- **Screen-off:** a `SCREEN-OFF TEST: countdown finished. Screen is OFF at dial time` line, followed by either
  `A11Y event=` entries with the menu text stamped `scr=OFF` (works with the screen off), or no menu entries until
  the screen was turned on again (screen must stay on). Either result is useful – just send the log.

If the menu never shows up in the log at all (but did appear on screen), that is a FAIL – send the log anyway,
it tells us what went wrong.

## Safety notes

- The app only ever dials `*700#` and `*170#` in this phase. It never buys anything.
- It never types, stores or logs a PIN, and never reads what is typed in an input box (the log only says
  `input field present: yes/no`).
- Nothing is retried automatically.
