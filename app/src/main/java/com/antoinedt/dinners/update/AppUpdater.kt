package com.antoinedt.dinners.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** A newer build is published; waiting for "Mettre à jour" or "Plus tard". */
    data class Available(val build: Int) : UpdateState
    data class Downloading(val build: Int, val progress: Float) : UpdateState
    /** Android needs "Installer des applis inconnues" allowed for Repas first. */
    data class NeedsPermission(val build: Int) : UpdateState
    /** The system's install screen is up (or about to be). */
    data class Installing(val build: Int) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Self-update from this repo's GitHub releases. Every push to main builds the APK and publishes
 * a release tagged `build-<N>` with `app-release.apk`, where N is the workflow run number and also
 * the APK's versionCode, so "newer" is just a higher N. Other releases in the repo (another app)
 * are ignored. Android never lets an app replace itself silently, so the last step is the
 * system's own "Mettre à jour cette appli ?" screen. The APK is always signed with the same key,
 * so it installs over the current app and keeps all its data.
 */
object AppUpdater {
    private const val RELEASES_URL = "https://api.github.com/repos/antoinedt/repas/releases?per_page=20"
    private val TAG = Regex("^build-(\\d+)$")
    private const val ASSET = "app-release.apk"
    private const val ACTION_INSTALL_STATUS = "com.antoinedt.dinners.UPDATE_INSTALL_STATUS"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Result of a check started from the menu ("à jour", or why it failed), for a snackbar. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()
    fun noticeShown() { _notice.value = null }

    private var checkedAtLaunch = false
    private var latest: Release? = null
    private var downloaded: File? = null

    internal data class Release(val build: Int, val url: String, val size: Long)

    fun currentBuild(context: Context): Long = runCatching {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    }.getOrDefault(0L)

    /** Once per app start; silent unless a newer build exists. */
    fun checkAtLaunch(context: Context) {
        if (checkedAtLaunch) return
        checkedAtLaunch = true
        check(context, manual = false)
    }

    fun check(context: Context, manual: Boolean = true) {
        val s = _state.value
        if (s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.Installing) return
        val app = context.applicationContext
        scope.launch {
            _state.value = UpdateState.Checking
            _state.value = runCatching {
                val newest = fetchLatest()
                latest = newest
                if (newest != null && newest.build > currentBuild(app)) {
                    UpdateState.Available(newest.build)
                } else {
                    if (manual) _notice.value = "Repas est à jour (build ${currentBuild(app)})."
                    UpdateState.UpToDate
                }
            }.getOrElse {
                if (manual) _notice.value = "Impossible de vérifier les mises à jour : ${it.message}"
                UpdateState.Idle
            }
        }
    }

    /** "Plus tard": hide the prompt until the next check. */
    fun dismiss() {
        val s = _state.value
        if (s is UpdateState.Available || s is UpdateState.NeedsPermission || s is UpdateState.Failed) {
            _state.value = UpdateState.Idle
        }
    }

    /** Downloads the newest APK (if not done already) and opens the system install screen. */
    fun update(context: Context) {
        val release = latest ?: return
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val file = downloaded?.takeIf { it.exists() && (release.size <= 0 || it.length() == release.size) }
                    ?: download(app, release).also { downloaded = it }
                install(app, release, file)
            }.onFailure { _state.value = UpdateState.Failed("La mise à jour a échoué : ${it.message}") }
        }
    }

    /** Back from the "install unknown apps" switch: carry on with the update that was waiting. */
    fun resumeAfterPermission(context: Context) {
        if (_state.value is UpdateState.NeedsPermission && context.packageManager.canRequestPackageInstalls()) {
            update(context)
        }
    }

    fun openInstallPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Repas")
        }

    /** The highest `build-N` release that has the APK. */
    private fun fetchLatest(): Release? {
        val conn = open(RELEASES_URL).apply { setRequestProperty("Accept", "application/vnd.github+json") }
        val body = try {
            if (conn.responseCode != 200) error("GitHub a répondu ${conn.responseCode}")
            conn.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            conn.disconnect()
        }
        return parseReleases(body)
    }

    internal fun parseReleases(json: String): Release? {
        val releases = JSONArray(json)
        var best: Release? = null
        for (i in 0 until releases.length()) {
            val r = releases.optJSONObject(i) ?: continue
            if (r.optBoolean("draft")) continue
            val build = TAG.find(r.optString("tag_name"))?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (best != null && build <= best.build) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                if (a.optString("name") != ASSET) continue
                val url = a.optString("browser_download_url").takeIf { it.isNotBlank() } ?: continue
                best = Release(build, url, a.optLong("size", 0L))
            }
        }
        return best
    }

    /** For tests: the build number [parseReleases] would pick. */
    internal fun newestBuild(json: String): Int? = parseReleases(json)?.build

    private fun download(context: Context, release: Release): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "repas-build-${release.build}.apk")
        _state.value = UpdateState.Downloading(release.build, 0f)
        val conn = open(release.url).apply { instanceFollowRedirects = true }
        try {
            if (conn.responseCode != 200) error("le téléchargement a répondu ${conn.responseCode}")
            val total = if (release.size > 0) release.size else conn.contentLengthLong
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var received = 0L
                    var lastShown = 0f
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        received += n
                        val progress = if (total > 0) received.toFloat() / total else 0f
                        if (progress - lastShown >= 0.02f) {
                            lastShown = progress
                            _state.value = UpdateState.Downloading(release.build, progress)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (release.size > 0 && file.length() != release.size) error("le téléchargement est incomplet")
        return file
    }

    private suspend fun install(context: Context, release: Release, apk: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(release.build)
            return
        }
        _state.value = UpdateState.Installing(release.build)
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("repas.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            withContext(Dispatchers.Main) { listenForResult(context) }
            val intent = Intent(ACTION_INSTALL_STATUS).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    private var receiverRegistered = false

    /** The installer reports back here: show its confirmation screen, or why it failed. */
    private fun listenForResult(context: Context) {
        if (receiverRegistered) return
        receiverRegistered = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = if (Build.VERSION.SDK_INT >= 33) {
                            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        } else {
                            intent.getParcelableExtra(Intent.EXTRA_INTENT)
                        }
                        confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { ctx.startActivity(it) } }
                    }
                    PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.Idle
                    else -> {
                        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                        // Aborted = the install screen was cancelled: ask again next launch.
                        _state.value = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                            UpdateState.Idle
                        } else {
                            UpdateState.Failed("L'installation a échoué${message?.let { " : $it" } ?: ""}")
                        }
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context.applicationContext,
            receiver,
            IntentFilter(ACTION_INSTALL_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}
