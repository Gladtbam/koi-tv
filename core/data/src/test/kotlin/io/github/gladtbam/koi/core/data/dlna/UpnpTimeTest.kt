package io.github.gladtbam.koi.core.data.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpnpTimeTest {

    @Test
    fun `写成时分秒`() {
        assertEquals("00:00:00", UpnpTime.format(0))
        assertEquals("00:00:00", UpnpTime.format(-5))
        assertEquals("01:02:03", UpnpTime.format(3_723_999))
        assertEquals("100:00:00", UpnpTime.format(360_000_000))
    }

    @Test
    fun `读规范里的写法`() {
        assertEquals(3_723_000L, UpnpTime.parse("1:02:03"))
        assertEquals(3_723_000L, UpnpTime.parse(" 01:02:03 "))
        assertEquals(3_723_500L, UpnpTime.parse("1:02:03.5"))
        assertEquals(3_723_123L, UpnpTime.parse("1:02:03.123456"))
        assertEquals(3_723_500L, UpnpTime.parse("1:02:03.1/2"))
        assertEquals(3_723_000L, UpnpTime.parse("1:02:03."))
    }

    @Test
    fun `也认只有分秒、只有秒数的`() {
        assertEquals(123_000L, UpnpTime.parse("02:03"))
        assertEquals(5_400_000L, UpnpTime.parse("90:00"))
        assertEquals(95_250L, UpnpTime.parse("95.25"))
    }

    @Test
    fun `认不出的返回 null`() {
        listOf(
            "", "abc", "NOT_IMPLEMENTED", "-1:00:00", "1:60:00", "1:00:60", "1::3", "1:2:3:4", "1:2:3.1/0", "1:2:3.x",
            "99999999:00:00", "１:00:00",
        )
            .forEach { assertNull(it, UpnpTime.parse(it)) }
    }
}
