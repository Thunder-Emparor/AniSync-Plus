package com.anisync.android.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionCompareTest {

    @Test
    fun prereleaseUpgradesToStableRelease() {
        assertTrue(isNewerVersion("v0.1.0", "0.1.0-beta"))
        assertFalse(isNewerVersion("v0.1.0-beta", "0.1.0"))
    }

    @Test
    fun prereleaseProgressionFollowsSemverStageAndNumber() {
        assertTrue(isNewerVersion("v0.1.0-beta", "0.1.0-alpha"))
        assertTrue(isNewerVersion("v0.1.0-beta.2", "0.1.0-beta"))
        assertTrue(isNewerVersion("v0.1.0-rc.1", "0.1.0-beta.5"))
        assertTrue(isNewerVersion("v0.2.0-beta", "0.1.0-beta"))
    }

    @Test
    fun sameVersionReturnsFalse() {
        assertFalse(isNewerVersion("v0.1.0-beta", "0.1.0-beta"))
        assertEquals(1000, parseSemVerCode("v0.1.0-beta"))
    }
}
