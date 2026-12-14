package app.alamos.agent.domain.snapshot.text

import app.alamos.agent.domain.snapshot.state.DeviceState
import app.alamos.agent.domain.snapshot.state.InstalledApp

internal object StableBlock {
    fun render(state: DeviceState): String = buildString {
        append(SnapshotText.APPS_OPEN).append('\n')
        for (app in state.apps.sortedBy { it.packageName }) {
            append(line(app)).append('\n')
        }
        append(SnapshotText.APPS_CLOSE).append('\n')
        val region = state.region
        append(SnapshotText.REGION_LOCALE).append(UntrustedText.quote(region.locale))
        append(SnapshotText.REGION_TIME_ZONE).append(UntrustedText.quote(region.timeZone))
        append(SnapshotText.REGION_END)
    }

    fun line(app: InstalledApp): String =
        UntrustedText.name(app.packageName) + ' ' + UntrustedText.quote(app.label)
}
