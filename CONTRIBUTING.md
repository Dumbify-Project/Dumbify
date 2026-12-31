# Helping with Dumbify

Thank you! You don't need to know Android for some of the most useful things:

- **Suggest an app for the Store:** `vendor-extra/apps/DumbifyStore/res/raw/apps.json`. It has to come from F-Droid or straight from its maker
- **Fix what counts as a distraction:** `launcher/app/src/main/res/raw/distracting.txt` and `categories.txt`
- **Tell us what happened on your phone,** with its model and carrier. Leave out names, numbers and full logs: they often hold private things

## What we hold on to

1. **The owner decides.** Calm by default, never locked. Anything we hide can be brought back on the phone
2. **Nothing jumps.** Every screen and control has its entrance, its exit and an answer to touch, and respects Android's setting to turn animations off
3. **One look.** Apps that come with the phone are built from the [glass kit](vendor-extra/apps/DumbifyLook/README.md)
4. **Private.** No analytics or accounts. An app that doesn't need the internet doesn't ask for it
5. **Open all the way.** Only code, fonts, sounds and pictures that anyone may pass on under an open license. No GPL libraries inside our apps

## Trying a change

```bash
cd launcher && ./gradlew :app:testDebugUnitTest :app:assembleDebug        # the home screen
python3 scripts/build/emulator/try_layer.py --check                       # everything else compiles
```

Then see it run in the [emulator](scripts/build/emulator/README.md), at a phone's real size, and run the tests in `scripts/build/emulator/tests` that belong to what you changed. In your pull request, say what you tried and what you couldn't.

By contributing you agree that your work is under the Apache License 2.0, and to our [code of conduct](CODE_OF_CONDUCT.md).
