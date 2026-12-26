package com.sajibsarder.ss_player

import kotlin.math.abs
import kotlin.math.roundToLong

const val APP_VERSION = "1.2.1"

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
fun formatBytes(b: Long): String {
    if (b < 1024) return "$b B"
    val units = arrayOf("KB","MB","GB","TB"); var v = b.toDouble()/1024; var i=0
    while (v >= 1024 && i < units.size-1) { v/=1024; i++ }
    return "%.1f %s".format(v, units[i])
}
fun parseVersion(v: String): List<Int> =
    v.trim().removePrefix("v").split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
fun compareVersions(a: String, b: String): Int {
    val x = parseVersion(a); val y = parseVersion(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = (x.getOrElse(i){0}).compareTo(y.getOrElse(i){0})
        if (d != 0) return d
    }
    return 0
}
fun isNewerVersion(remote: String, current: String) = compareVersions(remote, current) > 0

/** Horizontal drag -> seek delta ms. Full width = up to 10 min for long videos. */
fun seekDeltaMs(dxPx: Float, widthPx: Float, durationMs: Long): Long {
    if (widthPx <= 0 || durationMs <= 0) return 0
    val span = minOf(durationMs, 600_000L)
    return (dxPx / widthPx * span).roundToLong()
}
/**
 * Player swipe mode, decided once the drag direction is clear:
 * 0 = undecided/none, 1 = brightness (left side vertical),
 * 2 = volume (right side vertical), 3 = seek (horizontal, either way).
 * Speed is never a swipe; it is the 1X button only.
 */
fun gestureMode(startXFraction: Float, totalDx: Float, totalDy: Float): Int {
    val adx = kotlin.math.abs(totalDx); val ady = kotlin.math.abs(totalDy)
    if (maxOf(adx, ady) < 24f) return 0
    if (adx > ady) return 3
    return when {
        startXFraction < 0.4f -> 1
        startXFraction > 0.6f -> 2
        else -> 0
    }
}
/** Vertical drag fraction -> new level 0..1 (drag up increases). */
fun levelFromDrag(start: Float, dyPx: Float, heightPx: Float): Float {
    if (heightPx <= 0) return start
    return (start - dyPx / heightPx).coerceIn(0f, 1f)
}
fun resolutionBadge(w: Int, h: Int): String {
    val s = minOf(w, h)
    return when {
        s >= 2160 -> "4K"; s >= 1440 -> "1440p"; s >= 1080 -> "1080p"
        s >= 720 -> "720p"; s >= 480 -> "480p"; s > 0 -> "${s}p"; else -> ""
    }
}
fun clampSpeed(s: Float) = s.coerceIn(0.25f, 4f)
fun speedLabel(s: Float): String =
    if (abs(s - s.toInt()) < 0.01f) "${s.toInt()}x" else "${"%.2f".format(s).trimEnd('0').trimEnd('.')}x"

enum class LoopMode { OFF, ONE, ALL }
fun nextLoopMode(m: LoopMode) = when (m) { LoopMode.OFF -> LoopMode.ONE; LoopMode.ONE -> LoopMode.ALL; LoopMode.ALL -> LoopMode.OFF }

/** A-B repeat: returns seek target when position passes B, else null. */
fun abRepeatTarget(positionMs: Long, aMs: Long, bMs: Long): Long? =
    if (aMs >= 0 && bMs > aMs && positionMs >= bMs) aMs else null

/** Kids Lock: corners tapped clockwise TL(0) -> TR(1) -> BR(2) -> BL(3). */
fun kidsLockNext(progress: Int, corner: Int): Int = when {
    progress == 0 && corner == 0 -> 1
    corner == progress -> progress + 1
    corner == 0 -> 1
    else -> 0
}
fun kidsLockUnlocked(progress: Int) = progress >= 4

fun isNewVideo(dateModifiedSec: Long, nowMs: Long, watched: Boolean): Boolean =
    !watched && dateModifiedSec > 0 && nowMs - dateModifiedSec * 1000 < 7L * 24 * 3600_000

fun watchedFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

fun isNetworkStreamUrl(url: String): Boolean {
    val u = url.trim().lowercase()
    return (u.startsWith("http://") || u.startsWith("https://")) && u.length > 10
}
fun streamTitleFromUrl(url: String): String =
    url.trim().substringBefore('?').substringAfterLast('/').ifBlank { "Network stream" }

/** Volume boost percent (100..200) -> LoudnessEnhancer gain in millibels. */
fun boostGainMb(percent: Int): Int =
    ((percent.coerceIn(100, 200) - 100) * 6) // +100% ~= +600 mB

val THEME_NAMES = listOf("Ocean Glass", "Violet Glass", "Teal Glass", "Sunset Glass", "Light Glass")

/** Frame-aligned PCM16 byte count for an audio delay offset. */
fun audioDelayBytes(delayMs: Long, sampleRate: Int, channelCount: Int): Int {
    if (delayMs == 0L || sampleRate <= 0 || channelCount <= 0) return 0
    val frames = kotlin.math.abs(delayMs) * sampleRate / 1000
    return (frames * channelCount * 2).toInt()
}

enum class FallbackStep { DISABLE_DELAY_BOOST, OPPOSITE_DECODER, DISABLE_AUDIO, GIVE_UP }

/** Bounded playback-error fallback chain: each step tried at most once. */
fun nextFallbackStep(stage: Int): FallbackStep = when (stage) {
    0 -> FallbackStep.DISABLE_DELAY_BOOST
    1 -> FallbackStep.OPPOSITE_DECODER
    2 -> FallbackStep.DISABLE_AUDIO
    else -> FallbackStep.GIVE_UP
}

fun fallbackNote(step: FallbackStep): String = when (step) {
    FallbackStep.DISABLE_DELAY_BOOST -> "Retrying without audio delay/boost…"
    FallbackStep.OPPOSITE_DECODER -> "Retrying with other decoder…"
    FallbackStep.DISABLE_AUDIO -> "Retrying without audio track…"
    FallbackStep.GIVE_UP -> ""
}

/** Detail-first playback error: exact cause before the generic message. */
fun formatPlaybackError(
    errorCodeName: String?, causeClass: String?, causeMessage: String?, message: String?
): String {
    val detail = listOfNotNull(
        causeClass?.substringAfterLast('.')?.takeIf { it.isNotBlank() },
        causeMessage?.takeIf { it.isNotBlank() }
    ).joinToString(": ")
    val head = detail.ifBlank { message?.takeIf { it.isNotBlank() } ?: "Playback error" }
    val code = errorCodeName?.takeIf { it.isNotBlank() }
    return if (code != null && !head.contains(code)) "$head\n($code)" else head
}


// ---- v1.2.0 pure logic ----

/** Aspect modes in cycle order; labels shown in the HUD exactly as written. */
enum class AspectMode(val label: String) {
    FIT("FIT TO SCREEN"), STRETCH("STRETCH"), CROP("CROP"),
    ORIGINAL("100%"), FILL("FILL"), WIDE("16:9"), CLASSIC("4:3")
}
fun nextAspectMode(m: AspectMode): AspectMode =
    AspectMode.values()[(m.ordinal + 1) % AspectMode.values().size]

/** Non-uniform scale that stretches FIT content to fill the view exactly. */
fun stretchScales(viewW: Int, viewH: Int, videoW: Int, videoH: Int): Pair<Float, Float> {
    if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return 1f to 1f
    val viewAspect = viewW.toFloat() / viewH
    val videoAspect = videoW.toFloat() / videoH
    return if (viewAspect > videoAspect) (viewAspect / videoAspect) to 1f
        else 1f to (videoAspect / viewAspect)
}

/** Pinch zoom clamp + HUD percent (video showed about 84%-202%). */
fun clampZoom(z: Float) = z.coerceIn(0.5f, 4f)
fun zoomPercent(z: Float) = (clampZoom(z) * 100).toInt()

/** Sleep timer choices in minutes; 0 = off. */
val SLEEP_TIMER_OPTIONS = listOf(0, 5, 10, 15, 30, 60)
fun sleepRemainingLabel(remainingSec: Long): String =
    if (remainingSec <= 0) "Off" else "%d:%02d".format(remainingSec / 60, remainingSec % 60)

/** Player quick actions; first five are the default toolbar row. */
enum class QuickAction(val label: String) {
    EQUALIZER("Equalizer"), SPEED("Speed"), SCREENSHOT("Screenshot"),
    AUDIO("Audio track"), ASPECT("Aspect"), NIGHT("Night Mode"),
    CUSTOMISE("Customise Items"), LOOP("Loop"), SHUFFLE("Shuffle"),
    MUTE("Mute"), SLEEP("Sleep Timer"), AB_REPEAT("A-B Repeat"),
    BACKGROUND("Background Play"), ROTATION("Screen Rotation")
}
val DEFAULT_QUICK_ACTIONS = listOf(
    QuickAction.EQUALIZER, QuickAction.SPEED, QuickAction.SCREENSHOT,
    QuickAction.AUDIO, QuickAction.ASPECT)
fun parseQuickActions(saved: Set<String>?): List<QuickAction> {
    if (saved.isNullOrEmpty()) return DEFAULT_QUICK_ACTIONS
    val parsed = QuickAction.values().filter { saved.contains(it.name) }
    return parsed.ifEmpty { DEFAULT_QUICK_ACTIONS }
}

/** Playlist item ops: no duplicates, order preserved. */
fun playlistAdd(uris: List<String>, uri: String): List<String> =
    if (uris.contains(uri)) uris else uris + uri
fun playlistRemove(uris: List<String>, uri: String): List<String> = uris.filter { it != uri }

/** Screen rotation cycle: AUTO -> PORTRAIT -> LANDSCAPE -> AUTO. */
enum class RotationMode { AUTO, PORTRAIT, LANDSCAPE }
fun nextRotationMode(m: RotationMode) = when (m) {
    RotationMode.AUTO -> RotationMode.PORTRAIT
    RotationMode.PORTRAIT -> RotationMode.LANDSCAPE
    RotationMode.LANDSCAPE -> RotationMode.AUTO
}
