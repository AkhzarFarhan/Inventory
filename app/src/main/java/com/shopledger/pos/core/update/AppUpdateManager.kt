package com.shopledger.pos.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.shopledger.pos.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val currentVersion: String, val currentCode: Long) : UpdateStatus
    data class UpdateAvailable(
        val latestVersion: String,
        val latestCode: Long,
        val currentVersion: String,
        val currentCode: Long,
        val downloadUrl: String,
        val releaseNotes: String,
        val apkSize: Long
    ) : UpdateStatus
    data class Downloading(val progress: Float, val bytesDownloaded: Long, val totalBytes: Long) : UpdateStatus
    data class ReadyToInstall(val apkFile: File) : UpdateStatus
    /** The new version is signed with another key, so Android will not install it over this one. */
    data class NeedsReinstall(val downloadUrl: String) : UpdateStatus
    data class Error(val message: String) : UpdateStatus
}

/** Self-update for the version given out as a file. The Play Store build has none of this ([BuildConfig.SELF_UPDATE]). */
object AppUpdateManager {
    private const val GITHUB = "https://github.com/AkhzarFarhan"
    private const val VERSION_FILE = "inventory-version.json"
    private const val APK_FILE = "ShopLedgerPOS.apk"

    /**
     * Folders holding [VERSION_FILE] and [APK_FILE], tried in order. These are plain download links on purpose: the GitHub
     * API allows only 60 calls an hour per internet address, and on Indian mobile networks many shops share one address.
     */
    private val RELEASE_FOLDERS = listOf(
        "$GITHUB/ubiverse-releases/releases/download/inventory-latest",
        "$GITHUB/Inventory/releases/latest/download",
    )

    private const val PREFS = "shopledger_update_prefs"
    private const val KEY_LAST_CHECK = "last_check"
    private const val USER_AGENT = "ShopLedger-POS-Android"

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun getCurrentVersionInfo(context: Context): Pair<String, Long> {
        return try {
            val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val vName = pInfo.versionName ?: "1.0.0"
            val vCode = PackageInfoCompat.getLongVersionCode(pInfo)
            Pair(vName, vCode)
        } catch (_: Exception) {
            Pair("1.0.0", 1L)
        }
    }

    fun isNewerVersion(
        currentVersionName: String,
        currentVersionCode: Long,
        remoteTag: String,
        remoteVersionCode: Long?
    ): Boolean {
        if (remoteVersionCode != null && remoteVersionCode > 0) {
            return remoteVersionCode > currentVersionCode
        }

        val currentParts = currentVersionName.trimStart { it == 'v' || it == 'V' }
            .split(".")
            .mapNotNull { it.takeWhile { ch -> ch.isDigit() }.toLongOrNull() }

        val remoteParts = remoteTag.trimStart { it == 'v' || it == 'V' }
            .removePrefix("inventory-")
            .removePrefix("v")
            .split(".")
            .mapNotNull { it.takeWhile { ch -> ch.isDigit() }.toLongOrNull() }

        if (currentParts.isEmpty() || remoteParts.isEmpty()) {
            return false
        }

        val maxLength = maxOf(currentParts.size, remoteParts.size)
        for (i in 0 until maxLength) {
            val curr = currentParts.getOrElse(i) { 0L }
            val remote = remoteParts.getOrElse(i) { 0L }
            if (remote > curr) return true
            if (remote < curr) return false
        }
        return false
    }

    /** Looks for a newer version. Without internet the result is [UpdateStatus.Error], never "up to date". */
    suspend fun checkForUpdates(context: Context): UpdateStatus = withContext(Dispatchers.IO) {
        _status.value = UpdateStatus.Checking
        val (currentVersion, currentCode) = getCurrentVersionInfo(context)
        val result = try {
            val remote = RELEASE_FOLDERS.firstNotNullOfOrNull(::fetchRemoteVersion)
            if (remote != null && isNewerVersion(currentVersion, currentCode, remote.name, remote.code)) {
                UpdateStatus.UpdateAvailable(
                    latestVersion = remote.name.removePrefix("v"),
                    latestCode = remote.code,
                    currentVersion = currentVersion,
                    currentCode = currentCode,
                    downloadUrl = remote.apkUrl,
                    releaseNotes = remote.notes,
                    apkSize = remote.apkSize,
                )
            } else {
                UpdateStatus.UpToDate(currentVersion, currentCode)
            }
        } catch (e: Exception) {
            UpdateStatus.Error(e.localizedMessage ?: "Failed to check for updates")
        }
        _status.value = result
        result
    }

    internal data class RemoteVersion(val name: String, val code: Long, val apkUrl: String, val notes: String, val apkSize: Long)

    /** Null when this folder has no release; throws when it could not be reached. */
    private fun fetchRemoteVersion(folder: String): RemoteVersion? {
        val request = Request.Builder().url("$folder/$VERSION_FILE").header("User-Agent", USER_AGENT).get().build()
        return httpClient.newCall(request).execute().use { response ->
            when {
                response.isSuccessful -> parseRemoteVersion(response.body?.string().orEmpty(), folder)
                response.code == 404 -> null
                else -> throw IOException("HTTP ${response.code}")
            }
        }
    }

    internal fun parseRemoteVersion(json: String, folder: String): RemoteVersion? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val code = o.optLong("versionCode", 0L)
        if (code <= 0L) return null
        return RemoteVersion(
            name = o.optString("versionName", code.toString()),
            code = code,
            apkUrl = "$folder/$APK_FILE",
            notes = o.optString("notes", "").trim(),
            apkSize = o.optLong("apkSize", 0L),
        )
    }

    suspend fun downloadUpdate(context: Context, downloadUrl: String): Result<File> = withContext(Dispatchers.IO) {
        try {
            _status.value = UpdateStatus.Downloading(0f, 0L, 0L)

            val request = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                val errorMsg = "Download failed: HTTP ${response.code}"
                _status.value = UpdateStatus.Error(errorMsg)
                return@withContext Result.failure(Exception(errorMsg))
            }

            val body = response.body ?: throw IllegalStateException("Download body was empty")
            val totalBytes = body.contentLength()

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val destinationFile = File(updatesDir, "ShopLedgerPOS-update.apk")
            if (destinationFile.exists()) {
                destinationFile.delete()
            }

            body.byteStream().use { input ->
                FileOutputStream(destinationFile).use { output ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    var totalDownloaded = 0L

                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        totalDownloaded += bytesRead

                        val progress = if (totalBytes > 0) totalDownloaded.toFloat() / totalBytes else 0f
                        _status.value = UpdateStatus.Downloading(progress, totalDownloaded, totalBytes)
                    }
                    output.flush()
                }
            }

            when (val problem = checkDownloadedApk(context, destinationFile)) {
                null -> {
                    _status.value = UpdateStatus.ReadyToInstall(destinationFile)
                    Result.success(destinationFile)
                }
                ApkProblem.OTHER_KEY -> {
                    destinationFile.delete()
                    _status.value = UpdateStatus.NeedsReinstall(downloadUrl)
                    Result.failure(IllegalStateException("The update is signed with a different key"))
                }
                else -> {
                    destinationFile.delete()
                    _status.value = UpdateStatus.Error("Update rejected: $problem")
                    Result.failure(IllegalStateException("Update rejected: $problem"))
                }
            }
        } catch (e: Exception) {
            val error = UpdateStatus.Error(e.localizedMessage ?: "Download failed")
            _status.value = error
            Result.failure(e)
        }
    }

    internal enum class ApkProblem { UNREADABLE, OTHER_APP, OLDER_VERSION, OTHER_KEY }

    /**
     * Looks at a downloaded file before the installer is opened: it must be this app, not older, and signed with the same
     * key. Android checks the key again itself; doing it here lets the app explain what to do instead of "App not installed".
     */
    internal fun checkDownloadedApk(context: Context, apk: File): ApkProblem? {
        val pm = context.packageManager
        val downloaded = readApk(pm, apk) ?: return ApkProblem.UNREADABLE
        if (downloaded.packageName != context.packageName) return ApkProblem.OTHER_APP
        if (PackageInfoCompat.getLongVersionCode(downloaded) < getCurrentVersionInfo(context).second) return ApkProblem.OLDER_VERSION
        val installedKeys = signerDigests(pm.getPackageInfo(context.packageName, signatureFlag()))
        val downloadedKeys = signerDigests(downloaded)
        // Some phones do not report the key of a file. Then the installer's own check has to do.
        if (installedKeys.isEmpty() || downloadedKeys.isEmpty()) return null
        return if (installedKeys.any { it in downloadedKeys }) null else ApkProblem.OTHER_KEY
    }

    @Suppress("DEPRECATION")
    private fun signatureFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    private fun readApk(pm: PackageManager, apk: File): PackageInfo? =
        runCatching { pm.getPackageArchiveInfo(apk.path, signatureFlag()) }.getOrNull()

    /** SHA-256 of every key the app is or was signed with (older keys count after a key rotation). */
    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            info.signatures
        }
        return signatures.orEmpty().filterNotNull()
            .map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }
            .toSet()
    }

    /**
     * The once-a-day check behind the home screen's update card. Silent: without internet, or when there is nothing new,
     * the owner sees nothing.
     */
    suspend fun checkOncePerDay(context: Context, now: Long = System.currentTimeMillis()) {
        if (!BuildConfig.SELF_UPDATE || _status.value !is UpdateStatus.Idle) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (now - last in 0L until TimeUnit.DAYS.toMillis(1)) return
        when (checkForUpdates(context)) {
            is UpdateStatus.UpdateAvailable -> Unit // Not stored: the card should come back after the app is closed.
            is UpdateStatus.Error -> resetStatus()
            else -> {
                prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
                resetStatus()
            }
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    fun installApk(context: Context, apkFile: File): Result<Unit> {
        return try {
            if (!apkFile.exists()) {
                return Result.failure(IllegalStateException("APK file does not exist at ${apkFile.absolutePath}"))
            }

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            _status.value = UpdateStatus.Error("Failed to launch package installer: ${e.localizedMessage}")
            Result.failure(e)
        }
    }

    fun resetStatus() {
        _status.value = UpdateStatus.Idle
    }
}
