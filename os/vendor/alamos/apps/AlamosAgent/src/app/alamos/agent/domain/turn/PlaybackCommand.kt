package app.alamos.agent.domain.turn

internal enum class PlaybackCommand {
    NEXT, PREVIOUS, PAUSE, RESUME;

    companion object {
        private val spaces = Regex("""\s+""")
        private val prefix = Regex("""^(?:(?:can|could|would) you )?(?:please )?""")
        private val next = Regex("""(?:(?:play|skip to|go to) )?(?:the )?next (?:song|track|music)|skip (?:the |this )?(?:song|track)""")
        private val previous = Regex("""(?:(?:play|go to) )?(?:the )?previous (?:song|track)""")
        private val pause = Regex("""pause (?:the |my )?(?:music|song|track|playback)""")
        private val resume = Regex("""resume (?:the |my )?(?:music|song|track|playback)""")

        fun from(text: String): PlaybackCommand? {
            val words = text.trim().trimEnd('.', '?', '!').lowercase().replace(',', ' ')
                .replace(spaces, " ").replaceFirst(prefix, "").removeSuffix(" please")
            return when {
                next.matches(words) -> NEXT
                previous.matches(words) -> PREVIOUS
                pause.matches(words) -> PAUSE
                resume.matches(words) -> RESUME
                else -> null
            }
        }
    }
}
