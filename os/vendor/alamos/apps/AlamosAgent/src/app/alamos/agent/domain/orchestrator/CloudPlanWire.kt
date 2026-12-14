package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.command.Key
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.Plan
import app.alamos.agent.domain.command.PlanWire

internal object CloudPlanWire {
    const val VERSION = 1

    fun decode(raw: Map<*, *>): Map<*, *>? {
        val version = raw[Key.VERSION]
        if (version != VERSION && version != VERSION.toLong()) return null
        return raw.toMutableMap().apply { put(Key.VERSION, Language.LAST_VERSION) }
    }

    fun encode(plan: Plan): Map<String, Any?>? {
        if (plan.version < Language.GRAPH_VERSION) return null
        return PlanWire.toWire(plan) + (Key.VERSION to VERSION)
    }
}
