package app.alamos.agent.domain.command

internal object TypeRule {
    fun types(step: Step): Boolean = step is Step.Type || step is Step.TypeValue

    fun refuses(field: Element): Boolean = field.password
}
