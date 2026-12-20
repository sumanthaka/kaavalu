package app.homecctv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updates from cctv-server. tools/publish_app.sh uploads a signed APK to the
 * server; the app compares versions on start and, when asked, downloads it and hands
 * it to Android's installer, which asks the user to confirm.
 */
object Updates {
    private const val ACTION_STATUS = "app.homecctv.INSTALL_STATUS"

    data class Release(val versionCode: Long, val versionName: String)

    /** null while idle; otherwise what to show, e.g. "Downloading… 40%". */
    var progress by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The newer release on the server, or null if this app is up to date. Blocking. */
    fun available(): Release? = runCatching {
        val o = Api.getJson("/api/app")
        Release(o.getLong("versionCode"), o.getString("versionName"))
    }.getOrNull()?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }

    /** Android asks once per app before it may install updates. */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Downloads the APK into an install session and starts the system installer. Blocking. */
    fun install(context: Context) {
        error = null
        progress = "Downloading…"
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val conn = URL(Tailnet.API + "/app.apk").openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000
                conn.readTimeout = 60_000
                try {
                    if (conn.responseCode != 200) throw IOException("Server error ${conn.responseCode}")
                    val total = conn.contentLengthLong
                    session.openWrite("kaavalu.apk", 0, total).use { out ->
                        conn.inputStream.use { input ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) progress = "Downloading… ${done * 100 / total}%"
                            }
                        }
                        session.fsync(out)
                    }
                } finally {
                    conn.disconnect()
                }
                progress = "Installing…"
                val status = Intent(ACTION_STATUS).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, status, flags).intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(id)
            progress = null
            error = "Update failed. Try again on Wi-Fi."
        }
    }

    /** Receives the installer's answer; register while the activity is alive. */
    fun register(context: Context): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        confirm?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    PackageInstaller.STATUS_SUCCESS -> progress = null
                    else -> {
                        progress = null
                        error = "Update wasn't installed."
                    }
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        return receiver
    }
}
