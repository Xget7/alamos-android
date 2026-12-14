---
status: accepted
---

# The phone and service establish a session before application requests

The phone authenticates an ephemeral service key in one round trip.
It uses that key across turns until the session ends.
The backend opens requests in order to call the model.
A TLS intermediary can forward the envelopes without reading their contents.

A persistent recipient key for application data would let a later key compromise expose recorded requests.
Application requests use the session key to limit this exposure.
The handshake uses the pinned persistent key so the phone can authenticate the new session.

The [session profile](../api/session-v1.md) defines the format for independent implementations.
