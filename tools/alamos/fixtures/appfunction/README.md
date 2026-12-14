# AppFunction fixture

One development app that publishes functions by the [AlamOS function standard](../../../../os/vendor/alamos/libs/appfunctions/README.md).
It is the target for a direct call from AlamosAgent and for the same effect through the hidden screen.

| Item | Value |
| --- | --- |
| Package | `app.alamos.fixture.note` |
| Functions | `saveNote`, with the parameter `text`, and `getNote`; each returns the note as JSON |
| Screen | One field, the button `Save` and the status line, which changes from `Ready` to `Stored` |
| State | `content://app.alamos.fixture.note`: the columns `text`, `source` (`function` or `screen`) and `saved_at` |

Build and install the app on a running guest:

```sh
tools/alamos/fixtures/appfunction/build.sh <adb serial>
```

The build stops when the generated metadata is not up to date; run `python3 tools/alamos/functions/functions.py generate tools/alamos/fixtures/appfunction/assets` after a change to `alamos_functions.json`.

Call the function from the shell, then read the state:

```sh
adb shell cmd app_function execute-app-function --package app.alamos.fixture.note --function saveNote --parameters '{"text":"milk"}'
adb shell content query --uri content://app.alamos.fixture.note
```

Call the function from AlamosAgent on a debug build.
The probes of AlamosAgent are not exported, so start them as root.
The tag `AlamosFunctionProbe` logs the grant and the time of each call:

```sh
adb root
adb shell am start -n app.alamos.agent/.probe.FunctionProbe --es app app.alamos.fixture.note --es function saveNote --es name text --es value milk --ei count 5
```

Get the same effect through the hidden screen:

```sh
adb shell am start -n app.alamos.agent/.probe.LaneProbe --es title "Save note" --es plan '{"v":1,"steps":[{"do":"open","app":"app.alamos.fixture.note"},{"do":"tap","at":"Save","goal":{"shown":"Stored"},"class":"reversible"}]}'
```

Run the function as a `call` step of a plan.
The run opens no hidden screen:

```sh
adb shell am start -n app.alamos.agent/.probe.LaneProbe --es title "Save note" --es plan '{"v":6,"task":"Save a note","steps":[{"do":"call","id":"save","app":"app.alamos.fixture.note","function":"saveNote","args":[{"name":"text","text":"milk"}],"class":"reversible","after":[],"purpose":"Save the note"}]}'
```
