package app.alamos.agent.domain.command

internal object SchemaFit {
    fun fits(node: Map<*, *>, value: Any?): Boolean {
        (node["anyOf"] as List<*>?)?.let { options -> return options.any { fits(it as Map<*, *>, value) } }
        if ("const" in node && node["const"] != value) return false
        (node["enum"] as List<*>?)?.let { if (value !in it) return false }
        return when (node["type"]) {
            "object" -> {
                val fields = value as? Map<*, *> ?: return false
                val properties = node["properties"] as Map<*, *>
                fields.keys.all { it in properties } &&
                    (node["required"] as List<*>? ?: emptyList<Any?>()).all { it in fields } &&
                    fields.all { (key, item) -> fits(properties[key] as Map<*, *>, item) }
            }
            "array" -> {
                val items = value as? List<*> ?: return false
                items.size >= ((node["minItems"] as Number?)?.toInt() ?: 0) && items.all { fits(node["items"] as Map<*, *>, it) }
            }
            "string" -> value is String
            "integer" -> value is Long || value is Int
            else -> false
        }
    }

    fun walk(node: Any?, visit: (Map<*, *>) -> Unit) {
        when (node) {
            is Map<*, *> -> {
                visit(node)
                node.values.forEach { walk(it, visit) }
            }
            is List<*> -> node.forEach { walk(it, visit) }
        }
    }
}
