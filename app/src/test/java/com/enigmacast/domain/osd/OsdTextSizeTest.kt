package com.enigmacast.domain.osd

import org.junit.Assert.assertEquals
import org.junit.Test

class OsdTextSizeTest {
    @Test
    fun normalIsTheDefaultAndDoesNotScale() {
        assertEquals(OsdTextSize.NORMAL, OsdTextSize.sanitize(0))
        assertEquals(1f, OsdTextSize.factor(OsdTextSize.NORMAL))
    }

    @Test
    fun largeIsItsOwnStep() {
        assertEquals(OsdTextSize.LARGE, OsdTextSize.sanitize(1))
        assertEquals(OsdTextSize.LARGE_FACTOR, OsdTextSize.factor(OsdTextSize.LARGE))
        assert(OsdTextSize.LARGE_FACTOR > 1f)
    }

    @Test
    fun unknownValuesStayNormal() {
        assertEquals(OsdTextSize.NORMAL, OsdTextSize.sanitize(-1))
        assertEquals(OsdTextSize.NORMAL, OsdTextSize.sanitize(2))
        assertEquals(1f, OsdTextSize.factor(9))
    }
}
