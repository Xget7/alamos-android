---
status: accepted
---

# Native apps publish functions, and Alamos calls a function before it uses screen steps

Each native app of AlamOS publishes its common tasks as functions.
A function is an Android AppFunction that obeys the [AlamOS function standard](../../os/vendor/alamos/libs/appfunctions/README.md).
The planner gets the list of published functions with their descriptions and parameters, and it writes a `call` step when a function does the task.
Screen steps on the hidden screen are for a task that no function does.

The parts of the decision:

1. **One rail.** The rail is the AppFunction service of Android: the phone indexes the functions, checks the caller and binds the app.
   A function is to Alamos what a tool is to an MCP client, so the project uses one term, "function", and adds no second protocol.
2. **One standard.** A native app writes one definition file and one service that extends the library class.
   Each parameter is a string with a named format, each result is one JSON object as text, and each failure has a reason word.
3. **The class is in the metadata.** The definition gives each function the class `read`, `reversible` or `irreversible`, and the phone indexes it.
   An `irreversible` function, such as a call, a message or a deletion, needs Allow All.
   No function orders or pays.
4. **Function first.** The planner prefers a function to screen steps.
   The phone check stays the gate: it refuses a function that the phone does not list and an argument that the definition does not declare.
5. **Closed apps.** An app without source cannot publish AlamOS functions.
   An AlamOS adapter app publishes functions for it through its public intents and providers.

We chose this for three reasons.
A task on the hidden screen needs one model round for each screen: a measured alarm task took 8 planner rounds, about 0.12 USD and 63 s (2026-12-05, epic FUNC).
A function needs one plan with one step, and the app does the work in its own code, so the result does not depend on the layout of a screen.
The native apps are built from source in this project, so each app can publish the same tasks that its screen offers.

The owner asked for this on 2026-12-05.

## Considered options

- **Screen steps only, with a cheaper model.** Rejected: the count of rounds stays, and each round also costs time.
- **An MCP server in each app.** Rejected: it needs a transport, a discovery path and a permission model that the AppFunction service already has in the platform.
- **The androidx AppFunctions compiler in each app.** Rejected: the native apps are Java apps in the platform build, and the compiler needs KSP and Kotlin in each of them.
  The definition file and a generator give the same metadata.
- **Typed parameters.** Rejected: the `call` step sends strings, and one check in the library gives the same safety with one wire type.
- **Functions that closed apps publish themselves.** Not used: they have no class and no result contract.

## Consequences

- A native app patch adds a service, a definition file and two generated files.
- A change to a function id breaks plans and memory that name it, so an id does not change after release.
- A task that no function does costs the same as before.
- The class of a function comes from the app, so a wrong class in a definition is a safety defect of that app.
  The tool refuses a class that does not agree with the words of the id.
