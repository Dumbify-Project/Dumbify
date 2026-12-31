# Installing Dumbify on a OnePlus 9

**This erases the phone, and it is at your own risk.** It is written for the OnePlus 9 LE2115 (`lemonade`), the only model it has been done on, and for a Mac with Apple silicon. Read all of it before you begin, and stop if any step fails.

It has two parts: LineageOS first, by [its own guide](https://wiki.lineageos.org/devices/lemonade/), then Dumbify on top. Where that guide and this page differ, the guide is right.

## Before

- Calls, texts and Wi-Fi calling work on the phone as it is now. If they don't, they won't afterward.
- Everything you want to keep is saved from inside each app, and photos and files are copied off. Codes for signing in are moved to another device.
- Your Google account is removed from the phone, or it may ask for it after erasing.
- The phone is well charged, and you have another one for emergencies.
- You know [the way back](../restore/README.md).
- On the Mac: the Android SDK with platform-tools, build-tools, platform 37 and `system-images;android-37.0;default;arm64-v8a`, JDK 17 or newer, Python 3.11 or newer, and about 40 GB free.

Run every command from the folder of this repository. This is where the large files go:

```bash
export WORK=~/dumbify-install; mkdir -p $WORK
```

## 1. LineageOS

1. From [LineageOS](https://download.lineageos.org/devices/lemonade/builds), download the newest 24.0 build for `lemonade`: the zip, `boot.img`, `dtbo.img`, `vbmeta.img` and `vendor_boot.img`. Put them in a folder of their own in `$WORK`, with a text file named `SHA256SUMS` that has one line for each: the SHA-256 shown on that page, two spaces, the file's name. Then check them. It has to end in `ALL GOOD`:
   ```bash
   python3 scripts/install/check_lineage.py $WORK/lineage-24.0-DATE
   ```
2. Follow [LineageOS's guide](https://wiki.lineageos.org/devices/lemonade/) from its beginning, unlocking the bootloader included. **Unlocking erases the phone.** When it offers add-ons, choose *No*: Dumbify comes without Google apps.
3. Start the phone and use it for a few minutes. Does it charge, find Wi-Fi, make a call, react to touch? LineageOS also finishes writing itself now, and Dumbify can't go on before that.

**Never relock the bootloader.**

## 2. Dumbify

1. Put `DumbifyLauncher-….apk` from this project's Releases at `vendor-extra/launcher/DumbifyLauncher.apk`, or [build it yourself](../../launcher/README.md). Fetch the engine of Torrents:
   ```bash
   python3 vendor-extra/apps/DumbifyTorrents/engine/fetch.py
   ```
2. A Mac can't write Android's file system, so an emulator does it. This makes one from your LineageOS zip and starts it:
   ```bash
   export DUMBIFY_EMU=$WORK/emulator
   python3 scripts/build/emulator/make_image.py $WORK/lineage-24.0-DATE/lineage-24.0-DATE-nightly-lemonade-signed.zip $DUMBIFY_EMU
   scripts/build/emulator/emulator.sh start root
   ```
3. Make Dumbify's images from **the same zip that is on the phone**. A few minutes, and it has to end in `ALL GOOD`:
   ```bash
   python3 scripts/install/make_phone_images.py $WORK/lineage-24.0-DATE/lineage-24.0-DATE-nightly-lemonade-signed.zip $WORK/dumbify
   ```
4. Turn on USB debugging on the phone, connect it, and run `adb reboot fastboot`.
5. Check, which changes nothing, then write:
   ```bash
   python3 scripts/install/flash.py $WORK/dumbify
   python3 scripts/install/flash.py $WORK/dumbify --flash
   ```
6. The first time only, on the phone: *Enter recovery*, *Factory reset*, *Format data*, then *Reboot system now*. Dumbify starts like a new phone.

`flash.py` refuses anything but a OnePlus 9 in the right mode, with images of exactly the right size, and only writes `system`, `system_ext` and `product`. If the Mac doesn't see the phone in fastboot, try a USB hub in between.

## If Dumbify doesn't start

Hold *power* and *volume up* for the bootloader, and install LineageOS again as in part 1. Nothing outside those three partitions was changed.

## Updates

LineageOS's own updater is left out, because its update would replace Dumbify. For a newer Dumbify on the same LineageOS: steps 1 to 5 of part 2, without erasing. For a newer LineageOS, put that on first, by its guide.

Skipping updates for months leaves the phone less safe than plain LineageOS. If that happens, go back to it.

## What the LineageOS zip changes

It also installs low-level firmware: in the build of 2026-12-28, 22 of 23 files are identical to OxygenOS 14.0.0.1902, and `abl` is an older one that LineageOS chose.
