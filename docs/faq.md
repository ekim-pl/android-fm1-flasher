# USB and installation FAQ

## Why does Android deny USB access even after I tap Allow?

Some FM-1 firmware exposes both MIDI and an audio input over USB. When the phone’s **Microphone access** switch is off, Android can block access to the entire USB device. This can affect a single instrument or several on a hub.

1. Swipe down to open Android **Quick Settings** and turn on **Microphone access**. This is a phone-wide setting.
2. In FM-1 Flasher, open **Devices** and tap **Read instrument** on each card. Tap **Allow** for each USB request.
3. Keep microphone access on until the last instrument finishes verification. You can then restore your previous setting.

## Why does my plan stay queued after both instruments were read?

If you turned off **Microphone access** after reading the instruments, Android can block the service that starts the update. The operation log may show `SecurityException: Starting FGS with type connectedDevice`.

If all tasks are still queued and the same instruments are connected, turn **Microphone access** back on. Open **Tasks**, review the existing plan and tap **Install on N instruments** again. If a task shows **unconfirmed**, check the instrument and [review the task details](user-guide.md#tasks-stopping-and-failures) before retrying.

## Why does only one instrument update at a time?

FM-1 Flasher updates and verifies each instrument before starting the next. Keep the hub powered and all instruments connected. If **Tasks** asks you to identify a returning instrument after a restart, confirm only the one being updated. See [Multiple instruments on a hub](user-guide.md#multiple-instruments-on-a-hub).

## Why does SOL-1 0.3.6 appear withdrawn?

A catalog change moved this package to a new entry. On Android, update to [0.16.2](https://github.com/ekim-pl/android-fm1-flasher/releases/tag/v0.16.2) or later, refresh your sources and open **Library → SOL-1 → Package offers**. Download the current offer and select that copy in **Devices**. The old entry stays retired. Check flash memory compatibility before installing.
