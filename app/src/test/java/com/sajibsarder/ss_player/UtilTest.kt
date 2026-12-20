package com.sajibsarder.ss_player
import org.junit.Assert.*
import org.junit.Test
class UtilTest {
    @Test fun duration() {
        assertEquals("0:00", formatDuration(0)); assertEquals("1:05", formatDuration(65_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }
    @Test fun versions() {
        assertTrue(isNewerVersion("v1.1.0", "1.0.0")); assertFalse(isNewerVersion("1.0.0", "1.0.0"))
        assertTrue(compareVersions("1.10.0", "1.9.9") > 0)
    }
    @Test fun gestures() {
        assertEquals(60_000L, seekDeltaMs(100f, 1000f, 600_000))
        assertEquals(0.75f, levelFromDrag(0.5f, -250f, 1000f), 0.001f)
        assertEquals(1f, levelFromDrag(0.9f, -500f, 1000f), 0.001f)
    }
    @Test fun badges() {
        assertEquals("1080p", resolutionBadge(1920,1080)); assertEquals("4K", resolutionBadge(3840,2160))
        assertEquals("1.5x", speedLabel(1.5f)); assertEquals("2x", speedLabel(2f))
    }
}
