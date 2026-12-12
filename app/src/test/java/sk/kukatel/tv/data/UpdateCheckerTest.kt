package sk.kukatel.tv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun comparesVersionsNumerically() {
        assertTrue(isNewerVersion("v1.10.0", "1.9.2"))
        assertTrue(isNewerVersion("0.2", "0.1.9"))
        assertTrue(isNewerVersion("1.0.1", "1.0"))
        assertFalse(isNewerVersion("1.0.0", "1.0"))
        assertFalse(isNewerVersion("v0.1.0", "0.1.0"))
        assertFalse(isNewerVersion("0.1.0", "0.2.0"))
    }

    @Test
    fun ignoresPreReleaseSuffixAndGarbage() {
        assertFalse(isNewerVersion("1.0.0-beta", "1.0.0"))
        assertTrue(isNewerVersion("2.0.0-rc1", "1.9.9"))
        assertFalse(isNewerVersion("nightly", "0.1.0"))
    }
}
