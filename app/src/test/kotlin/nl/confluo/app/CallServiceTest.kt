package nl.confluo.app

import android.Manifest
import android.content.Intent
import android.content.pm.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CallServiceTest {
    @Test fun runsDuringACallAndStopsAfterIt() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        CallService.start(app, "DISCORD", video = true)
        val started: Intent = shadowOf(app).nextStartedService
        val service = Robolectric.buildService(CallService::class.java, started).create().startCommand(0, 1)
        assertNotNull(shadowOf(service.get()).lastForegroundNotification)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA, service.get().foregroundServiceType)

        CallService.end(app)
        service.withIntent(shadowOf(app).nextStartedService).startCommand(0, 2)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }
}
