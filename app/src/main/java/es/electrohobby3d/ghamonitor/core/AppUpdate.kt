// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - updating the app from the releases of its own repository: what is trusted, and the checks made before the system installer is opened.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// The app asks only the releases of ITS repository (app_config.json: update.repository), takes only the one file it names (update.asset_name) over https from the hosts the file lists, and
// installs nothing without the person pressing the button. Before the installer is opened the download must have the SHA-256 that GitHub publishes for that file, be a package of this app, have
// a higher versionCode than the one installed and be signed by the same certificate as the installed app. Android's own installer checks the signature again. This file has no Android classes,
// so all of it runs on the JVM.
package es.electrohobby3d.ghamonitor.core

import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A version of the family: 0.1.4 or 0.8.0.1 (a "v" in front is allowed in a tag). */
data class AppVersion(val parts: List<Int>) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until maxOf(parts.size, other.parts.size)) {
            val c = (parts.getOrElse(i) { 0 }).compareTo(other.parts.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    override fun toString(): String = parts.joinToString(".")

    companion object {
        private val RE = Regex("^v?(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})(?:\\.(\\d{1,4}))?\$")

        fun parse(text: String?): AppVersion? {
            val m = RE.matchEntire(text.orEmpty().trim()) ?: return null
            return AppVersion(m.groupValues.drop(1).filter { it.isNotEmpty() }.map { it.toInt() })
        }
    }
}

/** What the person is offered: [notes] is the text of the release as data, never run or followed. */
data class AvailableUpdate(val version: String, val notes: String, val assetUrl: String, val sha256: String, val sizeBytes: Long)

/** Why an update could not be checked, downloaded or installed, as one word the screen turns into a text in the language of the phone. */
enum class UpdateProblem {
    NETWORK, TIMEOUT, HTTP, BAD_METADATA, NO_RELEASE, NO_ASSET, NO_DIGEST, BAD_URL, TOO_LARGE, HASH_MISMATCH, INCOMPLETE,
    NOT_AN_APK, WRONG_PACKAGE, NOT_NEWER, SIGNER_MISMATCH, SIGNER_UNKNOWN, STORAGE, CACHE_GONE,
}

sealed class UpdateCheck {
    object UpToDate : UpdateCheck()
    data class Available(val update: AvailableUpdate) : UpdateCheck()
    data class Failed(val problem: UpdateProblem) : UpdateCheck()
}

object ReleaseCheck {
    private val SHA256 = Regex("^[0-9a-f]{64}\$")

    /** The address the list of releases is read from. Pre-releases are listed too: the releases of a preliminary app are all pre-releases, and the "latest" route would not find any. */
    fun listUrl(config: UpdateConfig): String = "https://api.github.com/repos/${config.repository}/releases?per_page=10"

    /** GitHub's "sha256:<hex>" digest of an asset, or null when it is missing or not that. */
    fun parseDigest(raw: String?): String? {
        val value = raw.orEmpty().trim().lowercase()
        if (!value.startsWith("sha256:")) return null
        return value.removePrefix("sha256:").takeIf { SHA256.matches(it) }
    }

    /**
     * Reads the list of releases and says whether a newer one than [installedVersionName] is there. A draft is never offered; a pre-release only when [UpdateConfig.allowPrerelease];
     * a tag that is not a version of the family is skipped. The newest of what remains is judged: it needs the asset named in the configuration, an https address on an allowed host and the
     * SHA-256 digest that GitHub publishes (an update that cannot be checked is not offered).
     */
    fun evaluate(payload: String, installedVersionName: String, config: UpdateConfig): UpdateCheck {
        val installed = AppVersion.parse(installedVersionName) ?: return UpdateCheck.Failed(UpdateProblem.BAD_METADATA)
        val releases = try {
            val array = JSONArray(payload)
            (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        } catch (e: JSONException) {
            return UpdateCheck.Failed(UpdateProblem.BAD_METADATA)
        }
        val candidates = releases
            .filter { !it.optBoolean("draft", false) && (config.allowPrerelease || !it.optBoolean("prerelease", false)) }
            .mapNotNull { release -> AppVersion.parse(release.text("tag_name"))?.let { it to release } }
        val newest = candidates.maxByOrNull { it.first } ?: return UpdateCheck.Failed(UpdateProblem.NO_RELEASE)
        if (newest.first <= installed) return UpdateCheck.UpToDate
        val assets = newest.second.optJSONArray("assets")
        val asset = (0 until (assets?.length() ?: 0)).mapNotNull { assets?.optJSONObject(it) }.firstOrNull { it.text("name") == config.assetName }
            ?: return UpdateCheck.Failed(UpdateProblem.NO_ASSET)
        val url = asset.text("browser_download_url")
        if (!UpdatePolicy.urlAllowed(url, config.allowedHosts)) return UpdateCheck.Failed(UpdateProblem.BAD_URL)
        val digest = parseDigest(asset.text("digest")) ?: return UpdateCheck.Failed(UpdateProblem.NO_DIGEST)
        return UpdateCheck.Available(AvailableUpdate(newest.first.toString(), newest.second.text("body").trim().take(4000), url, digest, asset.number("size")))
    }
}

object UpdatePolicy {
    /** True for an https address of a host the configuration names (a redirect of a download is judged the same way, hop by hop). */
    fun urlAllowed(url: String, allowedHosts: List<String>): Boolean {
        val uri = try {
            URI(url)
        } catch (e: URISyntaxException) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && uri.userInfo == null && host in allowedHosts && (uri.port == -1 || uri.port == 443)
    }
}

/** Who signed an APK, compared before the system installer is opened so the app can say it plainly instead of Android failing after the permission screens. */
object SigningCheck {
    fun digest(certificate: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }

    /**
     * True only when both sides are known and share a certificate. The sets hold the SHA-256 of the certificates in the signing history of each package, so an app whose key was rotated
     * still matches its older self. When either side is unknown the answer is no: the update is not installed on a guess.
     */
    fun same(installed: Set<String>, candidate: Set<String>): Boolean = installed.isNotEmpty() && candidate.isNotEmpty() && installed.intersect(candidate).isNotEmpty()
}

/** The checks on a downloaded file that need no Android classes, in the order they are made. */
object DownloadCheck {
    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Null when the download is what the release published; otherwise the first thing that is wrong. [expectedSize] is the size GitHub lists (0 when unknown). */
    fun verify(expectedSha256: String, actualSha256: String, expectedSize: Long, actualSize: Long, limit: Long): UpdateProblem? = when {
        actualSize > limit -> UpdateProblem.TOO_LARGE
        expectedSize > 0 && actualSize != expectedSize -> UpdateProblem.INCOMPLETE
        !expectedSha256.equals(actualSha256, ignoreCase = true) -> UpdateProblem.HASH_MISMATCH
        else -> null
    }

    /** What the package manager says about the file, judged: this app, newer than the installed one, and signed by the same certificate. */
    fun judgePackage(packageName: String, ownName: String, versionCode: Long, installedVersionCode: Long, installedSigners: Set<String>, candidateSigners: Set<String>): UpdateProblem? = when {
        packageName != ownName -> UpdateProblem.WRONG_PACKAGE
        versionCode <= installedVersionCode -> UpdateProblem.NOT_NEWER
        candidateSigners.isEmpty() || installedSigners.isEmpty() -> UpdateProblem.SIGNER_UNKNOWN
        !SigningCheck.same(installedSigners, candidateSigners) -> UpdateProblem.SIGNER_MISMATCH
        else -> null
    }
}
