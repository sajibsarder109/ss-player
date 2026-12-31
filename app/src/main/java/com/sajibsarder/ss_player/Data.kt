package com.sajibsarder.ss_player

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class SSPlayerApp : Application()

data class VideoItem(
    val id: Long, val uri: Uri, val title: String, val folder: String,
    val durationMs: Long, val sizeBytes: Long, val width: Int, val height: Int,
    val dateModified: Long, val path: String = "", val isAudio: Boolean = false
)

data class Playlist(val name: String, val uris: List<String>)

enum class SortMode { NAME, DATE, SIZE, DURATION }

object Library {
    suspend fun scan(ctx: Context): List<VideoItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<VideoItem>()
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DATE_MODIFIED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DATA
        )
        try {
            ctx.contentResolver.query(collection, proj, null, null,
                MediaStore.Video.Media.DATE_MODIFIED + " DESC")?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val iSize = c.getColumnIndex(MediaStore.Video.Media.SIZE)
                val iW = c.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val iH = c.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val iDate = c.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                val iBucket = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val iData = c.getColumnIndex(MediaStore.Video.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    out += VideoItem(
                        id, ContentUris.withAppendedId(collection, id),
                        c.getString(iName) ?: "Video",
                        (if (iBucket >= 0) c.getString(iBucket) else null) ?: "Videos",
                        c.getLong(iDur), if (iSize >= 0) c.getLong(iSize) else 0,
                        if (iW >= 0) c.getInt(iW) else 0, if (iH >= 0) c.getInt(iH) else 0,
                        if (iDate >= 0) c.getLong(iDate) else 0,
                        if (iData >= 0) c.getString(iData) ?: "" else ""
                    )
                }
            }
        } catch (_: Exception) {}
        out
    }

    suspend fun scanAudio(ctx: Context): List<VideoItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<VideoItem>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.DATA
        )
        try {
            ctx.contentResolver.query(collection, proj, null, null,
                MediaStore.Audio.Media.DATE_MODIFIED + " DESC")?.use { c ->
                fun idx(name: String) = c.getColumnIndex(name)
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = idx(MediaStore.Audio.Media.TITLE)
                val iName = idx(MediaStore.Audio.Media.DISPLAY_NAME)
                val iArtist = idx(MediaStore.Audio.Media.ARTIST)
                val iDur = idx(MediaStore.Audio.Media.DURATION)
                val iSize = idx(MediaStore.Audio.Media.SIZE)
                val iDate = idx(MediaStore.Audio.Media.DATE_MODIFIED)
                val iData = idx(MediaStore.Audio.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val title = (if (iTitle >= 0) c.getString(iTitle) else null)
                        ?: (if (iName >= 0) c.getString(iName) else null) ?: "Audio"
                    out += VideoItem(
                        id, ContentUris.withAppendedId(collection, id), title,
                        (if (iArtist >= 0) c.getString(iArtist) else null) ?: "Music",
                        if (iDur >= 0) c.getLong(iDur) else 0,
                        if (iSize >= 0) c.getLong(iSize) else 0, 0, 0,
                        if (iDate >= 0) c.getLong(iDate) else 0,
                        if (iData >= 0) c.getString(iData) ?: "" else "",
                        isAudio = true
                    )
                }
            }
        } catch (_: Exception) {}
        out
    }
}

class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("ssplayer", Context.MODE_PRIVATE)
    var gestures: Boolean get() = p.getBoolean("gestures", true); set(v) = p.edit().putBoolean("gestures", v).apply()
    var resume: Boolean get() = p.getBoolean("resume", true); set(v) = p.edit().putBoolean("resume", v).apply()
    var backgroundAudio: Boolean get() = p.getBoolean("bgaudio", false); set(v) = p.edit().putBoolean("bgaudio", v).apply()
    var bengali: Boolean get() = p.getBoolean("bn", false); set(v) = p.edit().putBoolean("bn", v).apply()
    var sort: String get() = p.getString("sort", "DATE")!!; set(v) = p.edit().putString("sort", v).apply()
    var lastUpdateCheck: Long get() = p.getLong("upd", 0); set(v) = p.edit().putLong("upd", v).apply()
    // Update popup snooze: "Later" = 3 days, cross (X) = 7 days, per version.
    var updateSnoozeUntil: Long get() = p.getLong("updSnoozeUntil", 0); set(v) = p.edit().putLong("updSnoozeUntil", v).apply()
    var updateSnoozeVersion: String get() = p.getString("updSnoozeVer", "")!!; set(v) = p.edit().putString("updSnoozeVer", v).apply()
    var theme: Int get() = p.getInt("theme", 0); set(v) = p.edit().putInt("theme", v).apply()
    var clockBattery: Boolean get() = p.getBoolean("clockbat", false); set(v) = p.edit().putBoolean("clockbat", v).apply()
    /** "HW" or "SW" (software-prefer). Applies on next playback start. */
    var decoderMode: String get() = p.getString("decoder", "HW")!!; set(v) = p.edit().putString("decoder", v).apply()
    var volumeBoost: Int get() = p.getInt("boost", 100); set(v) = p.edit().putInt("boost", v).apply()
    /** "NORMAL" or "KIDS" lock. */
    var lockMode: String get() = p.getString("lockmode", "NORMAL")!!; set(v) = p.edit().putString("lockmode", v).apply()
    var linkHandling: Boolean get() = p.getBoolean("links", true); set(v) = p.edit().putBoolean("links", v).apply()
    var subColor: Int get() = p.getInt("subcolor", 0); set(v) = p.edit().putInt("subcolor", v).apply()
    var subBorder: Boolean get() = p.getBoolean("subborder", true); set(v) = p.edit().putBoolean("subborder", v).apply()
    var lastWatched: String get() = p.getString("lastwatched", "")!!; set(v) = p.edit().putString("lastwatched", v).apply()

    fun finished(): Set<String> = p.getStringSet("finished", emptySet()) ?: emptySet()
    fun watchedUris(): Set<String> = finished() + recents().toSet()

    fun savePosition(uri: String, pos: Long, dur: Long) {
        lastWatched = uri
        if (dur > 0 && pos > dur - 5000) {
            p.edit().remove("pos:$uri")
                .putStringSet("finished", finished() + uri).apply()
        } else if (pos > 3000) p.edit().putLong("pos:$uri", pos).apply()
    }
    fun position(uri: String) = p.getLong("pos:$uri", 0)
    fun favorites(): Set<String> = p.getStringSet("favs", emptySet()) ?: emptySet()
    fun toggleFavorite(uri: String): Boolean {
        val s = favorites().toMutableSet()
        val now = if (s.contains(uri)) { s.remove(uri); false } else { s.add(uri); true }
        p.edit().putStringSet("favs", s).apply(); return now
    }
    fun recents(): List<String> =
        try { JSONArray(p.getString("recents", "[]")).let { a -> List(a.length()) { a.getString(it) } } }
        catch (_: Exception) { emptyList() }
    // ---- v1.2.0: grid, privacy, playlists, customise ----
    var gridView: Boolean get() = p.getBoolean("grid", false); set(v) = p.edit().putBoolean("grid", v).apply()
    var privacyPin: String get() = p.getString("privpin", "")!!; set(v) = p.edit().putString("privpin", v).apply()
    fun hiddenUris(): Set<String> = p.getStringSet("hidden", emptySet()) ?: emptySet()
    fun setHidden(uri: String, hide: Boolean) {
        val s = hiddenUris().toMutableSet()
        if (hide) s.add(uri) else s.remove(uri)
        p.edit().putStringSet("hidden", s).apply()
    }
    /** PIN reset path: clears PIN and unhides everything (no data loss). */
    fun resetPrivacy() { p.edit().remove("privpin").remove("hidden").apply() }
    fun quickActions(): List<QuickAction> = parseQuickActions(p.getStringSet("quick", null))
    fun setQuickActions(actions: List<QuickAction>) =
        p.edit().putStringSet("quick", actions.map { it.name }.toSet()).apply()

    fun playlists(): List<Playlist> = try {
        val a = JSONArray(p.getString("playlists", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i); val u = o.getJSONArray("uris")
            Playlist(o.getString("name"), List(u.length()) { u.getString(it) })
        }
    } catch (_: Exception) { emptyList() }
    private fun savePlaylists(list: List<Playlist>) {
        val a = JSONArray()
        list.forEach { pl -> a.put(JSONObject().put("name", pl.name)
            .put("uris", JSONArray(pl.uris))) }
        p.edit().putString("playlists", a.toString()).apply()
    }
    fun createPlaylist(name: String): Boolean {
        val n = name.trim(); if (n.isEmpty()) return false
        val list = playlists(); if (list.any { it.name == n }) return false
        savePlaylists(list + Playlist(n, emptyList())); return true
    }
    fun deletePlaylist(name: String) = savePlaylists(playlists().filter { it.name != name })
    fun addToPlaylist(name: String, uri: String) = savePlaylists(playlists().map {
        if (it.name == name) it.copy(uris = playlistAdd(it.uris, uri)) else it })
    fun removeFromPlaylist(name: String, uri: String) = savePlaylists(playlists().map {
        if (it.name == name) it.copy(uris = playlistRemove(it.uris, uri)) else it })

    fun addRecent(uri: String) {
        val l = (listOf(uri) + recents().filter { it != uri }).take(50)
        p.edit().putString("recents", JSONArray(l).toString()).apply()
    }
}

/** EN/BN strings (main UI). */
fun tr(bn: Boolean, en: String, bnText: String) = if (bn) bnText else en
