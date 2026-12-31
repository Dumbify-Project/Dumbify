<p align="center"><img src="brand/banner.png" alt="Dumbify OS. A calm phone that is still yours." width="100%"></p>

Dumbify turns a smartphone into a quiet one. It keeps calls, texts, the camera, music and the tools you need, and leaves out the feeds. It is a thin layer on top of [LineageOS](https://lineageos.org) 24.0 (Android 17), with a home screen and apps of its own.

**Nothing is locked.** Distractions are left out or tucked away, never forbidden. Every default can be changed on the phone, by the person holding it.

| | | | |
|---|---|---|---|
| ![Home screen](docs/screenshots/home.jpg) | ![Lock screen with a glass clock over an aurora](docs/screenshots/lock.jpg) | ![Focus](docs/screenshots/focus.jpg) | ![Controls](docs/screenshots/controls.jpg) |
| ![All apps](docs/screenshots/drawer.jpg) | ![Reminders](docs/screenshots/reminders.jpg) | ![Notes](docs/screenshots/notes.jpg) | ![Calendar](docs/screenshots/calendar.jpg) |
| ![Dusk, a wallpaper that moves](docs/screenshots/dusk.jpg) | ![Wallpapers](docs/screenshots/wallpaper.jpg) | ![Store](docs/screenshots/store.jpg) | |

<sub>From the emulator, with made-up people.</sub>

## What is in it

- **Home** with the time, the weather, what comes next, your favorite people and a few apps. Everything else is one swipe up
- **Notifications that wait.** Calls, alarms and favorites come through. The rest arrives at times you choose
- **Focus** quiets the phone for a while, with seven soundscapes composed for it
- **Apps of its own:** Phone, Messages, Camera, Gallery with a vault, Calendar, Contacts, Clock, Notes, Reminders, Music, Files, Calculator and Torrents
- **A small Store:** a short list of apps, fetched only from F-Droid or their makers, each checked against its maker's signing key
- **Ads, trackers and malware blocked** for the whole phone, and social media too if you want. Both are switches
- **No accounts, no analytics, no Google apps**
- **Real glass:** one shader bends the wallpaper behind every panel, icon and knob, also when the wallpaper moves

## Try it

**Only the home screen, on almost any phone.** Download `DumbifyLauncher` from [Releases](../../releases) and open it on a phone with Android 13 or newer. Nothing is erased, and uninstalling it brings back what you had.

**The whole system, without a phone.** The [emulator guide](scripts/build/emulator/README.md) runs it on a Mac with Apple silicon.

**The whole system, on a OnePlus 9.** Follow the [install guide](scripts/install/README.md). Read all of it first: **it erases the phone.**

## Before you rely on it

This is a first release, and it has been installed on one phone: a OnePlus 9, model LE2115.

- **Only the OnePlus 9 (`lemonade`) is supported.** The installer refuses other phones
- **Test your own calls and texts**, over Wi-Fi as well. Don't make it your only phone until you have. Never place a test call to an emergency number
- **The bootloader stays unlocked.** Your data is encrypted, but someone holding the phone could change the system. Never relock it: that can make the phone unusable
- **Banking apps and tap to pay** often refuse to run on such a phone
- **Updates aren't automatic yet.** A new version means making new images and writing them again. Your data stays
- **Recorder, equalizer, keyboard, recent apps and most of the first-start setup** are still LineageOS's

## How it is made

| Folder | What is there |
|---|---|
| [`launcher/`](launcher/README.md) | The home screen, Phone, Messages, Controls and Focus. Kotlin and Compose |
| `vendor-extra/apps/` | The other apps and the lock screen, in plain Java with no libraries, all built from [one glass kit](vendor-extra/apps/DumbifyLook/README.md) |
| `vendor-extra/` | What is taken out of LineageOS, settings, blocked domains, security rules |
| [`scripts/install/`](scripts/install/README.md) | Checks downloads, makes the images, writes them to the phone |
| [`scripts/restore/`](scripts/restore/README.md) | The way back to OxygenOS. Tested only on a simulated phone |
| [`scripts/build/`](scripts/build/README.md) | The emulator with its tests, and a full build from source, which nobody has run yet |
| `brand/` | The logo, and the script that draws it |

Want to help? Start with [CONTRIBUTING](CONTRIBUTING.md). Found a security problem? See [SECURITY](SECURITY.md).

## License

[Apache 2.0](LICENSE), with a few parts under their own open licenses, listed in [NOTICE](NOTICE). Dumbify isn't an official LineageOS build and isn't endorsed by LineageOS.
