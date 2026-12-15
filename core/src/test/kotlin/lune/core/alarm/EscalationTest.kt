package lune.core.alarm

import lune.core.alarm.Output.VIBRATE_HEADSET_SOUND
import lune.core.alarm.Output.VIBRATE_ONLY
import lune.core.alarm.Output.VIBRATE_SPEAKER_SOUND
import kotlin.test.Test
import kotlin.test.assertEquals

class EscalationTest {
    @Test fun startVibrateOnlyNoHeadset() = assertEquals(VIBRATE_ONLY, escalationAt(0, false))
    @Test fun startVibrateOnlyHeadset() = assertEquals(VIBRATE_ONLY, escalationAt(0, true))
    @Test fun justBefore20s() = assertEquals(VIBRATE_ONLY, escalationAt(19_999, true))
    @Test fun at20sNoHeadset() = assertEquals(VIBRATE_SPEAKER_SOUND, escalationAt(20_000, false))
    @Test fun at20sHeadset() = assertEquals(VIBRATE_HEADSET_SOUND, escalationAt(20_000, true))
    @Test fun justBefore45sHeadset() = assertEquals(VIBRATE_HEADSET_SOUND, escalationAt(44_999, true))
    @Test fun at45sHeadsetFallsBackToSpeaker() = assertEquals(VIBRATE_SPEAKER_SOUND, escalationAt(45_000, true))
    @Test fun at45sNoHeadset() = assertEquals(VIBRATE_SPEAKER_SOUND, escalationAt(45_000, false))
    @Test fun headsetLostMidAlarm() = assertEquals(VIBRATE_SPEAKER_SOUND, escalationAt(30_000, false))
}
