# System bar

`alamos_system_bar` is the bar at the bottom of each screen.
It shows the last used apps and the two ways to speak to Alamos.
While Alamos listens, it shows the recording in place of them.
It is built from the [AlamOS design system](../ui/README.md) and uses the public API only.

```kotlin
val bar = SystemBar(context, glass)          // glass: the blur of what is behind the bar
bar.showApps(listOf(BarApp(id, label, icon)))
bar.onApp = { id -> /* open the app */ }
bar.onTalk = { /* start a recording */ }
bar.onType = { /* open the Alamos screen with the keyboard */ }
bar.onTask = { /* open the Alamos screen with the task */ }
bar.onStop = { /* end the recording and send it */ }
bar.onDiscard = { /* end the recording and send nothing */ }
bar.onPause = { /* pause the recording, or resume it when it is paused */ }
bar.level = { 0.4f }                         // the loudness of the voice; the bar reads it on each frame while it records
bar.show(BarState(mode, light, task, typing, alamosInFront, paused))
```

`SystemBar.show` draws one snapshot.
The bar holds no assistant logic: the owner of the turn makes each `BarState`.

## State

| Field | Meaning |
| --- | --- |
| `mode` | `IDLE`, `CAPTURE`, `PROCESSING` or `NOTHING_HEARD`. |
| `light` | True when the app under the bar is light. The fill of each item is then more opaque. |
| `task` | The task whose screen is not in front: its status, its step and a short label. `null` shows the keyboard pill in its place. |
| `typing` | True while the user types to Alamos. The keyboard pill is then on. |
| `alamosInFront` | True while the Alamos screen is in front. The bar then keeps the idle group in each mode and does no work on a frame, because the Alamos screen shows the recording and the thinking. In `CAPTURE` the voice pill is on. |
| `paused` | True while the user paused the recording. The pause button then shows the voice icon and resumes, and the time and the line of the voice stop. |

## Layout

The idle handle marks the navigation gesture area. On Home, tap the separate up chevron to show the controls. Tap the down chevron to close them. Opening an app, the app drawer, or AlamOS closes the controls. Hold the power button on an unlocked phone or open the AlamOS app to start a chat.

The expanded bar is 56dp high and shows one group at a time.
The bottom padding of the bar adds to its height, and its background fills the padding.
A host sets the padding to the bottom inset of the system, so that the background reaches the bottom edge of the screen.
The bar has no background.
The capture card is glass with a white fill, a black tint of 10% and ink (`Palette.INK`) for its icon and text.
The white fill is 70% over a dark window and 90% over a light window.
The ink has a contrast of 4.5:1 on the item over each backdrop, in each step of a theme change; `BarMotionTest` checks it.
The tint keeps the edge of an item visible on a white window.
A pressed item shows a dark glow at the touch, and a focused item shows a ring of ink.
A change of theme is a fade with the `Motion.medium` spring.

| Group | Mode | Content |
| --- | --- | --- |
| Idle | `IDLE` | The last used apps at the left. At the right, the task pill or no pill, the voice pill, and the keyboard pill when there is no task pill. |
| Capture | `CAPTURE` | One pill at the centre: trash, pause, the time, the line of the voice and the send button. |
| Capture | `PROCESSING` | The text "Processing" at the centre, as `ThinkingText`. The line closes to it. |
| Note | `NOTHING_HEARD` | One mark at the centre: a microphone with a line through it. |

Recent apps use their installed icons. The talk and keyboard buttons have 64 by 37 dp faces, 22 dp icons and a minimum 48 dp touch target. Swipe up on the small chevron or tap it to open the controls. The center navigation handle remains available for system gestures.
The face of the capture card is 40dp high and three quarters of the width between the 12dp edges, with the item fill.
From the left: the 32dp trash circle 4dp inside the card, the pause circle 4dp after it, the time 8dp after that, the line of the voice, and the 56 by 32dp send pill 4dp inside the right edge.
Each button keeps a 48dp target, so the card is 48dp high and reaches 4dp out from its face on each side.
The task pill shows a ring and `6 / 9` while the task runs, and a check when it is finished.
The ring of a task that runs is ink on a track of black 12%.
When the row is full, the label of the task pill gets shorter.
The send button is the primary action of the capture group, so it has the strong fill.
The keyboard pill has the strong fill while the user types, and the voice pill has it while Alamos listens over the Alamos screen.

## Motion

- Each motion of the bar is a spring of `alamos_ui` with no bounce.
- The items of a group come in one after the other, from the left: each one 40 ms after the one before (`Motion.STAGGER`), after 100 ms.
  Each item fades in with `Motion.small`, and moves up 8dp and grows from half size with `Motion.medium`.
- The items of a group leave together: they fade out with `Motion.fade`, and move down 8dp and shrink to half size with `Motion.small`.
- When the bar starts to record, the idle items close to the centre with `Motion.small`.
  From 150 ms a pill shows, from 250 ms it grows to the full card with `Motion.medium`, and from 380 ms the parts of the card fade in, 40 ms apart.
- When the recording ends without a request, the parts fade out, the card shrinks to a pill with `Motion.small`, and the pill fades out from 180 ms.
- When Alamos starts to read the request, the trash, the pause, the time, the line and the send button close to the centre of the bar with `Motion.small`.
  From 200 ms the card fades out and the text fades in with `Motion.fade`, and the text grows from 0.3 with `Motion.medium`.
  A band of light moves across the text once each 1.8 s.
- `BarMotion.kt` holds these cues, and its tests check them.
- The line of the voice follows `level`. Its ends do not move.
- Only one thing moves without a touch: the line while the bar records, then the light on the text while Alamos reads the request.
- The bar draws on each frame only while it records, is attached and shows.
  While Alamos reads the request, the text draws again on each frame to move its light, only while it is attached, shows and motion is on.
- The mark of `NOTHING_HEARD` moves from side to side one time when it comes in.
  After 200 ms it moves 6dp to the start and then 5dp past the centre to the end, each with a 150 ms spring, and then it goes back to the centre with `Motion.fade`.
  Each spring starts when the one before it appears to stop, and none passes its target.
  In each other state the bar does no work after it drew once.
- No part of the bar uses a timer. The owner of the turn ends each state with a new `BarState`.

`BarState.kt` and `RecordClock.kt` use no Android class; their tests run with `tools/alamos/ui-check-mac.sh`.
The [catalog](../alamosscreen/README.md#catalog) shows each state of the bar.

## Reasons

- The circle of a round item is 4dp inside its 48dp target, so the margin of a row is 8dp and the first circle starts at the 12dp edge.
- Fade the surface of an item, not the item: the blur follows the alpha of the surface only.
- The recording does not stop while the bar is hidden.
  `RecordClock` counts the time from the start of the recording less the paused spans, so the time after the bar shows again includes the hidden time.
  The first frame after the bar shows again does not count the hidden time as one step of the line.
- `level` is a function, so the owner of the turn does no work on a frame: the bar reads the level when it draws.
- The line shows a small swing at a level of 0, so the user sees that the microphone is open.
- When the user turned animations off, the line shows the level and does not travel, and each group changes at once.

## Platform

Launcher3 supplies the idle gesture handle.
The bar is the navigation bar: the taskbar of Launcher3 hosts it in its own window, 56dp high, in gesture navigation.
Each change is a patch in `tools/alamos/builder/mi9/patches/`, a library in `os/vendor/alamos/libs`, or a value in the AlamOS overlay `os/vendor/alamos/overlay`.

| Part | Change |
| --- | --- |
| Launcher3, `launcher-no-home-handle.patch` | The taskbar keeps the handle at alpha 0 in gesture navigation, and it does not sample the colour behind the handle. |
| Launcher3, `launcher-alamo-phone.patch` | The taskbar adds `SystemBarHost` to its window in phone gesture navigation, gives it the theme, the keyboard state and the lock state, takes touches on the bar, and reports the bar area to apps as tappable. |
| SystemUI, `systemui-bar-theme-in-gesture-mode.patch` | SystemUI sends the light or dark state of the app under the navigation bar to the taskbar in gesture navigation too. |
| AlamOS overlay of `NavigationBarModeGesturalOverlay` | The navigation bar and its frame are 56dp high. The area of the home gesture keeps the AOSP height of 32dp, so a tap on the bar is not a gesture. The product excludes this overlay from `PRODUCT_ENFORCE_RRO_TARGETS`, so aapt2 builds it into the gesture overlay package; a runtime overlay cannot target an overlay package. |
| AlamOS overlay of the framework, `taskbar_stashed_size` | Launcher3 sizes the taskbar window of a phone from this value, so the window is 56dp high and apps get an inset of 56dp at the bottom. |
| `alamos_bar_host` (`libs/barhost`) | `SystemBarHost`: the bar, up to three recent apps, and the link to AlamosAgent. |
| `alamos_bar_link` (`libs/barlink`) | The [bar link](../barlink/README.md): the turn state and the voice level from AlamosAgent. |

The theme follows the app under the bar: the bar is light when SystemUI gives a dark intensity above 0.5.
The bar hides while the lock screen or the notification shade is in front.
The row shows up to three recent tasks, one per app. The launcher excludes the foreground app and itself. On narrow screens, it reduces the icon count to keep the controls reachable.

The home gesture starts in the bottom 32dp: a swipe up goes home, and a swipe up and hold shows the recent apps.
The launcher sees the gesture before the bar, so a swipe up from the bottom 32dp of a bar item also goes home.
The back gesture starts at the left or right edge, as before.
The window of the keyboard keeps 56dp at its bottom for the bar.
