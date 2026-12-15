package lune.core.trip

import kotlin.test.Test
import kotlin.test.assertEquals

/** Always high accuracy: balanced (Wi-Fi/cell) fixes on a train are too coarse for the 250 m filter. */
class LocationPolicyTest {
    @Test fun unknown() = assertEquals(LocationSpec(30_000, true), LocationPolicy.choose(null, false))
    @Test fun far() = assertEquals(LocationSpec(60_000, true), LocationPolicy.choose(900, false))
    @Test fun close() = assertEquals(LocationSpec(10_000, true), LocationPolicy.choose(300, false))
    @Test fun boundaryIsClose() = assertEquals(LocationSpec(10_000, true), LocationPolicy.choose(600, false))
    @Test fun lowBatteryClose() = assertEquals(LocationSpec(20_000, true), LocationPolicy.choose(120, true))
    @Test fun lowBatteryFar() = assertEquals(LocationSpec(120_000, true), LocationPolicy.choose(900, true))
    @Test fun lowBatteryUnknown() = assertEquals(LocationSpec(60_000, true), LocationPolicy.choose(null, true))
}
