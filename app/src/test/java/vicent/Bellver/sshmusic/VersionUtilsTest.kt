package vicent.Bellver.sshmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vicent.Bellver.sshmusic.update.displayVersion
import vicent.Bellver.sshmusic.update.isNewerVersion

class VersionUtilsTest {

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(isNewerVersion("2.2", "2.1"))
        assertTrue(isNewerVersion("v2.10", "2.9"))
        assertTrue(isNewerVersion("2.2.1", "2.2"))
        assertFalse(isNewerVersion("2.2", "2.2"))
        assertFalse(isNewerVersion("2.1", "2.2"))
        assertFalse(isNewerVersion("v2.2", "2.2"))
    }

    @Test
    fun stripsLeadingVFromTag() {
        assertEquals("2.2", displayVersion("v2.2"))
        assertEquals("2.2", displayVersion("2.2"))
        assertEquals("2.2", displayVersion(" V2.2 "))
    }
}
