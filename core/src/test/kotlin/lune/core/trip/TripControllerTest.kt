package lune.core.trip

import lune.core.place.Place
import lune.core.place.StationPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeScheduler : AlarmScheduler {
    val scheduled = mutableListOf<Long>()
    var cancels = 0
    override fun scheduleBackup(atMs: Long) { scheduled += atMs }
    override fun cancelBackup() { cancels++ }
}

class TripControllerTest {
    private val scheduler = FakeScheduler()
    private val started = mutableListOf<Place>()
    private var stops = 0
    private val remembered = mutableListOf<Place>()
    private val now = 5_000_000L
    private val controller = TripController(
        scheduler = scheduler,
        startService = { started += it },
        stopService = { stops++ },
        rememberPlace = { remembered += it },
        clock = { now },
    )
    private val school = StationPlace("s", "School", "S3")

    @Test
    fun startWithBackupSchedulesAlarmClock() {
        controller.start(school, backupMinutes = 25)
        assertEquals(listOf(now + 25 * 60_000L), scheduler.scheduled)
        assertEquals(listOf<Place>(school.copy(backupMinutes = 25)), started)
        assertEquals(listOf<Place>(school.copy(backupMinutes = 25)), remembered)
    }

    @Test
    fun startWithoutBackupSchedulesNothing() {
        controller.start(school, backupMinutes = null)
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(1, started.size)
        assertTrue(remembered.isEmpty())
    }

    @Test
    fun cancelCancelsBackupAndStopsService() {
        controller.start(school, 25)
        controller.publish(TripStatus(Phase.FINAL_LEG, 10, 3, false, false, null))
        controller.cancel()
        assertEquals(1, scheduler.cancels)
        assertEquals(1, stops)
        assertNull(controller.state.value)
    }

    @Test
    fun dismissCancelsBackupButKeepsServiceForWatching() {
        controller.start(school, 25)
        controller.dismissed()
        assertEquals(1, scheduler.cancels)
        assertEquals(0, stops)
    }

    @Test
    fun publishExposesStatus() {
        val s = TripStatus(Phase.ALARM, 2, 1, false, false, null)
        controller.publish(s)
        assertEquals(s, controller.state.value)
    }
}
