
package com.sajibsarder.ss_player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.content.ContentValues
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private var intentUri by mutableStateOf<Uri?>(null)
    private var intentTitle by mutableStateOf("Video")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val prefs = Prefs(this)
        handleIntent(intent, prefs)
        setContent {
            var themeIdx by remember { mutableIntStateOf(prefs.theme) }
            SSTheme(themeIdx) {
                var playing by remember { mutableStateOf<Triple<List<VideoItem>, Int, Uri?>?>(null) }
                LaunchedEffect(intentUri) {
                    intentUri?.let { playing = Triple(emptyList(), 0, it) }
                }
                val p = playing
                if (p != null) {
                    PlayerScreen(this@MainActivity, p.first, p.second, p.third, intentTitle, prefs) {
                        playing = null; intentUri = null
                    }
                } else {
                    HomeScreen(prefs, themeIdx, { themeIdx = it; prefs.theme = it },
                        onPlay = { list, idx -> playing = Triple(list, idx, null) },
                        onPlayUrl = { uri, title ->
                            intentTitle = title; playing = Triple(emptyList(), 0, uri) })
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent, Prefs(this)) }
    private fun handleIntent(intent: Intent?, prefs: Prefs) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null && (uri.scheme !in listOf("http", "https") || prefs.linkHandling)) {
            intentUri = uri
            intentTitle = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
        }
    }
}

data class GlassPalette(val gradient: List<Color>, val blobA: Color, val blobB: Color,
    val ink: Color, val light: Boolean, val nav: Color)
val GLASS_PALETTES = listOf(
    GlassPalette(listOf(Color(0xFF0B1026), Color(0xFF1B2A6B), Color(0xFF0E3A4D)),
        Color(0xFF38BDF8), Color(0xFFA78BFA), Color.White, false, Color(0xFF101736)),
    GlassPalette(listOf(Color(0xFF1E1033), Color(0xFF4C1D95), Color(0xFF831843)),
        Color(0xFFC084FC), Color(0xFFF472B6), Color.White, false, Color(0xFF2A1548)),
    GlassPalette(listOf(Color(0xFF04211F), Color(0xFF0F766E), Color(0xFF164E63)),
        Color(0xFF2DD4BF), Color(0xFF38BDF8), Color.White, false, Color(0xFF07332F)),
    GlassPalette(listOf(Color(0xFF2A1205), Color(0xFF9A3412), Color(0xFF713F12)),
        Color(0xFFFB923C), Color(0xFFFACC15), Color.White, false, Color(0xFF3A1C08)),
    GlassPalette(listOf(Color(0xFFE0F2FE), Color(0xFFEDE9FE), Color(0xFFCCFBF1)),
        Color(0xFF7DD3FC), Color(0xFFC4B5FD), Color(0xFF172554), true, Color(0xFFF1F5F9))
)
fun palette(themeIdx: Int) = GLASS_PALETTES[themeIdx.coerceIn(0, GLASS_PALETTES.lastIndex)]

@Composable
fun SSTheme(themeIdx: Int = 0, content: @Composable () -> Unit) {
    val pal = palette(themeIdx)
    MaterialTheme(
        colorScheme = if (pal.light) lightColorScheme(
            primary = Color(0xFF0369A1), background = pal.gradient[0],
            surface = Color.White, onBackground = pal.ink, onSurface = pal.ink)
        else darkColorScheme(
            primary = Color(0xFF7DD3FC), background = pal.gradient[0],
            surface = pal.nav, onBackground = pal.ink, onSurface = pal.ink),
        content = content)
}

@Composable
fun GlassBackground(themeIdx: Int = 0, content: @Composable () -> Unit) {
    val pal = palette(themeIdx)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(pal.gradient))) {
        Box(Modifier.size(320.dp).offset(x = (-80).dp, y = (-60).dp)
            .background(pal.blobA.copy(alpha = 0.18f), RoundedCornerShape(160.dp)))
        Box(Modifier.size(280.dp).align(Alignment.BottomEnd).offset(x = 80.dp, y = 60.dp)
            .background(pal.blobB.copy(alpha = 0.16f), RoundedCornerShape(140.dp)))
        content()
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, light: Boolean = false, content: @Composable () -> Unit) {
    val base = if (light) Color.White else Color.White
    Box(modifier.clip(RoundedCornerShape(18.dp))
        .background(base.copy(alpha = if (light) 0.45f else 0.08f))
        .border(1.dp, (if (light) Color.Black else Color.White).copy(alpha = 0.18f), RoundedCornerShape(18.dp))
        .padding(12.dp)) { content() }
}

enum class Tab { FOLDERS, VIDEOS, RECENT, FAVORITES, SETTINGS }

@Composable
fun HomeScreen(prefs: Prefs, themeIdx: Int, onThemeChange: (Int) -> Unit,
    onPlay: (List<VideoItem>, Int) -> Unit, onPlayUrl: (Uri, String) -> Unit) {
    val pal = palette(themeIdx); val ink = pal.ink
    val ctx = LocalContext.current
    val bn = prefs.bengali
    var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var tab by remember { mutableStateOf(Tab.VIDEOS) }
    var query by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf(runCatching { SortMode.valueOf(prefs.sort) }.getOrDefault(SortMode.DATE)) }
    var favs by remember { mutableStateOf(prefs.favorites()) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateMsg by remember { mutableStateOf("") }
    var downloadPct by remember { mutableIntStateOf(-1) }
    var showNetwork by remember { mutableStateOf(false) }
    var networkUrl by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<VideoItem?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<VideoItem?>(null) }
    var fileMsg by remember { mutableStateOf("") }
    // v1.2.0 library sections
    var section by remember { mutableStateOf<String?>(null) }
    var audioFiles by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var audioLoading by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(prefs.hiddenUris()) }
    var playlists by remember { mutableStateOf(prefs.playlists()) }
    var playlistTarget by remember { mutableStateOf<VideoItem?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var privacyUnlocked by remember { mutableStateOf(false) }
    var pinMsg by remember { mutableStateOf("") }
    var grid by remember { mutableStateOf(prefs.gridView) }
    // Multi-select: long-press a video to start, tap to tick/untick.
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var batchMode by remember { mutableStateOf<String?>(null) } // "move" | "copy"
    var batchBusy by remember { mutableStateOf(false) }
    fun toggleSelect(v: VideoItem) {
        val u = v.uri.toString()
        selected = if (selected.contains(u)) selected - u else selected + u
    }
    // Back gesture steps back inside the app (folder/section -> list)
    // instead of exiting.
    BackHandler(enabled = selected.isNotEmpty() || folder != null || section != null) {
        when {
            selected.isNotEmpty() -> selected = emptySet()
            section != null -> section = null
            else -> folder = null
        }
    }

    val scope = rememberCoroutineScope()
    suspend fun refresh() { loading = true; videos = Library.scan(ctx); loading = false }
    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { scope.launch { refresh() } }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    LaunchedEffect(granted) { if (granted) refresh() else loading = false }
    val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    var audioGranted by remember { mutableStateOf(
        ContextCompat.checkSelfPermission(ctx, audioPermission) == PackageManager.PERMISSION_GRANTED) }
    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { audioGranted = it }
    LaunchedEffect(section, audioGranted) {
        if (section == "music" && audioGranted) {
            audioLoading = true; audioFiles = Library.scanAudio(ctx); audioLoading = false
        }
    }
    fun shareVideo(v: VideoItem) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = if (v.isAudio) "audio/*" else "video/*"
                putExtra(Intent.EXTRA_STREAM, v.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(send, "SS Share"))
        } catch (e: Exception) { fileMsg = "Share failed: ${e.message}" }
    }
    fun shareApp() {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT,
                    "SS Player — free Android video player\n" +
                    "https://github.com/sajibsarder109/ss-player/releases")
            }
            ctx.startActivity(Intent.createChooser(send, "SS Share"))
        } catch (e: Exception) { fileMsg = "Share failed: ${e.message}" }
    }
    val visibleVideos = videos.filter { !hidden.contains(it.uri.toString()) }
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheck > 24 * 3600_000L) {
            prefs.lastUpdateCheck = now
            Updater.check().first?.let { u ->
                val snoozed = prefs.updateSnoozeVersion == u.version &&
                    System.currentTimeMillis() < prefs.updateSnoozeUntil
                if (!snoozed) update = u
            }
        }
    }

    fun sorted(list: List<VideoItem>): List<VideoItem> {
        val filtered = if (query.isBlank()) list
            else list.filter { it.title.contains(query, ignoreCase = true) }
        return when (sort) {
            SortMode.NAME -> filtered.sortedBy { it.title.lowercase() }
            SortMode.DATE -> filtered.sortedByDescending { it.dateModified }
            SortMode.SIZE -> filtered.sortedByDescending { it.sizeBytes }
            SortMode.DURATION -> filtered.sortedByDescending { it.durationMs }
        }
    }

    GlassBackground(themeIdx) {
        Scaffold(containerColor = Color.Transparent,
            floatingActionButton = {
                val last = visibleVideos.firstOrNull { it.uri.toString() == prefs.lastWatched }
                if (section == null && tab != Tab.SETTINGS && last != null) {
                    FloatingActionButton(
                        onClick = { onPlay(listOf(last), 0) },
                        shape = CircleShape,
                        modifier = Modifier.size(72.dp)) {
                        Icon(Icons.Filled.PlayArrow,
                            tr(bn, "Resume last played", "শেষ ভিডিও চালান"),
                            modifier = Modifier.size(40.dp))
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = pal.nav.copy(alpha = 0.92f)) {
                    listOf(
                        Tab.FOLDERS to (Icons.Filled.Folder to tr(bn, "Folders", "ফোল্ডার")),
                        Tab.VIDEOS to (Icons.Filled.Movie to tr(bn, "Videos", "ভিডিও")),
                        Tab.RECENT to (Icons.Filled.History to tr(bn, "Recent", "সাম্প্রতিক")),
                        Tab.FAVORITES to (Icons.Filled.Favorite to tr(bn, "Favorites", "প্রিয়")),
                        Tab.SETTINGS to (Icons.Filled.Settings to tr(bn, "Settings", "সেটিংস"))
                    ).forEach { (t, pair) ->
                        NavigationBarItem(selected = tab == t, onClick = { tab = t; folder = null },
                            icon = { Icon(pair.first, pair.second) }, label = { Text(pair.second, fontSize = 10.sp) })
                    }
                }
            }) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("SS Player", fontSize = 26.sp, color = ink, modifier = Modifier.weight(1f))
                    IconButton(onClick = { showNetwork = true }) {
                        Icon(Icons.Filled.Link, "Network stream", tint = ink)
                    }
                    IconButton(onClick = { scope.launch { refresh() } }) {
                        Icon(Icons.Filled.Refresh, "Refresh", tint = ink)
                    }
                    IconButton(onClick = { grid = !grid; prefs.gridView = grid }) {
                        Icon(if (grid) Icons.Filled.ViewList else Icons.Filled.GridView,
                            "List/Grid", tint = ink)
                    }
                    var sortMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.Filled.Sort, "Sort", tint = ink)
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            SortMode.values().forEach { s ->
                                DropdownMenuItem(text = { Text(s.name + if (s == sort) " ✓" else "") },
                                    onClick = { sort = s; prefs.sort = s.name; sortMenu = false })
                            }
                        }
                    }
                }
                if (tab != Tab.SETTINGS) {
                    OutlinedTextField(value = query, onValueChange = { query = it },
                        placeholder = { Text(tr(bn, "Search videos", "ভিডিও খুঁজুন")) },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(16.dp), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)) {
                        FilterChip(selected = section == "music",
                            onClick = { section = if (section == "music") null else "music" },
                            label = { Text("🎵 " + tr(bn, "Music", "মিউজিক")) },
                            modifier = Modifier.padding(end = 6.dp))
                        FilterChip(selected = section == "privacy",
                            onClick = { section = if (section == "privacy") null else "privacy" },
                            label = { Text("🔒 " + tr(bn, "Privacy", "প্রাইভেসি")) },
                            modifier = Modifier.padding(end = 6.dp))
                        FilterChip(selected = false, onClick = { shareApp() },
                            label = { Text("↗ SS Share") },
                            modifier = Modifier.padding(end = 6.dp))
                        FilterChip(selected = section == "playlists",
                            onClick = { section = if (section == "playlists") null else "playlists" },
                            label = { Text("☰ " + tr(bn, "Video Playlist", "ভিডিও প্লেলিস্ট")) })
                    }
                    Spacer(Modifier.height(8.dp))
                }
                when {
                    !granted -> Column(Modifier.padding(24.dp)) {
                        Text(tr(bn, "Allow video access to show your library.",
                            "লাইব্রেরি দেখাতে ভিডিও অ্যাক্সেস দিন।"), color = ink)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { permLauncher.launch(permission) }) {
                            Text(tr(bn, "Allow", "অনুমতি দিন"))
                        }
                    }
                    loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    section == "music" -> {
                        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { section = null }) {
                                Icon(Icons.Filled.ArrowBack, "Back", tint = ink) }
                            Text(tr(bn, "Music", "মিউজিক"), color = ink, fontSize = 18.sp)
                        }
                        when {
                            !audioGranted -> Column(Modifier.padding(24.dp)) {
                                Text(tr(bn, "Allow audio access to show music.",
                                    "মিউজিক দেখাতে অডিও অ্যাক্সেস দিন।"), color = ink)
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { audioPermLauncher.launch(audioPermission) }) {
                                    Text(tr(bn, "Allow", "অনুমতি দিন")) }
                            }
                            audioLoading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                                CircularProgressIndicator() }
                            audioFiles.isEmpty() -> Text(
                                tr(bn, "No audio files found.", "কোনো অডিও ফাইল পাওয়া যায়নি।"),
                                color = ink, modifier = Modifier.padding(24.dp))
                            else -> LazyColumn(Modifier.padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(audioFiles) { idx, a ->
                                    GlassCard(Modifier.fillMaxWidth()
                                        .clickable { onPlay(audioFiles, idx) }, light = pal.light) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Filled.MusicNote, null,
                                                tint = Color(0xFF7DD3FC), modifier = Modifier.size(36.dp))
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(a.title, color = ink, maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis)
                                                Text(a.folder + " • " + formatDuration(a.durationMs),
                                                    color = ink.copy(alpha = 0.7f), fontSize = 12.sp)
                                            }
                                            IconButton(onClick = { shareVideo(a) }) {
                                                Icon(Icons.Filled.Share, "SS Share", tint = ink) }
                                        }
                                    }
                                }
                                item { Spacer(Modifier.height(80.dp)) }
                            }
                        }
                    }
                    section == "privacy" -> {
                        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { section = null; privacyUnlocked = false; pinInput = "" }) {
                                Icon(Icons.Filled.ArrowBack, "Back", tint = ink) }
                            Text(tr(bn, "Privacy", "প্রাইভেসি"), color = ink, fontSize = 18.sp)
                        }
                        Column(Modifier.padding(horizontal = 16.dp)
                            .verticalScroll(rememberScrollState())) {
                            Text(tr(bn,
                                "Hidden videos disappear from SS Player library only. Files stay in device storage and other apps can still see them.",
                                "লুকানো ভিডিও শুধু SS Player লাইব্রেরি থেকে সরে যাবে। ফাইল ডিভাইসেই থাকবে, অন্য অ্যাপ দেখতে পাবে।"),
                                color = ink.copy(alpha = 0.85f), fontSize = 13.sp)
                            Spacer(Modifier.height(12.dp))
                            if (prefs.privacyPin.isEmpty()) {
                                Text(tr(bn, "Set a PIN (at least 4 digits)",
                                    "PIN সেট করুন (কমপক্ষে ৪ সংখ্যা)"), color = ink)
                                OutlinedTextField(value = pinInput,
                                    onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(8) },
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                Button(enabled = pinInput.length >= 4, onClick = {
                                    prefs.privacyPin = pinInput; pinInput = ""
                                    privacyUnlocked = true; pinMsg = "" }) {
                                    Text(tr(bn, "Set PIN", "PIN সেট করুন")) }
                            } else if (!privacyUnlocked) {
                                OutlinedTextField(value = pinInput,
                                    onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(8) },
                                    placeholder = { Text("PIN") }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = {
                                    if (pinInput == prefs.privacyPin) {
                                        privacyUnlocked = true; pinInput = ""; pinMsg = ""
                                    } else pinMsg = tr(bn, "Wrong PIN.", "ভুল PIN।")
                                }) { Text(tr(bn, "Unlock", "খুলুন")) }
                                Spacer(Modifier.height(16.dp))
                                TextButton(onClick = {
                                    prefs.resetPrivacy(); hidden = prefs.hiddenUris()
                                    pinInput = ""; pinMsg = tr(bn,
                                        "PIN reset. All videos are back in the library.",
                                        "PIN রিসেট হয়েছে। সব ভিডিও লাইব্রেরিতে ফিরেছে।")
                                }) { Text(tr(bn, "Forgot PIN? Reset (unhides all videos)",
                                    "PIN ভুলে গেছেন? রিসেট (সব ভিডিও ফিরবে)")) }
                            } else {
                                val hiddenVideos = videos.filter { hidden.contains(it.uri.toString()) }
                                if (hiddenVideos.isEmpty()) Text(
                                    tr(bn, "No hidden videos. Use a video's ⋮ menu → Hide.",
                                        "লুকানো ভিডিও নেই। ভিডিওর ⋮ মেনু → Hide করুন।"), color = ink)
                                hiddenVideos.forEach { v ->
                                    GlassCard(Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                        light = pal.light) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(v.title, color = ink, maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis)
                                                Text(formatDuration(v.durationMs),
                                                    color = ink.copy(alpha = 0.7f), fontSize = 12.sp)
                                            }
                                            TextButton(onClick = {
                                                onPlay(listOf(v), 0) }) {
                                                Text(tr(bn, "Play", "চালান")) }
                                            TextButton(onClick = {
                                                prefs.setHidden(v.uri.toString(), false)
                                                hidden = prefs.hiddenUris() }) {
                                                Text(tr(bn, "Unhide", "ফেরান")) }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(value = pinInput,
                                    onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(8) },
                                    placeholder = { Text(tr(bn, "New PIN", "নতুন PIN")) },
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                                Row {
                                    Button(enabled = pinInput.length >= 4, onClick = {
                                        prefs.privacyPin = pinInput; pinInput = ""
                                        pinMsg = tr(bn, "PIN changed.", "PIN বদল হয়েছে।") }) {
                                        Text(tr(bn, "Change PIN", "PIN বদলান")) }
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(onClick = { privacyUnlocked = false }) {
                                        Text(tr(bn, "Lock", "লক করুন")) }
                                }
                            }
                            if (pinMsg.isNotBlank()) {
                                Spacer(Modifier.height(8.dp)); Text(pinMsg, color = ink)
                            }
                            Spacer(Modifier.height(80.dp))
                        }
                    }
                    section == "playlists" -> {
                        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { section = null }) {
                                Icon(Icons.Filled.ArrowBack, "Back", tint = ink) }
                            Text(tr(bn, "Video Playlist", "ভিডিও প্লেলিস্ট"), color = ink, fontSize = 18.sp)
                        }
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(value = newPlaylistName,
                                    onValueChange = { newPlaylistName = it },
                                    placeholder = { Text(tr(bn, "New playlist name",
                                        "নতুন প্লেলিস্টের নাম")) },
                                    singleLine = true, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                Button(enabled = newPlaylistName.isNotBlank(), onClick = {
                                    if (prefs.createPlaylist(newPlaylistName)) {
                                        playlists = prefs.playlists(); newPlaylistName = ""
                                    } else fileMsg = tr(bn, "Playlist already exists.",
                                        "এই নামে প্লেলিস্ট আছে।")
                                }) { Text(tr(bn, "Create", "তৈরি")) }
                            }
                            Spacer(Modifier.height(10.dp))
                            if (playlists.isEmpty()) Text(
                                tr(bn, "No playlists yet. Create one, then add videos from ⋮ menu.",
                                    "প্লেলিস্ট নেই। তৈরি করে ⋮ মেনু থেকে ভিডিও যোগ করুন।"), color = ink)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(playlists) { pl ->
                                    val items = pl.uris.mapNotNull { u ->
                                        videos.firstOrNull { it.uri.toString() == u } }
                                    GlassCard(Modifier.fillMaxWidth(), light = pal.light) {
                                        Column {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(pl.name, color = ink, fontSize = 16.sp)
                                                    Text("${items.size} ${tr(bn,"videos","ভিডিও")}",
                                                        color = ink.copy(alpha = 0.7f), fontSize = 12.sp)
                                                }
                                                Button(enabled = items.isNotEmpty(),
                                                    onClick = { onPlay(items, 0) }) {
                                                    Icon(Icons.Filled.PlayArrow, null)
                                                    Text(tr(bn, "Play all", "সব চালান")) }
                                                IconButton(onClick = {
                                                    prefs.deletePlaylist(pl.name)
                                                    playlists = prefs.playlists() }) {
                                                    Icon(Icons.Filled.Delete, "Delete playlist", tint = ink) }
                                            }
                                            items.forEach { v ->
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(v.title, color = ink, maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                            .clickable { onPlay(items, items.indexOf(v)) }
                                                            .padding(vertical = 4.dp))
                                                    IconButton(onClick = {
                                                        prefs.removeFromPlaylist(pl.name, v.uri.toString())
                                                        playlists = prefs.playlists() }) {
                                                        Icon(Icons.Filled.Close, "Remove", tint = ink) }
                                                }
                                            }
                                        }
                                    }
                                }
                                item { Spacer(Modifier.height(80.dp)) }
                            }
                        }
                    }
                    tab == Tab.SETTINGS -> SettingsTab(prefs, themeIdx, onThemeChange,
                        onCheckUpdate = {
                            scope.launch {
                                updateMsg = tr(bn, "Checking…", "চেক হচ্ছে…")
                                val (u, err) = Updater.check()
                                if (u != null) { update = u; updateMsg = "" }
                                else if (err != null) updateMsg = tr(bn,
                                    "Update check failed: $err. Tap Check for updates to retry.",
                                    "আপডেট চেক হয়নি: $err। আবার Check for updates চাপুন।")
                                else updateMsg = tr(bn, "You are on the latest version (v$APP_VERSION).",
                                    "আপনি সর্বশেষ ভার্সনে আছেন (v$APP_VERSION)।")
                            }
                        }, updateMsg = updateMsg)
                    tab == Tab.FOLDERS && folder == null -> {
                        val folders = visibleVideos.groupBy { it.folder }.entries
                            .sortedBy { it.key.lowercase() }
                        LazyColumn(Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(folders) { (name, list) ->
                                GlassCard(Modifier.fillMaxWidth().clickable { folder = name }, light = pal.light) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Folder, null, tint = Color(0xFF7DD3FC),
                                            modifier = Modifier.size(40.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(name, color = ink, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis)
                                            Text("${list.size} ${tr(bn,"videos","ভিডিও")}",
                                                color = ink.copy(alpha = 0.7f), fontSize = 12.sp)
                                        }
                                        val newCount = list.count { v -> isNewVideo(v.dateModified,
                                            System.currentTimeMillis(),
                                            prefs.watchedUris().contains(v.uri.toString())) }
                                        if (newCount > 0) Text("$newCount", color = Color.White,
                                            fontSize = 12.sp,
                                            modifier = Modifier.background(Color(0xFFDC2626), CircleShape)
                                                .padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val base = when {
                            folder != null -> visibleVideos.filter { it.folder == folder }
                            tab == Tab.RECENT -> prefs.recents().mapNotNull { r ->
                                visibleVideos.firstOrNull { it.uri.toString() == r } }
                            tab == Tab.FAVORITES -> visibleVideos.filter { favs.contains(it.uri.toString()) }
                            else -> visibleVideos
                        }
                        val list = sorted(base)
                        if (folder != null) {
                            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { folder = null }) {
                                    Icon(Icons.Filled.ArrowBack, "Back", tint = ink)
                                }
                                Text(folder!!, color = ink)
                            }
                        }
                        if (selected.isNotEmpty()) {
                            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                light = pal.light) {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { selected = emptySet() }) {
                                            Icon(Icons.Filled.Close, "Close selection", tint = ink) }
                                        Text("${selected.size} " + tr(bn, "selected", "সিলেক্ট হয়েছে"),
                                            color = ink, modifier = Modifier.weight(1f))
                                        TextButton(onClick = {
                                            selected = list.map { it.uri.toString() }.toSet() }) {
                                            Text(tr(bn, "Select all", "সব সিলেক্ট")) }
                                    }
                                    Row {
                                        TextButton(enabled = !batchBusy,
                                            onClick = { confirmBatchDelete = true }) {
                                            Icon(Icons.Filled.Delete, null, tint = Color(0xFFF87171))
                                            Text(tr(bn, "Delete", "ডিলিট"), color = Color(0xFFF87171)) }
                                        TextButton(enabled = !batchBusy,
                                            onClick = { batchMode = "move" }) {
                                            Icon(Icons.Filled.DriveFileMove, null, tint = ink)
                                            Text(tr(bn, "Move", "মুভ"), color = ink) }
                                        TextButton(enabled = !batchBusy,
                                            onClick = { batchMode = "copy" }) {
                                            Icon(Icons.Filled.ContentCopy, null, tint = ink)
                                            Text(tr(bn, "Copy", "কপি"), color = ink) }
                                        if (batchBusy) CircularProgressIndicator(
                                            Modifier.size(20.dp).padding(start = 8.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (list.isEmpty()) {
                            Text(tr(bn, "No videos found.", "কোনো ভিডিও পাওয়া যায়নি।"),
                                color = ink.copy(alpha = 0.8f), modifier = Modifier.padding(24.dp))
                        }
                        if (grid) {
                            LazyVerticalGrid(columns = GridCells.Fixed(2),
                                Modifier.padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(list) { idx, v ->
                                    VideoGridItem(v, ink, pal.light,
                                        isNew = isNewVideo(v.dateModified, System.currentTimeMillis(),
                                            prefs.watchedUris().contains(v.uri.toString())),
                                        selectionMode = selected.isNotEmpty(),
                                        isSelected = selected.contains(v.uri.toString()),
                                        onLongClick = { toggleSelect(v) },
                                        onClick = {
                                            if (selected.isNotEmpty()) toggleSelect(v)
                                            else onPlay(list, idx) })
                                }
                                item { Spacer(Modifier.height(80.dp)) }
                            }
                        } else LazyColumn(Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(list) { idx, v ->
                                VideoRow(v, favs.contains(v.uri.toString()), ink, pal.light,
                                    isNew = isNewVideo(v.dateModified, System.currentTimeMillis(),
                                        prefs.watchedUris().contains(v.uri.toString())),
                                    finished = prefs.finished().contains(v.uri.toString()),
                                    lastWatched = prefs.lastWatched == v.uri.toString(),
                                    progress = watchedFraction(prefs.position(v.uri.toString()), v.durationMs),
                                    selectionMode = selected.isNotEmpty(),
                                    isSelected = selected.contains(v.uri.toString()),
                                    onLongClick = { toggleSelect(v) },
                                    onClick = {
                                        if (selected.isNotEmpty()) toggleSelect(v)
                                        else onPlay(list, idx) },
                                    onFav = { prefs.toggleFavorite(v.uri.toString()); favs = prefs.favorites() },
                                    onRename = { renameTarget = v; renameText = v.title },
                                    onDelete = { deleteTarget = v },
                                    onShare = { shareVideo(v) },
                                    onHide = { prefs.setHidden(v.uri.toString(), true)
                                        hidden = prefs.hiddenUris()
                                        fileMsg = tr(bn, "Hidden in Privacy.", "প্রাইভেসিতে লুকানো হয়েছে।") },
                                    onAddPlaylist = { playlistTarget = v })
                            }
                            item { Spacer(Modifier.height(16.dp)) }
                        }
                    }
                }
            }
        }
    }

    if (fileMsg.isNotBlank()) {
        Text(fileMsg, color = ink, modifier = Modifier.padding(16.dp))
    }
    if (showNetwork) {
        AlertDialog(onDismissRequest = { showNetwork = false },
            title = { Text(tr(bn, "Network stream", "নেটওয়ার্ক স্ট্রিম")) },
            text = {
                Column {
                    OutlinedTextField(value = networkUrl, onValueChange = { networkUrl = it },
                        placeholder = { Text("https://…/video.m3u8") }, singleLine = false)
                    Text(tr(bn, "HTTP/HTTPS MP4, HLS (.m3u8) and DASH (.mpd) links.",
                        "HTTP/HTTPS MP4, HLS (.m3u8), DASH (.mpd) লিংক।"), fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(enabled = isNetworkStreamUrl(networkUrl), onClick = {
                    val u = networkUrl.trim(); showNetwork = false
                    onPlayUrl(Uri.parse(u), streamTitleFromUrl(u))
                }) { Text(tr(bn, "Play", "চালান")) }
            },
            dismissButton = { TextButton(onClick = { showNetwork = false }) { Text(tr(bn, "Cancel", "বাতিল")) } })
    }
    renameTarget?.let { v ->
        AlertDialog(onDismissRequest = { renameTarget = null },
            title = { Text(tr(bn, "Rename", "নাম বদলান")) },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true) },
            confirmButton = {
                Button(enabled = renameText.isNotBlank(), onClick = {
                    val name = renameText.trim()
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            try {
                                val cv = ContentValues().apply {
                                    put(MediaStore.Video.Media.DISPLAY_NAME, name) }
                                ctx.contentResolver.update(v.uri, cv, null, null) > 0
                            } catch (_: Exception) { false }
                        }
                        if (ok) { fileMsg = tr(bn, "Renamed.", "নাম বদল হয়েছে।"); refresh() }
                        else if (Build.VERSION.SDK_INT >= 30) {
                            try {
                                val pi = MediaStore.createWriteRequest(ctx.contentResolver, listOf(v.uri))
                                writeLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                fileMsg = tr(bn, "Allow access, then rename again.",
                                    "অনুমতি দিয়ে আবার rename করুন।")
                            } catch (e: Exception) { fileMsg = "Rename failed: ${e.message}" }
                        } else fileMsg = tr(bn, "Rename failed.", "Rename হয়নি।")
                    }
                    renameTarget = null
                }) { Text(tr(bn, "Rename", "নাম বদলান")) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(tr(bn, "Cancel", "বাতিল")) } })
    }
    deleteTarget?.let { v ->
        AlertDialog(onDismissRequest = { deleteTarget = null },
            title = { Text(tr(bn, "Delete video?", "ভিডিও মুছবেন?")) },
            text = { Text(v.title) },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        if (Build.VERSION.SDK_INT >= 30) {
                            try {
                                val pi = MediaStore.createDeleteRequest(ctx.contentResolver, listOf(v.uri))
                                writeLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                            } catch (e: Exception) { fileMsg = "Delete failed: ${e.message}" }
                        } else {
                            val ok = withContext(Dispatchers.IO) {
                                try { ctx.contentResolver.delete(v.uri, null, null) > 0 }
                                catch (_: Exception) { false } }
                            fileMsg = if (ok) tr(bn, "Deleted.", "মুছে গেছে।")
                                else tr(bn, "Delete failed.", "মোছা যায়নি।")
                            refresh()
                        }
                    }
                    deleteTarget = null
                }) { Text(tr(bn, "Delete", "মুছুন")) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(tr(bn, "Cancel", "বাতিল")) } })
    }
    playlistTarget?.let { v ->
        AlertDialog(onDismissRequest = { playlistTarget = null },
            title = { Text(tr(bn, "Add to playlist", "প্লেলিস্টে যোগ করুন")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (playlists.isEmpty()) Text(tr(bn, "No playlists yet.",
                    "প্লেলিস্ট নেই।"))
                playlists.forEach { pl ->
                    TextButton(onClick = {
                        prefs.addToPlaylist(pl.name, v.uri.toString())
                        playlists = prefs.playlists(); playlistTarget = null
                        fileMsg = tr(bn, "Added to ${pl.name}.", "${pl.name} এ যোগ হয়েছে।")
                    }) { Text(pl.name + " (${pl.uris.size})") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = { Text(tr(bn, "New playlist", "নতুন প্লেলিস্ট")) },
                        singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(enabled = newPlaylistName.isNotBlank(), onClick = {
                        if (prefs.createPlaylist(newPlaylistName)) {
                            prefs.addToPlaylist(newPlaylistName.trim(), v.uri.toString())
                            playlists = prefs.playlists(); newPlaylistName = ""
                            playlistTarget = null
                        } else fileMsg = tr(bn, "Playlist already exists.",
                            "এই নামে প্লেলিস্ট আছে।")
                    }) { Text(tr(bn, "Create", "তৈরি")) }
                }
            } },
            dismissButton = { TextButton(onClick = { playlistTarget = null }) {
                Text(tr(bn, "Cancel", "বাতিল")) } },
            confirmButton = {})
    }
    if (confirmBatchDelete) {
        AlertDialog(onDismissRequest = { confirmBatchDelete = false },
            title = { Text(tr(bn, "Delete ${selected.size} videos?",
                "${selected.size}টি ভিডিও মুছবেন?")) },
            text = { Text(tr(bn, "Selected videos will be deleted from the device.",
                "সিলেক্ট করা ভিডিওগুলো ডিভাইস থেকে মুছে যাবে।")) },
            confirmButton = {
                Button(onClick = {
                    val uris = videos.filter { selected.contains(it.uri.toString()) }
                        .map { it.uri }
                    confirmBatchDelete = false; selected = emptySet()
                    scope.launch {
                        if (Build.VERSION.SDK_INT >= 30) {
                            try {
                                val pi = MediaStore.createDeleteRequest(
                                    ctx.contentResolver, uris)
                                writeLauncher.launch(
                                    IntentSenderRequest.Builder(pi.intentSender).build())
                            } catch (e: Exception) { fileMsg = "Delete failed: ${e.message}" }
                        } else {
                            val n = withContext(Dispatchers.IO) {
                                uris.count { u -> try {
                                    ctx.contentResolver.delete(u, null, null) > 0
                                } catch (_: Exception) { false } } }
                            fileMsg = tr(bn, "$n videos deleted.", "${n}টি ভিডিও মুছে গেছে।")
                            refresh()
                        }
                    }
                }) { Text(tr(bn, "Delete", "মুছুন")) }
            },
            dismissButton = { TextButton(onClick = { confirmBatchDelete = false }) {
                Text(tr(bn, "Cancel", "বাতিল")) } })
    }
    batchMode?.let { mode ->
        val dests = remember(videos) {
            val fromLib = videos.mapNotNull { v ->
                val parent = v.path.substringBeforeLast('/', "")
                parent.removePrefix("/storage/emulated/0/")
                    .takeIf { it.isNotBlank() && !it.startsWith("/") } }
            (listOf("Movies", "Download", "DCIM") + fromLib).distinct().sorted()
        }
        AlertDialog(onDismissRequest = { batchMode = null },
            title = { Text(tr(bn,
                if (mode == "move") "Move ${selected.size} videos to"
                else "Copy ${selected.size} videos to",
                if (mode == "move") "${selected.size}টি ভিডিও মুভ করুন"
                else "${selected.size}টি ভিডিও কপি করুন")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                dests.forEach { dest ->
                    TextButton(onClick = {
                        val items = videos.filter { selected.contains(it.uri.toString()) }
                        batchMode = null; batchBusy = true
                        scope.launch {
                            // Keep the items whose copy actually succeeded: a
                            // move must only delete those originals, never one
                            // whose copy failed (partial copy = data loss).
                            val copiedItems = withContext(Dispatchers.IO) {
                                items.filter { v -> copyVideoTo(ctx, v, dest) } }
                            val done = copiedItems.size
                            val failed = items.size - done
                            val failedNote = if (failed > 0) tr(bn,
                                " $failed failed and kept in place.",
                                " ${failed}টি হয়নি, আগের জায়গাতেই আছে।") else ""
                            batchBusy = false
                            if (mode == "move" && done > 0) {
                                val uris = copiedItems.map { it.uri }
                                selected = emptySet()
                                if (Build.VERSION.SDK_INT >= 30) {
                                    try {
                                        val pi = MediaStore.createDeleteRequest(
                                            ctx.contentResolver, uris)
                                        writeLauncher.launch(IntentSenderRequest
                                            .Builder(pi.intentSender).build())
                                        fileMsg = tr(bn,
                                            "$done copied to $dest. Allow delete to finish move.$failedNote",
                                            "${done}টি $dest-এ কপি হয়েছে। মুভ শেষ করতে ডিলিটের অনুমতি দিন।$failedNote")
                                    } catch (e: Exception) {
                                        fileMsg = "Move: $done copied, delete failed: ${e.message}" }
                                } else {
                                    withContext(Dispatchers.IO) { uris.forEach { u ->
                                        try { ctx.contentResolver.delete(u, null, null) }
                                        catch (_: Exception) {} } }
                                    fileMsg = tr(bn, "$done videos moved to $dest.$failedNote",
                                        "${done}টি ভিডিও $dest-এ মুভ হয়েছে।$failedNote")
                                    refresh()
                                }
                            } else {
                                selected = emptySet()
                                fileMsg = if (done > 0) tr(bn,
                                    "$done videos copied to $dest.$failedNote",
                                    "${done}টি ভিডিও $dest-এ কপি হয়েছে।$failedNote")
                                else tr(bn, "Copy failed.", "কপি হয়নি।")
                                refresh()
                            }
                        }
                    }) {
                        Icon(Icons.Filled.Folder, null)
                        Spacer(Modifier.width(8.dp)); Text(dest)
                    }
                }
            } },
            dismissButton = { TextButton(onClick = { batchMode = null }) {
                Text(tr(bn, "Cancel", "বাতিল")) } },
            confirmButton = {})
    }
    update?.let { u ->
        AlertDialog(onDismissRequest = { update = null },
            title = { Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(bn, "Update available", "আপডেট আছে") + " v${u.version}",
                    Modifier.weight(1f))
                IconButton(onClick = {
                    prefs.updateSnoozeVersion = u.version
                    prefs.updateSnoozeUntil = System.currentTimeMillis() + 7L * 24 * 3600_000
                    update = null }) {
                    Icon(Icons.Filled.Close, tr(bn, "Close", "বন্ধ করুন")) }
            } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("v$APP_VERSION → v${u.version}")
                    if (u.notes.isNotBlank()) Text(u.notes.take(600))
                    if (downloadPct in 0..100) {
                        Spacer(Modifier.height(8.dp)); LinearProgressIndicator(
                            progress = { downloadPct / 100f }, modifier = Modifier.fillMaxWidth())
                        Text("$downloadPct%")
                    }
                }
            },
            confirmButton = {
                Button(enabled = downloadPct < 0, onClick = {
                    if (!Updater.canInstall(ctx)) { Updater.requestInstallPermission(ctx); return@Button }
                    downloadPct = 0
                    scope.launch {
                        val apk = Updater.download(ctx, u) { downloadPct = it }
                        downloadPct = -1
                        if (apk != null) { Updater.install(ctx, apk); update = null }
                        else updateMsg = "Download failed"
                    }
                }) { Text(tr(bn, "Download & install", "ডাউনলোড ও ইনস্টল")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    prefs.updateSnoozeVersion = u.version
                    prefs.updateSnoozeUntil = System.currentTimeMillis() + 3L * 24 * 3600_000
                    update = null }) { Text(tr(bn, "Later", "পরে")) }
            })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoRow(v: VideoItem, fav: Boolean, ink: Color, light: Boolean,
    isNew: Boolean, finished: Boolean, lastWatched: Boolean, progress: Float,
    onClick: () -> Unit, onFav: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
    onShare: () -> Unit = {}, onHide: () -> Unit = {}, onAddPlaylist: () -> Unit = {},
    selectionMode: Boolean = false, isSelected: Boolean = false,
    onLongClick: () -> Unit = {}) {
    val ctx = LocalContext.current
    var thumb by remember(v.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(v.id) {
        thumb = withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= 29)
                    ctx.contentResolver.loadThumbnail(v.uri, Size(320, 180), null)
                else MediaStore.Video.Thumbnails.getThumbnail(
                    ctx.contentResolver, v.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
            } catch (_: Exception) { null }
        }
    }
    GlassCard(Modifier.fillMaxWidth()
        .combinedClickable(onClick = onClick, onLongClick = onLongClick), light = light) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) Checkbox(checked = isSelected,
                onCheckedChange = { onClick() })
            Box(Modifier.size(width = 104.dp, height = 62.dp).clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.4f))) {
                thumb?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } ?: Icon(Icons.Filled.Movie, null, tint = ink,
                    modifier = Modifier.align(Alignment.Center))
                Text(formatDuration(v.durationMs), color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(v.title,
                        color = when {
                            finished -> ink.copy(alpha = 0.55f)
                            lastWatched -> Color(0xFF38BDF8)
                            else -> ink },
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (isNew) Text("NEW", color = Color.White, fontSize = 9.sp,
                        modifier = Modifier.background(Color(0xFFDC2626), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp))
                    if (finished) Icon(Icons.Filled.CheckCircle, "Finished",
                        tint = Color(0xFF4ADE80), modifier = Modifier.size(16.dp))
                }
                Text(listOf(resolutionBadge(v.width, v.height), formatBytes(v.sizeBytes), v.folder)
                    .filter { it.isNotBlank() }.joinToString(" • "),
                    color = ink.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1)
                if (progress > 0f && !finished) {
                    LinearProgressIndicator(progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            if (!selectionMode) IconButton(onClick = onFav) {
                Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite",
                    tint = if (fav) Color(0xFFF472B6) else ink.copy(alpha = 0.7f))
            }
            var menu by remember { mutableStateOf(false) }
            if (!selectionMode) Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, "More", tint = ink.copy(alpha = 0.8f))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("SS Share") },
                        onClick = { menu = false; onShare() })
                    DropdownMenuItem(text = { Text("Add to playlist") },
                        onClick = { menu = false; onAddPlaylist() })
                    DropdownMenuItem(text = { Text("Hide (Privacy)") },
                        onClick = { menu = false; onHide() })
                    DropdownMenuItem(text = { Text("Rename") },
                        onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Delete") },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
fun SettingsTab(prefs: Prefs, themeIdx: Int, onThemeChange: (Int) -> Unit,
    onCheckUpdate: () -> Unit, updateMsg: String) {
    val ink = palette(themeIdx).ink
    val bn = prefs.bengali
    var gestures by remember { mutableStateOf(prefs.gestures) }
    var resume by remember { mutableStateOf(prefs.resume) }
    var bg by remember { mutableStateOf(prefs.backgroundAudio) }
    var bengali by remember { mutableStateOf(prefs.bengali) }
    var clockBat by remember { mutableStateOf(prefs.clockBattery) }
    var decoder by remember { mutableStateOf(prefs.decoderMode) }
    var boost by remember { mutableIntStateOf(prefs.volumeBoost) }
    var lockMode by remember { mutableStateOf(prefs.lockMode) }
    var links by remember { mutableStateOf(prefs.linkHandling) }
    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            GlassCard(Modifier.fillMaxWidth(), light = palette(themeIdx).light) {
                Column {
                    SettingSwitch(tr(bn, "Gestures (brightness/volume/seek)", "জেসচার (ব্রাইটনেস/ভলিউম/সিক)"),
                        gestures) { gestures = it; prefs.gestures = it }
                    SettingSwitch(tr(bn, "Resume playback position", "আগের জায়গা থেকে চালু"),
                        resume) { resume = it; prefs.resume = it }
                    SettingSwitch(tr(bn, "Background audio play", "ব্যাকগ্রাউন্ড অডিও"),
                        bg) { bg = it; prefs.backgroundAudio = it }
                    SettingSwitch("বাংলা (Bengali)", bengali) { bengali = it; prefs.bengali = it }
                    SettingSwitch(tr(bn, "Show clock & battery in player", "প্লেয়ারে ঘড়ি ও ব্যাটারি"),
                        clockBat) { clockBat = it; prefs.clockBattery = it }
                    SettingSwitch(tr(bn, "Open network links with SS Player", "নেটওয়ার্ক লিংক SS Player এ খুলুন"),
                        links) { links = it; prefs.linkHandling = it }
                    Spacer(Modifier.height(8.dp))
                    Text(tr(bn, "Theme (Liquid Glass)", "থিম (Liquid Glass)"), color = ink)
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        THEME_NAMES.forEachIndexed { i, name ->
                            FilterChip(selected = themeIdx == i, onClick = { onThemeChange(i) },
                                label = { Text(name, fontSize = 11.sp) },
                                modifier = Modifier.padding(end = 6.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(tr(bn, "Decoder", "ডিকোডার"), color = ink)
                    Row {
                        FilterChip(selected = decoder == "HW", onClick = {
                            decoder = "HW"; prefs.decoderMode = "HW" },
                            label = { Text("HW") }, modifier = Modifier.padding(end = 6.dp))
                        FilterChip(selected = decoder == "SW", onClick = {
                            decoder = "SW"; prefs.decoderMode = "SW" },
                            label = { Text("SW (prefer software)") })
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(tr(bn, "Lock mode", "লক মোড"), color = ink)
                    Row {
                        FilterChip(selected = lockMode == "NORMAL", onClick = {
                            lockMode = "NORMAL"; prefs.lockMode = "NORMAL" },
                            label = { Text(tr(bn, "Normal", "সাধারণ")) },
                            modifier = Modifier.padding(end = 6.dp))
                        FilterChip(selected = lockMode == "KIDS", onClick = {
                            lockMode = "KIDS"; prefs.lockMode = "KIDS" },
                            label = { Text(tr(bn, "Kids Lock", "কিডস লক")) })
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(tr(bn, "Volume boost", "ভলিউম বুস্ট") + ": $boost%", color = ink)
                    Slider(value = boost.toFloat(), onValueChange = {
                        boost = (it / 25).toInt() * 25; prefs.volumeBoost = boost },
                        valueRange = 100f..200f)
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth(), light = palette(themeIdx).light) {
                Column {
                    Text("SS Player v$APP_VERSION", color = ink)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onCheckUpdate) {
                        Icon(Icons.Filled.SystemUpdate, null); Spacer(Modifier.width(8.dp))
                        Text(tr(bn, "Check for updates", "আপডেট চেক করুন"))
                    }
                    if (updateMsg.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(updateMsg, color = ink.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}

@Composable
fun SettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoGridItem(v: VideoItem, ink: Color, light: Boolean, isNew: Boolean,
    onClick: () -> Unit, selectionMode: Boolean = false, isSelected: Boolean = false,
    onLongClick: () -> Unit = {}) {
    val ctx = LocalContext.current
    var thumb by remember(v.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(v.id) {
        thumb = withContext(Dispatchers.IO) {
            try {
                if (Build.VERSION.SDK_INT >= 29)
                    ctx.contentResolver.loadThumbnail(v.uri, Size(320, 180), null)
                else MediaStore.Video.Thumbnails.getThumbnail(
                    ctx.contentResolver, v.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
            } catch (_: Exception) { null }
        }
    }
    GlassCard(Modifier.fillMaxWidth()
        .combinedClickable(onClick = onClick, onLongClick = onLongClick), light = light) {
        Column {
            Box(Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.4f))) {
                thumb?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                } ?: Icon(Icons.Filled.Movie, null, tint = ink,
                    modifier = Modifier.align(Alignment.Center))
                if (selectionMode) Checkbox(checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.align(Alignment.TopEnd))
                if (isNew) Text("NEW", color = Color.White, fontSize = 9.sp,
                    modifier = Modifier.align(Alignment.TopStart)
                        .background(Color(0xFFDC2626), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp))
                Text(formatDuration(v.durationMs), color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(v.title, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp)
        }
    }
}


/** Copy one video into a public folder (relative path like "Movies") via
 *  MediaStore, streaming so large files never load into memory. */
fun copyVideoTo(ctx: android.content.Context, v: VideoItem, destRel: String): Boolean {
    return try {
        val ext = v.title.substringAfterLast('.', "mp4").lowercase()
        val mime = when (ext) {
            "mkv" -> "video/x-matroska"; "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"; "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"; "ts" -> "video/mp2t"
            "m4v" -> "video/x-m4v"; else -> "video/mp4"
        }
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, v.title)
            put(MediaStore.Video.Media.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, destRel)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            } else {
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA,
                    "/storage/emulated/0/$destRel/${v.title}")
            }
        }
        val out = ctx.contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
        val ok = try {
            val input = ctx.contentResolver.openInputStream(v.uri)
            val output = if (input != null)
                ctx.contentResolver.openOutputStream(out) else null
            if (input == null || output == null) {
                try { input?.close() } catch (_: Exception) {}
                try { output?.close() } catch (_: Exception) {}
                false
            } else {
                input.use { i -> output.use { o -> i.copyTo(o, 256 * 1024) } }
                true
            }
        } catch (_: Exception) { false }
        if (!ok) {
            try { ctx.contentResolver.delete(out, null, null) } catch (_: Exception) {}
            return false
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val done = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0) }
            ctx.contentResolver.update(out, done, null, null)
        }
        true
    } catch (_: Exception) { false }
}
