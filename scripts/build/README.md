# Building Dumbify OS

Dumbify OS is LineageOS 24.0 plus three small things: the layer in `vendor-extra/`, the patches in `patches/`, and the launcher. **We don't compile Android ourselves:** the [install guide](../install/README.md) puts the layer into LineageOS's finished build. The full build below is for anyone who has the machine for it, and has never been run. The table at the end says what has been tested, and how.

## Try it on a Mac, without building

[`emulator/`](emulator/README.md) runs the real LineageOS build in an emulator and puts the layer on top. Most changes can be made and seen this way in under a minute.

## A real build

Android only builds on x86-64 Linux: 64 GB of memory at the very least (128 GB is comfortable) and 450 GB free.

1. **The launcher.** On a machine with the Android SDK, build the release APK from `launcher/` and save it as `vendor-extra/launcher/DumbifyLauncher.apk`. It needs no changes. Settings, Dumbify makes it the home app once, when setup finishes, and after that the choice is the owner's. Don't give its home filter a priority: Android would then ignore the owner's choice.
2. **The server.** Copy this repo to a fresh Ubuntu 24.04 server as `/home/builder/dumbify`, then as root: `scripts/build/server_setup.sh`.
3. **Prove the server.** As `builder`, inside `tmux`: `scripts/build/build.sh plain` builds LineageOS with no changes.
4. **Dumbify OS.** `scripts/build/build.sh`, then `scripts/build/check_build.sh ~/android/out/target/product/lemonade`. It must end in `ALL GOOD`.
5. **Root for apps.** `scripts/build/root.sh ~/android/out/target/product/lemonade/boot.img` adds Magisk, which asks the owner about each app. LineageOS's own `su` refuses every app, so on its own it only gives root to a computer over USB.
6. Copy the zip and the images off the server, then **delete the server**. Stopped servers still cost money.

### Signing keys

Without keys, the build uses public test keys. That is fine for a first try and unsafe for daily use, because anyone could sign an update for it. Changing keys later means erasing the phone again, so make the real ones before the build that is meant to stay.

LineageOS has a [template that makes them all](https://wiki.lineageos.org/signing_builds), in `vendor/lineage-priv/keys`. Never commit them, and keep an offline copy: without the keys there are no more updates.

## What has been tested

| Part | Compiled on a Mac | Ran on LineageOS in the emulator | Real build | Phone |
|---|---|---|---|---|
| Overlays: settings, names, glass, wallpaper | yes | yes | no |installed |
| Our Settings | yes | yes, every page opened, blocking and look switches pressed | no |installed |
| Lock screen | yes | yes, `emulator/tests/lock.sh` | no |installed |
| Calendar | yes | yes, `emulator/tests/calendar.sh` | no |installed |
| Contacts | yes | yes, `emulator/tests/contacts.sh`, and its reader of contact files with `emulator/tests/cards.sh` | no |installed |
| Gallery | yes | yes, `emulator/tests/gallery.sh` and `emulator/tests/vault.sh`. Pictures only, videos not | no |installed |
| Camera | yes | yes, `emulator/tests/camera.sh`, with a pretend camera. Photos only, videos not | no |installed |
| Files | yes | yes, `emulator/tests/files.sh` | no |installed |
| Calculator | yes | yes, by hand, and its arithmetic with `emulator/tests/sums.sh` | no |installed |
| Clock | yes | yes, `emulator/tests/clock.sh`. The emulator has no media service, so only our own chime was heard | no |installed |
| Helper for system-only actions | n/a | yes, with security enforced | no |installed |
| Blocked domains and their switches | n/a | yes, with security enforced | no |installed |
| Security rules (`.te`) | n/a | their compiled form, `sepolicy/dumbify.cil`, written by hand | no |installed |
| Apps left out | n/a | yes, by deleting them | no |installed |
| Launcher as home after setup, and switching to another | yes | yes, `emulator/tests/home.sh`. The one call that needs the system signature ran as the system user, outside the app | no |installed |
| Status bar, banners, and the launcher's Controls over any app | yes | yes, `emulator/tests/shade.sh`. through the helper | no |installed |
| Boot animation | n/a | yes | no |installed |
| `product.mk`, `Android.bp` files, manifest | n/a | n/a | no | no |
| Patch: glass for volume, power and lock screen | n/a | n/a: applies cleanly to the source | no | no |
| `server_setup.sh`, `build.sh`, `check_build.sh`, `root.sh` | n/a | n/a: syntax checked only | no | no |

"Installed" means that it runs on a OnePlus 9 as part of the whole. What the emulator can't show, such as videos, the other cameras, SIM cards and Bluetooth, hasn't all been tried there. Notes, Reminders, Music, Torrents and the Store have tests of their own in `emulator/tests`, and are installed too.
