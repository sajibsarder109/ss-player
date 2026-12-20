
package com.sajibsarder.ss_player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
    val player = remember {
        ExoPlayer.Builder(ctx).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    }
    var title by remember { mutableStateOf(items.getOrNull(startIndex)?.title ?: externalTitle) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var aspectIdx by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var hud by remember { mutableStateOf("") }
    var showSpeed by remember { mutableStateOf(false) }
    var showTracks by remember { mutableStateOf(false) }
    var showSubs by remember { mutableStateOf(false) }
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var subDelayMs by remember { mutableLongStateOf(0L) }
    var subSize by remember { mutableIntStateOf(18) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                cues = if (text.contains("[Events]") || text.contains("Dialogue:")) parseAss(text) else parseSrt(text)
                hud = "${cues.size} subtitles"
            } catch (e: Exception) { hud = "Subtitle error: ${e.message}" }
        }
    }

    DisposableEffect(Unit) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val mediaItems = items.map { MediaItem.fromUri(it.uri) }
        player.setMediaItems(mediaItems, startIndex.coerceIn(0, (items.size-1).coerceAtLeast(0)), 0)
        player.prepare()
        val first = items.getOrNull(startIndex)
        if (prefs.resume && first != null) {
            val pos = prefs.position(first.uri.toString())
            if (pos > 0) player.seekTo(pos)
        }
        player.playWhenReady = true
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                val idx = player.currentMediaItemIndex
                items.getOrNull(idx)?.let { title = it.title; prefs.addRecent(it.uri.toString()) }
            }
            override fun onPlayerError(e: PlaybackException) { error = e.message ?: "Playback error" }
        }
        player.addListener(listener)
        first?.let { prefs.addRecent(it.uri.toString()) }
        onDispose {
            val idx = player.currentMediaItemIndex
            items.getOrNull(idx)?.let { prefs.savePosition(it.uri.toString(), player.currentPosition, player.duration) }
            player.removeListener(listener); player.release()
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
            delay(400)
        }
    }
    LaunchedEffect(controls, playing) {
        if (controls && playing) { delay(3500); controls = false }
    }
    LaunchedEffect(hud) { if (hud.isNotEmpty()) { delay(1200); hud = "" } }

    val aspects = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Crop",
        AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH to "16:9",
        AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT to "4:3"
    )
    val currentCue = cues.firstOrNull { position + subDelayMs in it.startMs..it.endMs }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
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
                v.resizeMode = aspects[aspectIdx].first
                v.scaleX = zoom; v.scaleY = zoom
            },
            modifier = Modifier.fillMaxSize()
        )
        // Gesture layer
        Box(Modifier.fillMaxSize()
            .pointerInput(locked, prefs.gestures) {
                if (locked || !prefs.gestures) return@pointerInput
                var mode = 0; var startLevel = 0f; var startPos = 0L; var totalDx = 0f; var totalDy = 0f
                detectDragGestures(
                    onDragStart = { off ->
                        totalDx = 0f; totalDy = 0f; startPos = player.currentPosition
                        mode = when {
                            off.x < size.width * 0.4f -> 1
                            off.x > size.width * 0.6f -> 2
                            else -> 3
                        }
                        startLevel = if (mode == 1) {
                            val b = activity.window.attributes.screenBrightness
                            if (b < 0) 0.5f else b
                        } else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                    },
                    onDrag = { change, drag ->
                        change.consume(); totalDx += drag.x; totalDy += drag.y
                        // horizontal dominant -> seek
                        if (kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy) * 1.5f && kotlin.math.abs(totalDx) > 40) mode = 3
                        when (mode) {
                            1 -> {
                                val lvl = levelFromDrag(startLevel, totalDy, size.height.toFloat())
                                val lp = activity.window.attributes; lp.screenBrightness = lvl; activity.window.attributes = lp
                                hud = "☀ ${(lvl*100).toInt()}%"
                            }
                            2 -> {
                                val lvl = levelFromDrag(startLevel, totalDy, size.height.toFloat())
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (lvl*maxVol).toInt(), 0)
                                hud = "🔊 ${(lvl*100).toInt()}%"
                            }
                            else -> {
                                val delta = seekDeltaMs(totalDx, size.width.toFloat(), duration)
                                hud = "${formatDuration((startPos+delta).coerceIn(0, duration))} (${if (delta>=0) "+" else ""}${delta/1000}s)"
                            }
                        }
                    },
                    onDragEnd = {
                        if (mode == 3) {
                            val delta = seekDeltaMs(totalDx, size.width.toFloat(), duration)
                            player.seekTo((startPos + delta).coerceIn(0, duration))
                        }
                    }
                )
            }
            .pointerInput(locked) {
                detectTapGestures(
                    onTap = { if (!locked) controls = !controls },
                    onDoubleTap = { off ->
                        if (!locked) {
                            if (off.x < size.width / 2) { player.seekBack(); hud = "-10s" }
                            else { player.seekForward(); hud = "+10s" }
                        }
                    }
                )
            }
            .pointerInput(locked) {
                detectTransformGestures { _, _, gestureZoom, _ ->
                    if (!locked) zoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                }
            }
        )
        if (currentCue != null) {
            Text(currentCue.text, color = Color.White, fontSize = subSize.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp, start = 24.dp, end = 24.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(6.dp))
        }
        if (hud.isNotEmpty()) {
            Text(hud, color = Color.White, fontSize = 20.sp,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(16.dp))
        }
        if (error.isNotEmpty()) {
            Text(error, color = Color(0xFFFF8A80), modifier = Modifier.align(Alignment.Center).padding(24.dp))
        }
        if (locked) {
            IconButton(onClick = { locked = false }, modifier = Modifier.align(Alignment.CenterStart).padding(16.dp)) {
                Icon(Icons.Filled.Lock, "Unlock", tint = Color.White)
            }
        } else if (controls) {
            Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White) }
                    Text(title, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
                    IconButton(onClick = { showSubs = true }) { Icon(Icons.Filled.Subtitles, "Subtitles", tint = Color.White) }
                    IconButton(onClick = { showTracks = true }) { Icon(Icons.Filled.Audiotrack, "Audio", tint = Color.White) }
                    IconButton(onClick = { showSpeed = true }) {
                        Text(speedLabel(speed), color = Color.White)
                    }
                    IconButton(onClick = {
                        aspectIdx = (aspectIdx + 1) % aspects.size; hud = aspects[aspectIdx].second
                    }) { Icon(Icons.Filled.AspectRatio, "Aspect", tint = Color.White) }
                    IconButton(onClick = {
                        if (Build.VERSION.SDK_INT >= 26) {
                            val params = PictureInPictureParams.Builder()
                                .setAspectRatio(Rational(16, 9)).build()
                            activity.enterPictureInPictureMode(params)
                        }
                    }) { Icon(Icons.Filled.PictureInPictureAlt, "PiP", tint = Color.White) }
                    IconButton(onClick = { locked = true; controls = false }) {
                        Icon(Icons.Filled.LockOpen, "Lock", tint = Color.White)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { player.seekToPreviousMediaItem() }) {
                        Icon(Icons.Filled.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { player.seekBack() }) {
                        Icon(Icons.Filled.Replay10, "-10s", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    IconButton(onClick = { if (playing) player.pause() else player.play() }) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            "Play/Pause", tint = Color.White, modifier = Modifier.size(64.dp))
                    }
                    IconButton(onClick = { player.seekForward() }) {
                        Icon(Icons.Filled.Forward10, "+10s", tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                    IconButton(onClick = { player.seekToNextMediaItem() }) {
                        Icon(Icons.Filled.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(position), color = Color.White, fontSize = 12.sp)
                    Box(Modifier.weight(1f)) {
                        if (duration > 0) {
                            LinearProgressIndicator(
                                progress = { (buffered.toFloat() / duration).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().align(Alignment.Center),
                                color = Color.White.copy(alpha = 0.35f), trackColor = Color.Transparent)
                        }
                        Slider(
                            value = if (duration > 0) position.toFloat() / duration else 0f,
                            onValueChange = { player.seekTo((it * duration).toLong()) },
                            modifier = Modifier.fillMaxWidth())
                    }
                    Text(formatDuration(duration), color = Color.White, fontSize = 12.sp)
                }
            }
        }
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
                        Text(tr(bn, "Open external .srt/.ass…", "বাইরের .srt/.ass খুলুন…"))
                    }
                    if (cues.isNotEmpty()) TextButton(onClick = { cues = emptyList() }) {
                        Text(tr(bn, "Turn off external subtitles", "বাইরের সাবটাইটেল বন্ধ"))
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
