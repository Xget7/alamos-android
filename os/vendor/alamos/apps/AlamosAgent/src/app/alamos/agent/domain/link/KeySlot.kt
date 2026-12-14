package app.alamos.agent.domain.link

enum class KeySlot(val file: String, val alias: String) {
    PLANNER("planner-key.sealed", "alamos_planner_key"),
    JEV("jev-key.sealed", "alamos_jev_key"),
}
