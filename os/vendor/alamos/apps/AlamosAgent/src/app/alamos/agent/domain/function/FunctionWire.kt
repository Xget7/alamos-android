package app.alamos.agent.domain.function

internal object FunctionField {
    const val FUNCTIONS = "functions"
    const val APP = "app"
    const val FOR = "for"
    const val LABEL = "label"
    const val ID = "id"
    const val CLASS = "class"
    const val SHOWS = "shows"
    const val DOES = "does"
    const val PARAMS = "params"
    const val NAME = "name"
    const val REQUIRED = "required"
}

internal object FunctionWire {
    fun list(functions: List<PublishedFunction>): List<Map<String, Any?>> = functions.mapNotNull(::entry)

    private fun entry(function: PublishedFunction): Map<String, Any?>? {
        val alamosClass = function.alamosClass?.takeIf { function.standard != null } ?: return null
        return buildMap {
            put(FunctionField.APP, function.name.app)
            if (function.target != function.name.app) put(FunctionField.FOR, function.target)
            put(FunctionField.LABEL, function.label)
            put(FunctionField.ID, function.name.function)
            put(FunctionField.CLASS, alamosClass.wire)
            if (function.shows) put(FunctionField.SHOWS, true)
            put(FunctionField.DOES, function.does)
            put(FunctionField.PARAMS, function.parameters.map {
                mapOf(FunctionField.NAME to it.name, FunctionField.REQUIRED to it.required, FunctionField.DOES to it.does)
            })
        }
    }
}
