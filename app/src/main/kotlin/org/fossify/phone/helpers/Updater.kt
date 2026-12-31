package org.fossify.phone.helpers

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import org.fossify.commons.extensions.toast
import org.fossify.phone.BuildConfig
import org.fossify.phone.R
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppUpdate(val build: Int, val url: String, val size: Long, val sha256: String)

/** Updates from the GitHub releases of dvaosem/phone28. Nothing about the user or the phone is sent there. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/dvaosem/phone28/releases/latest"
    private const val DOWNLOADS = "https://github.com/dvaosem/phone28/releases/download/"
    private const val ASSET = "phone28.apk"
    private const val TIMEOUT_MS = 15_000

    fun parse(json: String): AppUpdate? {
        val release = JSONObject(json)
        val build = release.optString("tag_name").removePrefix("build-").toIntOrNull() ?: return null
        val assets = release.optJSONArray("assets") ?: return null
        val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name") == ASSET } ?: return null
        val url = asset.optString("browser_download_url")
        val sha256 = asset.optString("digest").removePrefix("sha256:")
        if (!url.startsWith(DOWNLOADS) || sha256.length != 64) return null
        return AppUpdate(build, url, asset.optLong("size"), sha256)
    }

    /** The newest version when it is newer than this one. Blocking, throws without a connection. */
    fun findUpdate(): AppUpdate? {
        val connection = open(LATEST)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("GitHub: ${connection.responseCode}")
            return parse(connection.inputStream.bufferedReader().readText())?.takeIf { it.build > BuildConfig.VERSION_CODE }
        } finally {
            connection.disconnect()
        }
    }

    /** Blocking. Checks that the file came through complete and unchanged. */
    fun download(context: Context, update: AppUpdate, onProgress: (percent: Int) -> Unit): File {
        val file = File(context.cacheDir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(update.url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("GitHub: ${connection.responseCode}")
            var done = 0L
            var shown = -1
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        done += count
                        val percent = if (update.size > 0) (done * 100 / update.size).toInt().coerceAtMost(100) else 0
                        if (percent != shown) {
                            shown = percent
                            onProgress(percent)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        if (digest.digest().joinToString("") { "%02x".format(it) } != update.sha256) {
            file.delete()
            throw IOException(context.getString(R.string.update_damaged))
        }
        return file
    }

    /** Hands the file over to Android, which asks for a confirmation and checks the signature. Blocking. */
    fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(file.length())
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite(ASSET, 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val status = PendingIntent.getBroadcast(context, sessionId, Intent(context, UpdateReceiver::class.java), flags)
            session.commit(status.intentSender)
        }
        file.delete()
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        setRequestProperty("User-Agent", "Phone28")
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }

            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> context.toast(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: context.getString(R.string.update_failed))
        }
    }
}
