package app.alamos.agent.domain.snapshot.state

data class InstalledApp(val packageName: String, val label: String, val categories: Set<String> = emptySet())
