package com.example.data.remote

import com.example.data.model.SecureDnsMode
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Dynamic RFC 8484 DNS-over-HTTPS resolver for OkHttp.
 * Encrypts hostname lookups inside artSie without changing system settings,
 * while keeping local/LAN/IP addresses and the DoH host itself on system DNS.
 */
class SecureDnsResolver : Dns {

    private data class CachedEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    @Volatile
    private var activeMode: SecureDnsMode = SecureDnsMode.OFF

    @Volatile
    private var activeCustomUrl: String = ""

    @Volatile
    private var activeEndpoint: HttpUrl? = null

    private val cache = ConcurrentHashMap<String, CachedEntry>()

    // Dedicated bootstrap client using system DNS to prevent infinite recursion.
    private val bootstrapClient: OkHttpClient = OkHttpClient.Builder()
        .dns(Dns.SYSTEM)
        .connectionPool(ConnectionPool(4, 3, TimeUnit.MINUTES))
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun updateConfig(mode: SecureDnsMode, customUrl: String) {
        val normalizedCustom = customUrl.trim()
        val resolvedEndpoint = when (mode) {
            SecureDnsMode.OFF -> null
            SecureDnsMode.CUSTOM -> parseValidDohUrl(normalizedCustom)
            else -> mode.endpointUrl?.toHttpUrlOrNull()
        }
        val changed = mode != activeMode ||
            normalizedCustom != activeCustomUrl ||
            resolvedEndpoint?.toString() != activeEndpoint?.toString()
        activeMode = mode
        activeCustomUrl = normalizedCustom
        activeEndpoint = resolvedEndpoint
        if (changed) {
            cache.clear()
        }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val cleanHost = hostname.trim().lowercase(Locale.US)
        val endpoint = activeEndpoint
        if (activeMode == SecureDnsMode.OFF || endpoint == null) {
            return Dns.SYSTEM.lookup(hostname)
        }
        if (shouldBypassDoh(cleanHost, endpoint.host)) {
            return Dns.SYSTEM.lookup(hostname)
        }

        val now = System.currentTimeMillis()
        cache[cleanHost]?.let { entry ->
            if (now < entry.expiresAtMs && entry.addresses.isNotEmpty()) {
                return entry.addresses
            }
        }

        val resolved = runCatching {
            val v4 = queryDoh(endpoint, cleanHost, TYPE_A)
            val v6 = if (v4.first.isEmpty()) queryDoh(endpoint, cleanHost, TYPE_AAAA) else Pair(emptyList(), DEFAULT_TTL_SEC)
            val combined = (v4.first + v6.first).distinct()
            val ttlSec = minOf(
                v4.second.takeIf { v4.first.isNotEmpty() } ?: DEFAULT_TTL_SEC,
                v6.second.takeIf { v6.first.isNotEmpty() } ?: DEFAULT_TTL_SEC
            ).coerceIn(MIN_TTL_SEC, MAX_TTL_SEC)
            if (combined.isNotEmpty()) {
                cache[cleanHost] = CachedEntry(
                    addresses = combined,
                    expiresAtMs = now + ttlSec * 1000L
                )
            }
            combined
        }.getOrNull().orEmpty()

        return if (resolved.isNotEmpty()) {
            resolved
        } else {
            Dns.SYSTEM.lookup(hostname)
        }
    }

    private fun queryDoh(endpoint: HttpUrl, hostname: String, qtype: Int): Pair<List<InetAddress>, Long> {
        val wireQuery = buildDnsQueryPacket(hostname, qtype)
        val req = Request.Builder()
            .url(endpoint)
            .header("Accept", DOH_CONTENT_TYPE)
            .post(wireQuery.toRequestBody(DOH_MEDIA_TYPE))
            .build()

        bootstrapClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw UnknownHostException("DoH HTTP ${resp.code} for $hostname")
            }
            val body = resp.body?.bytes() ?: return emptyList<InetAddress>() to DEFAULT_TTL_SEC
            return parseDnsResponsePacket(body, qtype)
        }
    }

    companion object {
        private const val DOH_CONTENT_TYPE = "application/dns-message"
        private val DOH_MEDIA_TYPE = DOH_CONTENT_TYPE.toMediaType()
        private const val TYPE_A = 1
        private const val TYPE_AAAA = 28
        private const val CLASS_IN = 1
        private const val MIN_TTL_SEC = 30L
        private const val DEFAULT_TTL_SEC = 300L
        private const val MAX_TTL_SEC = 3600L

        private val IPV4_REGEX = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

        fun parseValidDohUrl(raw: String): HttpUrl? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val candidate = if (trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else if (!trimmed.contains("://")) {
                "https://$trimmed"
            } else {
                return null
            }
            val parsed = candidate.toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps || parsed.host.isBlank()) return null
            return parsed
        }

        fun isValidCustomDohUrl(raw: String): Boolean = parseValidDohUrl(raw) != null

        internal fun shouldBypassDoh(hostLower: String, dohHost: String): Boolean {
            if (hostLower.isBlank()) return true
            if (hostLower == dohHost.lowercase(Locale.US)) return true
            if (hostLower == "localhost" || hostLower.endsWith(".localhost")) return true
            if (hostLower.endsWith(".local") || hostLower.endsWith(".lan") || hostLower.endsWith(".internal") || hostLower.endsWith(".home.arpa")) {
                return true
            }
            if (!hostLower.contains('.')) return true // single-label LAN hostnames
            if (hostLower.contains(':') || IPV4_REGEX.matches(hostLower)) return true // IP literal
            return false
        }

        internal fun buildDnsQueryPacket(hostname: String, qtype: Int): ByteArray {
            val baos = ByteArrayOutputStream(64)
            val dos = DataOutputStream(baos)
            // Header (12 bytes): ID=0, Flags=RD (0x0100), QDCOUNT=1, AN/NS/AR=0
            dos.writeShort(0)
            dos.writeShort(0x0100)
            dos.writeShort(1)
            dos.writeShort(0)
            dos.writeShort(0)
            dos.writeShort(0)
            // Question section
            for (label in hostname.trimEnd('.').split('.')) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                if (bytes.isEmpty() || bytes.size > 63) continue
                dos.writeByte(bytes.size)
                dos.write(bytes)
            }
            dos.writeByte(0)
            dos.writeShort(qtype)
            dos.writeShort(CLASS_IN)
            dos.flush()
            return baos.toByteArray()
        }

        internal fun parseDnsResponsePacket(packet: ByteArray, expectedType: Int): Pair<List<InetAddress>, Long> {
            if (packet.size < 12) return emptyList<InetAddress>() to DEFAULT_TTL_SEC
            val rcode = packet[3].toInt() and 0x0F
            if (rcode != 0) return emptyList<InetAddress>() to DEFAULT_TTL_SEC

            val qdCount = readU16(packet, 4)
            val anCount = readU16(packet, 6)
            var offset = 12

            repeat(qdCount) {
                offset = skipDnsName(packet, offset)
                if (offset < 0 || offset + 4 > packet.size) return emptyList<InetAddress>() to DEFAULT_TTL_SEC
                offset += 4
            }

            val results = mutableListOf<InetAddress>()
            var minTtl = Long.MAX_VALUE

            repeat(anCount) {
                offset = skipDnsName(packet, offset)
                if (offset < 0 || offset + 10 > packet.size) return results to (minTtl.takeIf { it < Long.MAX_VALUE } ?: DEFAULT_TTL_SEC)
                val type = readU16(packet, offset)
                val rclass = readU16(packet, offset + 2)
                val ttl = readU32(packet, offset + 4)
                val rdLength = readU16(packet, offset + 8)
                offset += 10
                if (offset + rdLength > packet.size) return results to (minTtl.takeIf { it < Long.MAX_VALUE } ?: DEFAULT_TTL_SEC)
                if (rclass == CLASS_IN && type == expectedType) {
                    if ((expectedType == TYPE_A && rdLength == 4) || (expectedType == TYPE_AAAA && rdLength == 16)) {
                        val addrBytes = packet.copyOfRange(offset, offset + rdLength)
                        runCatching { InetAddress.getByAddress(addrBytes) }.getOrNull()?.let { addr ->
                            results.add(addr)
                            if (ttl < minTtl) minTtl = ttl
                        }
                    }
                }
                offset += rdLength
            }

            val finalTtl = if (minTtl == Long.MAX_VALUE) DEFAULT_TTL_SEC else minTtl
            return results to finalTtl
        }

        private fun skipDnsName(packet: ByteArray, start: Int): Int {
            var idx = start
            var guard = 0
            while (idx < packet.size && guard++ < 128) {
                val len = packet[idx].toInt() and 0xFF
                if (len == 0) return idx + 1
                if ((len and 0xC0) == 0xC0) {
                    return if (idx + 1 < packet.size) idx + 2 else -1
                }
                idx += 1 + len
            }
            return -1
        }

        private fun readU16(data: ByteArray, offset: Int): Int {
            return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
        }

        private fun readU32(data: ByteArray, offset: Int): Long {
            return ((data[offset].toLong() and 0xFF) shl 24) or
                ((data[offset + 1].toLong() and 0xFF) shl 16) or
                ((data[offset + 2].toLong() and 0xFF) shl 8) or
                (data[offset + 3].toLong() and 0xFF)
        }
    }
}
