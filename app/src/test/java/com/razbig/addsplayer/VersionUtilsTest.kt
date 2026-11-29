package com.razbig.addsplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionUtilsTest {

    @Test
    fun testIsVersionNewer() {
        assertTrue(VersionUtils.isVersionNewer("1.0.0", "1.0.1"))
        assertTrue(VersionUtils.isVersionNewer("1.9.0", "1.10.0"))
        assertTrue(VersionUtils.isVersionNewer("1.0", "1.0.1"))
        assertTrue(VersionUtils.isVersionNewer("0.135", "1.0.0"))

        // 1C float truncation tests (0.14 means 0.140)
        assertTrue(VersionUtils.isVersionNewer("0.136", "0.14"))
        assertTrue(VersionUtils.isVersionNewer("0.136", "0.140"))
        assertFalse(VersionUtils.isVersionNewer("0.140", "0.14"))
        assertFalse(VersionUtils.isVersionNewer("0.141", "0.14"))
        assertFalse(VersionUtils.isVersionNewer("0.136", "0.13"))

        assertFalse(VersionUtils.isVersionNewer("1.0.0", "1.0.0"))
        assertFalse(VersionUtils.isVersionNewer("1.10.0", "1.9.0"))
        assertFalse(VersionUtils.isVersionNewer("2.0", "1.9.9"))
        assertFalse(VersionUtils.isVersionNewer("1.0.0", ""))
    }
}
