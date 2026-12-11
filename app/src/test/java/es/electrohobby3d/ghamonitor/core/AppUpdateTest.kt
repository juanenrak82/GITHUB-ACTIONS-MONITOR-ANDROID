// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the update from the releases of the app's own repository: which release is offered, which file is trusted, and the checks on the download.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {
    private val update = Assets.config().update
    private val digest = "a".repeat(64)
    private val url = "https://github.com/juanenrak82/GITHUB-ACTIONS-MONITOR-ANDROID/releases/download/v0.1.4/TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID-release.apk"

    private fun release(tag: String, assets: String? = null, draft: Boolean = false, pre: Boolean = true, body: String = "notes"): String {
        val files = assets ?: """[{"name":"${update.assetName}","browser_download_url":"$url","digest":"sha256:$digest","size":1536023},{"name":"SHA256SUMS","browser_download_url":"https://github.com/x/y/releases/download/$tag/SHA256SUMS"}]"""
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$pre,"body":"$body","assets":$files}"""
    }

    private fun check(vararg releases: String, installed: String = "0.1.3", config: UpdateConfig = update) =
        ReleaseCheck.evaluate("[" + releases.joinToString(",") + "]", installed, config)

    @Test fun versionsAreComparedNumberByNumber() {
        assertTrue(AppVersion.parse("0.1.10")!! > AppVersion.parse("0.1.9")!!)
        assertTrue(AppVersion.parse("v0.8.0.1")!! > AppVersion.parse("0.8.0")!!)
        assertEquals(0, AppVersion.parse("0.1.3")!!.compareTo(AppVersion.parse("v0.1.3.0")!!))
        assertNull(AppVersion.parse("latest"))
        assertNull(AppVersion.parse("0.1"))
        assertNull(AppVersion.parse("0.1.3-beta"))
    }

    @Test fun aNewerReleaseIsOfferedWithItsFileAndChecksum() {
        val offered = (check(release("v0.1.4"), release("v0.1.3")) as UpdateCheck.Available).update
        assertEquals("0.1.4", offered.version)
        assertEquals(url, offered.assetUrl)
        assertEquals(digest, offered.sha256)
        assertEquals(1536023L, offered.sizeBytes)
        assertEquals("notes", offered.notes)
    }

    @Test fun theSameOrAnOlderVersionIsUpToDate() {
        assertEquals(UpdateCheck.UpToDate, check(release("v0.1.3")))
        assertEquals(UpdateCheck.UpToDate, check(release("v0.1.2"), installed = "0.1.3"))
    }

    @Test fun aDraftIsNeverOfferedAndAPreReleaseOnlyWhenTheConfigurationAllowsIt() {
        assertEquals(UpdateCheck.UpToDate, check(release("v0.1.4", draft = true), release("v0.1.3")))
        assertEquals(UpdateCheck.Failed(UpdateProblem.NO_RELEASE), check(release("v0.1.4", pre = true), config = update.copy(allowPrerelease = false)))
        assertTrue(check(release("v0.1.4", pre = false), config = update.copy(allowPrerelease = false)) is UpdateCheck.Available)
    }

    @Test fun aTagThatIsNotAVersionIsSkipped() {
        assertTrue(check(release("nightly"), release("v0.1.4")) is UpdateCheck.Available)
        assertEquals(UpdateCheck.Failed(UpdateProblem.NO_RELEASE), check(release("nightly")))
    }

    @Test fun aReleaseWithoutTheFileTheAppTrustsIsNotOffered() {
        val other = """[{"name":"other.apk","browser_download_url":"$url","digest":"sha256:$digest"}]"""
        assertEquals(UpdateCheck.Failed(UpdateProblem.NO_ASSET), check(release("v0.1.4", assets = other)))
        assertEquals(UpdateCheck.Failed(UpdateProblem.NO_ASSET), check(release("v0.1.4", assets = "[]")))
    }

    @Test fun aFileWithoutAChecksumIsNotOffered() {
        val none = """[{"name":"${update.assetName}","browser_download_url":"$url"}]"""
        val bad = """[{"name":"${update.assetName}","browser_download_url":"$url","digest":"md5:abc"}]"""
        assertEquals(UpdateCheck.Failed(UpdateProblem.NO_DIGEST), check(release("v0.1.4", assets = none)))
        assertEquals(UpdateCheck.Failed(UpdateProblem.NO_DIGEST), check(release("v0.1.4", assets = bad)))
    }

    @Test fun onlyHttpsAddressesOfTheAllowedHostsAreTrusted() {
        for (bad in listOf("http://github.com/x.apk", "https://evil.example/x.apk", "https://github.com.evil.example/x.apk", "https://user@github.com/x.apk", "https://github.com:8443/x.apk", "ftp://github.com/x")) {
            assertFalse(bad, UpdatePolicy.urlAllowed(bad, update.allowedHosts))
            val assets = """[{"name":"${update.assetName}","browser_download_url":"$bad","digest":"sha256:$digest"}]"""
            assertEquals(bad, UpdateCheck.Failed(UpdateProblem.BAD_URL), check(release("v0.1.4", assets = assets)))
        }
        assertTrue(UpdatePolicy.urlAllowed("https://objects.githubusercontent.com/github-production-release-asset/x", update.allowedHosts))
        assertTrue(UpdatePolicy.urlAllowed(url, update.allowedHosts))
    }

    @Test fun unreadableMetadataIsOneKindOfFailure() {
        assertEquals(UpdateCheck.Failed(UpdateProblem.BAD_METADATA), ReleaseCheck.evaluate("{not json", "0.1.3", update))
        assertEquals(UpdateCheck.Failed(UpdateProblem.BAD_METADATA), ReleaseCheck.evaluate("[]", "junk", update))
    }

    @Test fun theListIsReadFromTheRepositoryOfTheConfiguration() {
        assertEquals("https://api.github.com/repos/${update.repository}/releases?per_page=10", ReleaseCheck.listUrl(update))
    }

    @Test fun theDigestOfGitHubIsParsedStrictly() {
        assertEquals(digest, ReleaseCheck.parseDigest("SHA256:" + digest.uppercase()))
        assertNull(ReleaseCheck.parseDigest("sha256:" + "a".repeat(63)))
        assertNull(ReleaseCheck.parseDigest(null))
    }

    @Test fun aDownloadIsJudgedBySizeAndChecksum() {
        assertNull(DownloadCheck.verify(digest, digest, 100, 100, 1000))
        assertEquals(UpdateProblem.TOO_LARGE, DownloadCheck.verify(digest, digest, 100, 2000, 1000))
        assertEquals(UpdateProblem.INCOMPLETE, DownloadCheck.verify(digest, digest, 100, 99, 1000))
        assertEquals(UpdateProblem.HASH_MISMATCH, DownloadCheck.verify(digest, "b".repeat(64), 100, 100, 1000))
        assertNull(DownloadCheck.verify(digest, digest, 0, 5, 1000))      // GitHub gave no size: the checksum decides
        assertEquals(DownloadCheck.sha256Hex("abc".toByteArray()), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    @Test fun thePackageMustBeThisAppNewerAndSignedByTheSameKey() {
        val mine = setOf("c1")
        val own = "es.electrohobby3d.ghamonitor"
        assertNull(DownloadCheck.judgePackage(own, own, 6, 5, mine, setOf("c0", "c1")))      // a rotated key still holds its older certificate
        assertEquals(UpdateProblem.WRONG_PACKAGE, DownloadCheck.judgePackage("com.other", own, 6, 5, mine, mine))
        assertEquals(UpdateProblem.NOT_NEWER, DownloadCheck.judgePackage(own, own, 5, 5, mine, mine))
        assertEquals(UpdateProblem.NOT_NEWER, DownloadCheck.judgePackage(own, own, 4, 5, mine, mine))
        assertEquals(UpdateProblem.SIGNER_MISMATCH, DownloadCheck.judgePackage(own, own, 6, 5, mine, setOf("c2")))
        assertEquals(UpdateProblem.SIGNER_UNKNOWN, DownloadCheck.judgePackage(own, own, 6, 5, mine, emptySet()))
        assertEquals(UpdateProblem.SIGNER_UNKNOWN, DownloadCheck.judgePackage(own, own, 6, 5, emptySet(), mine))
        assertFalse(SigningCheck.same(emptySet(), emptySet()))
        assertEquals(64, SigningCheck.digest(byteArrayOf(1, 2, 3)).length)
    }

    @Test fun theShippedConfigurationTrustsOnlyItsOwnRepositoryAndAsksNothingByDefault() {
        assertFalse(update.checkOnStartDefault)
        assertEquals("juanenrak82/GITHUB-ACTIONS-MONITOR-ANDROID", update.repository)
        assertEquals("TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID-release.apk", update.assetName)
        assertTrue(update.allowedHosts.all { it.endsWith("github.com") || it.endsWith("githubusercontent.com") })
        assertTrue(update.maxApkBytes in 1_000_000..200_000_000)
        assertTrue(Assets.config().cache.enabledByDefault)
    }
}
