# AlamOS session profile v1

This profile specifies the bytes on the link between a phone and a backend.
Implementations can use any language, model, or HPKE library that supports authenticated mode.
The OpenAPI version is 2.0.0-draft.1.
Version 1 bearer clients require a new pairing and a client update.
A client must stop if the session exchange fails.

## Transport

A network backend must offer HTTP/2 with ALPN protocol ID `h2` over TLS 1.3.
The reference server also accepts HTTP/1.1 over TLS 1.3 for clients that require it.
Verify the TLS certificate and the origin hostname.
A local USB test can use cleartext HTTP on 127.0.0.1 with the same authenticated envelopes.
See [RFC 9113](https://www.rfc-editor.org/rfc/rfc9113) and [RFC 8446](https://www.rfc-editor.org/rfc/rfc8446).

The Android client uses the platform URL connection.
The reference listener records the negotiated HTTP version in the access log for each request.
The independent HTTPS contract checker requires HTTP/2.

## Establish a session

1. Provision the phone through a trusted channel with the HTTPS origin, device ID, 32-byte device token in hexadecimal, and pinned 32-byte X25519 service public key.
   A device ID starts with `dev_` and has 12 lowercase hexadecimal digits after the prefix.
   Use unpadded canonical base64url for public keys and binary HTTP header fields.
2. Generate a persistent X25519 device key pair.
   Send a sealed POST to `/session` using the pinned service public key as recipient.
   Its plaintext is the raw token alone.
   Verify the token before binding the first authenticated device public key to the device ID.
   Reject a different key until the operator rotates the token.
3. The backend generates a new X25519 session key pair.
   It returns a sealed 200 response whose UTF-8 JSON plaintext has one field, `sessionKey`, with the public key.
   The phone authenticates the response before using the key.
4. Use the session public key as recipient for every application POST.
   Reuse it across HTTP requests and turns.
   Generate a new HPKE sender context and encapsulated key for each request.
   The service must never try its persistent key on an application endpoint.
5. Keep the session private key in memory.
   Discard the previous session key on replacement.
   A backend can evict sessions to bound memory.
   A restart discards all sessions.
   The Android client opens a fresh session after 256 application requests.
   Check the current device token and enrolled device key on every call.
   A client that receives a 401 discards its session and opens a new one for its next operation.
   Do not automatically repeat an application operation after a connection failure.

The backend processes plaintext to answer the request.
Compromise of the persistent service key can expose tokens in recorded handshakes.
It does not recover application messages encrypted to a discarded session key.
An attacker with the active session private key can recover requests recorded for that session.
The first enrollment depends on the trusted delivery of the pairing file.

## Seal a request

Use authenticated mode (0x02) from RFC 9180.
Use DHKEM(X25519, HKDF-SHA256) (0x0020), HKDF-SHA256 (0x0001), and AES-256-GCM (0x0002).
Set HPKE info to the UTF-8 bytes of `alamos-envelope-v1`.
The sender static key is the enrolled device key.
Call SetupAuthS and seal once at HPKE sequence zero.
See [RFC 9180](https://www.rfc-editor.org/rfc/rfc9180).

Send four HTTP headers with every POST.

| Header | Value |
| --- | --- |
| alamos-device | Device ID from pairing |
| alamos-device-key | Raw device public key in base64url |
| alamos-sequence | Decimal integer from 1 through 9007199254740991, with no leading zeros |
| alamos-enc | Raw 32-byte encapsulated public key in base64url |

Join the following fields with a single LF byte (0x0a), with no final LF, then encode as UTF-8.
Use the result as the associated data.

```text
alamos-envelope-v1 request
<device ID>
<endpoint path>
<decimal sequence>
```

The plaintext is the 32 raw token bytes followed by the UTF-8 JSON body.
For the handshake only, omit the JSON body.
Send the ciphertext and its 16-byte tag as one binary HTTP body.
Use the exact OpenAPI endpoint path, with no query string.

The sequence number identifies one wire request.
The application requestId is inside the authenticated plaintext.
Allocate sequence numbers across all endpoints, including the handshake.
Reserve numbers durably before use so a client restart cannot reuse them.
On authentication, admit a sequence above the highest accepted value or an unused value among the last 64 numbers.
Commit replay state before dispatch to the model or returning success.
A backend with multiple request handlers must make replay admission atomic across those handlers.
The reference backend uses one process per state directory.
After a restart a receiver may reject all values up to its saved high-water mark.
A repeated request gets HTTP 409.
Rotate or revoke a device independently of other devices.

## Open a response

The response key derivation uses the export, extract and expand construction from RFC 9458 section 4.4.
AlamOS defines the exporter label, associated data, event indexing and HTTP framing below.
See [RFC 9458](https://www.rfc-editor.org/rfc/rfc9458#section-4.4).

```text
secret = request_context.Export(UTF8("alamos-envelope-v1 answer key"), 32)
response_nonce = 32 fresh random bytes
prk = HKDF-Extract(salt = request_enc || response_nonce, IKM = secret)
key = HKDF-Expand(prk, UTF8("key"), 32)
base_nonce = HKDF-Expand(prk, UTF8("nonce"), 12)
```

Return the response nonce in the `alamos-enc` header.
Form response associated data with the same encoding as for a request.
Change the first line to `alamos-envelope-v1 answer` and append the decimal HTTP status as the fifth line.
Encrypt each payload with AES-256-GCM and a 16-byte tag.
Use the base nonce XOR the event index encoded as a 12-byte unsigned big-endian integer.
For a single response, use index zero and a binary body.
For a stream, start at zero and increment once per data event.
Each SSE data field is the unpadded base64url encoding of one ciphertext and tag.
SSE comments have no index.
The success terminator is a sealed event whose plaintext is exactly `[DONE]`.
An authenticated error event terminates a failed stream.
A premature close, altered event, absent tag, or missing response nonce cannot signal success.
Unauthenticated error responses can carry diagnostic JSON only.
Clients must never accept a plaintext plan, tool call, or stream event.

The mock fixtures, the RFC 9180 test vector, and the contract checker are distributed with the reference service.
Run the checker with a separate test pairing against your own backend.
The model and backend implementation can differ as long as the wire messages and plaintext meet the contract.

## Interoperability examples

Use the [public test keys](../../service/test/fixtures/envelope/rfc9180-auth.json) and [complete envelope example](../../service/test/fixtures/envelope/session-v1.json) together.
Use skRm as the session recipient, skSm as the persistent sender, and skEm as the temporary sender for this example only.
The example gives the exact JSON bytes, application sequence, ciphertext and tag in hexadecimal, response nonce, and expected plaintext.
