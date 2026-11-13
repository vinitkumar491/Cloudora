package com.cloudora

import com.cloudora.core.utils.FileSizeFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class FileSizeFormatterTest {

    @Test
    fun testZeroBytes() {
        assertEquals("0 B", FileSizeFormatter.format(0))
        assertEquals("0 GB", FileSizeFormatter.formatCompact(0))
    }

    @Test
    fun testMegabytesFormat() {
        val bytes = 15L * 1024L * 1024L
        assertEquals("15.0 MB", FileSizeFormatter.format(bytes))
    }

    @Test
    fun testGigabytesFormat() {
        val bytes = 45L * 1024L * 1024L * 1024L
        assertEquals("45.0 GB", FileSizeFormatter.format(bytes))
        assertEquals("45.0 GB", FileSizeFormatter.formatCompact(bytes))
    }
}

