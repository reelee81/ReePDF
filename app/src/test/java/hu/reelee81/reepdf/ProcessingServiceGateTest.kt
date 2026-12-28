package hu.reelee81.reepdf

import android.app.NotificationManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessingServiceGateTest {
    @Test
    fun notificationsAreOnOnlyWithTheAppAndTheChannelEnabled() {
        assertTrue(ProcessingServiceGate.notificationsOn(true, NotificationManager.IMPORTANCE_DEFAULT))
        assertTrue(ProcessingServiceGate.notificationsOn(true, NotificationManager.IMPORTANCE_LOW))
        assertFalse(ProcessingServiceGate.notificationsOn(true, NotificationManager.IMPORTANCE_NONE))
        assertFalse(ProcessingServiceGate.notificationsOn(false, NotificationManager.IMPORTANCE_DEFAULT))
    }

    @Test
    fun aChannelNotCreatedYetFollowsTheAppSetting() {
        assertTrue(ProcessingServiceGate.notificationsOn(true, null))
        assertFalse(ProcessingServiceGate.notificationsOn(false, null))
    }

    @Test
    fun aNewServiceStartsOnlyFromAShownScreen() {
        assertTrue(ProcessingServiceGate.maySend(running = false, screenShown = true) { true })
        assertTrue(ProcessingServiceGate.maySend(running = true, screenShown = false) { true })
        assertFalse(ProcessingServiceGate.maySend(running = false, screenShown = false) { true })
    }

    @Test
    fun withoutNotificationsNothingIsSent() {
        assertFalse(ProcessingServiceGate.maySend(running = false, screenShown = true) { false })
        assertFalse(ProcessingServiceGate.maySend(running = true, screenShown = true) { false })
    }

    @Test
    fun theNotificationSettingIsNotReadWhenNothingMaySend() {
        var asked = false
        ProcessingServiceGate.maySend(running = false, screenShown = false) { asked = true; true }
        assertFalse(asked)
    }
}
