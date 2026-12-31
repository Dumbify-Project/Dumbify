# LineageOS in an emulator, with the Dumbify layer

Runs the real LineageOS system for the OnePlus 9 on an Apple silicon Mac. The phone's own drivers are replaced by the emulator's, so camera, modem, fingerprint, battery life and speed can't be judged here.

Needs the Android SDK with `system-images;android-37.0;default;arm64-v8a`, build tools and a platform, JDK 17 or newer, Python 3.11 or newer, about 15 GB of disk, and a LineageOS zip checked with [`scripts/install`](../../install/README.md).

```bash
export DUMBIFY_EMU=~/dumbify-emulator
python3 scripts/build/emulator/make_image.py lineage-24.0-*-lemonade-signed.zip $DUMBIFY_EMU
scripts/build/emulator/emulator.sh start root
python3 scripts/build/emulator/try_layer.py
```

The first time only, the new security rules have to be loaded before one file can be labelled, so install twice:

```bash
scripts/build/emulator/emulator.sh stop start root
python3 scripts/build/emulator/try_layer.py
```

For the phone itself: `scripts/install/make_phone_images.py`, see [`scripts/install`](../../install/README.md).

To see it as a brand-new phone:

```bash
scripts/build/emulator/emulator.sh keep fresh
```

After changing something in `vendor-extra/`: `emulator.sh root`, `try_layer.py`, `emulator.sh stop start`. To check only that it compiles: `try_layer.py --check`.

The tests are in `tests/`: `home.sh`, `lock.sh`, `shade.sh`, `clock.sh`, `calendar.sh`, `contacts.sh`, `gallery.sh`, `vault.sh`, `camera.sh`, `files.sh`, `sounds.sh`, `calls.sh`, `store.sh`, `moving.sh`, `notes.sh`, `reminders.sh`, `torrents.sh`, `focus.sh` and `music.sh`. Each takes about a minute or two. They use `emulator-5582`, or the one `PORT` names. `clock.sh restart` checks that an alarm rings after a restart, before the first unlock. `sums.sh` checks the calculator, `cards.sh` the reading of contact files, `queue.sh` the order Music plays in, `lines.sh` the lists inside a note and `when.sh` how Reminders understands days and times. Those five need no emulator. `tap.py` presses things by their words.

LineageOS's media server is a 32-bit program, which Apple silicon can't run, so nothing plays in this emulator. For the music in Focus, install `vendor-extra/launcher/DumbifyLauncher.apk` on an emulator with plain Android 17, run `adb root`, and then `PORT=5584 tests/focus.sh loop`. The same for Music: `one_app.py DumbifyMusic` puts it there, and `PORT=5584 tests/music.sh` tries it.

**Different from a compiled build:** Dumbify's app can't be signed as system here, so it uses the helper in `vendor-extra/helper`, exactly as it would when added to a finished LineageOS build. A small test-only startup file turns on `adb root`. Fresh starts still show LineageOS's setup screens; `emulator.sh root` skips them.
