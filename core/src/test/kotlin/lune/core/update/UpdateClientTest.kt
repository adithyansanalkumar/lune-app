package lune.core.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateClientTest {
    private val server = MockWebServer().apply { start() }
    private val client = UpdateClient(
        repo = "me/lune-app",
        http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build(),
        baseUrl = server.url("/"),
    )
    private val dir: File = Files.createTempDirectory("upd").toFile()

    @AfterTest fun stop() {
        server.shutdown()
        dir.deleteRecursively()
    }

    private fun release(tag: String, apk: String? = "lune-$tag.apk", draft: Boolean = false): String {
        val assets = if (apk == null) "[]" else
            """[{"name":"$apk","url":"${server.url("/repos/me/lune-app/releases/assets/7")}","size":5}]"""
        return """{"tag_name":"$tag","name":"Lune 0.1.42","draft":$draft,"assets":$assets,"extra":1}"""
    }

    @Test
    fun newerReleaseIsAvailable() = runTest {
        server.enqueue(MockResponse().setBody(release("build-42")))
        val result = client.check("tok", currentVersionCode = 41)
        val info = assertIs<UpdateCheck.Available>(result).info
        assertEquals(42, info.versionCode)
        assertEquals("Lune 0.1.42", info.versionName)
        val req = server.takeRequest()
        assertEquals("/repos/me/lune-app/releases/latest", req.requestUrl!!.encodedPath)
        assertEquals("Bearer tok", req.getHeader("Authorization"))
    }

    @Test
    fun publicRepoNeedsNoToken() = runTest {
        server.enqueue(MockResponse().setBody(release("build-42")))
        assertIs<UpdateCheck.Available>(client.check(null, 41))
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun sameOrOlderReleaseIsUpToDate() = runTest {
        server.enqueue(MockResponse().setBody(release("build-42")))
        assertEquals(UpdateCheck.UpToDate, client.check("tok", 42))
        server.enqueue(MockResponse().setBody(release("build-40")))
        assertEquals(UpdateCheck.UpToDate, client.check("tok", 42))
    }

    @Test
    fun badTokenAndMissingReleaseFail() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        assertIs<UpdateCheck.Failed>(client.check("bad", 1))
        server.enqueue(MockResponse().setResponseCode(404))
        assertIs<UpdateCheck.Failed>(client.check("tok", 1))
    }

    @Test
    fun releaseWithoutApkFails() = runTest {
        server.enqueue(MockResponse().setBody(release("build-42", apk = null)))
        assertIs<UpdateCheck.Failed>(client.check("tok", 1))
    }

    @Test
    fun timeoutFails() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertIs<UpdateCheck.Failed>(client.check("tok", 1))
    }

    @Test
    fun parsesOnlyBuildTags() {
        assertEquals(42, UpdateClient.versionCodeOf("build-42"))
        assertNull(UpdateClient.versionCodeOf("v1.0"))
        assertNull(UpdateClient.versionCodeOf("build-x"))
        assertNull(UpdateClient.parseRelease(release("v1.0")))
        assertNull(UpdateClient.parseRelease(release("build-3", draft = true)))
        assertNull(UpdateClient.parseRelease("not json"))
    }

    @Test
    fun downloadsApkWithTokenAndProgress() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(5) { it.toByte() })))
        val info = UpdateInfo(42, "x", server.url("/repos/me/lune-app/releases/assets/7").toString(), 5)
        val dest = File(dir, "lune.apk")
        var last = 0f
        assertTrue(client.download("tok", info, dest) { last = it })
        assertEquals(5, dest.length())
        assertEquals(1f, last)
        val req = server.takeRequest()
        assertEquals("application/octet-stream", req.getHeader("Accept"))
        assertEquals("Bearer tok", req.getHeader("Authorization"))
    }

    @Test
    fun failedDownloadLeavesNoFile() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val dest = File(dir, "lune.apk")
        assertFalse(client.download("tok", UpdateInfo(1, "x", server.url("/a").toString(), 0), dest))
        assertFalse(dest.exists())
        assertFalse(File(dir, "lune.apk.part").exists())
    }
}
