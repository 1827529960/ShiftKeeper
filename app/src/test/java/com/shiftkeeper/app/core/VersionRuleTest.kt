package com.shiftkeeper.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本规则单元测试。
 *
 * 版本号形如 A.B.C.D：
 * - A.B.C.0 —— 正式版，普通用户可见
 * - A.B.C.D（D≠0）—— 内测版，只对内测用户可见
 */
class VersionRuleTest {

    @Test
    fun `解析四段版本号`() {
        assertEquals(4, VersionRule.parse("0.0.1.10").size)
        assertEquals(10, VersionRule.parse("0.0.1.10")[3])
        assertEquals(1, VersionRule.parse("0.0.1.10")[2])
    }

    @Test
    fun `解析时兼容 v 前缀`() {
        assertEquals(10, VersionRule.parse("v0.0.1.10")[3])
        assertEquals(10, VersionRule.parse("V0.0.1.10")[3])
    }

    @Test
    fun `三段版本号补齐为四段`() {
        // 0.0.2 视作 0.0.2.0，属于正式版
        assertEquals(0, VersionRule.parse("0.0.2")[3])
        assertTrue(VersionRule.isStable("0.0.2"))
        assertTrue(VersionRule.isStable("v0.0.2"))
    }

    @Test
    fun `D 不为 0 的是内测版`() {
        assertFalse(VersionRule.isStable("0.0.1.10"))
        assertFalse(VersionRule.isStable("0.0.1.1"))
        assertTrue(VersionRule.isStable("0.0.2.0"))
    }

    @Test
    fun `普通用户看不到内测版`() {
        assertFalse(VersionRule.isVisibleTo("0.0.1.10", beta = false))
        assertTrue(VersionRule.isVisibleTo("0.0.2.0", beta = false))
    }

    @Test
    fun `内测用户能看到所有版本`() {
        assertTrue(VersionRule.isVisibleTo("0.0.1.10", beta = true))
        assertTrue(VersionRule.isVisibleTo("0.0.2.0", beta = true))
    }

    @Test
    fun `版本比较`() {
        assertTrue(VersionRule.compare("0.0.2.0", "0.0.1.10") > 0)
        assertTrue(VersionRule.compare("0.0.1.11", "0.0.1.10") > 0)
        assertTrue(VersionRule.compare("0.1.0.0", "0.0.9.9") > 0)
        assertEquals(0, VersionRule.compare("0.0.1.10", "v0.0.1.10"))
        assertTrue(VersionRule.compare("0.0.1.9", "0.0.1.10") < 0)
    }

    @Test
    fun `普通用户只挑到最新的正式版`() {
        val versions = listOf(
            "v0.0.1.10", "v0.0.1.9", "v0.0.2.0", "v0.0.3.1", "v0.1.0.0"
        )
        // 普通用户看不到 v0.0.1.10 与 v0.0.3.1
        assertEquals("v0.1.0.0", VersionRule.pickLatest(versions, beta = false))
    }

    @Test
    fun `内测用户挑到绝对最新的版本`() {
        val versions = listOf(
            "v0.0.1.10", "v0.0.1.9", "v0.0.2.0", "v0.0.3.1", "v0.1.0.0"
        )
        assertEquals("v0.1.0.0", VersionRule.pickLatest(versions, beta = true))
    }

    @Test
    fun `普通用户在只有内测版时拿不到更新`() {
        // 服务端只有 v0.0.1.10 与 v0.0.1.11（都是内测版），普通用户都收不到
        val versions = listOf("v0.0.1.11", "v0.0.1.10")
        assertNull(VersionRule.pickLatest(versions, beta = false))
        // 内测用户则能拿到最新的那个
        assertEquals("v0.0.1.11", VersionRule.pickLatest(versions, beta = true))
    }

    @Test
    fun `普通用户能收到正式版`() {
        // 正式版与内测版混在一起时，普通用户只拿到正式版
        val versions = listOf("v0.0.2.1", "v0.0.2.0", "v0.0.1.11")
        assertEquals("v0.0.2.0", VersionRule.pickLatest(versions, beta = false))
    }

    @Test
    fun `没有可见版本时返回 null`() {
        assertNull(VersionRule.pickLatest(emptyList(), beta = false))
    }
}
