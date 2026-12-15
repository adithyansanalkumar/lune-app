package lune.core.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** A newer build published as a GitHub release by CI. */
data class UpdateInfo(val versionCode: Int, val versionName: String, val assetUrl: String, val sizeBytes: Long)

sealed interface UpdateCheck {
    data object UpToDate : UpdateCheck
    data class Available(val info: UpdateInfo) : UpdateCheck
    /** [message] is shown to the user as is. */
    data class Failed(val message: String) : UpdateCheck
}

/**
 * Finds and downloads Lune builds from the repository's GitHub releases.
 * CI tags each release `build-<versionCode>` and attaches one `.apk`.
 * A public repository needs no token; a private one needs the user's own read-only GitHub token.
 */
class UpdateClient(
    private val repo: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: HttpUrl = "https://api.github.com/".toHttpUrl(),
) {
    suspend fun check(token: String?, currentVersionCode: Int): UpdateCheck = withContext(Dispatchers.IO) {
        try {
            val url = baseUrl.newBuilder().addPathSegments("repos/$repo/releases/latest").build()
            val request = Request.Builder().url(url)
                .auth(token)
                .header("Accept", "application/vnd.github+json")
                .build()
            http.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {}
                    401 -> return@withContext UpdateCheck.Failed("GitHub didn't accept the token. Check it in Settings.")
                    404 -> return@withContext UpdateCheck.Failed(
                        if (token == null) "No update found. If the repository is private, add a GitHub token in Settings."
                        else "No update found. Either no build has been published yet, or the token can't read the repository.",
                    )
                    403, 429 -> return@withContext UpdateCheck.Failed("GitHub is limiting requests. Try again in a while.")
                    else -> return@withContext UpdateCheck.Failed("GitHub answered ${response.code}. Try again later.")
                }
                val info = parseRelease(response.body?.string().orEmpty())
                    ?: return@withContext UpdateCheck.Failed("The latest release has no Lune APK.")
                if (info.versionCode > currentVersionCode) UpdateCheck.Available(info) else UpdateCheck.UpToDate
            }
        } catch (e: Exception) {
            UpdateCheck.Failed("Couldn't reach GitHub. Check your connection.")
        }
    }

    /**
     * Downloads the APK to [dest], reporting progress from 0 to 1 when the size is known.
     * Returns false on any failure, leaving no partial file behind.
     */
    suspend fun download(token: String?, info: UpdateInfo, dest: File, onProgress: (Float) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            val tmp = File(dest.parentFile, dest.name + ".part")
            try {
                dest.parentFile?.mkdirs()
                // The asset API answers with a redirect to storage; OkHttp drops the Authorization header on that hop.
                val request = Request.Builder().url(info.assetUrl)
                    .auth(token)
                    .header("Accept", "application/octet-stream")
                    .build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext false
                    val body = response.body ?: return@withContext false
                    val total = body.contentLength().takeIf { it > 0 } ?: info.sizeBytes
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                            }
                        }
                    }
                }
                dest.delete()
                tmp.renameTo(dest)
            } catch (e: Exception) {
                false
            } finally {
                tmp.delete()
            }
        }

    private fun Request.Builder.auth(token: String?): Request.Builder =
        if (token.isNullOrBlank()) this else header("Authorization", "Bearer $token")

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private data class Asset(val name: String, val url: String, val size: Long = 0)

        @Serializable
        private data class Release(
            @SerialName("tag_name") val tagName: String,
            val name: String? = null,
            val draft: Boolean = false,
            val assets: List<Asset> = emptyList(),
        )

        /** Version code from a `build-<n>` tag, or null for any other tag. */
        fun versionCodeOf(tag: String): Int? =
            tag.removePrefix("build-").takeIf { tag.startsWith("build-") }?.toIntOrNull()

        /** The update a release JSON describes, or null if it isn't a Lune build. */
        fun parseRelease(body: String): UpdateInfo? = try {
            val release = json.decodeFromString(Release.serializer(), body)
            val code = versionCodeOf(release.tagName)
            val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
            if (release.draft || code == null || apk == null) null
            else UpdateInfo(code, release.name?.takeIf { it.isNotBlank() } ?: release.tagName, apk.url, apk.size)
        } catch (e: Exception) {
            null
        }
    }
}
