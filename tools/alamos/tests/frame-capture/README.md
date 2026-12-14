# ComputerControl frame benchmark

Use an AlamOS userdebug emulator with Alamos as its assistant. Reserve the emulator for the test. Android starts the Alamos process under instrumentation. The probe opens its existing foreground test activity. Each hidden session opens a separate copy of the same animated fixture.

Supply the AOSP test key directory that matches the installed assistant. The host needs Java 17 or later, Android SDK platform 37.0, build tools 37.0.0, and adb. Set `ANDROID_HOME` if the SDK is outside its default macOS location. The script installs temporary test packages and removes them after each run.

```sh
python3 tools/alamos/tests/frame-capture/test.py --serial "$SERIAL" --keys "$AOSP_TEST_KEYS" --lanes 1 --frames 60 > one-screen.json
python3 tools/alamos/tests/frame-capture/test.py --serial "$SERIAL" --keys "$AOSP_TEST_KEYS" --lanes 2 --frames 60 > two-screens.json
```

Each lane makes one request at a time. Both lanes start at a shared barrier. The probe reads the guest monotonic clock before each request, at its callback, and after the result reaches the calling thread. It never calls a model.

Each fixture frame shows a marker of 72 black and white blocks in the center of the screen. The marker holds the fixture lane, the display ID and the frame sequence, with a checksum. The probe records the callback time first. Then it reads only the 72 block centers, closes the image and checks the marker. A frame is `fresh` when it has the marker of its own fixture, the display of its earlier frames and a higher sequence than the earlier frame. The other results are `stale`, `wrong_screen`, `wrong_display` and `unreadable`. The output keeps the decoded values and no pixel data.

Run the offline marker checks with `python3 -m unittest discover -s tools/alamos/tests/frame-capture -p 'test_marker.py'`.

The first sample in each session reports the cost of its first request after the activity entrance animation ends and the fixture commits its next frame. The probe waits for the accessibility label that the fixture sets in the frame commit callback. Warm percentiles use nearest rank and exclude the first request. `warm_success` reports latency for fresh frames. `warm_all` also includes errors. A status code of `-1` means the extension delivered an image. Other values are `ScreenshotException` codes. `success` counts only fresh frames, and `delivered` counts every image. `max_check_us` is the longest marker check after a callback. Elapsed time spans the first request to the last completion across all lanes. These are API delivery times on the emulator. They exclude app startup, OCR, image encoding, and network time.

The host counts the framework warning “Window draw is already in progress” between two unique log markers. Reserve the guest so another capture does not enter the same window. Add `--expect busy` to require both a capture failure and that warning on a baseline image. Add `--expect pass` to require a fresh frame for every request, one separate display for each lane and zero busy warnings on a candidate image. Keep the image fingerprint with the raw samples for each run.
