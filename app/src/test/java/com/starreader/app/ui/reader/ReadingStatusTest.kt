package com.starreader.app.ui.reader

import org.junit.Assert.*
import org.junit.Test

class ReadingStatusTest {
    @Test fun batteryRespectsSystemScaleAndNeverInventsAReading() {
        assertEquals(50, batteryLevel(10, 20))
        assertEquals(100, batteryLevel(Int.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(0, batteryLevel(0, 100))
        assertNull(batteryLevel(-1, 100))
        assertNull(batteryLevel(100, 0))
        assertNull(batteryLevel(101, 100))
    }
}
