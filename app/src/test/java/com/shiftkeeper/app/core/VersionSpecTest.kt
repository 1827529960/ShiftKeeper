package com.shiftkeeper.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** 版本码公式回归：versionCode = A*10000000 + B*100000 + C*1000 + D */
class VersionSpecTest {
    @Test
    fun versionCode_formula() {
        assertEquals(100000, VersionSpec.toVersionCode("0.1.0.0"))
        assertEquals(100001, VersionSpec.toVersionCode("0.1.0.1"))
        assertEquals(101000, VersionSpec.toVersionCode("0.1.1.0"))
        assertEquals(101001, VersionSpec.toVersionCode("0.1.1.1"))
        assertEquals(102000, VersionSpec.toVersionCode("0.1.2.0"))
        assertEquals(200000, VersionSpec.toVersionCode("0.2.0.0"))
        assertEquals(10000000, VersionSpec.toVersionCode("1.0.0.0"))
        assertEquals(1030, VersionSpec.toVersionCode("0.0.1.30"))
    }

    @Test
    fun buildConfig_matches_formula() {
        assertEquals(VersionSpec.toVersionCode(VersionSpec.VERSION_NAME), VersionSpec.VERSION_CODE)
        assertEquals("0.1.2.0", VersionSpec.VERSION_NAME)
    }
}
