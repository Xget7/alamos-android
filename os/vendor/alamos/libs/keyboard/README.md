# Keyboard

`alamos_keyboard` is the soft keyboard of AlamOS.
The input method service `AlamosInputMethod` in `apps/AlamosKeyboard` shows it, and the catalog draws it in the `keys` scenes.
The design and its sources are in [the soft keyboard design doc](../../../../../docs/keyboard-design.md).

## Packages

| Package | Holds | Android |
| --- | --- | --- |
| `app.alamos.keyboard.domain` | The key layers and their geometry, the touch state, the Typist and the `Editor` interface. | No Android class and no keyboard view. |
| `app.alamos.keyboard.ui` | `KeyboardView`, the key glyphs and the drawing values. | Views and the canvas. |

`ui-check-mac.sh` runs the host tests of the domain and refuses an Android or a `app.alamos.keyboard.ui` import in it.

## Layers

`KeyLayers` gives three layers: letters, numbers and symbols.
Each key has its place in dp on a 412dp row; `KeyGrid` holds the geometry, and every key edge is on the 4dp grid.
`KeyLayer.keyAt` finds the key of a touch.
The touch area of a key goes to the middle of each gap and to the edge of the panel, so no tap falls between two keys.
The keys are 40dp apart across the row, which is the one written exception to the 48dp touch target of the [design system](../ui/README.md).
`KeyboardView` scales the row to the width of the screen.

## Typist

`Typist` turns key presses into calls to an `Editor`: type a text, delete back, make a new line, or run the action of the field.
It holds the layer, the Shift state and the action of the field.

- Shift is on at the start of a sentence, from `Editor.capsHere`.
  A double tap on Shift in the double-tap time locks the caps; a tap on a locked Shift turns it off.
- Each edit asks `capsHere` once.
  The input method service answers it with `getCursorCapsMode`, which is a synchronous call into the app.
- The field reports each change of its selection, and that includes the echo of an edit of the keyboard.
  Each edit keeps the change that its echo shows: a collapsed cursor after the inserted text, or a collapsed cursor before the deleted text.
  `selectionChanged(from, to)` drops a matching echo and asks nothing, so a Shift tap before the echo stays.
  Only a change that matches no edit of the keyboard runs the caps rule again.
- `start` opens a new field on the given layer with Shift off.
  `restart` is the same field again: it keeps the layer and a locked Shift.
  `stop` ends the edit of the field, and selection changes do nothing until the next start.
  `label(key)` is the text that a key shows and types: a capital letter while Shift is on.

## Touch

`KeyTouch` holds the finger that presses a key and the pressed key.
The key goes to the Typist when that finger lifts; a second finger sends the first key at once.
A cancel, or a key that the view shows from outside, forgets the finger, so a later move or lift of it does nothing.

## Drawing

One `KeyboardView` draws the panel and every key of the current layer.
The panel and the keys go into one cached layer, and the press preview into a second one, so a key press draws two textures, the pressed key and the preview letter.
`KeyDrawing` holds the radii, the preview sizes and the headroom above the panel; the radii are `Radius` tokens of `alamos_ui`.
The keyboard uses charcoal keys with white labels in AlamOS. In other apps it uses a white panel and dark labels. The input method selects the colors when an editor opens.
The bottom of the view is as high as the framework value `input_method_navigation_bar_height`, filled with the panel colour.
That value is a reference to `navigation_bar_frame_height`, which the AlamOS gestural overlay sets.
The view reads it when it is made, so its height does not wait for an inset change of a hidden window, and the bar draws over this strip.
`KeyboardView.covered` is the panel and this strip, the height that the keyboard covers below its headroom.
A key press gives the `KEYBOARD_PRESS` haptic on key down.

## Check

```sh
KOTLIN_HOME=<kotlin compiler directory> tools/alamos/ui-check-mac.sh
KOTLIN_HOME=<kotlin compiler directory> tools/alamos/keyboard-mac.sh --build-only
```

The first runs the host tests of the domain.
The second builds `.build/alamos-mac/keyboard/AlamosKeyboard.apk`; without `--build-only` it installs the APK on the given adb serial.
