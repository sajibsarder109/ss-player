
package com.sajibsarder.ss_player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Equalizer
import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.os.BatteryManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class Cue(val startMs: Long, val endMs: Long, val text: String)

fun parseSrt(text: String): List<Cue> {
    val out = mutableListOf<Cue>()
    fun ts(s: String): Long {
        val p = s.trim().replace(',', '.').split(":", ".")
        if (p.size < 4) return 0
        return ((p[0].toLongOrNull()?:0)*3600 + (p[1].toLongOrNull()?:0)*60 +
            (p[2].toLongOrNull()?:0))*1000 + (p[3].padEnd(3,'0').take(3).toLongOrNull()?:0)
    }
    for (block in text.replace("\r\n","\n").split("\n\n")) {
        val lines = block.lines().filter { it.isNotBlank() }
        val ti = lines.indexOfFirst { it.contains("-->") }
        if (ti < 0) continue
        val parts = lines[ti].split("-->")
        if (parts.size != 2) continue
        val body = lines.drop(ti+1).joinToString("\n")
            .replace(Regex("<[^>]+>"), "").replace(Regex("\\{[^}]+}"), "")
        if (body.isNotBlank()) out += Cue(ts(parts[0]), ts(parts[1]), body)
    }
    return out
}
fun parseAss(text: String): List<Cue> {
    val out = mutableListOf<Cue>()
    fun ts(s: String): Long {
        val p = s.trim().split(":", ".")
        if (p.size < 4) return 0
        return ((p[0].toLongOrNull()?:0)*3600 + (p[1].toLongOrNull()?:0)*60 +
            (p[2].toLongOrNull()?:0))*1000 + (p[3].padEnd(2,'0').take(2).toLongOrNull()?:0)*10
    }
    for (line in text.lines()) {
        if (!line.startsWith("Dialogue:")) continue
        val f = line.removePrefix("Dialogue:").split(",", limit = 10)
        if (f.size < 10) continue
        val body = f[9].replace("\\N", "\n").replace(Regex("\\{[^}]+}"), "")
        out += Cue(ts(f[1]), ts(f[2]), body)
    }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    activity: ComponentActivity,
    playlist: List<VideoItem>,
    startIndex: Int,
    externalUri: Uri?,
    externalTitle: String,
    prefs: Prefs,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val bn = prefs.bengali
    val items = remember {
        if (externalUri != null) listOf(VideoItem(-1, externalUri, externalTitle, "", 0, 0, 0, 0, 0))
        else playlist
    }
    val delayProcessor = remember { AudioDelayProcessor() }
    var decoderSw by remember { mutableStateOf(prefs.decoderMode == "SW") }
    var audioDisabled by remember { mutableStateOf(false) }
    var fallbackStage by remember { mutableIntStateOf(0) }
    var fallbackIndex by remember { mutableIntStateOf(-1) }
    var player by remember {
        mutableStateOf(
            ExoPlayer.Builder(ctx, SSRenderersFactory(ctx, delayProcessor, prefs.decoderMode == "SW"))
                .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build())
    }
    var loudness by remember { mutableStateOf<LoudnessEnhancer?>(null) }
    fun applyBoost(percent: Int) {
        prefs.volumeBoost = percent
        try {
            if (percent > 100) {
                // audioSessionId is 0 (UNSET) until the audio renderer runs;
                // LoudnessEnhancer(0) throws. Defer until playing (listener).
                val sid = player.audioSessionId
                if (sid == 0) return
                val le = loudness ?: LoudnessEnhancer(sid).also { loudness = it }
                le.setTargetGain(boostGainMb(percent)); le.enabled = true
            } else loudness?.enabled = false
        } catch (_: Exception) {}
    }
    var title by remember { mutableStateOf(items.getOrNull(startIndex)?.title ?: externalTitle) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    // Phone back gesture/button returns to the library, same as the top
    // back arrow — it must not exit the app. While locked, back is ignored.
    BackHandler { if (!locked) onBack() }
    var speed by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var hud by remember { mutableStateOf("") }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    var showSpeed by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var showSubs by remember { mutableStateOf(false) }
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var subDelayMs by remember { mutableLongStateOf(0L) }
    var subSize by remember { mutableIntStateOf(18) }
    var error by remember { mutableStateOf("") }
    var loopMode by remember { mutableStateOf(LoopMode.OFF) }
    var shuffle by remember { mutableStateOf(false) }
    var abA by remember { mutableLongStateOf(-1L) }
    var abB by remember { mutableLongStateOf(-1L) }
    var showRemaining by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showLoopMenu by remember { mutableStateOf(false) }
    var boost by remember { mutableIntStateOf(prefs.volumeBoost) }
    var audioDelayMs by remember { mutableLongStateOf(0L) }
    var clockText by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(-1) }
    var kidsProgress by remember { mutableIntStateOf(0) }
    var cues2 by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var subSpeed by remember { mutableFloatStateOf(1f) }
    var subColorIdx by remember { mutableIntStateOf(prefs.subColor) }
    var subBorder by remember { mutableStateOf(prefs.subBorder) }
    var subFont by remember { mutableStateOf<FontFamily?>(null) }
    // v1.2.0 state
    var nightMode by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var expandedActions by remember { mutableStateOf(false) }
    var quickActions by remember { mutableStateOf(prefs.quickActions()) }
    var showCustomise by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var sleepEndsAt by remember { mutableLongStateOf(0L) }
    var sleepRemainingSec by remember { mutableLongStateOf(0L) }
    var showEq by remember { mutableStateOf(false) }
    var equalizer by remember { mutableStateOf<Equalizer?>(null) }
    var eqError by remember { mutableStateOf("") }
    var eqEnabled by remember { mutableStateOf(false) }
    var eqLevels by remember { mutableStateOf<List<Int>>(emptyList()) }
    var rotationMode by remember { mutableStateOf(RotationMode.AUTO) }
    var showResumePrompt by remember { mutableStateOf(false) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val focusRequester = remember { FocusRequester() }
    val subColors = listOf(Color.White, Color.Yellow, Color.Cyan, Color(0xFF86EFAC), Color(0xFFF9A8D4))
    val scope = rememberCoroutineScope()
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                cues = Subtitles.parse(text, uri.lastPathSegment ?: "")
                hud = "${cues.size} subtitles"
            } catch (e: Exception) { hud = "Subtitle error: ${e.message}" }
        }
    }

    val subPicker2 = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                cues2 = Subtitles.parse(text, uri.lastPathSegment ?: "")
                hud = "${cues2.size} subtitles (2nd)"
            } catch (e: Exception) { hud = "Subtitle error: ${e.message}" }
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val f = java.io.File(ctx.cacheDir, "subtitle_font")
                ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                subFont = FontFamily(Typeface.createFromFile(f)); hud = "Subtitle font set"
            } catch (e: Exception) { hud = "Font error: ${e.message}" }
        }
    }
    // --- Player lifecycle with bounded error fallback (v1.1.1) ---
    fun startPlayer(p: ExoPlayer, index: Int, posMs: Long) {
        val mediaItems = items.map { MediaItem.fromUri(it.uri) }
        p.setMediaItems(mediaItems, index.coerceIn(0, (items.size-1).coerceAtLeast(0)), posMs)
        if (audioDisabled) {
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        }
        p.playbackParameters = PlaybackParameters(speed)
        p.repeatMode = when (loopMode) {
            LoopMode.OFF -> Player.REPEAT_MODE_OFF
            LoopMode.ONE -> Player.REPEAT_MODE_ONE
            LoopMode.ALL -> Player.REPEAT_MODE_ALL }
        p.shuffleModeEnabled = shuffle
        p.prepare()
        p.playWhenReady = true
    }
    val errorHandler = remember { arrayOfNulls<(ExoPlayer, PlaybackException) -> Unit>(1) }
    fun makeListener(p: ExoPlayer): Player.Listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (p !== player) return
            playing = isPlaying
            if (isPlaying) {
                error = ""
                if (boost > 100 && loudness == null) applyBoost(boost)
            }
        }
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            if (p !== player) return
            val idx = p.currentMediaItemIndex
            items.getOrNull(idx)?.let { title = it.title; prefs.addRecent(it.uri.toString()) }
        }
        override fun onPlayerError(e: PlaybackException) { errorHandler[0]?.invoke(p, e) }
    }
    fun recreatePlayer(note: String) {
        val idx = player.currentMediaItemIndex
        val pos = player.currentPosition.coerceAtLeast(0)
        val old = player
        val np = ExoPlayer.Builder(ctx, SSRenderersFactory(ctx, delayProcessor, decoderSw))
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
        player = np
        np.addListener(makeListener(np))
        startPlayer(np, idx, pos)
        try { loudness?.release() } catch (_: Exception) {}; loudness = null
        old.release()
        error = ""
        if (note.isNotEmpty()) hud = note
    }
    fun handlePlayerError(p: ExoPlayer, e: PlaybackException) {
        if (p !== player) return
        val idx = p.currentMediaItemIndex
        if (idx != fallbackIndex) { fallbackIndex = idx; fallbackStage = 0 }
        when (nextFallbackStep(fallbackStage)) {
            FallbackStep.DISABLE_DELAY_BOOST -> {
                fallbackStage = 1
                delayProcessor.enabled = false; delayProcessor.delayMs = 0; audioDelayMs = 0
                boost = 100; prefs.volumeBoost = 100
                recreatePlayer(fallbackNote(FallbackStep.DISABLE_DELAY_BOOST))
            }
            FallbackStep.OPPOSITE_DECODER -> {
                fallbackStage = 2
                decoderSw = !decoderSw
                recreatePlayer(fallbackNote(FallbackStep.OPPOSITE_DECODER) +
                    if (decoderSw) " (SW)" else " (HW)")
            }
            FallbackStep.DISABLE_AUDIO -> {
                fallbackStage = 3
                audioDisabled = true
                recreatePlayer(fallbackNote(FallbackStep.DISABLE_AUDIO))
            }
            FallbackStep.GIVE_UP -> {
                error = formatPlaybackError(e.errorCodeName, e.cause?.javaClass?.name,
                    e.cause?.message, e.message)
            }
        }
    }
    errorHandler[0] = { p, e -> handlePlayerError(p, e) }
    DisposableEffect(Unit) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val first = items.getOrNull(startIndex)
        val resumePos = if (prefs.resume && first != null)
            prefs.position(first.uri.toString()).coerceAtLeast(0) else 0L
        player.addListener(makeListener(player))
        if (resumePos > 3000) showResumePrompt = true
        startPlayer(player, startIndex, resumePos)
        first?.let { prefs.addRecent(it.uri.toString()) }
        onDispose {
            val idx = player.currentMediaItemIndex
            items.getOrNull(idx)?.let { prefs.savePosition(it.uri.toString(), player.currentPosition, player.duration) }
            try { loudness?.release() } catch (_: Exception) {}
            try { equalizer?.release() } catch (_: Exception) {}; player.release()
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
            val lp = activity.window.attributes; lp.screenBrightness = -1f; activity.window.attributes = lp
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_PAUSE && !prefs.backgroundAudio && !activity.isInPictureInPictureMode) {
                player.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            buffered = player.bufferedPosition.coerceAtLeast(0)
            abRepeatTarget(position, abA, abB)?.let { player.seekTo(it) }
            run {
                clockText = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date())
                val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                batteryPct = if (lvl >= 0 && scale > 0) lvl * 100 / scale else -1
            }
            delay(400)
        }
    }
    LaunchedEffect(controls, playing) {
        if (controls && playing) { delay(3500); controls = false }
    }
    LaunchedEffect(hud) { if (hud.isNotEmpty()) { delay(1200); hud = "" } }
    LaunchedEffect(sleepEndsAt) {
        if (sleepEndsAt <= 0L) { sleepRemainingSec = 0; return@LaunchedEffect }
        while (true) {
            val left = (sleepEndsAt - System.currentTimeMillis()) / 1000
            if (left <= 0) {
                sleepRemainingSec = 0; sleepEndsAt = 0
                player.pause(); hud = tr(bn, "Sleep timer: paused", "স্লিপ টাইমার: থামল")
                break
            }
            sleepRemainingSec = left; delay(1000)
        }
    }

    var aspectMode by remember { mutableStateOf(AspectMode.FIT) }
    fun resizeModeFor(m: AspectMode) = when (m) {
        AspectMode.FIT, AspectMode.STRETCH, AspectMode.ORIGINAL ->
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectMode.WIDE -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        AspectMode.CLASSIC -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
    }
    fun cycleAspect() {
        aspectMode = nextAspectMode(aspectMode)
        if (aspectMode == AspectMode.ORIGINAL) zoom = 1f
        hud = aspectMode.label
    }
    fun toggleMute() {
        muted = !muted; player.volume = if (muted) 0f else 1f
        hud = if (muted) tr(bn, "Muted", "মিউট") else tr(bn, "Unmuted", "আনমিউট")
    }
    fun backgroundPlay() {
        prefs.backgroundAudio = true
        hud = tr(bn, "Background play on", "ব্যাকগ্রাউন্ড প্লে চালু")
        player.play(); activity.moveTaskToBack(true)
    }
    fun cycleRotation() {
        rotationMode = nextRotationMode(rotationMode)
        activity.requestedOrientation = when (rotationMode) {
            RotationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            RotationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            RotationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        hud = "Rotation: ${rotationMode.name}"
    }
    fun openEqualizer() {
        showEq = true; eqError = ""
        if (equalizer == null) {
            val sid = player.audioSessionId
            if (sid == 0) { eqError = "Audio session not ready yet — play the video first."; return }
            try {
                val eq = Equalizer(0, sid)
                equalizer = eq; eqEnabled = eq.enabled
                eqLevels = (0 until eq.numberOfBands.toInt()).map {
                    eq.getBandLevel(it.toShort()).toInt() }
            } catch (e: Exception) {
                eqError = "Equalizer unavailable: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
    }
    fun takeScreenshot() {
        val view = playerViewRef
        if (view == null || view.width <= 0 || view.height <= 0) {
            hud = "Screenshot failed: video view not ready"; return
        }
        if (Build.VERSION.SDK_INT < 26) {
            hud = "Screenshot needs Android 8 or newer"; return
        }
        val surfaceView = view.videoSurfaceView as? android.view.SurfaceView
        if (surfaceView == null) {
            hud = "Screenshot failed: no video surface"; return
        }
        try {
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(surfaceView, bmp, { result ->
                if (result != PixelCopy.SUCCESS) {
                    hud = "Screenshot failed (PixelCopy $result)"
                } else scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val name = "SSPlayer-" + System.currentTimeMillis() + ".png"
                        val cv = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, name)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                            if (Build.VERSION.SDK_INT >= 29)
                                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SSPlayer")
                        }
                        val uri = ctx.contentResolver.insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                            ?: throw IllegalStateException("MediaStore insert returned null")
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                                throw IllegalStateException("PNG encode failed")
                        } ?: throw IllegalStateException("Could not open output")
                        hud = tr(bn, "Screenshot saved to Pictures/SSPlayer",
                            "স্ক্রিনশট Pictures/SSPlayer এ সেভ হয়েছে")
                    } catch (e: Exception) {
                        hud = "Screenshot failed: ${e.javaClass.simpleName}: ${e.message}"
                    }
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            hud = "Screenshot failed: ${e.javaClass.simpleName}: ${e.message}"
        }
    }
    fun doQuickAction(a: QuickAction) {
        when (a) {
            QuickAction.EQUALIZER -> openEqualizer()
            QuickAction.SPEED -> showSpeed = true
            QuickAction.SCREENSHOT -> takeScreenshot()
            QuickAction.AUDIO -> showTracks = true
            QuickAction.ASPECT -> cycleAspect()
            QuickAction.NIGHT -> { nightMode = !nightMode
                hud = if (nightMode) "Night Mode on" else "Night Mode off" }
            QuickAction.CUSTOMISE -> showCustomise = true
            QuickAction.LOOP -> {
                loopMode = nextLoopMode(loopMode)
                player.repeatMode = when (loopMode) {
                    LoopMode.OFF -> Player.REPEAT_MODE_OFF
                    LoopMode.ONE -> Player.REPEAT_MODE_ONE
                    LoopMode.ALL -> Player.REPEAT_MODE_ALL }
                hud = "Loop: ${loopMode.name}" }
            QuickAction.SHUFFLE -> { shuffle = !shuffle; player.shuffleModeEnabled = shuffle
                hud = "Shuffle ${if (shuffle) "On" else "Off"}" }
            QuickAction.MUTE -> toggleMute()
            QuickAction.SLEEP -> showSleep = true
            QuickAction.AB_REPEAT -> {
                when {
                    abA < 0 -> { abA = position; hud = "A = ${formatDuration(abA)}" }
                    abB < 0 -> { abB = position; hud = "A-B ${formatDuration(abA)}-${formatDuration(abB)}" }
                    else -> { abA = -1; abB = -1; hud = "A-B off" }
                } }
            QuickAction.BACKGROUND -> backgroundPlay()
            QuickAction.ROTATION -> cycleRotation()
        }
    }
    val subClock = subtitleClockMs(position, subDelayMs, subSpeed)
    val currentCue = cues.firstOrNull { subClock in it.startMs..it.endMs }
    val currentCue2 = cues2.firstOrNull { subClock in it.startMs..it.endMs }
    fun cueStyle(size: Int) = TextStyle(
        color = subColors[subColorIdx % subColors.size], fontSize = size.sp,
        fontFamily = subFont ?: FontFamily.Default, textAlign = TextAlign.Center,
        shadow = if (subBorder) Shadow(Color.Black, Offset(2f, 2f), 4f) else null)

    LaunchedEffect(Unit) { try { focusRequester.requestFocus() } catch (_: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color.Black)
        .focusRequester(focusRequester).focusable()
        .onKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (ev.key) {
                Key.Spacebar, Key.K -> { if (playing) player.pause() else player.play(); true }
                Key.DirectionRight -> { player.seekForward(); true }
                Key.DirectionLeft -> { player.seekBack(); true }
                Key.DirectionUp -> {
                    val v = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) + 1).coerceAtMost(maxVol)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); hud = "🔊 ${v * 100 / maxVol}%"; true }
                Key.DirectionDown -> {
                    val v = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) - 1).coerceAtLeast(0)
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); hud = "🔊 ${v * 100 / maxVol}%"; true }
                Key.M -> { player.volume = if (player.volume > 0f) 0f else 1f; true }
                Key.N -> { player.seekToNextMediaItem(); true }
                Key.P -> { player.seekToPreviousMediaItem(); true }
                Key.L -> {
                    loopMode = nextLoopMode(loopMode)
                    player.repeatMode = when (loopMode) {
                        LoopMode.OFF -> Player.REPEAT_MODE_OFF
                        LoopMode.ONE -> Player.REPEAT_MODE_ONE
                        LoopMode.ALL -> Player.REPEAT_MODE_ALL }
                    hud = "Loop: ${loopMode.name}"; true }
                Key.F -> { controls = !controls; true }
                Key.Plus, Key.Equals -> {
                    speed = clampSpeed(speed + 0.25f)
                    player.playbackParameters = PlaybackParameters(speed); hud = speedLabel(speed); true }
                Key.Minus -> {
                    speed = clampSpeed(speed - 0.25f)
                    player.playbackParameters = PlaybackParameters(speed); hud = speedLabel(speed); true }
                else -> false
            }
        }) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                }
            },
            update = { v ->
                playerViewRef = v
                if (v.player !== player) v.player = player
                v.resizeMode = resizeModeFor(aspectMode)
                val vs = player.videoSize
                val stretch = if (aspectMode == AspectMode.STRETCH)
                    stretchScales(viewSize.width, viewSize.height, vs.width, vs.height)
                    else 1f to 1f
                v.scaleX = zoom * stretch.first; v.scaleY = zoom * stretch.second
            },
            modifier = Modifier.fillMaxSize().onSizeChanged { viewSize = it }
        )
        // Gesture layer: ONE detector for everything. Separate drag/tap/transform
        // detectors consumed each other's movement, so swipes did nothing.
        // Right vertical = volume, left vertical = brightness,
        // horizontal = seek, pinch = zoom, tap = controls, double-tap = +/-10s.
        // Speed is the 1X button only.
        Box(Modifier.fillMaxSize().pointerInput(locked, prefs.gestures) {
            if (locked || !prefs.gestures) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val startXFraction = if (size.width > 0) down.position.x / size.width else 0.5f
                val startPos = player.currentPosition
                val startLevel = if (startXFraction < 0.4f) {
                    val b = activity.window.attributes.screenBrightness
                    if (b < 0) 0.5f else b
                } else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                var mode = 0; var totalDx = 0f; var totalDy = 0f
                var last = down.position; var pinch = false
                var pinchStart = 0f; val startZoom = zoom
                var upTime = down.uptimeMillis
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) {
                        upTime = event.changes.firstOrNull()?.uptimeMillis ?: upTime
                        break
                    }
                    if (pressed.size >= 2) {
                        pinch = true
                        val d = (pressed[0].position - pressed[1].position).getDistance()
                        if (pinchStart == 0f) pinchStart = d
                        else if (pinchStart > 0f) {
                            zoom = clampZoom(startZoom * d / pinchStart)
                            hud = "${zoomPercent(zoom)}%"
                        }
                        pressed.forEach { it.consume() }
                        continue
                    }
                    if (pinch) { pressed.forEach { it.consume() }; continue }
                    val change = pressed[0]
                    val delta = change.position - last
                    last = change.position
                    totalDx += delta.x; totalDy += delta.y
                    if (mode == 0) mode = gestureMode(startXFraction, totalDx, totalDy)
                    when (mode) {
                        1 -> {
                            val lvl = levelFromDrag(startLevel, totalDy, size.height.toFloat())
                            val lp = activity.window.attributes
                            lp.screenBrightness = lvl; activity.window.attributes = lp
                            hud = "☀ ${(lvl * 100).toInt()}%"
                        }
                        2 -> {
                            val lvl = levelFromDrag(startLevel, totalDy, size.height.toFloat())
                            audio.setStreamVolume(
                                AudioManager.STREAM_MUSIC, (lvl * maxVol).toInt(), 0)
                            hud = "🔊 ${(lvl * 100).toInt()}%"
                        }
                        3 -> {
                            val d = seekDeltaMs(totalDx, size.width.toFloat(), duration)
                            hud = "${formatDuration((startPos + d).coerceIn(0, duration))} " +
                                "(${if (d >= 0) "+" else ""}${d / 1000}s)"
                        }
                    }
                    change.consume()
                }
                val moved = maxOf(kotlin.math.abs(totalDx), kotlin.math.abs(totalDy))
                when {
                    pinch -> { }
                    mode == 3 -> {
                        val d = seekDeltaMs(totalDx, size.width.toFloat(), duration)
                        player.seekTo((startPos + d).coerceIn(0, duration))
                    }
                    moved < 24f && upTime - down.uptimeMillis < 400 -> {
                        // Tap toggles controls; a second tap within 400ms is a
                        // double-tap seek and undoes the first toggle.
                        if (upTime - lastTapTime < 400) {
                            lastTapTime = 0L
                            controls = !controls
                            if (down.position.x < size.width / 2) {
                                player.seekBack(); hud = "-10s"
                            } else {
                                player.seekForward(); hud = "+10s"
                            }
                        } else {
                            lastTapTime = upTime
                            controls = !controls
                        }
                    }
                }
            }
        })
        if (nightMode) {
            Box(Modifier.fillMaxSize().background(Color(0xFF2A1503).copy(alpha = 0.45f)))
        }
        if (items.getOrNull(player.currentMediaItemIndex)?.isAudio == true) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(96.dp))
                Text(title, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp))
            }
        }
        if (currentCue != null) {
            Text(currentCue.text, style = cueStyle(subSize),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp, start = 24.dp, end = 24.dp)
                    .background(Color.Black.copy(alpha = if (subBorder) 0.35f else 0.55f), RoundedCornerShape(6.dp)).padding(6.dp))
        }
        if (currentCue2 != null) {
            Text(currentCue2.text, style = cueStyle((subSize - 2).coerceAtLeast(10)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp, start = 24.dp, end = 24.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(6.dp)).padding(6.dp))
        }
        if (prefs.clockBattery && clockText.isNotEmpty()) {
            Text("$clockText" + if (batteryPct >= 0) "  🔋$batteryPct%" else "",
                color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 48.dp, end = 16.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp)).padding(6.dp))
        }
        if (hud.isNotEmpty()) {
            Text(hud, color = Color.White, fontSize = 20.sp,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(16.dp))
        }
        if (error.isNotEmpty()) {
            SelectionContainer(Modifier.align(Alignment.Center).padding(24.dp)
                .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp)).padding(16.dp)) {
                Text(error, color = Color(0xFFFF8A80), fontSize = 14.sp, textAlign = TextAlign.Center)
            }
        }
        if (locked && prefs.lockMode == "KIDS") {
            // Kids Lock: tap 4 corners clockwise TL -> TR -> BR -> BL to unlock.
            val shapes = listOf("●", "▲", "■", "★")
            val aligns = listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomEnd, Alignment.BottomStart)
            aligns.forEachIndexed { corner, align ->
                Box(Modifier.align(align).size(84.dp).clickable {
                    kidsProgress = kidsLockNext(kidsProgress, corner)
                    if (kidsLockUnlocked(kidsProgress)) { locked = false; kidsProgress = 0; controls = true }
                }, contentAlignment = Alignment.Center) {
                    Text(shapes[corner], color = Color.White.copy(alpha = 0.35f), fontSize = 22.sp)
                }
            }
            Text("🔒 ${"●".repeat(kidsProgress)}${"○".repeat(4 - kidsProgress)}",
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.Center))
        } else if (locked) {
            IconButton(onClick = { locked = false }, modifier = Modifier.align(Alignment.CenterStart).padding(16.dp)) {
                Icon(Icons.Filled.Lock, "Unlock", tint = Color.White)
            }
        } else if (controls) {
            Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White) }
                    Text(title, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
                    if (batteryPct >= 0) Text("🔋$batteryPct%", color = Color.White, fontSize = 12.sp)
                    if (clockText.isNotEmpty()) Text("  $clockText", color = Color.White, fontSize = 12.sp)
                    Text(if (decoderSw) "SW" else "HW", color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.padding(start = 8.dp)
                            .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp))
                    IconButton(onClick = { showSubs = true }) { Icon(Icons.Filled.Subtitles, "Subtitles", tint = Color.White) }
                    IconButton(onClick = { showTracks = true }) { Icon(Icons.Filled.Audiotrack, "Audio", tint = Color.White) }
                    Box {
                        IconButton(onClick = { showMore = true }) {
                            Icon(Icons.Filled.MoreVert, "More", tint = Color.White)
                        }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            DropdownMenuItem(text = { Text("Loop: ${loopMode.name}") }, onClick = {
                                loopMode = nextLoopMode(loopMode)
                                player.repeatMode = when (loopMode) {
                                    LoopMode.OFF -> Player.REPEAT_MODE_OFF
                                    LoopMode.ONE -> Player.REPEAT_MODE_ONE
                                    LoopMode.ALL -> Player.REPEAT_MODE_ALL }
                                hud = "Loop: ${loopMode.name}" })
                            DropdownMenuItem(text = { Text("Shuffle: ${if (shuffle) "On" else "Off"}") }, onClick = {
                                shuffle = !shuffle; player.shuffleModeEnabled = shuffle
                                hud = "Shuffle ${if (shuffle) "On" else "Off"}" })
                            DropdownMenuItem(text = { Text(when {
                                abA < 0 -> "A-B repeat: set A"
                                abB < 0 -> "A-B repeat: set B"
                                else -> "A-B repeat: clear (${formatDuration(abA)}-${formatDuration(abB)})" }) },
                                onClick = {
                                    when {
                                        abA < 0 -> { abA = position; hud = "A = ${formatDuration(abA)}" }
                                        abB < 0 -> { abB = position; hud = "A-B ${formatDuration(abA)}-${formatDuration(abB)}" }
                                        else -> { abA = -1; abB = -1; hud = "A-B off" }
                                    }; showMore = false })
                            DropdownMenuItem(text = { Text("Decoder: ${if (decoderSw) "SW" else "HW"}") }, onClick = {
                                decoderSw = !decoderSw
                                prefs.decoderMode = if (decoderSw) "SW" else "HW"
                                showMore = false
                                recreatePlayer("Decoder ${prefs.decoderMode}") })
                            DropdownMenuItem(text = { Text("Volume boost: $boost%") }, onClick = {
                                boost = if (boost >= 200) 100 else boost + 25
                                applyBoost(boost); hud = "Boost $boost%" })
                            DropdownMenuItem(text = { Text("Audio delay: ${audioDelayMs}ms") }, onClick = {
                                audioDelayMs = when {
                                    audioDelayMs >= 2000 -> -2000
                                    else -> audioDelayMs + 250 }
                                delayProcessor.delayMs = audioDelayMs
                                delayProcessor.enabled = audioDelayMs != 0L
                                // Sink rebuilds its processor chain only on
                                // configure; recreate to apply reliably.
                                recreatePlayer("Audio delay ${audioDelayMs}ms") })
                            DropdownMenuItem(text = { Text("Clock & battery: ${if (prefs.clockBattery) "On" else "Off"}") },
                                onClick = { prefs.clockBattery = !prefs.clockBattery; showMore = false })
                            DropdownMenuItem(text = { Text("Lock mode: ${prefs.lockMode}") }, onClick = {
                                prefs.lockMode = if (prefs.lockMode == "KIDS") "NORMAL" else "KIDS"
                                hud = "Lock: ${prefs.lockMode}" })
                        }
                    }
                }
                // Quick-action row (customisable) + ">" expands all actions
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    quickActions.forEach { a ->
                        QuickActionButton(a, speed, muted, nightMode) { doQuickAction(a) }
                    }
                    Spacer(Modifier.weight(1f))
                    if (sleepRemainingSec > 0) Text("💤 ${sleepRemainingLabel(sleepRemainingSec)}",
                        color = Color.White, fontSize = 12.sp)
                    IconButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 26) {
                            val params = PictureInPictureParams.Builder()
                                .setAspectRatio(Rational(16, 9)).build()
                            activity.enterPictureInPictureMode(params)
                        } else hud = "PiP needs Android 8 or newer"
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.PictureInPictureAlt, "PiP", tint = Color.White,
                            modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = { cycleRotation() },
                        modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.ScreenRotation, "Rotate", tint = Color.White,
                            modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = { expandedActions = !expandedActions }) {
                        Icon(if (expandedActions) Icons.Filled.KeyboardArrowUp
                            else Icons.Filled.KeyboardArrowRight,
                            "More actions", tint = Color.White)
                    }
                }
                if (expandedActions) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp)) {
                        QuickAction.values().forEach { a ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(76.dp)) {
                                QuickActionButton(a, speed, muted, nightMode) { doQuickAction(a) }
                                Text(a.label, color = Color.White, fontSize = 10.sp,
                                    textAlign = TextAlign.Center, maxLines = 2)
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (showResumePrompt) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(bn, "Continue from where you stopped.",
                            "আগের জায়গা থেকে চালু হয়েছে।"),
                            color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { player.seekTo(0); showResumePrompt = false }) {
                            Text("START OVER", color = Color(0xFF7DD3FC))
                        }
                        IconButton(onClick = { showResumePrompt = false }) {
                            Icon(Icons.Filled.Close, "Dismiss", tint = Color.White)
                        }
                    }
                }
                // YouTube-style: time at left, thin red seek bar full width.
                Text((if (showRemaining && duration > 0) "-" + formatDuration(duration - position)
                        else formatDuration(position)) + " / " + formatDuration(duration),
                    color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 16.dp)
                        .clickable { showRemaining = !showRemaining })
                BoxWithConstraints(Modifier.fillMaxWidth().height(28.dp)
                    .pointerInput(duration) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun seekAt(x: Float) {
                                if (duration > 0 && size.width > 0)
                                    player.seekTo((x / size.width * duration).toLong()
                                        .coerceIn(0, duration))
                            }
                            seekAt(down.position.x); down.consume()
                            while (true) {
                                val e = awaitPointerEvent()
                                val pr = e.changes.filter { it.pressed }
                                if (pr.isEmpty()) break
                                seekAt(pr[0].position.x); pr[0].consume()
                            }
                        }
                    }) {
                    val frac = if (duration > 0)
                        (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    val bufFrac = if (duration > 0)
                        (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(2.dp).align(Alignment.Center)
                        .background(Color.White.copy(alpha = 0.3f)))
                    Box(Modifier.fillMaxWidth(bufFrac).height(2.dp).align(Alignment.CenterStart)
                        .background(Color.White.copy(alpha = 0.55f)))
                    Box(Modifier.fillMaxWidth(frac).height(2.dp).align(Alignment.CenterStart)
                        .background(Color(0xFF2E7CF6)))
                    Box(Modifier.size(12.dp).align(Alignment.CenterStart)
                        .offset(x = (maxWidth * frac) - 6.dp)
                        .background(Color(0xFF2E7CF6), RoundedCornerShape(6.dp)))
                }
            }
            // Minimal centre controls like YouTube: prev / play / next
            // in small dark circles. No +/-10s buttons (double-tap/swipe seek).
            Row(Modifier.align(Alignment.Center).fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                    .clickable { player.seekToPreviousMediaItem() },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.SkipPrevious, "Previous", tint = Color.White,
                        modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(36.dp))
                Box(Modifier.size(56.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(28.dp))
                    .combinedClickable(
                        onClick = { if (playing) player.pause() else player.play() },
                        onLongClick = {
                            prefs.backgroundAudio = true
                            hud = tr(bn, "Background play on", "ব্যাকগ্রাউন্ড প্লে চালু")
                            player.play(); activity.moveTaskToBack(true)
                        }),
                    contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        "Play/Pause (long-press: background play)", tint = Color.White,
                        modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.width(36.dp))
                Box {
                    Box(Modifier.size(44.dp)
                        .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                        .combinedClickable(
                            onClick = { player.seekToNextMediaItem() },
                            onLongClick = { showLoopMenu = true }),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.SkipNext, "Next (long-press: loop/shuffle)",
                            tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    DropdownMenu(expanded = showLoopMenu, onDismissRequest = { showLoopMenu = false }) {
                        LoopMode.values().forEach { m ->
                            DropdownMenuItem(text = { Text("Loop ${m.name}" + if (m == loopMode) " ✓" else "") },
                                onClick = {
                                    loopMode = m
                                    player.repeatMode = when (m) {
                                        LoopMode.OFF -> Player.REPEAT_MODE_OFF
                                        LoopMode.ONE -> Player.REPEAT_MODE_ONE
                                        LoopMode.ALL -> Player.REPEAT_MODE_ALL }
                                    showLoopMenu = false })
                        }
                        DropdownMenuItem(text = { Text("Shuffle " + if (shuffle) "✓" else "") }, onClick = {
                            shuffle = !shuffle; player.shuffleModeEnabled = shuffle; showLoopMenu = false })
                    }
                }
            }
            Box(Modifier.align(Alignment.CenterStart).padding(start = 10.dp).size(40.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                .clickable { locked = true; controls = false; kidsProgress = 0 },
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.LockOpen, "Lock", tint = Color.White,
                    modifier = Modifier.size(20.dp))
            }
        }
    }

    if (showSleep) {
        AlertDialog(onDismissRequest = { showSleep = false },
            title = { Text(tr(bn, "Sleep Timer", "স্লিপ টাইমার")) },
            text = { Column {
                SLEEP_TIMER_OPTIONS.forEach { min ->
                    TextButton(onClick = {
                        sleepEndsAt = if (min == 0) 0L
                            else System.currentTimeMillis() + min * 60_000L
                        hud = if (min == 0) "Sleep timer off" else "Sleep timer: $min min"
                        showSleep = false
                    }) { Text(if (min == 0) tr(bn, "Off", "বন্ধ") else "$min min") }
                }
                if (sleepRemainingSec > 0)
                    Text(tr(bn, "Remaining", "বাকি") + ": " + sleepRemainingLabel(sleepRemainingSec))
            } },
            confirmButton = { TextButton(onClick = { showSleep = false }) { Text("OK") } })
    }
    if (showCustomise) {
        AlertDialog(onDismissRequest = { showCustomise = false },
            title = { Text(tr(bn, "Customise Items", "আইটেম সাজান")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr(bn, "Choose quick actions for the player toolbar.",
                    "প্লেয়ার টুলবারে কোন বাটন থাকবে বেছে নিন।"), fontSize = 12.sp)
                QuickAction.values().forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = quickActions.contains(a), onCheckedChange = { on ->
                            quickActions = if (on) quickActions + a
                                else quickActions.filter { it != a }
                            if (quickActions.isEmpty()) quickActions = DEFAULT_QUICK_ACTIONS
                            prefs.setQuickActions(quickActions)
                        })
                        Text(a.label)
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { showCustomise = false }) { Text("OK") } })
    }
    if (showEq) {
        val eq = equalizer
        AlertDialog(onDismissRequest = { showEq = false },
            title = { Text(tr(bn, "Equalizer", "ইকুয়ালাইজার")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (eqError.isNotEmpty()) Text(eqError, color = Color(0xFFFF8A80))
                if (eq != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(bn, "Enabled", "চালু"), Modifier.weight(1f))
                        Switch(checked = eqEnabled, onCheckedChange = { on ->
                            try { eq.enabled = on; eqEnabled = on }
                            catch (e: Exception) { eqError = "Equalizer: ${e.message}" }
                        })
                    }
                    val presets = try { (0 until eq.numberOfPresets.toInt()).map {
                        eq.getPresetName(it.toShort()) } } catch (_: Exception) { emptyList() }
                    if (presets.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            presets.forEachIndexed { i, name ->
                                FilterChip(selected = false, onClick = {
                                    try {
                                        eq.usePreset(i.toShort()); eq.enabled = true; eqEnabled = true
                                        eqLevels = (0 until eq.numberOfBands.toInt()).map {
                                            eq.getBandLevel(it.toShort()).toInt() }
                                    } catch (e: Exception) { eqError = "Preset: ${e.message}" }
                                }, label = { Text(name, fontSize = 11.sp) },
                                    modifier = Modifier.padding(end = 6.dp))
                            }
                        }
                    }
                    val range = try { eq.bandLevelRange } catch (_: Exception) { shortArrayOf(-1500, 1500) }
                    eqLevels.forEachIndexed { band, level ->
                        val freq = try { eq.getCenterFreq(band.toShort()) / 1000 } catch (_: Exception) { 0 }
                        Text("${freq}Hz", fontSize = 11.sp)
                        Slider(value = level.toFloat(),
                            onValueChange = { v ->
                                val nv = v.toInt().coerceIn(range[0].toInt(), range[1].toInt())
                                eqLevels = eqLevels.toMutableList().also { it[band] = nv }
                                try { eq.setBandLevel(band.toShort(), nv.toShort()) }
                                catch (e: Exception) { eqError = "Band: ${e.message}" }
                            },
                            valueRange = range[0].toFloat()..range[1].toFloat())
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { showEq = false }) { Text("OK") } })
    }
    if (showSpeed) {
        AlertDialog(onDismissRequest = { showSpeed = false },
            title = { Text(tr(bn, "Playback speed", "প্লেব্যাক স্পিড")) },
            text = {
                Column {
                    listOf(0.25f,0.5f,0.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f,4f).forEach { s ->
                        TextButton(onClick = {
                            speed = s; player.playbackParameters = PlaybackParameters(s); showSpeed = false
                        }) { Text(speedLabel(s) + if (s == speed) "  ✓" else "") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeed = false }) { Text("OK") } })
    }
    if (showTracks) {
        TrackDialog(player, C.TRACK_TYPE_AUDIO, tr(bn, "Audio track", "অডিও ট্র্যাক")) { showTracks = false }
    }
    if (showSubs) {
        AlertDialog(onDismissRequest = { showSubs = false },
            title = { Text(tr(bn, "Subtitles", "সাবটাইটেল")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TextButton(onClick = { subPicker.launch(arrayOf("*/*")); showSubs = false }) {
                        Text(tr(bn, "Open external subtitle…", "বাইরের সাবটাইটেল খুলুন…"))
                    }
                    Text(tr(bn, "Formats: srt, ass, vtt, smi, sub, mpl2, pjs, txt",
                        "ফরম্যাট: srt, ass, vtt, smi, sub, mpl2, pjs, txt"), fontSize = 11.sp)
                    if (cues.isNotEmpty()) TextButton(onClick = { cues = emptyList() }) {
                        Text(tr(bn, "Turn off external subtitles", "বাইরের সাবটাইটেল বন্ধ"))
                    }
                    TextButton(onClick = { subPicker2.launch(arrayOf("*/*")); showSubs = false }) {
                        Text(tr(bn, "Open 2nd subtitle (multi)…", "২য় সাবটাইটেল (multi)…"))
                    }
                    if (cues2.isNotEmpty()) TextButton(onClick = { cues2 = emptyList() }) {
                        Text(tr(bn, "Turn off 2nd subtitle", "২য় সাবটাইটেল বন্ধ"))
                    }
                    Text("Delay: ${subDelayMs}ms")
                    Row {
                        TextButton(onClick = { subDelayMs -= 250 }) { Text("-250ms") }
                        TextButton(onClick = { subDelayMs = 0 }) { Text("0") }
                        TextButton(onClick = { subDelayMs += 250 }) { Text("+250ms") }
                    }
                    Text("Text size: $subSize")
                    Slider(value = subSize.toFloat(), onValueChange = { subSize = it.toInt() },
                        valueRange = 12f..32f)
                    Text("Subtitle speed: ${speedLabel(subSpeed)}")
                    Slider(value = subSpeed, onValueChange = { subSpeed = it }, valueRange = 0.5f..2f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Color: ")
                        subColors.forEachIndexed { i, c ->
                            Box(Modifier.size(28.dp).padding(2.dp)
                                .background(c, RoundedCornerShape(14.dp))
                                .border(if (i == subColorIdx) 2.dp else 0.dp, Color.Gray, RoundedCornerShape(14.dp))
                                .clickable { subColorIdx = i; prefs.subColor = i })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(bn, "Border/shadow", "বর্ডার/শ্যাডো"), Modifier.weight(1f))
                        Switch(checked = subBorder, onCheckedChange = { subBorder = it; prefs.subBorder = it })
                    }
                    TextButton(onClick = {
                        fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "*/*"))
                        showSubs = false }) {
                        Text(tr(bn, "Subtitle font (TTF/OTF)…", "সাবটাইটেল ফন্ট (TTF/OTF)…"))
                    }
                    Divider()
                    TrackList(player, C.TRACK_TYPE_TEXT)
                }
            },
            confirmButton = { TextButton(onClick = { showSubs = false }) { Text("OK") } })
    }
}

@Composable
fun TrackList(player: ExoPlayer, type: Int) {
    var refresh by remember { mutableIntStateOf(0) }
    val groups = remember(refresh) { player.currentTracks.groups.filter { it.type == type } }
    if (groups.isEmpty()) { Text("—"); return }
    Column {
        TextButton(onClick = {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(type, true).build(); refresh++
        }) { Text("Off") }
        groups.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val label = listOfNotNull(f.label, f.language,
                    if (f.channelCount > 0) "${f.channelCount}ch" else null,
                    if (f.sampleRate > 0) "${f.sampleRate}Hz" else null).joinToString(" ")
                    .ifBlank { "Track ${i+1}" }
                TextButton(onClick = {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(type, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                    refresh++
                }) { Text(label + if (g.isTrackSelected(i)) "  ✓" else "") }
            }
        }
    }
}

@Composable
fun TrackDialog(player: ExoPlayer, type: Int, title: String, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text(title) },
        text = { TrackList(player, type) },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } })
}


@Composable
fun QuickActionButton(a: QuickAction, speed: Float, muted: Boolean,
    nightMode: Boolean, onClick: () -> Unit) {
    val tint = when {
        a == QuickAction.MUTE && muted -> Color(0xFFFACC15)
        a == QuickAction.NIGHT && nightMode -> Color(0xFFFACC15)
        else -> Color.White
    }
    IconButton(onClick = onClick) {
        when (a) {
            QuickAction.SPEED -> Text(speedLabel(speed).uppercase(), color = tint, fontSize = 13.sp)
            else -> Icon(when (a) {
                QuickAction.EQUALIZER -> Icons.Filled.Equalizer
                QuickAction.SCREENSHOT -> Icons.Filled.Screenshot
                QuickAction.AUDIO -> Icons.Filled.Audiotrack
                QuickAction.ASPECT -> Icons.Filled.AspectRatio
                QuickAction.NIGHT -> Icons.Filled.Nightlight
                QuickAction.CUSTOMISE -> Icons.Filled.Tune
                QuickAction.LOOP -> Icons.Filled.Loop
                QuickAction.SHUFFLE -> Icons.Filled.Shuffle
                QuickAction.MUTE -> if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp
                QuickAction.SLEEP -> Icons.Filled.Bedtime
                QuickAction.AB_REPEAT -> Icons.Filled.Repeat
                QuickAction.BACKGROUND -> Icons.Filled.Headphones
                QuickAction.ROTATION -> Icons.Filled.ScreenRotation
                QuickAction.SPEED -> Icons.Filled.Speed
            }, a.label, tint = tint)
        }
    }
}
