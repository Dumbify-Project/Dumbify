# Dumbify's glass kit

What every Dumbify app that comes with the phone is built from. All of them use it. Change something here and it changes in all of them.

Add it to an app with `static_libs: ["DumbifyLook"]` in its `Android.bp`, and use the theme `@style/Dumbify`.

| Piece | What it is |
|---|---|
| `GlassActivity` | A page: blurred wallpaper, large title, sheets of glass that rise into place. Has `pin` for buttons that stay at the bottom, and `title`, `section`, `panel`, `line`, `row`, `flip`, `choice` and `slide` |
| `Pane` | Real glass, the launcher's own shader: it bends the wallpaper at its edge and catches the light of panes nearby. `Pane.overPicture` for pages with a photo or the camera behind |
| `Backdrop` | The wallpaper behind a page, exactly where the launcher has it |
| `Parts.glass` | A sheet of it, to put things on |
| `Parts.pill` | A button, with or without a sign. `Accent.main()` for the main one, `QUIET` for the rest |
| `Parts.button`, `glyph` | A round button that is only a sign, and a sign on its own |
| `icons/` | The signs, as SVG. See below |
| `Accent` | The owner's color: Default, one of ten, or the wallpaper's. Never write a teal into an app: use `Accent.main()`, `light()`, `deep()`, `glass()` or `ink()`, and `Accent.wear` for anything colored once when it is made |
| `Parts.Toggle`, `Tile`, `Slider`, `Choice` | On and off, the same as a large tile, how much (lying or standing), and one of a few. They look and move like the launcher's |
| `Parts.Line` | A thin line with a glass knob, for a place in a song or video. With two knobs it is a range. `Slider` stays the thick one, for brightness and volume |
| `More` | `Stepper`, `Check` (also as a radio), `Progress`, `Spinner`, `Gauge`, `Dots` for pages, `group` for buttons on one piece of glass, and `Buds`: one button that others bud out of. In a `GlassActivity`: `step`, `tick`, `radios` |
| `Over` | What opens over a page: `menu`, `context` (for a long press), `popover`, `sheet`, `alert`. They bend and blur the page itself |
| `Lens`, `Knob` | The moving glass under all of these. `Pane` is cheaper and only bends the wallpaper: use it for what lies still |
| `GlassActivity.explained` | A title with a small info button at the end of its line, for words that needn't be on the page all the time |
| `GlassActivity.sticky` | Something that scrolls along until it reaches the top, and stays there |
| `GlassActivity.tabs` | A tab bar. Always at the bottom, for reach. `.signs()` leaves out the words, as Music does |
| `GlassActivity.dock` | Something small that stays right above the tabs, as what is playing in Music |
| `Jelly`, `Spring` | What makes things stretch after the finger and spring back. `Parts.press` uses them |
| `Parts.press`, `say`, `unfold` | Giving way under a finger, changing words, opening part of a page |
| `Keypad` | Round glass keys, the size of the dialer's |
| `Wheel` and `Wheel.Row` | Numbers to spin. `Wheel.Row.time` is a whole time of day |
| `MonthView`, `Day` | A month to pick a day from, and the circles it is made of |
| `Parts.field` | A line to type in |
| `Picture` | A square picture with round corners, to choose or open |
| `Face` | Someone's picture or initials, in a circle |
| `GlassActivity.list` | For long lists: only the rows on screen exist |
| `GlassClock` | Large glass digits that bend the wallpaper |
| `Rings` | Rings on still water |
| `Wall` | The wallpaper, clear and blurred, for glass to bend |
| `moving/` | Wallpapers that move, for the launcher and the lock screen. The launcher is built with this folder too |

The movement and the lens come from Glassparency (MIT), a web library by the same author, rebuilt here for Android. To see every control on one page: `adb shell am start -n org.dumbify.system/.MainActivity --es page controls`. Nothing in the phone links to that page.

House rules: nothing jumps from one state to another, everything touchable is at least 48 dp, and every control tells a screen reader what it is.

The launcher is written with Compose and has its own version of the same glass. Default colors and corners here are copied from it: glass tint `47082230`, teal `2C94A6`, peach `FFD0BC`, corners 30 dp, Figtree.

Glass that bends the wallpaper needs `READ_WALLPAPER_INTERNAL`, so every app here is `privileged: true` and has a line in `permissions/privapp-permissions-dumbify.xml`. **Android does not start without that line.** `try_layer.py` checks it before installing. With a wallpaper that can't be read, such as a live one, glass falls back to plain frosting.

## Icons

`icons/*.svg` are the originals, drawn for Dumbify: 24 by 24, a 1.75 line with round ends, and a faint filling so they look cut from the same glass. `icons/make.py` turns each `NAME.svg` into `res/drawable/glyph_NAME.xml`, which every app that uses the kit can show as `R.drawable.glyph_NAME`. Run it after changing one. `make.py --check` fails if someone forgot, and `make.py --sheet icons.html` shows them all on one page.

It also makes the picture on each app's own icon, and the launcher's `Glyphs.kt`, so there is one set of icons everywhere. The font is Figtree (OFL). Its license is in this folder.
