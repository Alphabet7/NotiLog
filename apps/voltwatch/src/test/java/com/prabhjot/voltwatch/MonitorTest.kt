package com.prabhjot.voltwatch

import org.junit.Assert.*
import org.junit.Test

class MonitorTest {
    @Test fun alertSteps() {
        assertEquals(0, tierOf(0.05)); assertEquals(0, tierOf(7.9992)); assertEquals(1, tierOf(9.99999999)); assertEquals(1, tierOf(10.0))
        assertEquals(3, tierOf(39.9)); assertEquals(5, tierOf(80.0))
    }

    @Test fun biggerSalesBuzzHarder() {
        assertArrayEquals(longArrayOf(0, 60), buzz(0))
        assertArrayEquals(longArrayOf(0, 114, 90, 114), buzz(3))
        assertEquals(6, buzz(5).size)
    }

    @Test fun formatting() {
        assertEquals("<0.1%", percent(0.05)); assertEquals("8%", percent(7.9992)); assertEquals("12.5%", percent(12.5))
        assertEquals("$242.33", money(24233.0))
    }

    @Test fun linksAlwaysGoToTheCanadianWarehouse() {
        packs.forEach { assertTrue(it.url().contains("/ca-warehouse/") && it.url().endsWith("?variant=${it.id}&country=CA")) }
    }
}
