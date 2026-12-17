package com.hippo.ehviewer.desktop

import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun comparesVersionsNumerically() {
        assertTrue(UpdateChecker.compareVersions("0.2.1", "0.2.0") > 0)
        assertTrue(UpdateChecker.compareVersions("0.10.0", "0.9.9") > 0)
        assertTrue(UpdateChecker.compareVersions("1.0", "1.0.0") == 0)
        assertTrue(UpdateChecker.compareVersions("0.2.0", "0.2.1") < 0)
    }
}
