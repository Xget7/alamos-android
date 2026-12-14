# alamos-service

A minimal backend for the AlamOS phone.
It follows the contract in [docs/service-api.md](../docs/service-api.md).
It uses Claude through the official Anthropic SDK, or a mock provider for tests.

## What it does

| Endpoint | Work |
| --- | --- |
| `POST /turn` | The answer model talks with the user and calls the phone tools. For a task, the planner model writes a plan, and the backend sends it as a `start_task` call. |
| `POST /repair-step` | The answer model writes one repair step for a failed step. |
| `POST /verify` | The answer model tells if a screenshot shows the goal. |
| `POST /execute-step` | The answer model chooses one of the offered actions. |
| `POST /check` | The answer model tells if the final screen shows the result. |
| `GET /healthz` | Tells that the backend runs. |

The backend checks each plan before it sends it:

- The plan follows the plan schema of [command-language.json](../docs/api/command-language.json).
- The first step is `open` or `call`.
- Each app that the plan opens is in a `resolve_apps` result of the conversation.
- Each `call` step names an offered function.

When the plan is not valid, the planner gets the errors and tries one more time.
After two attempts, the stream ends with the error `bad_plan`.

The backend keeps one encryption session per active phone.
It sends the content blocks of each model answer back to the phone in `state`, so later rounds keep the thinking of the model.

## Requirements

- Node.js 20 or later.
- The TLS transport test uses OpenSSL with support for the `-addext` option.
- For the `claude` provider, a Claude Console account or an API key.

## Run the backend

```sh
cd service
npm install
npm run --silent device -- add mi9 > alamos-backend.json
```

`npm run --silent device -- add <name>` adds one phone to the device registry.
It writes the pairing file of that phone to standard output.
The pairing file holds the backend origin, device ID, pinned service public key and a new token of 64 hexadecimal digits.
Each phone has its own token.

Sign in to the Claude API:

```sh
ant auth login   # or set ANTHROPIC_API_KEY
```

If Claude Code warns that its own `/login` ends, run `/login` before you continue.
Otherwise Claude Code can change to this sign-in, send the conversation to the Console organization and bill it.

Start the backend:

```sh
npm start
```

The backend listens on `http://127.0.0.1:8787`.
It writes one log line for each request to standard error.
Run one backend process per state directory so replay admission has one writer.

To run without Claude, use the mock provider:

```sh
ALAMOS_PROVIDER=mock npm start
```

The mock provider makes no network call.
It answers a chat message with fixed text, and it opens an app for a message that starts with `open`.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `ALAMOS_PROVIDER` | `claude` | `claude` or `mock`. |
| `ALAMOS_SERVICE_HOST` | `127.0.0.1` | The address to listen on. |
| `ALAMOS_SERVICE_PORT` | `8787` | The port to listen on. |
| `ALAMOS_TLS_CERT` | unset | PEM certificate chain for the HTTPS listener. |
| `ALAMOS_TLS_KEY` | unset | PEM private key for the certificate. |
| `ALAMOS_SERVICE_STATE` | `service/state` | The directory of the device registry `devices.json`. |
| `ALAMOS_ANSWER_MODEL` | `claude-sonnet-5-5` | The model for the conversation, repair, verify, execute and check. |
| `ALAMOS_PLANNER_MODEL` | `claude-opus-5-5` | The model that writes plans. |

The Anthropic SDK reads `ANTHROPIC_API_KEY`, or the profile of `ant auth login`.

To serve a phone on another network, set `ALAMOS_SERVICE_HOST=0.0.0.0`, `ALAMOS_TLS_CERT` and `ALAMOS_TLS_KEY`.
Use a certificate for the pairing hostname that the client trusts.
The listener negotiates HTTP/2 or HTTP/1.1 with TLS 1.3.
The cleartext listener accepts only explicit loopback addresses.
The phone accepts only HTTPS for an origin that is not loopback.

## Devices

The device registry is `devices.json` in the state directory.
It keeps the ID, the name and the SHA-256 hash of the token of each phone.
It never keeps a token.
The backend reads the registry again when the file changes, so a change applies to the next request.

| Command | Work |
| --- | --- |
| `npm run device -- add <name> [--origin <origin>]` | Adds a phone and writes its pairing file. |
| `npm run device -- list` | Writes the ID, the name, the creation time and the rotation time of each phone. |
| `npm run device -- rotate <id> [--origin <origin>]` | Gives the phone a new token and writes its new pairing file. The old token stops at once. |
| `npm run device -- revoke <id>` | Removes the phone. Its token stops at once. |

Rotate and revoke change only the phone that you name.
Concurrent registry writes return a lock error. Retry after the other command finishes.
If a writer crashes and leaves `devices.json.lock`, confirm that no device command is running before removing the empty lock directory.
The default origin is `http://127.0.0.1:8787`.

The pairing file contains a secret.
Do not keep it after you push it to the phone.

## Point the phone at the backend

The phone sends no request until it has a pairing.
To pair it, push the pairing file to `alamos-backend.json` in the `noBackupFilesDir` of the AlamosAgent app.
When the agent service starts, the phone moves the pairing into storage that a key of the Android Keystore encrypts.
It then deletes the pushed file.

### Emulator or USB phone

Connect the loopback port of the phone to the backend:

```sh
adb reverse tcp:8787 tcp:8787
```

Use the default origin `http://127.0.0.1:8787` in the pairing file.

### Phone on another network

Add the phone with the HTTPS origin of the backend:

```sh
npm run --silent device -- add mi9 --origin https://alamos.example.org:8443 > alamos-backend.json
```

### Screen images

The phone sends screen images to `/verify` and `/execute-step` only when the global setting `alamos_fast_inference` is `cloud`.

## Tests

```sh
npm test
```

The tests start the backend with the mock provider.
They send the request fixtures of `test/fixtures` and check each answer against the OpenAPI schemas.
They make no model call.

## Check any backend

`scripts/contract-check.mjs` sends the same checks to a running backend:

```sh
node scripts/contract-check.mjs ./contract-check-pairing.json
```

Add a device for the check with `npm run --silent device -- add contract-check > contract-check-pairing.json`, for each run.
The checker enrolls a temporary device key.
Revoke the test device and delete its pairing file after the run.

For HTTPS, the checker requires HTTP/2 over TLS 1.3.
For a test CA, set `NODE_EXTRA_CA_CERTS` to its PEM certificate before starting Node.
The script acts as the phone.
It answers the `resolve_apps` call of the backend with the Settings app and checks the plan of the `start_task` call.
It prints `ok` or `not ok` for each check, and exits with 0 only when all checks pass.

A backend with a real model makes paid model calls for each check.
Run the script against the mock provider for routine checks.

## Limits

This backend is a minimal example.
It has no rate limit, no web search, no record of runs and no signature on `state`.
`/verify` with a cloud model often takes more than the 2 s limit of the phone.

## Measure a turn

Read the negotiated HTTP version from the backend access log.
Match the phone's `AlamosLink` sequence number to the same device and sequence on the backend.
The phone reports `exchangeNs` from the start of the application HTTP exchange through response processing and disconnect.
It excludes session setup and request encryption.
The backend reports elapsed milliseconds from handler entry through response close, provider mode, and milliseconds spent awaiting the provider.
The provider duration includes provider network time and stream callbacks.
Subtract backend elapsed time from phone exchange time to estimate the transport and client overhead.
The intervals overlap during streaming, so this difference is not a packet transit measurement.
Report handshake and application calls separately and label mock and live results.
