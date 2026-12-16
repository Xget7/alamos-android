# AlamOS design system

`alamos_ui` is the native design system of AlamOS.
It holds the tokens, the type, the glass surface and the first components.
The assistant and the system bar build their screens from it.
The first parts are the [system bar](../systembar/README.md) and the [Alamos screen](../alamosscreen/README.md).

## Modules

| Module | Directory | Use |
| --- | --- | --- |
| `alamos_ui` | `src/` | Tokens, type, glass inside a window, components. Public API only. |
| `alamos_ui_platform` | `platform/` | The system blur of the windows behind a surface. Hidden API. |

The package `app.alamos.ui.tokens` uses no Android class.
The rule tests in `tests/` run on it on a host JVM.

## Check

```sh
KOTLIN_HOME=<kotlin compiler directory> tools/alamos/ui-check-mac.sh
```

The script runs the rule tests, then compiles both modules.
A token that breaks a rule fails the script.
The window blur uses hidden API, so the script needs the framework header jar of the image at `.build/alamos-mac/framework/framework.jar`.
The jar comes from `out/soong/.intermediates/frameworks/base/framework/android_common/turbine-combined/` on the builder.
The tokens, `VoiceLevels.kt`, `VoiceClock.kt`, `TaskState.kt` and `BarState.kt` use no Android class, so their tests run on a host JVM.

## Rules

1. A value comes from a token. A view holds no literal distance, size, colour or duration.
2. A component takes a `Tone`: a fill and the colour of the text on it. It never takes one half.
3. One place shows the state of a task. A label that the user does not need is not shown.
4. One indicator moves at a time: the `StepRow`, or the bar while it records or processes.
5. A wait shorter than 200 ms shows no indicator.
6. On a light surface the accent is `Role.TINT`, black.
   On the dark window, blue is for the user and for the glow: the words of the user in the thread (`Tones.user`), the voice of the user in the bar, and the keyboard pill while the user types.
   No control and no status uses it.
   The one primary action of a screen is white (`Tones.inverse`); the other actions use `Tones.quiet`.
   A status is not loud: a neutral chip with a small dot.
   A status, a step mark and a task control are white or grey: they use no colour, also no soft colour.
   No colour is yellow or orange.
7. A text uses a role. The title, the body and the caption carry the hierarchy of a screen.
8. No text is in capitals only.
9. Colour is not the only sign of a state: a state also has a text or a shape.
10. Glass is for the control layer only: the bar, the composer, a card that floats.
    The content layer is not glass.
11. A transition changes a transform or alpha. It does not change the layout on each frame.
12. With animations off, a component shows the end state at once.

## Tokens

### Space, size and shape

| Token | Values (dp) | Rule |
| --- | --- | --- |
| `Space.scale` | 4, 8, 12, 16, 24, 32, 48, 64 | All on the 4dp grid. |
| `Space.SCREEN_MARGIN` | 16 | Layout distances are on the 8dp grid. |
| `Space.INSIDE_GROUP`, `Space.BETWEEN_GROUPS` | 8, 24 | Items that are near are one group. On the Alamos screen the groups are the header with its chip, the thread, and the task. |
| `Size.TOUCH_TARGET`, `Size.CONTROL` | 48 | A control is a 48dp target at least. |
| `Size.BUTTON` | 40 | The drawn height of a button. The button stays a 48dp target. |
| `KeyGrid.KEY_WIDTH` + `KeyGrid.GAP_ACROSS`, `KeyGrid.PITCH_DOWN` in `alamos_keyboard` | 36 + 4, 56 | The one exception to the 48dp target: the keys of the AlamOS keyboard are 40dp apart across the row, because ten keys must fit in a 412dp row. The touch area of a key goes to the middle of each gap, so no tap falls between two keys. |
| `Size.BAR`, `Size.BAR_ROW`, `Size.BAR_ITEM`, `Size.BAR_PILL` | 56, 44, 40, 56 | The height of the system bar, the height of its row and of a pill, the size of an app item, and the width of a pill. The target of an item is 48dp. |
| `Size.ICON_PILL` | 24 | The icon of the voice pill and of the keyboard pill. |
| `Radius.scale` | 8, 12, 16, 24, 28 | A nested radius is `Radius.inner(outer, padding)`. |
| `Radius.FULL` | capsule | Bar items, chips, a button that is not in a card. |

### Type

The font is Manrope, a variable font under the SIL Open Font License, in `assets/fonts/`.
The `BRAIN` glyph of `AlamosIcon` holds the outline of the Lucide brain icon, under the ISC license in `Lucide-LICENSE`.
`AlamosText(context, role, color)` is a text with a role.
Its box is its number of lines times the line height of the role; a plain `TextView` gives the first and the last line the height of the font.
`TextView.setRole(role, color)` is for a text that the platform draws, such as an edit field or a clock; give that view a height.
Sizes are in sp, so the text follows the font size setting of the user.

| Role | Size / line (sp) | Weight | Use |
| --- | --- | --- | --- |
| `DISPLAY` | 76 / 80 | 600 | The clock. |
| `HERO` | 52 / 56 | 800 | The number of a result: a price. |
| `NUMERAL` | 34 / 40 | 800 | A timer. |
| `TITLE` | 22 / 28 | 800 | The name of the task. |
| `GREETING` | 22 / 28 | 500 | The greeting and the question of the empty chat. |
| `BODY` | 17 / 24 | 600 | Messages, the composer. |
| `LABEL` | 15 / 20 | 700 | The bar, a small button. |
| `CAPTION` | 13 / 16 | 700 | Chips, tags. |
| `KEY` | 22 / 28 | 500 | A letter or symbol key of the keyboard. |
| `KEY_PREVIEW` | 34 / 40 | 500 | The letter in the press preview of the keyboard. |
| `KEY_LAYER` | 15 / 20 | 600 | The layer keys of the keyboard (`123`, `#+=`, `abc`) and the word of the action key. |

Each line height is on the 4dp grid.
No role is smaller than 11sp or lighter than regular.

### Colour

A light surface takes its colours from `Role`.
A role names the job of a colour, so a component does not name a hue.
The accent is black.

| Role | Value | Job |
| --- | --- | --- |
| `Role.BACKGROUND` | `#FFFFFF` | The surface of a screen. |
| `Role.GROUPED` | `#F2F2F7` | A group of rows or a card on the background. |
| `Role.FILL` | `#E9E9EE` | A quiet control, the composer and the selected tab. |
| `Role.SEPARATOR` | `#D9D9DE` | A hairline. |
| `Role.LABEL` | `#191A18` | Text and icons. |
| `Role.SECONDARY_LABEL`, `Role.TERTIARY_LABEL` | `#656662`, `#4A4B47` | Secondary text, and the read receipt. |
| `Role.TINT` with `Role.ON_TINT` | `#000000` with white | The accent: the words of the user in the thread and the task notification. |
| `Role.TINT_RAISED`, `Role.TINT_SOFT`, `Role.TINT_QUIET` | `#2C2C2E`, `#636366`, `#8E8E93` | The steps of the accent in the light of the `StepRow`. |

`AssistantColors` gives each assistant surface its role.

| Token | Value | Use |
| --- | --- | --- |
| `Palette.BLUE` | `#1F5FFF` | The words and the voice of the user, the glow. |
| `Palette.SKY` | `#7DB4FF` | Links and the route on the window. |
| `Palette.soft(colour)` | 16% of the colour | The highlight of selected text. |
| `Palette.secondary(colour)` | 64% of the colour | Secondary text on a fill, such as the step counter. |
| `Palette.NAVY` | `#05070F` | The window. |
| `Palette.MIST`, `Palette.MUTE` | `#C9D2E6`, `#9AA3B8` | Soft and secondary text. |
| `Palette.INK` | `#191A18` | Text, icons and the strong fill on a white surface. |
| `Palette.FOG`, `Palette.STONE`, `Palette.PEBBLE` | `#F0F0F0`, `#E2E2E2`, `#CECECE` | Neutral fills on white, from light to dark. They have no hue. |
| `Palette.RULE` | black 12% | A hairline, or a track, on a light surface. |
| `Tones.ink` | `Palette.INK` with white ink | The strong fill: a selected control or the primary action. |
| `KeyTones.PANEL` | `Palette.WHITE` | The panel of the keyboard. |
| `KeyTones.EDGE` | `Palette.RULE` | The hairline at the top of the panel. |
| `KeyTones.letter` | `Palette.FOG` with ink | A letter or symbol key, and the space key. |
| `KeyTones.function` | `Palette.STONE` with ink | Shift while it is off, Delete and the layer keys. |
| `KeyTones.selected` | `Tones.ink` | Shift while it is on or locked. |
| `KeyTones.enter` | `Tones.ink` | The action key. |
| `KeyTones.pressed` | `Palette.PEBBLE` with ink | A pressed key and the press preview. |
| `HomeInks.onLight` | `Palette.INK`, date `#535350` | The clock, the date and the app labels on a light wallpaper. |
| `HomeInks.onDark` | `Palette.WHITE` | The clock, the date and the app labels on a dark wallpaper. |
| `HomeInks.matching(text)` | `onLight` or `onDark` | The ink for the text colour that the launcher theme gives to the home screen. |

Each `Tone` in `Tones.all` and `KeyTones.all` has a text contrast of 4.5:1 at least.
No colour is yellow or orange.

### Glow

The glow at the bottom of the Alamos screen is one gradient that does not move.
Only its strength changes with the state of the task: `Glow.RUNNING`, `IDLE`, `SETTLED`, `STOPPED`.
`Glow.RUNNING` is 0.8 because secondary text fails over a stronger glow.

### Motion

Each transition is a spring with no bounce, as a SwiftUI spring with a bounce of 0.
A `Spring` has one value, its duration: the time that the motion appears to take.
The spring starts with no speed, stops slowly and never passes its target.
It rests after about 1.5 times its duration, when less than 0.1% of the distance is left.

| Token | Duration (ms) | Use |
| --- | --- | --- |
| `Motion.press` | 250 | A control gets smaller or larger under a finger. |
| `Motion.release` | 450 | The control goes back when the finger lifts. |
| `Motion.fade` | 250 | A text or an icon changes in place. |
| `Motion.small` | 350 | A small part turns, or a group of items goes. |
| `Motion.medium` | 450 | A component comes, goes or moves. |
| `Motion.large` | 500 | A large surface opens or closes, or an item comes in to the bar. |
| `Motion.STAGGER` | 40 | The delay between two items of a group that come in one after the other. |
| `Motion.STEP_LIGHT_MS` | 2400 | One cycle of the light inside the running step mark. |
| `Motion.shimmer` | 1800 | One pass of the band of light across the text of `ThinkingText`, from start to end. It is a `Sweep`, not a spring: the band moves at a constant speed and starts again at the start. |

| Token | Value | Use |
| --- | --- | --- |
| `Motion.STAGGER_ITEMS` | 4 | The last item of a group that gets its own delay; the items after it start with it. |
| `Motion.ENTER_DROP` | 8 dp | The distance from which an item comes down into its place. |
| `Motion.RECEIPT_DROP` | 4 dp | The distance from which the time comes down under its message: the gap to the message, so it never shows above the message. |
| `Motion.SESSION_RISE` | 24 dp | The distance from which the voice session window comes up into its place. |
| `Motion.SESSION_LEAVE` | 16 dp | The distance that the voice session window goes down when it closes. |
| `Motion.SESSION_START_ALPHA` | 0.55 | The alpha at which the voice session window starts, so the first frame already shows it. |

- `SpringValue` moves one value, such as a scale, an alpha or a rotation.
  A new target during a motion starts from the current value and speed, so an interrupted motion does not jump or stop.
  The presses, the glow under a finger, the theme of the bar, the progress ring and the chevron use it.
- `Cue` starts a spring at a time in a timeline.
  The timelines of the bar and of the hearing row are lists of cues.
- `Timeline` is the clock of a list of cues.
  `run(fromMs, toMs)` gives the time in milliseconds to its view on each frame, and the cues of the view turn that time into springs.
  The bar, the composer and the light reveal use it.
- `spring(Motion.x)` sets the duration and the curve of an `Animator` or a `ViewPropertyAnimator`, for a motion that plays once.
  On a `ViewPropertyAnimator` it also sets the start delay, which is 0 when it is not given, so a delay never stays for the next motion of the view.
  An interruption of such a motion, or of a timeline, starts again with no speed.
- `enter(order)` brings a view in from `Motion.ENTER_DROP` above its place, with `Motion.medium`.
  Items that come in together use their order, so they come in from top to bottom, `Motion.STAGGER` apart.
  Only a new view enters: a changed or scrolled view does not enter again.
- `AlamosColumn.leave(child)` moves a removed view to the overlay of the column and fades it out with `Motion.fade`.
  `AlamosColumn` moves the views below it up to their new place with `Motion.medium`.
  The views below a new view move down in the same way.
  The views below a view that grows move with its end at once, because a slide would draw them over its text.
  `ColumnMotion.kt` holds this rule, and its tests check it.
  When the column is in a `ScrollView` at its end and gets shorter, the `ScrollView` scrolls back.
  The column then moves the views above and the leaving views down from their old place on the screen, so no view jumps.
- `FrameLoop` calls its view on each frame while the view is attached and visible and the view wants frames.
  With `needsMotion`, it also stops when animations are off.
  The recording of the bar and of the hearing row, the shimmer of `ThinkingText` and the turn of the `StepRow` indicator use it.
- `DesignRulesTest` reads the Kotlin sources of `libs` and `apps`.
  It fails on keyframes, on an animator that is not a spring, on a fixed duration, on a tween curve and on a view animation with no `spring`.
  Only `AlamosMotion.kt` and `FrameLoop.kt` use the animators and the frame callbacks of Android, and only `FrameLoop` asks for frames.
- `Motion.FADED` is the alpha at which a text that fades out is gone enough to show the next text.

## Glass

A `GlassSurface` draws four layers: the blur, a scrim, a tint and a rim.
A `GlassSource` supplies the blur and the rim.

| Where | Source | Style |
| --- | --- | --- |
| Inside the Alamos screen | `GlassBackdrop` | `Glass.onWindow` |
| Over a dark app or the wallpaper | `WindowBlur` | `Glass.overDark` |
| An item of the system bar over a dark window | `WindowBlur` | `BarThemes.dark` in `alamos_system_bar` |
| Over a light app | `WindowBlur` | `Glass.overLight` |
| A control of a glass group that is on | none | `Glass.solid(tone)` |

```kotlin
val backdrop = GlassBackdrop(context)       // the thread and the glow go in here
val composer = GlassSurface(context).apply { source = backdrop }
root.addView(backdrop)
root.addView(composer)                      // above the backdrop, not inside it
```

- `GlassBackdrop` blurs the content of the same window on the GPU, with more saturation.
  A surface is outside the backdrop and above it.
  Fade or move a surface; do not scale or rotate it.
  `GlassBackdrop.base` is the colour under the content; it makes the blurred picture opaque.
  The glow is a child of the backdrop, not its background.
- `WindowBlur` asks SurfaceFlinger to blur the windows behind the surface.
  Use it in a translucent window only.
  It has no saturation step.
  The blur follows the alpha of the surface, not the alpha of a parent.
- A glass control that the user holds down goes to `Feedback.PRESSED_ALPHA`; it does not scale.
- When the system turns window blur off, the surface draws `GlassStyle.solid`.
- Over content that the assistant does not draw, `GlassStyle.scrim` alone holds the text contrast.
  The rule tests check it against a white app for the dark style and a black app for the light style.
- A glass surface has no shadow, because a shadow shows through a translucent surface.
- A blur does not bound the brightness behind a surface, so the scrim of a style alone must hold the text contrast.
- The rim is light that comes through the edge of the glass, not a line.
  `GlassBackdrop` draws it from the blurred picture just outside the edge, with more saturation and brightness, in a band of `GlassRim.widthDp` that fades inward.
  Thus the rim is blue over blue content, red over a red icon, and dark over black.
  It needs Android 13 for the runtime shader; on an older release the surface has no rim.
- `GlassStyle.rim` is null for a style with no rim, such as `Glass.solid(tone)`.
  A surface with no source, or with `WindowBlur`, draws no rim.
- A surface with no source draws `GlassStyle.solid`. Use this for a surface inside the content, such as the text input of the Alamos screen.
- A change in the backdrop draws a surface again only when it is inside the picture of that surface.
- Over another window, glass bends no light: an app cannot run a shader on the picture of another window.

## Components

| Component | Use |
| --- | --- |
| `GlassSurface` | A container for controls. |
| `AlamosText` | A text with a role, with its box on the grid. |
| `AlamosButton` | An action, drawn 40dp high in a 48dp target. `Tones.inverse` for the one primary action, `Tones.quiet` for the others. In a card, its radius is the radius of the card minus the padding of the card. A focused button shows a ring. |
| `AlamosIconButton` | A round control with one icon, in a 48dp target. |
| `AlamosIconView` | One icon of `AlamosIcon` in one colour, 20dp or 16dp. The icons are lines of 2 units on a grid of 24 units, so a line of a 20dp icon is 1.67dp. |
| `AlamosIconPainter` | One icon of `AlamosIcon` that a view draws on its own canvas, such as the send glyph on the action key of the keyboard. `place(icon, centerX, centerY, sizePx)` puts it at a point; `draw(canvas, color)` draws it in one colour. |
| `AppMarkDrawable` | The mark of an app from `AppMarks`: its name, and a glyph on a fill in the colour of the app. The glyph is white; Notes and Contacts have a white fill with a black glyph, because no app colour is yellow or orange. `AppMarkShape.CIRCLE` is a slot of the system bar, with a 20dp glyph in a 36dp circle. `AppMarkShape.TILE` is an icon of the home screen, with a 26dp glyph in a 56dp square of radius 16dp. `AppMark.adaptiveIcon(context)` is the same tile as an adaptive icon, for the launcher. `AppMarks.packages` lists the packages that have a mark. |
| `AlamosChip` | A status label with a dot, or a tag with no dot. It is not a control. A status uses `Tones.quiet` with a dot: white while the task runs and when it is finished or incomplete, grey when it stopped or is ready to start. |
| `AlamosMessage` | One message of the thread. It takes 86% of the thread width at most. A message of the user has a fill with round corners and a small tail at the bottom corner on the side of the user (`Bubble.TAIL`). `View.setMessagePadding()` gives another view of the thread the padding of a message (`Bubble.PAD_ACROSS`, `Bubble.PAD_DOWN`), so its text starts where the text of a message starts. |
| `AlamosColumn` | A column whose children slide to a new place. |
| `AlamosGlow` | The light at the bottom of the Alamos screen. |
| `StepRow` | The step of the task in the thread: a mark, the text and the count, at the start of the line, with no fill and no border. The mark of a running task is the one moving indicator; a ring marks a task that is ready to start. |
| `VoiceBars` | The voice bars of a recording: 15 rounded bars that follow the level of the voice. The system bar and the Alamos screen use them. |
| `ShineLabel` | An icon and a text on a light surface with a band of darker ink that moves across both, for a row that is in progress. `shine(false)` stops the band. With motion off the row is still. The band, its seven stops and its timing follow the shimmer of T3 Code, which has the MIT license. |
| `ThinkingText` | The text that shows that Alamos thinks: secondary white text with a band of white light that moves across it, from start to end, once each 1.8 s (`Motion.shimmer`). The light moves only while the text is shown and motion is on; else the text is still. |
| `cardBackground()` | The background of a card in the content: a quiet fill with a hairline, no glass. |

`VoiceBars` and its logic are in the package `app.alamos.ui.voice`.

`StepRow.show(state, text, stateLabel, count, wraps)` changes the text with a fade.
The mark changes with the text, so a mark does not show next to the text of another state.
The text is white while the task runs, and secondary after.
The count is secondary text at the end of the row, in tabular figures; the text shrinks before the count.
With `wraps` false the text stays on one line and ends with an ellipsis; with `wraps` true it shows in full on more lines, and the mark stays on the first line.
TalkBack reads each new text and the state label.
The indicator turns only while the row is visible and the state is `RUNNING`.
A row with an alpha of 0 is not visible; a parent with an alpha of 0 does not stop the indicator, so hide the row itself.
`StepRow.showOpened(opened)` makes the row a control with a chevron that opens and closes a list; `null` makes it a label again.
