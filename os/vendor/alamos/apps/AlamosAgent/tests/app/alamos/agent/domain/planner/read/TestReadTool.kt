package app.alamos.agent.domain.planner.read

internal fun readTool(
    name: String,
    arguments: List<Argument> = emptyList(),
    example: String = "{}",
    maxResultCharacters: Int = 100,
    whenEmpty: String = "none",
    whenCut: String = "Ask for less data.",
    read: (Arguments) -> List<String>,
) = ReadTool(name, "d", arguments, example, maxResultCharacters, whenEmpty, whenCut) { read(it).asSequence() }
