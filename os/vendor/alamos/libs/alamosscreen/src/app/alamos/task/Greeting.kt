package app.alamos.task

enum class DayPart { MORNING, AFTERNOON, EVENING }

const val MORNING_FROM = 5
const val AFTERNOON_FROM = 12
const val EVENING_FROM = 18

fun dayPartOf(hour: Int): DayPart = when (hour) {
    in MORNING_FROM until AFTERNOON_FROM -> DayPart.MORNING
    in AFTERNOON_FROM until EVENING_FROM -> DayPart.AFTERNOON
    else -> DayPart.EVENING
}
