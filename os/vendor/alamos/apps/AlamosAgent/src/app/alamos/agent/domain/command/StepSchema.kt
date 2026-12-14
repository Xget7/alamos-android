package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.SchemaWords as S

internal object ClaudeSchema {
    val plan: Map<String, Any?> = plan(Language.FIRST_VERSION)

    fun plan(version: Int): Map<String, Any?> = StepSchema.closed(
        linkedMapOf<String, Any?>(Key.VERSION to linkedMapOf(S.TYPE to S.INTEGER, S.CONST to version)) +
            (if (version >= Language.GRAPH_VERSION) mapOf(Key.TASK to StepSchema.text()) else emptyMap()) +
            linkedMapOf(Key.STEPS to linkedMapOf(
                S.TYPE to S.ARRAY,
                S.ITEMS to StepSchema.anyOf(StepSchema.steps(Writer.CLOUD, version)),
                S.MIN_ITEMS to Limits.MIN_STEPS,
            )),
    )
}

internal object StepSchema {
    fun steps(writer: Writer, version: Int = Language.FIRST_VERSION, keep: (Verb) -> Boolean = { true }): List<Map<String, Any?>> =
        fields(writer, version).filterKeys(keep).map { (verb, fields) ->
            closed(linkedMapOf<String, Any?>(Key.DO to linkedMapOf(S.TYPE to S.STRING, S.CONST to verb.wire)) + fields)
        }

    fun fields(writer: Writer, version: Int): Map<Verb, Map<String, Any?>> {
        val packageName = text()
        val at = anyOf(listOf(linkedMapOf<String, Any?>(S.TYPE to S.INTEGER), text()))
        val goals = GoalKind.forVersion(version).map { kind -> closed(linkedMapOf(kind.wire to text())) } + listOfNotNull(
            closed(linkedMapOf(GoalKind.SHOWN.wire to text(), Key.AS to choice(Role.entries.map { it.wire }), Key.IN to text()))
                .takeIf { version >= Language.GRAPH_VERSION && writer == Writer.CLOUD },
        )
        val values = mapOf(
            Key.APP to packageName,
            Key.AT to at,
            Key.GOAL to anyOf(goals),
            Key.TEXT to text(),
            Key.DIRECTION to choice(ScrollDirection.entries.map { it.wire }),
            Key.WHY to choice(Cause.forVersion(version).map { it.wire }),
            Key.ID to text(),
            Key.SCREEN to text(),
            Key.AFTER to linkedMapOf(S.TYPE to S.ARRAY, S.ITEMS to text()),
            Key.PURPOSE to text(),
            Key.FUNCTION to text(),
            Key.ARGS to linkedMapOf(S.TYPE to S.ARRAY, S.ITEMS to closed(linkedMapOf(Key.NAME to text(), Key.TEXT to text()))),
            Key.TOWARD to choice(SwipeDirection.entries.map { it.wire }),
            Key.TO to at,
            Key.LEVEL to linkedMapOf(S.TYPE to S.INTEGER),
            Key.KEY to choice(DeviceKey.entries.map { it.wire }),
        ) + ResultKind.entries.associate { it.key to text() }
        return Verb.forVersion(version).filter { writer in it.writers }.associateWithTo(linkedMapOf()) { verb ->
            verb.keys(version, writer).drop(1).associateWithTo(linkedMapOf<String, Any?>()) { key ->
                when {
                    verb.requiresShownGoal(key) -> closed(linkedMapOf(GoalKind.SHOWN.wire to text()))
                    key == Key.CLASS -> choice(verb.classes.map { it.wire })
                    else -> values.getValue(key)
                }
            }
        }
    }

    fun closed(properties: Map<String, Any?>): Map<String, Any?> = linkedMapOf(
        S.TYPE to S.OBJECT,
        S.PROPERTIES to properties,
        S.REQUIRED to properties.keys.toList(),
        S.ADDITIONAL_PROPERTIES to false,
    )

    fun anyOf(options: List<Map<String, Any?>>): Map<String, Any?> = linkedMapOf(S.ANY_OF to options)

    fun text(): Map<String, Any?> = linkedMapOf(S.TYPE to S.STRING)

    private fun choice(values: List<String>): Map<String, Any?> = linkedMapOf(S.TYPE to S.STRING, S.ENUM to values)
}
