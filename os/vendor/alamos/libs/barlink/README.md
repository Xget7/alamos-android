# Bar link

`alamos_bar_link` carries the turn state and the voice level from AlamosAgent to the [system bar](../systembar/README.md) in the taskbar of the launcher.

## Transport

| Data | Rate | Transport |
| --- | --- | --- |
| Turn state: turn, mode, task, paused, front | A few changes in a turn | Oneway Binder calls to `IBarHost.show(BarSnapshot)` |
| Actions of the user: talk, type, task, stop, discard, pause, resume | One for each tap | Oneway Binder calls to `IBarSource.act(action, turn)` |
| First frame of a turn | One for each turn | Oneway Binder call to `IBarSource.drawn(turn, frameNanos)` |
| Voice level | One value for each 10 ms of audio | One float in a `SharedMemory` cell |

The turn state changes rarely, and each change must arrive, in order.
Oneway calls to one Binder object arrive in the order the sender made them, and AlamosAgent sends each state from its main thread.
The bar shows a snapshot, so it needs no history: a host that attaches gets the current state at once.

The voice level changes each 10 ms, and only the newest value counts.
A Binder call for each value would wake the launcher 100 times each second.
The capture thread writes the value to a shared cell, and the bar reads it once per frame while it records, so no call and no wake-up carries the level.
A torn read cannot occur: the cell holds one aligned 4-byte float.
AlamosAgent maps the cell for writing, then makes the file read-only before it sends it, so the launcher can only read it.

An action names the state the user wants, not a change: the pause button sends `PAUSE` or `RESUME` from the snapshot it shows.
A second tap that comes before the next snapshot sends the same action again, and `TurnDisplay` ignores it.

No call is synchronous, so neither process waits for the other.

## Connection

1. `BarLinkClient` in the launcher binds `app.alamos.agent.BarLinkService`.
   The service requires `app.alamos.agent.permission.SYSTEM_BAR`, which is `signature|privileged`; the privileged launcher holds it.
2. On connection it calls `attach(host)`.
3. AlamosAgent registers the host, sends `attached(level)` with the cell, then `show(snapshot)` with the current state.
4. When AlamosAgent stops or the binding dies, the client shows `IDLE` and binds again.

`BarFeed` in AlamosAgent follows `TurnDisplay` and sends each new state to every host.
`front` is true while the session window shows the Alamos screen; `SystemBarHost` then hides the bar, also above the keyboard.
`BarWire` maps the codes on the wire to `BarMode` and `BarTask`; an unknown mode is `IDLE`, and an unknown task status is no task.
