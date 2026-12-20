# Mika Bank Mode

An optional companion app for people whose banking or payment apps refuse to
run while another app has an accessibility service enabled.

Some sensitive apps block their own UI when any accessibility service is
active. Mika uses an accessibility service for screen reading, so opening one
of those apps while Mika is enabled can leave you stuck at a security warning.
This companion gives you a deliberate, one-tap way to freeze Mika for that
session and put everything back afterwards.

## Why a separate app and why Shizuku?

The grant that lets an app change secure settings, stop another app, or change
its package state belongs to the shell user. A normal app cannot do those
things on its own. **Shizuku** runs a shell process once, through ADB or Android's
wireless debugging, and lets other apps borrow that permission without root.
This companion uses Shizuku only for these operations:

- read and update the two accessibility settings;
- force-stop Mika and temporarily disable its package;
- re-enable Mika, start its main activity, and restore the accessibility settings.

The controls live in their own package instead of inside Mika. If Mika used
Shizuku to disable its own package, it could close itself and would no longer
be available to restore its state. A separate companion does not have that
problem. It never asks for root and asks Shizuku for permission explicitly.

## Behaviour

When you tap **Freeze Mika** (or the **Bank mode on** launcher shortcut):

1. Mika's entries are removed from `enabled_accessibility_services`. Other
   accessibility services are preserved.
2. `accessibility_enabled` is turned off if no enabled services remain.
3. Mika is force-stopped and its package is disabled for the current user.

When you tap **Restore Mika** (or the **Restore Mika** shortcut / the **Bank
mode** Quick Settings tile):

1. Mika's package is enabled and started once, because an app that was
   force-stopped or disabled stays in Android's stopped state until an activity
   starts.
2. The accessibility service list and `accessibility_enabled` are restored to
   the exact values saved before freezing.
3. Mika is brought back to the foreground so its accessibility service can bind
   again, and the saved state is cleared.

The companion does not touch any non-Mika accessibility entry. It does not send
any data anywhere and does not request the Internet permission.

## Requirements

- Android 9 (API 29) or newer.
- Mika installed on the same device.
- [Shizuku](https://shizuku.rikka.app/) installed and its service running.
- Shizuku permission granted to **Mika Bank Mode**.

Shizuku must be started again after a phone reboot (via wireless debugging or
ADB). The bank-mode controls themselves need no computer connection once Shizuku
is running.

## Setup

1. Start Shizuku and open this companion.
2. Tap **Open Shizuku** if the status says Shizuku is not running.
3. Tap **Freeze Mika** once and allow **Mika Bank Mode** in the Shizuku prompt.
4. For one-tap access:
   - Open Quick Settings, choose Edit, and add the **Bank mode** tile; or
   - Long-press the **Mika Bank Mode** app icon and drag out the **Bank mode
     on** / **Restore Mika** shortcuts.

The app screen also explains the two transitions and shows whether Shizuku is
running and authorized.

## Build and tests

From the repository root, with JDK 17 and the Android SDK configured:

```bash
./gradlew :companions:mika-bank:testDebugUnitTest
./gradlew :companions:mika-bank:assembleDebug
```

The module is also included in `tools/check.sh app`, so CI runs its unit tests,
debug build, and lint together with the main app.
