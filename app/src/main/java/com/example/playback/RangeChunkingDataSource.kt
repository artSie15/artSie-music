package com.example.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.example.data.remote.InnerTubeClient
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/**
 * Wraps an HTTP [DataSource] and transparently splits open-ended progressive
 * `googlevideo.com/videoplayback` reads into bounded HTTP Range requests.
 * This keeps each request inside unthrottled CDN burst windows and lets
 * transient mid-stream drops retry just the remaining bytes of the active
 * chunk without resetting ExoPlayer.
 */
@OptIn(UnstableApi::class)
class RangeChunkingDataSource(
    private val upstream: DataSource,
    private val initialChunkBytes: Long = DEFAULT_INITIAL_CHUNK_BYTES,
    private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
    private val maxChunkRetries: Int = DEFAULT_MAX_CHUNK_RETRIES
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val initialChunkBytes: Long = DEFAULT_INITIAL_CHUNK_BYTES,
        private val chunkBytes: Long = DEFAULT_CHUNK_BYTES,
        private val maxChunkRetries: Int = DEFAULT_MAX_CHUNK_RETRIES
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = RangeChunkingDataSource(
            upstream = upstreamFactory.createDataSource(),
            initialChunkBytes = initialChunkBytes,
            chunkBytes = chunkBytes,
            maxChunkRetries = maxChunkRetries
        )
    }

    private var originalSpec: DataSpec? = null
    private var chunkingActive = false
    private var chunkOpen = false
    private var currentPosition = 0L
    private var remainingRequested = C.LENGTH_UNSET.toLong()
    private var knownTotalLength = C.LENGTH_UNSET.toLong()
    private var chunkIndex = 0
    private var lastChunkRequestedLen = C.LENGTH_UNSET.toLong()
    private var bytesReadInChunk = 0L
    private var retriesForPosition = 0
    private var cachedResponseHeaders: Map<String, List<String>> = emptyMap()

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        closeUpstreamQuietly()
        originalSpec = dataSpec
        currentPosition = dataSpec.position
        remainingRequested = dataSpec.length
        knownTotalLength = parseClenFromUri(dataSpec.uri)
        chunkIndex = 0
        lastChunkRequestedLen = C.LENGTH_UNSET.toLong()
        bytesReadInChunk = 0L
        retriesForPosition = 0
        cachedResponseHeaders = emptyMap()

        val shouldChunk = shouldChunkUri(dataSpec.uri) &&
            dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET &&
            (dataSpec.length == C.LENGTH_UNSET.toLong() || dataSpec.length > initialChunkBytes)

        if (!shouldChunk) {
            chunkingActive = false
            val len = upstream.open(dataSpec)
            chunkOpen = true
            return len
        }

        chunkingActive = true
        val openedChunkLen = openChunkWithRetry()
        if (!chunkingActive) {
            return openedChunkLen
        }
        return when {
            remainingRequested != C.LENGTH_UNSET.toLong() && knownTotalLength != C.LENGTH_UNSET.toLong() ->
                minOf(remainingRequested, (knownTotalLength - dataSpec.position).coerceAtLeast(0L))
            remainingRequested != C.LENGTH_UNSET.toLong() -> remainingRequested
            knownTotalLength != C.LENGTH_UNSET.toLong() -> (knownTotalLength - dataSpec.position).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!chunkingActive) {
            return upstream.read(buffer, offset, length)
        }

        while (true) {
            if (chunkOpen) {
                val readCount = try {
                    upstream.read(buffer, offset, length)
                } catch (e: IOException) {
                    if (isRetryableError(e) && retriesForPosition < maxChunkRetries) {
                        retriesForPosition++
                        closeUpstreamQuietly()
                        sleepBeforeRetry(retriesForPosition, e)
                        continue
                    }
                    throw e
                }

                if (readCount != C.RESULT_END_OF_INPUT) {
                    currentPosition += readCount
                    bytesReadInChunk += readCount
                    if (remainingRequested != C.LENGTH_UNSET.toLong()) {
                        remainingRequested = (remainingRequested - readCount).coerceAtLeast(0L)
                    }
                    retriesForPosition = 0
                    return readCount
                }

                closeUpstreamQuietly()
                if (remainingRequested == 0L) return C.RESULT_END_OF_INPUT
                if (knownTotalLength != C.LENGTH_UNSET.toLong() && currentPosition >= knownTotalLength) {
                    return C.RESULT_END_OF_INPUT
                }
                if (bytesReadInChunk == 0L) {
                    if (retriesForPosition < maxChunkRetries && !Thread.currentThread().isInterrupted) {
                        retriesForPosition++
                        sleepBeforeRetry(retriesForPosition, IOException("Empty chunk at $currentPosition"))
                        continue
                    }
                    return C.RESULT_END_OF_INPUT
                }
                if (lastChunkRequestedLen != C.LENGTH_UNSET.toLong() &&
                    bytesReadInChunk < lastChunkRequestedLen
                ) {
                    return C.RESULT_END_OF_INPUT
                }
                chunkIndex++
            }

            if (remainingRequested == 0L) return C.RESULT_END_OF_INPUT
            if (knownTotalLength != C.LENGTH_UNSET.toLong() && currentPosition >= knownTotalLength) {
                return C.RESULT_END_OF_INPUT
            }

            val nextLen = try {
                openChunkWithRetry()
            } catch (e: DataSourceException) {
                if (chunkIndex > 0 && e.reason == DataSourceException.POSITION_OUT_OF_RANGE) {
                    return C.RESULT_END_OF_INPUT
                }
                throw e
            }
            if (nextLen == 0L) return C.RESULT_END_OF_INPUT
        }
    }

    @Throws(IOException::class)
    private fun openChunkWithRetry(): Long {
        while (true) {
            try {
                return openNextChunk()
            } catch (e: IOException) {
                closeUpstreamQuietly()
                if (chunkIndex > 0 && isRetryableError(e) && retriesForPosition < maxChunkRetries) {
                    retriesForPosition++
                    sleepBeforeRetry(retriesForPosition, e)
                    continue
                }
                throw e
            }
        }
    }

    @Throws(IOException::class)
    private fun openNextChunk(): Long {
        val spec = originalSpec ?: throw IOException("DataSource is closed")
        var reqLen = if (chunkIndex == 0) initialChunkBytes else chunkBytes
        if (remainingRequested != C.LENGTH_UNSET.toLong()) {
            reqLen = minOf(reqLen, remainingRequested)
        }
        if (knownTotalLength != C.LENGTH_UNSET.toLong()) {
            val available = (knownTotalLength - currentPosition).coerceAtLeast(0L)
            if (available == 0L) return 0L
            reqLen = minOf(reqLen, available)
        }

        val chunkSpec = spec.buildUpon()
            .setPosition(currentPosition)
            .setLength(reqLen)
            .build()

        val returned = upstream.open(chunkSpec)
        chunkOpen = true
        lastChunkRequestedLen = reqLen
        bytesReadInChunk = 0L

        val headers = upstream.responseHeaders
        val contentRange = findHeaderIgnoreCase(headers, "Content-Range")
        val docSize = parseDocumentSizeFromContentRange(contentRange)
        if (docSize != C.LENGTH_UNSET.toLong()) {
            knownTotalLength = docSize
        }

        if (chunkIndex == 0) {
            if (contentRange == null) {
                // Server returned 200 OK instead of 206 Partial Content; reopen without length cap so audio isn't truncated.
                closeUpstreamQuietly()
                chunkingActive = false
                val fullLen = upstream.open(spec)
                chunkOpen = true
                cachedResponseHeaders = upstream.responseHeaders
                return fullLen
            }
            cachedResponseHeaders = headers
        }

        return returned
    }

    @Throws(IOException::class)
    private fun sleepBeforeRetry(attempt: Int, cause: IOException) {
        try {
            Thread.sleep((150L * attempt).coerceAtMost(500L))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw cause
        }
    }

    private fun closeUpstreamQuietly() {
        if (chunkOpen) {
            chunkOpen = false
            runCatching { upstream.close() }
        }
    }

    override fun getUri(): Uri? = upstream.uri ?: originalSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        cachedResponseHeaders.ifEmpty { upstream.responseHeaders }

    @Throws(IOException::class)
    override fun close() {
        try {
            if (chunkOpen) {
                chunkOpen = false
                upstream.close()
            }
        } finally {
            originalSpec = null
            chunkingActive = false
            cachedResponseHeaders = emptyMap()
        }
    }

    companion object {
        const val DEFAULT_INITIAL_CHUNK_BYTES = 512L * 1024L
        const val DEFAULT_CHUNK_BYTES = 1024L * 1024L
        const val DEFAULT_MAX_CHUNK_RETRIES = 2

        internal fun shouldChunkUri(uri: Uri): Boolean {
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            val path = uri.path?.lowercase().orEmpty()
            if (!host.contains("googlevideo.com") || !path.contains("/videoplayback")) return false
            return !InnerTubeClient.isHlsStreamUrl(uri.toString())
        }

        internal fun parseClenFromUri(uri: Uri): Long {
            val queryClen = uri.getQueryParameter("clen")?.toLongOrNull()
            if (queryClen != null && queryClen > 0L) return queryClen
            val pathClen = Regex("""/clen/(\d+)""").find(uri.path.orEmpty())
                ?.groupValues?.getOrNull(1)?.toLongOrNull()
            return if (pathClen != null && pathClen > 0L) pathClen else C.LENGTH_UNSET.toLong()
        }

        internal fun parseDocumentSizeFromContentRange(header: String?): Long {
            if (header.isNullOrBlank()) return C.LENGTH_UNSET.toLong()
            val slashIdx = header.lastIndexOf('/')
            if (slashIdx < 0 || slashIdx >= header.lastIndex) return C.LENGTH_UNSET.toLong()
            val total = header.substring(slashIdx + 1).trim().toLongOrNull()
            return if (total != null && total > 0L) total else C.LENGTH_UNSET.toLong()
        }

        private fun findHeaderIgnoreCase(headers: Map<String, List<String>>, name: String): String? {
            headers[name]?.firstOrNull()?.let { return it }
            for ((k, v) in headers) {
                if (k.equals(name, ignoreCase = true)) {
                    return v.firstOrNull()
                }
            }
            return null
        }

        private fun isRetryableError(e: IOException): Boolean {
            if (Thread.currentThread().isInterrupted) return false
            if (e is InterruptedIOException && e !is SocketTimeoutException) return false
            if (e is HttpDataSource.InvalidResponseCodeException) {
                val code = e.responseCode
                if (code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 416) {
                    return false
                }
            }
            if (e is DataSourceException && e.reason == DataSourceException.POSITION_OUT_OF_RANGE) {
                return false
            }
            return true
        }
    }
}

/**
 * Upstream wrapper used during stream probing/seeding to reject HTML error/captcha
 * responses before they can be written into the Media3 [SimpleCache].
 */
@OptIn(UnstableApi::class)
internal class NonHtmlGuardDataSource(
    private val upstream: DataSource
) : DataSource {
    class Factory(private val upstreamFactory: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = NonHtmlGuardDataSource(upstreamFactory.createDataSource())
    }

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val len = upstream.open(dataSpec)
        val contentType = upstream.responseHeaders.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.firstOrNull().orEmpty().lowercase()
        val urlStr = dataSpec.uri.toString().lowercase()
        val isPlaylist = InnerTubeClient.isHlsStreamUrl(urlStr) || urlStr.contains(".mpd")
        if (contentType.startsWith("text/html") ||
            contentType.startsWith("application/json") ||
            (contentType.startsWith("text/plain") && !isPlaylist)
        ) {
            runCatching { upstream.close() }
            throw IOException("Rejected unexpected non-media stream response ($contentType)")
        }
        return len
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() = upstream.close()
}
