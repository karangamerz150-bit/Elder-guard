# ElderGuard — Safe Today, Secure Always.

ElderGuard is a complete, cohesive native Android emergency safety and daily-care application built with **Kotlin, Jetpack Compose, Material 3, Android 4-Sensor Motion Fusion, Background Foreground Services, Live GPS, Real Indian Dual-SIM SMS with Per-Recipient "OK" Tracking, Offline Audible Medication Care (`AlarmManager` + on-device TTS), Room, DataStore, Firebase Authentication (Google Sign-In), and Cloud Firestore**.

---

## Brand Identity & Premium UI

- **Brand Name**: **ElderGuard**
- **Tagline**: *Safe Today, Secure Always.*
- **Visual System**: Deep Navy (`#0B1F3A`), Royal Blue gradients (`#1E40AF` → `#2563EB`), Elegant Gold highlights (`#C8962E` / `#E6B84C`), clean crisp surfaces, rounded cards, smooth transitions, subtle tactile button animations, and full **Light / Dark / System** theme support in Settings.
- **Consistent Shield Emblem**: Applied across adaptive launcher icons (`mipmap-mdpi` through `mipmap-xxxhdpi`), AndroidX SplashScreen (`Theme.ElderGuard.Splash`), in-app branded `SplashLoadingScreen`, Dashboard header, TopAppBar, About ElderGuard card, and branded notifications (`ic_elderguard_notification`).
- **Branded Splash & Startup Verification**: Displays the centered ElderGuard shield with a glowing blue-and-gold halo while running real initialization checks (loading DataStore settings, checking permissions & sensors, recovering background monitoring & Medication Care alarms). Protected by a 6-second timeout and explicit **Retry Initialization** / **Continue to Dashboard** error recovery so it never gets stuck.

---

## Core Capabilities Implemented

1. **Redesigned Elderly-First Dashboard**:
   - **Welcome & Brand Header**: Dynamic greeting, ElderGuard shield emblem, *"Safe Today, Secure Always."*, and real-time Battery pill.
   - **Prominent Monitoring Hero Card**: Deep Navy/Royal Blue gradient when truly active, or high-contrast warning/error card when OFF or paused (never displays fake safety), with an immediate **Monitoring ON/OFF** toggle.
   - **Large Emergency SOS Button**: High-contrast crimson button with press animation and confirmation dialog.
   - **Fall Detection**: 4-sensor motion fusion status, background service state, sensitivity preset, and battery health.
   - **Medication Care**: Pill icon, today's confirmed count, next scheduled medicine, and direct access to full Medication Care.
   - **Emergency Contacts**: Primary & selected Indian (`+91`) contacts summary.
   - **Live Location**: Live GPS status with timestamp & accuracy, **Send Live Location SMS Now**, and **Refresh Live GPS Fix**.
   - **Emergency History**: Latest incident + per-contact `"OK"` acknowledgement count.
   - **Settings & Family Care**: Direct access to Settings, Display Theme, Live 4-Sensor Diagnostics, Safe Test Emergency Mode, About ElderGuard, and Family Caregiver Viewer.

2. **4-Sensor Motion Fusion & Live Sensor Diagnostics**:
   - Dedicated `FallDetectionEngine` owned by `FallMonitoringService`.
   - Registers real hardware sensors via Android `SensorManager`: `TYPE_ACCELEROMETER`, `TYPE_GYROSCOPE`, `TYPE_GRAVITY` (with low-pass software fallback), and `TYPE_LINEAR_ACCELERATION` (with fallback).
   - Estimates possible fall direction (**Forward**, **Backward**, **Left**, **Right**, or **Unknown**) — labeled as an **estimate only, not a medical assessment**.
   - Real-time **Live Motion Sensor Diagnostics** inside **Settings** shows live `m/s²`, `rad/s`, and estimated `Pitch`/`Roll`.

3. **Persistent Background Fall Monitoring & 120-Second Loud Warning**:
   - `FallMonitoringService` (`START_STICKY`, `stopWithTask="false"`, `specialUse|location`) with persistent branded notification, partial WakeLock during active countdowns, `AlarmManager` deadline recovery, and `BootCompletedReceiver` restoration.
   - Plays audible looping alarm, strong vibration, and exact spoken **Text-to-Speech** prompt.
   - Large **`I AM OK`** button cancels immediately; **`SEND SOS NOW`** alerts immediately.

4. **Multi-Contact Indian SIM SMS + Independent Per-Recipient `"OK"` Tracking**:
   - Strictly validates & normalizes Indian mobile numbers (`+91[6-9][0-9]{9}`).
   - Uses Dual-SIM-aware `SmsManager` with 7-bit GSM-7 ASCII formatting for Indian carriers.
   - `IncomingSmsAckReceiver` + `SmsAcknowledgementMatcher` monitors incoming `"OK"` replies per contact independently, with manual **`Mark OK`** and **`Stop Reminders`** controls as fallback.

5. **Offline Audible Medication Care (Strictly User-Entered)**:
   - Stores **ONLY** medicines entered by the user (`Add Medicine`, `Medicine Name`, `Reminder Time`, `Today's Medicines`, `Acknowledged`, `Not Acknowledged`, `I Took My Medicine`).
   - Schedules offline alarms via `MedicineAlarmScheduler` and announces saved medicine names aloud via offline Android Text-to-Speech (`MedicineReminderService`).
   - Supports multiple medicines at the same time slot with individual **`I Took My Medicine`** confirmation per medicine plus **`I Took All These Medicines`** for the slot.

6. **Optional Cloud Sync & Family Caregiver Viewer**:
   - All core local safety & Medication Care features work offline without signing in.
   - Optional Google Sign-In (Credential Manager) enables Cloud Firestore backup and private **Family Caregiver Viewer Mode**.

---

## Android Permissions & Policy Notes

| Permission | Purpose |
|---|---|
| `SEND_SMS` | Sends emergency & follow-up SMS via SIM card (with Messages app fallback if denied). Play Store distribution requires Emergency Alert permission declaration. |
| `RECEIVE_SMS` | Detects `"OK"` replies per contact to stop follow-up SMS for that contact (manual `Mark OK` works even if denied). |
| `ACCESS_FINE_LOCATION` / `COARSE` / `BACKGROUND` | Captures real GPS coordinates for Google Maps links in emergency alerts and authorized family sharing. |
| `SCHEDULE_EXACT_ALARM` | Delivers on-time offline Medication Care reminders on Android 12+. |
| `POST_NOTIFICATIONS` & `USE_FULL_SCREEN_INTENT` | Displays persistent monitoring status, fall countdown prompts, and Medication Care alerts. |
| `FOREGROUND_SERVICE*`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`, `VIBRATE` | Keeps background fall monitoring and offline Medication Care reliable across lock screen and reboot. |

---

## APK Build Verification & Commands

### Debug APK (Generated Directly by Gradle)
```bash
gradle :app:assembleDebug
```
Output path:
- `app/build/outputs/apk/debug/app-debug.apk`

### Signed Release APK (Requires Your Release Keystore)
```bash
# Provide your Android release upload keystore and signing credentials via environment/Gradle properties, then run:
gradle :app:assembleRelease
```
Output path:
- `app/build/outputs/apk/release/app-release.apk`

### Run All Unit & Robolectric Tests
```bash
gradle :app:testDebugUnitTest
```

### Phone-Only APK Build via GitHub Actions
1. Push this project to GitHub.
2. Open **Actions → Build ElderGuard Android APK → Run workflow**.
3. Download **ElderGuard-Android-Debug-APK** from **Artifacts** and install `app-debug.apk`.
