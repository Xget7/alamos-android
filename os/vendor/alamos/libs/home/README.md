# Home screen

`alamos_home` is the AlamOS look of the Launcher3 home screen.
Launcher3 uses it through `launcher-alamo-phone.patch` in `tools/alamos/builder/mi9/patches/packages__apps__Launcher3/`.

## Look

- The wallpaper is `default_wallpaper.png` in the AlamOS overlay of the framework.
  `tools/alamos/wallpaper/Wallpaper.java` makes it from the shapes of the approved wallpaper:
  `java tools/alamos/wallpaper/Wallpaper.java 1080 2400 os/vendor/alamos/overlay/frameworks/base/core/res/res/drawable-nodpi/default_wallpaper.png`.
- `HomeHeader` is the clock and the date at the top left of the first page.
  The clock is `DISPLAY`, "h:mm" or "H:mm" from the time setting of the user.
  The date is `BODY`, with the weekday, the month and the day in the order of the locale.
  The pen of each text starts 24dp from the left edge of the screen.
  The baseline of the clock is 153.1dp from the top of the screen, and the baseline of the date is 185.7dp.
- The home text follows the wallpaper: the clock, the date and the labels take `HomeInks.matching`.
  Launcher3 gives its theme the `isWorkspaceDarkText` value from the wallpaper colours, and recreates the activity when that value changes.
  On the workspace and the dock, `HomeScreenElementTheme` sets `android:textColorPrimary` to `workspaceTextColor`, so this colour is dark on a light wallpaper and light on a dark wallpaper.
  `HomeLook.ink` reads `android:textColorPrimary` from the theme of the view.
  Dark text gives `HomeInks.onLight`: the clock and the labels in ink, the date in charcoal.
  Light text gives `HomeInks.onDark`: white.
  The AlamOS default wallpaper is light, so it gets `onLight`.
  All Apps and folders have no `HomeScreenElementTheme`, so their labels follow the night mode of the launcher theme.
- The header holds the two top rows of the first page, so no icon goes under it.
- `HomeLook` gives the icon and the name of each app in `AppMarks`, and the label face of every icon: Manrope at weight 500.
- An icon is the app mark as an adaptive icon: a rounded square with original color artwork. Mail uses a blue envelope tile, Photos uses color petals, and Files uses a blue folder. Other apps show their own launcher icons.
  The framework icon mask is a square with a radius of 16/56 of its side, so the visible tile is 56dp with a radius of 16dp.
- Launcher3 keeps each icon it draws until its icon state changes.
  `HomeLook.ICON_STATE` holds a hash of the `alamos_ui` and `alamos_home` sources, which `icon-sources.sh` makes during the build.
  A change to the marks or their artwork gives a new icon state, so Launcher3 draws all icons again.
- Labels, the clock and the date have no shadow.
  `DoubleShadowBubbleTextView` clears the shadow layer of a label when the theme gives it no double shadow.

## Grid

The grid is 4 columns by 7 rows; the dock is a fifth row of 4 icons.
The dock shows labels, as the rows above it do.

| Part | Value |
| --- | --- |
| Icon | 61dp, so the visible tile is 56dp |
| Gap from the icon to its label | 6.9dp |
| Label | 13sp |
| Cell | 83.81dp high; the dock cell has the same height |
| Portrait grid end padding | 50.19dp, including 30dp for the fixed Home controls. Launcher3 distributes the remaining space between full-height rows. |
| Dock edge padding | 48dp in the four-column phone profile |
| Side margin and column gap | 19.43dp and 14.48dp, so the columns are 96.8dp apart |

The first page shows AlamOS, Mail, Calendar and Notes in its last row.
The dock shows Camera, Photos, Browser and Files.
The Alamos icon opens the chat. Tap the microphone to start recording.
Mail, Calendar and Notes are stand-in apps in `apps/AlamosPlaceholder`; each shows its mark and its name.
