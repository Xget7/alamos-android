# AlamOS function standard

A native app of AlamOS publishes functions, and Alamos runs them without a screen.
One function does one complete task of the app, such as "add an alarm" or "find a contact".
This folder holds the standard, version 1, and the library that each app uses.

A function is an Android AppFunction.
A function is to Alamos what a tool is to an MCP client: the phone lists the published functions with their descriptions, and a `call` step of the [command language](../../../../../docs/command-language.md) runs one function.
The decision is in [ADR 0006](../../../../../docs/adr/0006-native-apps-publish-functions-that-alamos-calls-before-screen-steps.md).

## Parts

| Part | Path | Use |
| --- | --- | --- |
| Library | `src/`, Soong module `alamos_app_functions` | The service base class, the parameter check, the result writer and the contact lookup by name. |
| Schema | `schema/app_functions_schema.xsd` | The metadata schema that the phone indexes: the androidx schema and four AlamOS properties. |
| Tool | `tools/alamos/functions/functions.py` | Checks a definition file, writes the generated files and compares a phone with a definition. |
| Fixture | `tools/alamos/fixtures/appfunction` | A small app that obeys the standard. Use it as the example. |

## What an app adds

1. `assets/alamos_functions.json`, the definition file. It is the only file that a person writes about the functions.
2. `assets/app_functions_v2.xml` and `assets/app_functions_schema.xsd`. The tool writes them. Do not edit them.
3. One service that extends `app.alamos.functions.service.AlamosFunctionService`.
4. The service entry in the manifest.
5. `static_libs: ["alamos_app_functions"]` in the build module of the app.

```sh
python3 tools/alamos/functions/functions.py generate <assets folder>
python3 tools/alamos/functions/functions.py check <assets folder> --manifest <AndroidManifest.xml>
python3 tools/alamos/functions/functions.py phone <assets folder> <adb serial> <package>
```

`generate` writes the two generated files.
`check` fails when the definition breaks a rule, when a generated file is not up to date, or when the manifest entry is wrong.
`phone` fails when the phone does not list a function with the description, class and parameters of the definition.

### Manifest entry

```xml
<service
    android:name=".AlamosFunctions"
    android:exported="true"
    android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
    <property android:name="android.app.appfunctions.v2" android:value="app_functions_v2.xml" />
    <property android:name="android.app.appfunctions.schema" android:value="app_functions_schema.xsd" />
    <intent-filter>
        <action android:name="android.app.appfunctions.AppFunctionService" />
    </intent-filter>
</service>
```

Only the system can bind the service, and the system lets a caller run a function only when the caller holds the permission to execute app functions.
Alamos holds it through the assistant role.

### Service

```java
public final class NoteFunctions extends AlamosFunctionService {
    @Override
    protected void register(Registry registry) {
        registry.add("saveNote", args -> {
            NoteStore.save(this, args.text("text"), NoteStore.SOURCE_FUNCTION);
            return note();
        });
        registry.add("getNote", args -> note());
    }
}
```

- `add` runs the function on one worker thread of the service. Use it for storage, providers and all work that can block.
- `addOnMain` runs the function on the main thread. Use it only for code that needs the main thread, and keep it short.
- The service does not start when a definition has no registered function, or a registered function has no definition.

## Definition file

```json
{
  "standard": 1,
  "functions": [
    {
      "id": "setAlarm",
      "class": "reversible",
      "does": "Adds an alarm to the Clock app and turns it on.",
      "params": [
        {"name": "time", "format": "time", "required": true, "does": "The time of the alarm."},
        {"name": "days", "format": "choice", "many": true, "choices": ["mon", "tue", "wed", "thu", "fri", "sat", "sun"], "does": "The days on which the alarm repeats."}
      ],
      "returns": "The alarm as JSON with id, time, days and on."
    }
  ]
}
```

| Key | Rule |
| --- | --- |
| `id` | camelCase, a verb first, 3 to 64 letters and digits. It does not change after release. |
| `class` | `read`, `reversible` or `irreversible`. See [Class](#class). |
| `for` | Optional. The package of the app on which the function acts, when that is not the app that publishes it. |
| `shows` | Optional. `true` when the function puts its app on the main screen. See [Main screen](#main-screen). |
| `does` | One English sentence of at most 200 characters, for the planner. It names the app and the effect. |
| `params` | At most 16. A missing key means no parameters. |
| `returns` | One sentence that names the keys of the result. |

One app publishes at most 50 functions.

### Parameters

Each parameter goes to the function as a string.
The library checks the string against the format before the function runs.

| Format | Value | Read in the function with |
| --- | --- | --- |
| `text` | 1 to 2,000 characters | `args.text(name)` |
| `int` | a whole number | `args.whole(name, fallback)` |
| `bool` | `true` or `false` | `args.flag(name, fallback)` |
| `time` | `HH:MM` on the 24-hour clock | `args.time(name)` |
| `date` | `YYYY-MM-DD` | `args.date(name)` |
| `datetime` | `YYYY-MM-DDTHH:MM` in the time zone of the phone | `args.dateTime(name)` |
| `phone` | a phone number; the library removes spaces, parentheses, dots and hyphens | `args.text(name)` |
| `id` | an id that a function of the same app returned, at most 200 characters | `args.text(name)` |
| `choice` | one value of `choices`; with `"many": true`, one or more values with a comma between them | `args.text(name)`, `args.list(name)` |

- A parameter name starts with a lowercase letter and has letters, digits and `_`.
- `required` is `false` when the key is missing. `args.has(name)` tells if the caller gave the parameter.
- A choice value has lowercase letters, digits and `_`.
- The generated description of a parameter ends with its format, so the planner sees how to write the value.

### Class

The class tells Alamos how much care the function needs.
The phone indexes it as the property `alamosClass` of the function.

| Class | Meaning | Id |
| --- | --- | --- |
| `read` | Changes nothing. | Starts with `get`, `list` or `find`. |
| `reversible` | Changes data, and a second function or the user can put the old state back. | Does not start with `get`, `list` or `find`. |
| `irreversible` | Reaches a person or removes data: a call, a message, a deletion. | Contains a word of the class rule of Alamos, such as `send`, `delete`, `remove`, `reset` or `call`. |

- Alamos asks the user before it runs an `irreversible` function.
- The tool refuses an id with one of these words when the class is not `irreversible`.
- No function orders or pays. The tool refuses an id with a word such as `order`, `pay`, `buy`, `book`, `request` or `confirm`.
- The word lists are those of `domain/command/Words.kt` in AlamosAgent, and a test of the tool compares them.

### Main screen

A function with `"shows": true` puts its app on the main screen, and the user uses the app there.
A phone call is the example: the call screen is the result of the function.
The phone indexes it as the property `alamosShows` of the function.

- When the function returns with no failure, the Alamos screen closes with its exit motion, one time.
  Android draws the screen of the app.
- When the function fails, the Alamos screen stays and shows the cause.
- The planner makes the `call` step of such a function the last step of the plan.
- A function with an effect that one sentence confirms, such as an alarm or a setting, does not have `shows`.

## Result

A function returns one JSON object as text, of at most 2,000 characters.
Write it with `Reply`.

```java
return Reply.of().put("id", id).put("time", "07:30").put("on", true);
return Reply.items(rows);
```

- A list is `{"items":[...],"more":false}`. `Reply.items` keeps the items that fit and sets `more` to `true` when it drops items.
- Use short keys and no null values.
- Return each id as a string. An id is valid as an `id` parameter of the same app.
- A function that changes data returns the new state of the changed item.

## Failure

A function throws `Failure` when it cannot do the task.
The caller gets the message `<reason>: <detail>`.

| Reason | Code | Use |
| --- | --- | --- |
| `invalid` | 1001 | A parameter is missing, unknown or has a wrong value. The library throws it for the format. |
| `unknown_function` | 1003 | The app does not define the function. |
| `not_found` | 3000 | The item of an id or a query does not exist. |
| `ambiguous` | 3000 | More than one item fits. The detail names the candidates. |
| `denied` | 3000 | The app has no permission for the task. |
| `unavailable` | 3000 | The task is not possible now, for example no SIM. |
| `failed` | 3000 | The task stopped for a different cause. |

The detail is one English sentence that helps the planner correct the call.

## Behaviour rules

1. A function does the complete task or changes nothing.
2. A function returns after the effect is stored.
3. A function shows no screen, no dialog and no toast.
4. A function reads and writes through the same code as the screen of the app, so the screen shows the effect.
5. A function does not depend on a call before it. The caller gets each id from a `list` or `find` function.
6. A function has the same effect when the app is not running.
7. A function ends in less than two seconds on the phone.

## A person by name

A function that reaches a person takes the phone number or the name of a contact.
`ContactNumbers.find(context, name)` gives the display name and the number of the one contact that the name identifies.

- The comparison ignores case, accents and punctuation.
- A contact with the same name wins. If there is none, a contact fits when each given word starts a different word of its name.
- The lookup throws `not_found` when no contact with a number fits, and `ambiguous` with the candidates when more than one contact fits.
- A contact with more than one number needs a default number. Without it, the lookup throws `ambiguous` with the numbers.
- The app needs the `READ_CONTACTS` permission. Without it, the lookup throws `denied`.

## Closed apps

An app without source, such as a Google app, cannot use the library.
An AlamOS adapter app publishes functions for it, and each such function names the closed app in `for`.
An adapter function uses only the public intents and providers of the closed app.
Functions that a closed app publishes itself have no AlamOS properties, so Alamos does not offer them to the planner.

## Apps that publish

| App | Package | Functions |
| --- | --- | --- |
| Clock | `com.android.deskclock` | `listAlarms`, `setAlarm`, `setAlarmOn`, `deleteAlarm`, `startTimer`, `listTimers`, `deleteTimer` |
| Contacts | `com.android.contacts` | `findContacts`, `getContact`, `addContact`, `setContactStarred` |
| Phone | `com.android.dialer` | `placeCall`, `listRecentCalls` |
| Messaging | `com.android.messaging` | `listConversations`, `listMessages`, `sendMessage` |
| Calendar | `org.lineageos.etar` | `listEvents`, `addEvent`, `deleteEvent` |
| AlamOS Device | `app.alamos.device`, for `com.android.settings` | `getDeviceState`, `setWifiOn`, `setBluetoothOn`, `setFlashlightOn`, `setBrightness`, `setDoNotDisturbOn`, `setVolume`, `setRingerMode`, `setDarkThemeOn`, `setAutoRotateOn` |

- The first five apps are LineageOS apps. The patch of each app is in `tools/alamos/builder/mi9/patches/`, and the builder applies it before a build.
- AlamOS Device is the adapter app in `os/vendor/alamos/apps/AlamosDevice`. It is a platform-signed privileged app, and it changes the device settings through the system services.
- `placeCall` has `shows`, because the call screen of the Phone app takes the main screen.
- `sendMessage` returns when the Messaging app has the message in its send queue. The app stores and sends the message directly after that.
- `addEvent` and `deleteEvent` write the calendar provider with the column values that the screen of the app writes, because the write code of the screen needs an activity.

## Tests

`tools/alamos/functions/test-mac.sh` runs the tests of the library and of the tool on the Mac.
The library check and the result writer have no Android imports, so they run on the host.

## Platform facts

- The phone reads the metadata file that the property `android.app.appfunctions.v2` names, and keeps only the tags that the schema file of the app defines.
- Each metadata document, also a nested one, needs an `id` tag.
- A caller reads the description, the parameters and the AlamOS properties from `AppFunctionMetadata.getMetadataDocument()`.
- The platform calls the service on the main thread and sets no deadline for a call.
- The phone indexes the functions of an app when the package is installed or updated, when a function service is added, removed, enabled or disabled, and after a system update.
  It does not index them again after a restart only.
- `mi9.sh push` copies an APK and restarts the framework, and that is not a package event.
  After a push, disable and enable one function service: `pm disable <package>/<service>`, then `pm enable <package>/<service>`.
  The phone then indexes each new app and each app with a new function service.
  A changed definition file of an app that already publishes is not indexed by this; install a full image for it.
- The default grant of `BLUETOOTH_CONNECT` to AlamOS Device applies at the first start of an image.
  After a push of a new AlamOS Device, run `pm grant app.alamos.device android.permission.BLUETOOTH_CONNECT`.
- Proven on the Mi 9 on 2026-12-05: the phone lists each function of the six apps with the description, the parameters, `alamosStandard`, `alamosClass` and the result type, and a call returns the JSON text.
