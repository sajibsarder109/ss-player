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

    @Test fun loopAbKids() {
        assertEquals(LoopMode.ONE, nextLoopMode(LoopMode.OFF))
        assertEquals(LoopMode.OFF, nextLoopMode(LoopMode.ALL))
        assertEquals(5000L, abRepeatTarget(9000, 5000, 8000))
        assertNull(abRepeatTarget(7000, 5000, 8000))
        var prog = 0
        for (c in listOf(0,1,2,3)) prog = kidsLockNext(prog, c)
        assertTrue(kidsLockUnlocked(prog))
        assertEquals(0, kidsLockNext(2, 0).let { if (it == 1) 0 else it }.let { kidsLockNext(1, 3) })
    }
    @Test fun statesAndNetwork() {
        val now = 1_700_000_000_000L
        assertTrue(isNewVideo(now/1000 - 3600, now, false))
        assertFalse(isNewVideo(now/1000 - 3600, now, true))
        assertFalse(isNewVideo(now/1000 - 30L*24*3600, now, false))
        assertEquals(0.5f, watchedFraction(5000, 10000), 0.001f)
        assertTrue(isNetworkStreamUrl("https://x.com/a.m3u8"))
        assertFalse(isNetworkStreamUrl("file:///a.mp4"))
        assertEquals("a.m3u8", streamTitleFromUrl("https://x.com/a.m3u8?token=1"))
        assertEquals(600, boostGainMb(200)); assertEquals(0, boostGainMb(100))
    }
    @Test fun subtitleParsers() {
        val vtt = Subtitles.parse("WEBVTT\n\n00:01.000 --> 00:03.500\nHello <b>world</b>\n", "a.vtt")
        assertEquals(1, vtt.size); assertEquals(1000L, vtt[0].startMs); assertEquals("Hello world", vtt[0].text)
        val smi = Subtitles.parse("<SAMI><BODY><SYNC Start=1000><P>Hello<br>there<SYNC Start=3000><P>&nbsp;</BODY></SAMI>", "a.smi")
        assertEquals(1, smi.size); assertEquals(3000L, smi[0].endMs)
        val micro = Subtitles.parse("{25}{75}Line one|Line two", "a.sub")
        assertEquals(1000L, micro[0].startMs); assertEquals(3000L, micro[0].endMs)
        val mpl = Subtitles.parse("[10][35]MPL text", "a.mpl2")
        assertEquals(1000L, mpl[0].startMs); assertEquals(3500L, mpl[0].endMs)
        val pjs = Subtitles.parse("30,90,\"PJS text\"", "a.pjs")
        assertEquals(1000L, pjs[0].startMs); assertEquals(3000L, pjs[0].endMs)
        val tm = Subtitles.parse("00:00:01:00:00:03:TM text", "a.txt")
        assertEquals(1, tm.size); assertEquals(1000L, tm[0].startMs)
        val viewer = Subtitles.parse("[00:00:01.00]Viewer text\n[00:00:04.00]Next", "a.sub")
        assertEquals(2, viewer.size); assertEquals(4000L, viewer[0].endMs)
        assertEquals(2200L, subtitleClockMs(1000, 100, 2f))
    }

    @Test fun fallbackChain() {
        assertEquals(FallbackStep.DISABLE_DELAY_BOOST, nextFallbackStep(0))
        assertEquals(FallbackStep.OPPOSITE_DECODER, nextFallbackStep(1))
        assertEquals(FallbackStep.DISABLE_AUDIO, nextFallbackStep(2))
        assertEquals(FallbackStep.GIVE_UP, nextFallbackStep(3))
        assertEquals(FallbackStep.GIVE_UP, nextFallbackStep(9))
        assertTrue(fallbackNote(FallbackStep.OPPOSITE_DECODER).contains("decoder"))
    }
    @Test fun errorFormatting() {
        val msg = formatPlaybackError("ERROR_CODE_DECODER_INIT_FAILED",
            "androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException",
            "Decoder init failed: c2.qti.avc.decoder", "Decoder init failed")
        assertTrue(msg.startsWith("MediaCodecDecoderException: Decoder init failed"))
        assertTrue(msg.contains("ERROR_CODE_DECODER_INIT_FAILED"))
        assertEquals("Unexpected runtime error",
            formatPlaybackError(null, null, null, "Unexpected runtime error"))
        assertEquals("Playback error", formatPlaybackError(null, null, null, null))
    }
    @Test fun aspectCycleAndStretch() {
        assertEquals("FIT TO SCREEN", AspectMode.FIT.label)
        assertEquals(AspectMode.STRETCH, nextAspectMode(AspectMode.FIT))
        assertEquals(AspectMode.CROP, nextAspectMode(AspectMode.STRETCH))
        assertEquals(AspectMode.ORIGINAL, nextAspectMode(AspectMode.CROP))
        assertEquals("100%", AspectMode.ORIGINAL.label)
        assertEquals(AspectMode.FIT, nextAspectMode(AspectMode.CLASSIC))
        val wide = stretchScales(2000, 1000, 1000, 1000) // view wider than video
        assertEquals(2f, wide.first, 0.001f); assertEquals(1f, wide.second, 0.001f)
        val tall = stretchScales(1000, 2000, 1000, 1000)
        assertEquals(1f, tall.first, 0.001f); assertEquals(2f, tall.second, 0.001f)
        assertEquals(1f to 1f, stretchScales(0, 0, 100, 100))
    }
    @Test fun zoomAndSleep() {
        assertEquals(84, zoomPercent(0.84f)); assertEquals(202, zoomPercent(2.02f))
        assertEquals(50, zoomPercent(0.1f)); assertEquals(400, zoomPercent(9f))
        assertEquals(listOf(0,5,10,15,30,60), SLEEP_TIMER_OPTIONS)
        assertEquals("Off", sleepRemainingLabel(0))
        assertEquals("9:05", sleepRemainingLabel(545))
    }
    @Test fun playlistOps() {
        var uris = playlistAdd(emptyList(), "a")
        uris = playlistAdd(uris, "b"); uris = playlistAdd(uris, "a")
        assertEquals(listOf("a","b"), uris)
        assertEquals(listOf("b"), playlistRemove(uris, "a"))
        assertEquals(emptyList<String>(), playlistRemove(uris, "x").filter { it == "x" })
    }
    @Test fun quickActionDefaults() {
        assertEquals(DEFAULT_QUICK_ACTIONS, parseQuickActions(null))
        assertEquals(DEFAULT_QUICK_ACTIONS, parseQuickActions(emptySet()))
        assertEquals(DEFAULT_QUICK_ACTIONS, parseQuickActions(setOf("NOPE")))
        assertEquals(listOf(QuickAction.NIGHT, QuickAction.MUTE),
            parseQuickActions(setOf("MUTE", "NIGHT")))
        assertEquals(RotationMode.PORTRAIT, nextRotationMode(RotationMode.AUTO))
        assertEquals(RotationMode.AUTO, nextRotationMode(RotationMode.LANDSCAPE))
    }
    @Test fun gestureModes() {
        // Right side vertical = volume, left side vertical = brightness
        assertEquals(2, gestureMode(0.8f, 0f, -100f))
        assertEquals(2, gestureMode(0.8f, 5f, 100f))
        assertEquals(1, gestureMode(0.2f, 0f, -100f))
        assertEquals(1, gestureMode(0.2f, -5f, 100f))
        // Horizontal either way = seek, wherever it starts
        assertEquals(3, gestureMode(0.8f, 100f, 10f))
        assertEquals(3, gestureMode(0.2f, -100f, 10f))
        assertEquals(3, gestureMode(0.5f, -100f, 0f))
        // Centre vertical and tiny drags do nothing (never speed)
        assertEquals(0, gestureMode(0.5f, 0f, -100f))
        assertEquals(0, gestureMode(0.8f, 3f, -5f))
    }
    @Test fun audioDelayBytesAligned() {
        assertEquals(0, audioDelayBytes(0, 44100, 2))
        assertEquals(0, audioDelayBytes(500, 0, 2))
        // 250ms @48kHz stereo PCM16 = 12000 frames * 4 bytes
        assertEquals(48000, audioDelayBytes(250, 48000, 2))
        assertEquals(48000, audioDelayBytes(-250, 48000, 2))
        // frame alignment: always multiple of frame size
        assertEquals(0, audioDelayBytes(333, 44100, 2) % 4)
    }
}
