package lune.core.delay

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DelayParserTest {
    private val json = javaClass.getResource("/prim-stop-monitoring.json")!!.readText()
    private val now = Instant.parse("2026-11-25T08:00:00Z")

    @Test fun minimumOfNextThree() = assertEquals(60, DelayParser.delaySeconds(json, "C01742", now))
    @Test fun otherLine() = assertNull(DelayParser.delaySeconds(json, "C01729", now))
    @Test fun malformed() = assertNull(DelayParser.delaySeconds("{not json", "C01742", now))
    @Test fun wrongShape() = assertNull(DelayParser.delaySeconds("""{"Siri":42}""", "C01742", now))
    @Test fun allInPast() = assertNull(DelayParser.delaySeconds(json, "C01742", Instant.parse("2026-11-25T10:00:00Z")))
    @Test fun lineRefForLetter() = assertEquals("C01742", DelayParser.lineRefFor("A"))
}
