package lune.core.alarm

enum class Output { VIBRATE_ONLY, VIBRATE_HEADSET_SOUND, VIBRATE_SPEAKER_SOUND }

const val SOUND_AFTER_MS = 20_000L
const val SPEAKER_FALLBACK_AFTER_MS = 45_000L

/**
 * What the alarm should be doing [elapsedMs] after it started. Vibration always; sound joins after
 * 20 s, in the earbuds when connected, and moves to the speaker after 45 s or as soon as they disconnect.
 */
fun escalationAt(elapsedMs: Long, headsetConnected: Boolean): Output = when {
    elapsedMs < SOUND_AFTER_MS -> Output.VIBRATE_ONLY
    headsetConnected && elapsedMs < SPEAKER_FALLBACK_AFTER_MS -> Output.VIBRATE_HEADSET_SOUND
    else -> Output.VIBRATE_SPEAKER_SOUND
}
