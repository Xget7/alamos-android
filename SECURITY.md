# Security

## State of the builds

No AlamOS build is a production security configuration.

- Each build is `userdebug`, signed with the public test keys of the Android source.
- The Mi 9 build has `ro.debuggable=1`, so `adb root` and `adb remount` work.
  Its `vbmeta` image has the hashtree and the verification off, so the bootloader checks no partition digest.
- AlamosAgent is a privileged app.
  It reads the screen, operates apps and calls app functions for the user.
  It runs in its own SELinux domain, `alamos_agent`, and not in `priv_app`; on `userdebug` builds this domain is permissive.
- AlamosAgent handles supported permission commands on the phone before it calls the planner.
  Other messages and task context can reach the Alamos service and its model providers.
  The service holds the provider keys.
- The AlamOS images do not have the security properties of LineageOS release builds.

## App permissions

To enable local permission changes, unlock the phone and turn on Allow All.
Ask Alamos to "Manage app permissions". Select **Verify and enable** and enter the device credential on the phone.
Name one app and one permission. For example, say "Grant microphone access to WhatsApp" or "Revoke camera from Signal".
If Android requires a review, use the system screen to make the choice.

The session lasts up to ten minutes. Turn off the screen or select **Stop now** to end it.
Changes persist after the session ends. Review them in Android Settings.
An administrator can also delegate a specific change for an app with a matching signing certificate.

An approved direct WhatsApp voice call can request microphone access before dialing.
Only this call session can use phone audio. Other Computer Control sessions use isolated audio.
The executor checks the recipient and stops if it already sent the call action.

## Threat model

### Assets

- The screen content, messages, contacts, calendar, location and app data that AlamosAgent can read.
- The actions that AlamosAgent can do: taps, typing, app launches, app functions and secure settings.
- The pairing token of the phone and the provider keys of the service.
- The microphone audio and the transcripts of voice turns.
- The source code, the build scripts and the platform patches in this repository.

### Trust boundaries

| Boundary | What crosses it | Controls |
| --- | --- | --- |
| AlamosAgent to AlamosDevice | A package name, a runtime permission and a grant or revoke request | The platform-signed AlamosDevice checks the caller, user, lock state, target, permission flags and authority. It reads the result back. A system or policy restriction can block the change. |
| Other apps on the phone to AlamosAgent | Intents, binder calls, loopback sockets | Each exported component needs a permission, except `TalkActivity` (the launcher entry) and `AlamosRecognitionService`, which answers `ERROR_LANGUAGE_NOT_SUPPORTED` to each caller. `ExternalRequestActivity` needs `DUMP`. The probes need the signature permission `app.alamos.agent.permission.PROBE`. `BarLinkService` needs `app.alamos.agent.permission.SYSTEM_BAR` (signature or privileged). |
| AlamosAgent to the Alamos service | Messages, screen context, plans, answers | The phone authenticates a temporary session key. Requests, replies and stream events are sealed. The backend checks the device token and request sequence. Network connections use TLS 1.3. |
| The Alamos service to the model providers | Messages, screen context, prompts | The service holds the provider keys; the phone holds none. |
| Web content to AlamosAgent | Pages in the hidden browser | `WebAddress` refuses each non-public address, in all IPv4 forms and in IPv6, before and after DNS resolution. |
| The model to the phone | Plans and steps | `PlanCheck` validates each plan against the command language. `TypeRule` refuses typing into password fields. Allow All off makes the user accept a task before its first step. |
| Contributors to the repository | Code, scripts, patches | Pull requests to `main`. Dependabot alerts and security fixes watch the service npm packages. |

### Attackers

- An app on the phone that tries to drive AlamosAgent or read what it reads.
- A web page in the hidden browser that tries to reach the phone or the local network.
- A party on the network between the phone and the service.
- A model answer that tries to make the agent do an action the user did not ask for.
- A change to the repository that adds malicious code or a secret.

### Known gaps

- Voice commands do not verify the speaker. Keep the phone with you during a permission session.
- The first device key enrollment depends on trusted delivery of the pairing file.
- The hidden browser checks the address of each request, but the WebView resolves the name again for its own connection.
  DNS rebinding between the two lookups is not checked.
  HTTP redirects of subresources, WebSockets and WebRTC do not go through the address check.
- The dedicated agent domain is permissive on debug builds. An enforcing Mi 9 run is pending.
- AlamosAgent holds `READ_WIFI_CREDENTIAL`, but its code reads only the names of saved networks.
- The provider sees the messages and the screen context of each task.

## Repository settings

`tools/alamos/github-security.sh` sets the GitHub security settings of the repository:

- Dependabot alerts and Dependabot security fixes.
- Secret scanning and push protection.
- Private vulnerability reporting.
- A ruleset on `main` that blocks force pushes and deletion.

Run the script after you change the visibility of the repository.

## Supported versions

Only the head of `main` gets fixes.

## Report a vulnerability

- Do not open a public issue for a vulnerability.
- Use the private vulnerability report of GitHub: the "Report a vulnerability" button on the Security tab of the repository.
- If that button is not there, send the report in private to the owner of the repository, the GitHub user `Xget7`.
- Give the version from `adb shell getprop ro.alamos.version`, the device, the steps and the effect.
- Do not include a key, a token or the personal data of a person in the report.
