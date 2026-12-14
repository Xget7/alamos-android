package app.alamos.agent.domain.executor

internal enum class TaskConsent {
    NONE,
    ORDER_OR_PAY;

    val coversIrreversible: Boolean get() = this != NONE

    val coversOrderOrPay: Boolean get() = this == ORDER_OR_PAY
}
