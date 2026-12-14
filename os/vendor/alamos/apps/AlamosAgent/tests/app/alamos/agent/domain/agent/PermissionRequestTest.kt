package app.alamos.agent.domain.agent

import app.alamos.agent.domain.snapshot.state.InstalledApp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PermissionRequestTest {
    @Test fun `parse explicit requests and decline guesses`() {
        assertEquals(PermissionRequest("WhatsApp", "android.permission.RECORD_AUDIO", true),
            PermissionRequest.parse("Dale acceso al micrófono a WhatsApp."))
        assertEquals(PermissionRequest("Maps", "android.permission.ACCESS_COARSE_LOCATION", true),
            PermissionRequest.parse("Allow Maps to use my location"))
        assertEquals(PermissionRequest("org.example", "android.permission.READ_CALENDAR", false),
            PermissionRequest.parse("Revoke android.permission.READ_CALENDAR from org.example"))
        assertEquals(PermissionRequest.settings, PermissionRequest.parse("Manage app permissions"))
        assertEquals(PermissionRequest.clarify, PermissionRequest.parse("Give all permissions to Maps"))
        assertNull(PermissionRequest.parse("Do not grant camera to Example"))
        assertNull(PermissionRequest.parse("grant microphone to Example\nrevoke contacts from Example"))
        assertNull(PermissionRequest.parse("Call Casey on WhatsApp"))
    }

    @Test fun `duplicate labels and near matches cannot select a package`() {
        val request = requireNotNull(PermissionRequest.parse("Grant camera to Maps"))
        val apps = listOf(InstalledApp("org.maps", "Maps"), InstalledApp("net.maps", "Maps"))
        assertNull(request.resolve(apps))
        assertNull(request.copy(app = "Map").resolve(apps))
        assertEquals("org.maps", request.copy(app = "org.maps").resolve(apps))
    }
}
