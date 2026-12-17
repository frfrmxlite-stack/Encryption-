package com.example

import com.example.smali.SampleSmali
import com.example.smali.SmaliParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun parseUserMethodPoolSample() {
        val report = SmaliParser.parse(SampleSmali.USER_METHOD_POOL)
        assertEquals("MethodPool.java", report.sourceFile)
        assertTrue(report.isObfuscatedUnicode)
        assertTrue(report.isTruncated)
        assertTrue(report.methods.size >= 30)
        assertEquals(9, report.keyGroups.size)
        assertEquals(2, report.referencedPools.size)
    }
}
