
package com.sajibsarder.ss_player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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
        handleIntent(intent)
        val prefs = Prefs(this)
        setContent {
            SSTheme {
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
                    HomeScreen(prefs) { list, idx -> playing = Triple(list, idx, null) }
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) {
            intentUri = uri
            intentTitle = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
        }
    }
}

@Composable
fun SSTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF7DD3FC), background = Color(0xFF0B1026),
            surface = Color(0xFF141B3D), onBackground = Color.White, onSurface = Color.White
        ), content = content)
}

@Composable
fun GlassBackground(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(
        Brush.verticalGradient(listOf(Color(0xFF0B1026), Color(0xFF1B2A6B), Color(0xFF0E3A4D))))) {
        Box(Modifier.size(320.dp).offset(x = (-80).dp, y = (-60).dp)
            .background(Color(0xFF38BDF8).copy(alpha = 0.18f), RoundedCornerShape(160.dp)))
        Box(Modifier.size(280.dp).align(Alignment.BottomEnd).offset(x = 80.dp, y = 60.dp)
            .background(Color(0xFFA78BFA).copy(alpha = 0.16f), RoundedCornerShape(140.dp)))
        content()
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(18.dp))
        .background(Color.White.copy(alpha = 0.08f))
        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(18.dp))
        .padding(12.dp)) { content() }
}

enum class Tab { FOLDERS, VIDEOS, RECENT, FAVORITES, SETTINGS }

@Composable
fun HomeScreen(prefs: Prefs, onPlay: (List<VideoItem>, Int) -> Unit) {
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
    val scope = rememberCoroutineScope()

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    suspend fun refresh() { loading = true; videos = Library.scan(ctx); loading = false }
    LaunchedEffect(granted) { if (granted) refresh() else loading = false }
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        if (now - prefs.lastUpdateCheck > 24 * 3600_000L) {
            prefs.lastUpdateCheck = now
            Updater.check()?.let { update = it }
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

    GlassBackground {
        Scaffold(containerColor = Color.Transparent,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF101736).copy(alpha = 0.92f)) {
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
                    Text("SS Player", fontSize = 26.sp, color = Color.White, modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { refresh() } }) {
                        Icon(Icons.Filled.Refresh, "Refresh", tint = Color.White)
                    }
                    var sortMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.Filled.Sort, "Sort", tint = Color.White)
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
                }
                when {
                    !granted -> Column(Modifier.padding(24.dp)) {
                        Text(tr(bn, "Allow video access to show your library.",
                            "লাইব্রেরি দেখাতে ভিডিও অ্যাক্সেস দিন।"), color = Color.White)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { permLauncher.launch(permission) }) {
                            Text(tr(bn, "Allow", "অনুমতি দিন"))
                        }
                    }
                    loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    tab == Tab.SETTINGS -> SettingsTab(prefs,
                        onCheckUpdate = {
                            scope.launch {
                                updateMsg = tr(bn, "Checking…", "চেক হচ্ছে…")
                                val u = Updater.check()
                                if (u != null) { update = u; updateMsg = "" }
                                else updateMsg = tr(bn, "You are on the latest version (v$APP_VERSION).",
                                    "আপনি সর্বশেষ ভার্সনে আছেন (v$APP_VERSION)।")
                            }
                        }, updateMsg = updateMsg)
                    tab == Tab.FOLDERS && folder == null -> {
                        val folders = videos.groupBy { it.folder }.entries
                            .sortedBy { it.key.lowercase() }
                        LazyColumn(Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(folders) { (name, list) ->
                                GlassCard(Modifier.fillMaxWidth().clickable { folder = name }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Folder, null, tint = Color(0xFF7DD3FC),
                                            modifier = Modifier.size(40.dp))
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(name, color = Color.White, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis)
                                            Text("${list.size} ${tr(bn,"videos","ভিডিও")}",
                                                color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val base = when {
                            folder != null -> videos.filter { it.folder == folder }
                            tab == Tab.RECENT -> prefs.recents().mapNotNull { r ->
                                videos.firstOrNull { it.uri.toString() == r } }
                            tab == Tab.FAVORITES -> videos.filter { favs.contains(it.uri.toString()) }
                            else -> videos
                        }
                        val list = sorted(base)
                        if (folder != null) {
                            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { folder = null }) {
                                    Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White)
                                }
                                Text(folder!!, color = Color.White)
                            }
                        }
                        if (list.isEmpty()) {
                            Text(tr(bn, "No videos found.", "কোনো ভিডিও পাওয়া যায়নি।"),
                                color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(24.dp))
                        }
                        LazyColumn(Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(list) { idx, v ->
                                VideoRow(v, favs.contains(v.uri.toString()),
                                    onClick = { onPlay(list, idx) },
                                    onFav = { prefs.toggleFavorite(v.uri.toString()); favs = prefs.favorites() })
                            }
                            item { Spacer(Modifier.height(16.dp)) }
                        }
                    }
                }
            }
        }
    }

    update?.let { u ->
        AlertDialog(onDismissRequest = { update = null },
            title = { Text(tr(bn, "Update available", "আপডেট আছে") + " v${u.version}") },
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
                TextButton(onClick = { update = null }) { Text(tr(bn, "Later", "পরে")) }
            })
    }
}

@Composable
fun VideoRow(v: VideoItem, fav: Boolean, onClick: () -> Unit, onFav: () -> Unit) {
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
    GlassCard(Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 104.dp, height = 62.dp).clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.4f))) {
                thumb?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } ?: Icon(Icons.Filled.Movie, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center))
                Text(formatDuration(v.durationMs), color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(v.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(resolutionBadge(v.width, v.height), formatBytes(v.sizeBytes), v.folder)
                    .filter { it.isNotBlank() }.joinToString(" • "),
                    color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1)
            }
            IconButton(onClick = onFav) {
                Icon(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite",
                    tint = if (fav) Color(0xFFF472B6) else Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
fun SettingsTab(prefs: Prefs, onCheckUpdate: () -> Unit, updateMsg: String) {
    val bn = prefs.bengali
    var gestures by remember { mutableStateOf(prefs.gestures) }
    var resume by remember { mutableStateOf(prefs.resume) }
    var bg by remember { mutableStateOf(prefs.backgroundAudio) }
    var bengali by remember { mutableStateOf(prefs.bengali) }
    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    SettingSwitch(tr(bn, "Gestures (brightness/volume/seek)", "জেসচার (ব্রাইটনেস/ভলিউম/সিক)"),
                        gestures) { gestures = it; prefs.gestures = it }
                    SettingSwitch(tr(bn, "Resume playback position", "আগের জায়গা থেকে চালু"),
                        resume) { resume = it; prefs.resume = it }
                    SettingSwitch(tr(bn, "Background audio play", "ব্যাকগ্রাউন্ড অডিও"),
                        bg) { bg = it; prefs.backgroundAudio = it }
                    SettingSwitch("বাংলা (Bengali)", bengali) { bengali = it; prefs.bengali = it }
                }
            }
        }
        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Text("SS Player v$APP_VERSION", color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onCheckUpdate) {
                        Icon(Icons.Filled.SystemUpdate, null); Spacer(Modifier.width(8.dp))
                        Text(tr(bn, "Check for updates", "আপডেট চেক করুন"))
                    }
                    if (updateMsg.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(updateMsg, color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}

@Composable
fun SettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
