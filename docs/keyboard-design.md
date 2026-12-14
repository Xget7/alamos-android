# AlamOS soft keyboard design

This document holds the published iOS keyboard facts and the geometry, type, preview, haptics and default rules that `os/vendor/alamos/libs/keyboard` implements.
The [keyboard README](../os/vendor/alamos/libs/keyboard/README.md) describes the code, and the [design system](../os/vendor/alamos/libs/ui/README.md) holds the colours (`KeyTones`).
Where this document and the code differ, the code wins.

Labels on each number:

- **P**: published by Apple, at the cited URL.
- **M**: measured in an image that Apple publishes.
- **A**: published in the Android API reference.
- **E**: design choice, with the reason.

## 1. What Apple publishes

### 1.1 Keyboard types and keys

**P:** "Choose a keyboard that matches the type of content people are editing."
Source: [Virtual keyboards](https://developer.apple.com/design/human-interface-guidelines/virtual-keyboards).
The page shows twelve types: ASCII capable, ASCII capable number pad, decimal pad, default, email address, name phone pad, number pad, numbers and punctuation, phone pad, Twitter, URL and web search.

**P:** The default keyboard has "all 26 letter keys in addition to the Shift, Delete, Numbers, Space, and Return keys".
Typing suggestions show above the keyboard, and the Emoji and Dictation buttons show below it.
Source: the image text of the default keyboard on the same page.

**P:** The numbers and punctuation keyboard has "10 number and 15 punctuation keys in addition to the secondary punctuation key and the Delete, Letters, Space, and Return keys".

**P:** The Numbers key and the Symbols key open the number and symbol keys.
Source: [Type with the onscreen keyboard on iPhone](https://support.apple.com/en-kg/guide/iphone/type-with-the-onscreen-keyboard-iph3c50f96e/15.0).
The same page says that a touch and hold on a letter shows the accented letters, that a double tap on Shift sets Caps Lock, that a double tap on Space adds a period and a space, and that a touch and hold on Space turns the keyboard into a trackpad.

**P:** "Tap [the Next Keyboard, Emoji key] or [the Next Keyboard key] to switch to the emoji keyboard."
"To return to the regular keyboard, tap ABC in the lower-left corner."
Source: the same page.

### 1.2 The Return key

**P:** "Consider customizing the Return key type if it helps clarify the text-entry experience."
The page names a search Return key as an example and points to `UIReturnKeyType`.
Source: [Virtual keyboards](https://developer.apple.com/design/human-interface-guidelines/virtual-keyboards).

### 1.3 Custom keyboards

**P:** "Provide an obvious and easy way to switch between keyboards."
**P:** "Avoid duplicating system-provided keyboard features."
**P:** "Avoid displaying help content within the keyboard itself."
**P:** "Play the standard keyboard sound while people type."
**P:** "Place custom controls above the keyboard thoughtfully."
**P:** "Use the keyboard layout guide to make the keyboard feel like an integrated part of your interface."
Source for all six: [Virtual keyboards](https://developer.apple.com/design/human-interface-guidelines/virtual-keyboards).

### 1.4 Dark appearance, contrast and haptics

**P:** In Dark Mode, iOS uses two sets of background colors, base and elevated, and the elevated colors are brighter.
**P:** "At a minimum, make sure the contrast ratio between colors is no lower than 4.5:1."
Source: [Dark Mode](https://developer.apple.com/design/human-interface-guidelines/dark-mode).
The page publishes no keyboard colors.

**P:** "Avoid overusing haptics."
**P:** "In most apps, prefer playing short haptics that complement discrete events."
**P:** "Make haptics optional."
Source: [Playing haptics](https://developer.apple.com/design/human-interface-guidelines/playing-haptics).

**P:** Keyboard sound and keyboard haptics are two separate switches, under Sounds & Haptics > Keyboard Feedback.
"Turning on keyboard haptics might affect the battery life of your iPhone."
Source: [Change iPhone keyboard sounds or haptics](https://support.apple.com/en-us/HT213404).

### 1.5 What Apple does not publish

Apple publishes no key width, key height, gap, row pitch, corner radius, keyboard height or keyboard color for current iPhones.
The press preview (the letter that shows above the finger) is not described in the pages above.
An older community catalog gives the full portrait keyboard height as 216 pt on iPhone 4, 5 and 6, and 226 pt on iPhone 6 Plus ([zoul/ios-keyboards](https://github.com/zoul/ios-keyboards), archived 2024).
That source is not Apple and is about ten years old.

## 2. Measured iOS geometry

### 2.1 Method

The image is `virtual-keyboard-default~dark@2x.png` from the Virtual keyboards page.
Its address is in the page data at `https://developer.apple.com/tutorials/data/design/human-interface-guidelines/virtual-keyboards.json`.
The image is 536 x 580 px.
The keyboard panel fills the full width of the image, so 536 px is the keyboard width W.
I decoded the PNG and found the key edges from the key fill (#404040) against the panel (#171717), row by row and column by column.
Apple does not state the device or the scale of the image.
So each value below is a ratio of W, and the dp column projects it to a 412 dp wide phone (x 412/536).

### 2.2 Results

| Part | Image px | Share of W | At 412 dp | Label |
| --- | --- | --- | --- | --- |
| Letter key width | 45 to 46 | 8.5 % | 35 | M |
| Horizontal pitch | 53.3 | 9.95 % | 41 | M |
| Horizontal gap | 8 | 1.5 % | 6 | M |
| Side margin | 5 | 0.9 % | 4 | M |
| Key height | 58 to 61 | 11.2 % | 46 | M |
| Row pitch | 74 to 75 | 13.9 % | 57 | M |
| Vertical gap | 14 to 17 | 2.7 % | 11 | M |
| Indent of the second row | 31 | 5.8 % | 24 | M |
| Shift and Delete width | about 62 | 11.6 % | 48 | M |
| Gap from Shift to Z | about 19 | 3.5 % | 15 | M |
| Numbers key, bottom row | 126 | 23.5 % | 97 | M |
| Space bar | 258 | 48.1 % | 198 | M |
| Return key | 126 | 23.5 % | 97 | M |
| Wide punctuation key, number layer | 65 to 66 | 12.2 % | 50 | M |
| Key corner radius | 10 to 12 | 2 % | 8 to 9 | M |
| Panel top corner radius | 35 to 40 | 7 % | 27 to 31 | M |
| Four key rows, top of row 1 to bottom of row 4 | 282 | 52.6 % | 217 | M |
| Suggestion strip, panel top to row 1 | 71 | 13.2 % | 55 | M |

Colors in the dark image (**M**): the window is #000000, the panel is #171717, every key is #404040, the labels are #FFFFFF, and the suggestion text is #ABABAB.
In the dark image, all keys have the same fill, and Shift, Delete, Numbers and Return are not darker.
Colors in the light image (**M**): the panel is #E3E5E9 and every key is #FFFFFF.
The contrast of a white label on #404040 is 10.37:1, and of a #404040 key on the #171717 panel is 1.73:1 (**M**, calculated).

The number layer keeps ten keys in rows 1 and 2.
Row 3 has the Symbols key, five wide punctuation keys and Delete (**M**, from `virtual-keyboard-numbers-and-punctuation~dark@2x.png`).

## 3. The AlamOS design

### 3.1 Layers

- Letters: QWERTY, with Shift, Delete, the Numbers key, Space and the Send key.
- Numbers: 1 to 0, `- / : ; ( ) $ & @ "`, the Symbols key, `. , ? ! '`, Delete.
- Symbols: `[ ] { } # % ^ * + =`, `_ \ | ~ < > € £ ¥ •`, the Numbers key, `. , ? ! '`, Delete.
- No emoji key and no emoji layer.

No suggestion strip.
Alamos sends the text to a language model, which reads a typing error correctly in most cases (**E**).
A strip adds 40 to 55 dp of height and a row of labels.

### 3.2 Geometry on the 4 dp grid

The width is 412 dp.
Ten keys and nine gaps must fill 412 - 2 x 8 = 396 dp.
With 4 dp steps, the only key width near the iOS ratio is 36 dp with a 4 dp gap (**E**).

| Part | AlamOS (dp) | iOS at 412 dp (M) |
| --- | --- | --- |
| Side margin | 8 | 4 |
| Letter key | 36 x 48 | 35 x 46 |
| Gap across / down | 4 / 8 | 6 / 11 |
| Pitch across / down | 40 / 56 | 41 / 57 |
| Indent of the second row | 28 | 24 |
| Shift and Delete | 48 | 48 |
| Gap from Shift to the letters | 12 | 15 |
| Wide punctuation key | 52 | 50 |
| Numbers key, Space, Send | 88, 212, 88 | 97, 198, 97 |
| Key corner radius | 8 (`Radius.R8`) | 8 to 9 |
| Panel top corner radius | 28 (`Radius.R28`) | 27 to 31 |
| Padding above row 1 and below row 4 | 8 and 8 | not measured |
| Four key rows | 216 | 217 |
| Panel | 232 | not measured |
| Bottom strip | `input_method_navigation_bar_height` | follows `navigation_bar_frame_height` |
| Full keyboard | 304 (232 + 72) | AlamOS overlay |
| Preview headroom above the panel | 48; touches go through it to the app | not measured |

The touch area of a key is larger than the drawn key.
It goes to the middle of each gap and to the edge of the panel, so that no tap falls between two keys (**E**).
A letter key then has a touch area of 40 x 56 dp.
This is less than the 48 dp target rule across the row.
The iOS pitch is 41 dp across (**M**), so no ten-key row on a phone can meet 48 dp.
The design system holds this as its one written exception to the 48 dp rule.

### 3.3 Type

The keyboard uses Manrope, the AlamOS font.
The AlamOS text roles are too heavy for 30 keys: `TITLE` is weight 800 and `LABEL` is weight 700.
The roles `KEY`, `KEY_PREVIEW` and `KEY_LAYER` of `alamos_ui` (**E**):

| Use | Size / line | Weight | Base |
| --- | --- | --- | --- |
| Letter and symbol key | 22 / 28 sp | 500 | `TITLE` size |
| Press preview | 34 / 40 sp | 500 | `NUMERAL` size |
| Numbers, Symbols, abc keys | 15 / 20 sp | 600 | `LABEL` size |

Letters show in lower case when Shift is off, and in upper case when Shift is on.
Shift turns on by itself at the start of the text and after a sentence.

### 3.4 Press feedback and motion

| Event | Feedback | Time |
| --- | --- | --- |
| Key down | The key takes the pressed color and the preview shows above it | at once, in the same frame (**E**) |
| Key up | The key goes to the Typist; the preview and the pressed color go | at once |
| Second finger down | The first key goes to the Typist at once | at once |
| Shift, layer change | The labels and the Shift glyph change | at once, no motion |
| Keyboard opens or closes | The system moves the keyboard; the Alamos screen follows the inset animation | system time |

The preview is a rounded head of 52 x 52 dp (radius 12) on a neck that joins the key.
Its top is 56 dp above the key top.
It shows only for letter and symbol keys, not for Shift, Delete, Space, Send or the layer keys.

### 3.5 Haptics and sound

| Event | Android call | Label |
| --- | --- | --- |
| Key down | `HapticFeedbackConstants.KEYBOARD_PRESS`, "The user has pressed a virtual or software keyboard key." (API 27) | A |

Sources: [HapticFeedbackConstants](https://developer.android.com/reference/android/view/HapticFeedbackConstants) and [AudioManager](https://developer.android.com/reference/android/media/AudioManager).
There is one haptic tick for each key, on key down, and none on key up (**E**, from "Avoid overusing haptics").
The system haptic setting controls it.

### 3.6 The input method service

`AlamosInputMethod` connects the Typist to the field:

| Key | Call |
| --- | --- |
| Letter, symbol, Space | `InputConnection.commitText` |
| Delete | key event `KEYCODE_DEL` |
| Send key, field with an action | `InputConnection.performEditorAction` with the action of the field |
| Send key, field with `IME_FLAG_NO_ENTER_ACTION` or no action | key event `KEYCODE_ENTER`, so a one-line field ignores it and a multi-line field gets a new line |

- Caps at the start of a sentence come from `getCursorCapsMode`, in text fields only.
  Each edit asks once.
- `onUpdateSelection` also brings the echo of each edit of the keyboard.
  The Typist keeps the change that each echo shows, from the old to the new selection, and drops a matching echo without a call.
  Only a selection change that matches no edit of the keyboard runs the caps rule again, so a Shift tap before the echo stays.
- `onStartInputView` with `restarting` keeps the layer and a locked Shift, because the field is the same.
- `onFinishInputView` stops the Typist, so a selection change while the keyboard is hidden does nothing.
- A number, phone or date field opens on the numbers layer.
- The input method has no fullscreen mode.
- The content and visible insets start at the panel top.
  The touchable region leaves the preview headroom to the app below.

The AlamOS keyboard is the default keyboard after a data wipe through four parts:

1. `res/xml/method.xml` sets `android:isDefault` from the bool resource `keyboard_is_default` and gives one `en_US` keyboard subtype.
   The system picks the most applicable default from the system input methods with this flag and a subtype for the system language.
2. The app is a system app on `system_ext` (`system_ext_specific: true`).
   The system enables and picks a default only from system input methods.
3. The module has `overrides: ["LatinIME"]`, so the image does not install the stock keyboard.
4. The application and the service are direct boot aware, so the keyboard is available for a password before the first unlock.

`AlamosKeyboard` is in `PRODUCT_PACKAGES` of `os/vendor/alamos/products/alamos.mk`, which every AlamOS product includes.
The product adds no overlay, permission or flag for the keyboard.
The service is protected by `android.permission.BIND_INPUT_METHOD`.

## 4. Not established

- The scale of the Apple image, so the dp values of section 2 are projections, not device measurements.
- The geometry of the iOS press preview and of the iOS emoji layer.
- The typing error rate without a suggestion strip.
- The touch latency and the frame time on a phone.
