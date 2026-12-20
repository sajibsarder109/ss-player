package com.sajibsarder.ss_player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val notes: String, val apkUrl: String, val apkName: String)

object Updater {
    private const val API = "https://api.github.com/repos/sajibsarder109/ss-player/releases/latest"

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000; readTimeout = 15000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SSPlayer")
            }
            if (conn.responseCode != 200) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name")
            if (!isNewerVersion(tag, APP_VERSION)) return@withContext null
            val version = tag.removePrefix("v")
            val assets = json.optJSONArray("assets") ?: return@withContext null
            val abis = Build.SUPPORTED_ABIS.toList()
            var chosen: JSONObject? = null
            for (abi in abis) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i); val name = a.optString("name")
                    if (name == "SSPlayer-v$version-$abi.apk" || name == "app-$abi-release.apk") { chosen = a; break }
                }
                if (chosen != null) break
            }
            val a = chosen ?: return@withContext null
            UpdateInfo(version, json.optString("body"), a.optString("browser_download_url"), a.optString("name"))
        } catch (_: Exception) { null }
    }

    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File? =
        withContext(Dispatchers.IO) {
            try {
                val dir = File(ctx.getExternalFilesDir(null), "updates").apply { mkdirs() }
                val tmp = File(dir, info.apkName + ".tmp"); val out = File(dir, info.apkName)
                val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000; readTimeout = 30000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "SSPlayer")
                }
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    tmp.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
                        while (input.read(buf).also { n = it } > 0) {
                            o.write(buf, 0, n); done += n
                            if (total > 0) withContext(Dispatchers.Main) { onProgress((done * 100 / total).toInt()) }
                        }
                    }
                }
                if (out.exists()) out.delete()
                if (!tmp.renameTo(out)) return@withContext null
                out
            } catch (_: Exception) { null }
        }

    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "com.sajibsarder.ss_player.fileprovider", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
