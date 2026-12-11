// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the Android side of the update: asks the releases of the app's own repository, downloads the signed APK, checks it and opens the system installer.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// The decisions (which release, which file, which hosts, what a good download is) are in core/AppUpdate.kt and run on the JVM; this file only does what needs Android: the package manager,
// the file provider and the installer. Nothing here runs until the person asks (or turns on the check at start), and the installer is only opened after the download passed every check;
// Android's own installer checks the signature once more and asks the person to confirm. This updater belongs to this app alone: it reads only the repository named in app_config.json.
package es.electrohobby3d.ghamonitor

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import es.electrohobby3d.ghamonitor.core.ApiConfig
import es.electrohobby3d.ghamonitor.core.AvailableUpdate
import es.electrohobby3d.ghamonitor.core.DownloadCheck
import es.electrohobby3d.ghamonitor.core.HttpUrlTransport
import es.electrohobby3d.ghamonitor.core.ReleaseCheck
import es.electrohobby3d.ghamonitor.core.SigningCheck
import es.electrohobby3d.ghamonitor.core.TlsException
import es.electrohobby3d.ghamonitor.core.UpdateCheck
import es.electrohobby3d.ghamonitor.core.UpdateConfig
import es.electrohobby3d.ghamonitor.core.UpdatePolicy
import es.electrohobby3d.ghamonitor.core.UpdateProblem
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest

/** The result of a download: the checked file, or the first thing that was wrong with it (the file is deleted then). */
class DownloadOutcome(val file: File?, val problem: UpdateProblem?)

class ApkUpdater(private val context: Context, private val config: UpdateConfig) {
    private val folder: File get() = File(context.cacheDir, FOLDER)

    /** Asks GitHub for the releases of the repository; blocking, to be called off the main thread. */
    fun check(): UpdateCheck {
        val transport = HttpUrlTransport(ApiConfig(config.connectTimeoutMs, config.readTimeoutMs, MAX_METADATA_BYTES))
        val answer = try {
            transport.send("GET", ReleaseCheck.listUrl(config), mapOf("Accept" to "application/vnd.github+json", "User-Agent" to agent()), null)
        } catch (e: SocketTimeoutException) {
            return UpdateCheck.Failed(UpdateProblem.TIMEOUT)
        } catch (e: TlsException) {
            return UpdateCheck.Failed(UpdateProblem.NETWORK)
        } catch (e: IOException) {
            return UpdateCheck.Failed(UpdateProblem.NETWORK)
        }
        if (answer.status != 200) return UpdateCheck.Failed(UpdateProblem.HTTP)
        return ReleaseCheck.evaluate(answer.body, BuildConfig.VERSION_NAME, config)
    }

    /**
     * Downloads the file the release published, hop by hop (a redirect is followed only to an https address of an allowed host), counts and hashes it as it arrives, and keeps it only when
     * its size and SHA-256 are the ones GitHub published and it is a newer package of this app signed by the same certificate. Blocking; [onProgress] gets a percentage, or null when unknown.
     */
    fun download(update: AvailableUpdate, onProgress: (Int?) -> Unit): DownloadOutcome {
        folder.mkdirs()
        val partial = File(folder, "$APK_NAME.part")
        val apk = File(folder, APK_NAME)
        partial.delete()
        apk.delete()
        try {
            var url = update.assetUrl
            var hops = 0
            while (true) {
                if (!UpdatePolicy.urlAllowed(url, config.allowedHosts)) return failed(partial, UpdateProblem.BAD_URL)
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = config.connectTimeoutMs
                    connection.readTimeout = config.readTimeoutMs
                    connection.setRequestProperty("User-Agent", agent())
                    val status = connection.responseCode
                    if (status in 301..308 && status != 304) {
                        val next = connection.getHeaderField("Location") ?: return failed(partial, UpdateProblem.HTTP)
                        url = URL(URL(url), next).toString()
                        hops++
                        if (hops > MAX_REDIRECTS) return failed(partial, UpdateProblem.HTTP)
                        continue
                    }
                    if (status != 200) return failed(partial, UpdateProblem.HTTP)
                    val announced = connection.contentLengthLong
                    if (announced > config.maxApkBytes) return failed(partial, UpdateProblem.TOO_LARGE)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var received = 0L
                    connection.inputStream.use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                received += n
                                if (received > config.maxApkBytes) return failed(partial, UpdateProblem.TOO_LARGE)
                                output.write(buffer, 0, n)
                                digest.update(buffer, 0, n)
                                onProgress(if (announced > 0) ((received * 100) / announced).toInt().coerceIn(0, 100) else null)
                            }
                        }
                    }
                    val hex = digest.digest().joinToString("") { "%02x".format(it) }
                    DownloadCheck.verify(update.sha256, hex, update.sizeBytes, received, config.maxApkBytes)?.let { return failed(partial, it) }
                    if (!partial.renameTo(apk)) return failed(partial, UpdateProblem.STORAGE)
                    judge(apk)?.let { return failed(apk, it) }
                    return DownloadOutcome(apk, null)
                } finally {
                    connection.disconnect()
                }
            }
        } catch (e: SocketTimeoutException) {
            return failed(partial, UpdateProblem.TIMEOUT)
        } catch (e: IOException) {
            return failed(partial, UpdateProblem.NETWORK)
        }
    }

    private fun failed(file: File, problem: UpdateProblem): DownloadOutcome {
        file.delete()
        File(folder, APK_NAME).takeIf { it.path != file.path }?.delete()
        return DownloadOutcome(null, problem)
    }

    /** The file left by an earlier download, checked again: still this app, still newer, still the same signer. Null when there is none or it no longer holds. */
    fun cachedInstallable(): File? {
        val apk = File(folder, APK_NAME)
        return if (apk.isFile && judge(apk) == null) apk else null
    }

    /** Throws away what an update left in the cache (after it was installed, or when it no longer holds). */
    fun cleanUp() {
        folder.listFiles()?.forEach { it.delete() }
    }

    /** Android 8 and later ask once, per app, for the permission to install packages; the minimum version of this app is Android 8. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Opens only the page of the system where the person allows this app to install packages. */
    fun openInstallPermissionSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Hands the checked file to the installer of the system, which asks the person to confirm and checks the signature itself. */
    fun launchInstaller(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updateprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun judge(apk: File): UpdateProblem? {
        val archive = archiveInfo(apk) ?: return UpdateProblem.NOT_AN_APK
        val installed = try {
            installedInfo()
        } catch (e: PackageManager.NameNotFoundException) {
            return UpdateProblem.SIGNER_UNKNOWN
        }
        return DownloadCheck.judgePackage(archive.packageName.orEmpty(), context.packageName, versionCode(archive), versionCode(installed), signers(installed), signers(archive))
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun archiveInfo(apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
        } else {
            context.packageManager.getPackageArchiveInfo(apk.absolutePath, signingFlags())
        }

    @Suppress("DEPRECATION")
    private fun installedInfo(): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
        } else {
            context.packageManager.getPackageInfo(context.packageName, signingFlags())
        }

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    /** The SHA-256 of every certificate in the signing history of the package (a rotated key still matches its older self). */
    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo
            if (signing == null) null else if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            info.signatures
        }
        return signatures.orEmpty().map { SigningCheck.digest(it.toByteArray()) }.toSet()
    }

    private fun agent(): String = "TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID/${BuildConfig.VERSION_NAME}"

    private companion object {
        const val FOLDER = "updates"
        const val APK_NAME = "update.apk"
        const val APK_MIME = "application/vnd.android.package-archive"
        const val MAX_REDIRECTS = 5
        const val MAX_METADATA_BYTES = 1_000_000
    }
}
