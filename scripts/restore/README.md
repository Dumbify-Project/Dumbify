# Going back to stock OxygenOS

For a **OnePlus 9 LE2115** running LineageOS or Dumbify. This erases the phone. The bootloader stays unlocked: **never relock it**.

**Status: dry run only.** The tool passes its tests against a simulated phone and a dry run on the real image files. It has never been used on a real phone.

## Which build to use

Use **LE2115 14.0.0.1902**. LineageOS 24.0 lists [this build](https://github.com/LineageOS/android_device_oneplus_lemonade/blob/lineage-24.0/proprietary-firmware.txt) as the source of the firmware it installs, so going back to it isn't a downgrade. (Its `abl` is the exception. LineageOS keeps an older one, from 13.1.0.593.)

The phone originally ran 14.0.0.730, and those images are saved too, but 18 of their 23 firmware files are different. Phone makers can make firmware downgrades fatal by raising an "anti-rollback" number. We read that number in 730, 1902 and the LineageOS 24.0 build of 2026-12-28, and it is 0 in every image that has one, so none of these three should lock out another. The tool still refuses 730 by default, because 1902 is the matching build and a later LineageOS build could change this.

## What you need

- The 43 images from [oplus_archive](https://github.com/luk1337/oplus_archive/releases), in a folder named `LE2115_14.0.0.1902`. Keep them outside this repo: they belong to OnePlus.
- About 7 GB of free disk space for unpacking, plus `zstd`, `fastboot` and Python 3.
- The phone well charged, on a cable plugged straight into the computer.
- If you have them, `my_company.img` and `my_preload.img` saved from this phone before LineageOS went on.

The checksum files here were read from OnePlus's official updates on Google's server, by `official_checksums.py`.

## Steps

1. **Dry run without the phone.** This unpacks and checks every file, then lists every command.
   ```bash
   python3 scripts/restore/restore_stock.py --images ~/dumbify-install/LE2115_14.0.0.1902 --checksums scripts/restore/checksums-14.0.0.1902.json
   ```
2. **Put the phone in fastbootd.** In LineageOS recovery, choose *Advanced*, then *Enter fastboot*.
3. **Dry run with the phone.** Same command with `--phone` added. It only reads.
4. **Restore.** Same command with `--flash`. Add `--originals FOLDER` if you have the two saved files. It asks you to type `ERASE`.

## After flashing

1. Run `fastboot reboot bootloader`. Don't use `fastboot reboot recovery`, which can return to the old recovery still in memory.
2. On the phone, pick *Recovery mode* with the volume keys. You should see the **OnePlus** recovery.
3. Choose *English*, *Wipe data and cache*, *Erase everything*, then *Reboot*. The first start can take 10 minutes.
4. Only one of the phone's two system slots now holds OxygenOS. A later full update through Settings fills the other.

## If it stops halfway

Don't unplug or restart the phone. Reconnect the cable if needed and run the same `--flash` command again: it starts over safely. The tool writes the spare slot's firmware first and the active slot's last, so one complete set exists at any time.

If the OnePlus logo shows for about 5 seconds and the phone drops into fastboot mode, `my_company` or `my_preload` is missing or damaged.

## How it works

OxygenOS must find ten `my_*` partitions at startup. Update files contain eight, and installing LineageOS deletes the other two, `my_company` and `my_preload`. We checked this in the LE2115 images. The tool recreates them from `my_carrier`, which is an empty image.

[fexxdev/oneplus9-oxygenos-restore](https://github.com/fexxdev/oneplus9-oxygenos-restore) (MIT) worked this out on a European LE2113. We read its scripts and wrote our own because they:
- ignore errors from several steps, including deleting partitions, choosing the slot and erasing data
- skip unknown partitions instead of stopping
- don't check images against official checksums, or warn about firmware downgrades
- write both copies of each firmware file back to back, so a failure can damage both slots

## Tests

```bash
python3 -m unittest discover -s scripts/restore/tests
```
