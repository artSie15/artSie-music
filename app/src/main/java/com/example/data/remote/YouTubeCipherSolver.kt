package com.example.data.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.Function as RhinoFunction
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure-Java/Kotlin player script resolver for YouTube InnerTube streams powered by Mozilla Rhino.
 * - Prefers `player_ias.vflset/en_US/base.js` (ES5-compatible build) paired with its own `sts`.
 * - Deciphers `signatureCipher` / `cipher` (`s` -> `sig`/`lsig`) AND transforms anti-throttle `n` parameters.
 * - Also supports 2026 XOR string-table scripts and legacy cipher formats.
 * - Runs completely in-process with `optimizationLevel = -1` (no background WebView/Chromium processes).
 */
class YouTubeCipherSolver(
    private val http: OkHttpClient,
    private val cacheDir: File? = null
) {
    data class PlayerConfig(
        val playerJsUrl: String,
        val signatureTimestamp: Int?,
        val visitorData: String?,
        val baseJs: String
    )

    private data class CipherBinding(
        val fnName: String,
        val keyArg: Int?, // null for 1-arg legacy fns, non-null for 2-arg 2026 XOR fns: fn(keyArg, val)
        val isGlobalFn: Boolean
    )

    private class CompiledPlayerRuntime(
        val config: PlayerConfig,
        val scope: Scriptable?,
        val sigBinding: CipherBinding?,
        val nBinding: CipherBinding?,
        val iasOpClass: String?,
        val hasIasSigFn: Boolean
    )

    private val mutex = Mutex()
    private val evalLock = Any()

    @Volatile
    private var cachedConfig: PlayerConfig? = null

    @Volatile
    private var cachedRuntime: CompiledPlayerRuntime? = null

    @Volatile
    var lastRuntimeError: String? = null
        private set

    private val nCache = ConcurrentHashMap<String, String>()
    private val sigCache = ConcurrentHashMap<String, String>()
    private val warmupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val warmupStarted = AtomicBoolean(false)

    fun isRuntimeReady(): Boolean = cachedRuntime?.scope != null

    /**
     * Clears in-memory (and optionally disk-cached) player JS & STS so the next decipher request
     * re-fetches a fresh `base.js` after YouTube rotates player versions.
     */
    fun invalidatePlayerConfig(clearDiskCache: Boolean = true) {
        cachedConfig = null
        cachedRuntime = null
        lastRuntimeError = null
        nCache.clear()
        sigCache.clear()
        warmupStarted.set(false)
        if (clearDiskCache) {
            val dir = cacheDir ?: return
            runCatching { File(dir, META_CACHE_FILE).delete() }
            runCatching { File(dir, JS_CACHE_FILE).delete() }
        }
    }

    fun warmupAsync(sampleVideoId: String = "dQw4w9WgXcQ") {
        if (isRuntimeReady()) return
        if (!warmupStarted.compareAndSet(false, true)) return
        warmupScope.launch {
            try {
                val config = ensurePlayerConfig(sampleVideoId) ?: return@launch
                getOrBuildRuntime(config)
            } catch (_: Throwable) {
                // Best-effort warmup; allow retry on a future trigger if still unready.
            } finally {
                if (!isRuntimeReady()) {
                    warmupStarted.set(false)
                }
            }
        }
    }

    suspend fun ensurePlayerConfig(
        sampleVideoId: String,
        cookieHeader: String? = null
    ): PlayerConfig? {
        val current = cachedConfig
        if (current != null && (current.signatureTimestamp != null || current.baseJs.isNotBlank())) {
            return current
        }
        return mutex.withLock {
            val recheck = cachedConfig
            if (recheck != null && (recheck.signatureTimestamp != null || recheck.baseJs.isNotBlank())) {
                return@withLock recheck
            }
            withContext(Dispatchers.IO) {
                val loaded = loadPersistedPlayerConfig()
                    ?: fetchPlayerConfigInternal(sampleVideoId, cookieHeader)?.also { persistPlayerConfig(it) }
                loaded?.also { fresh ->
                    if (cachedConfig?.playerJsUrl != fresh.playerJsUrl) {
                        cachedRuntime = null
                        nCache.clear()
                        sigCache.clear()
                    }
                    cachedConfig = fresh
                }
            }
        }
    }

    private fun loadPersistedPlayerConfig(): PlayerConfig? {
        val dir = cacheDir ?: return null
        return runCatching {
            val metaFile = File(dir, META_CACHE_FILE)
            val jsFile = File(dir, JS_CACHE_FILE)
            if (!metaFile.exists() || !jsFile.exists() || jsFile.length() < MIN_VALID_BASE_JS_BYTES) {
                return@runCatching null
            }
            val lines = metaFile.readLines(Charsets.UTF_8)
            if (lines.size < 2) return@runCatching null
            val savedAtMs = lines[0].trim().toLongOrNull() ?: return@runCatching null
            val ageMs = System.currentTimeMillis() - savedAtMs
            if (ageMs < 0L || ageMs > DISK_CACHE_TTL_MS) return@runCatching null
            val playerJsUrl = lines[1].trim()
            if (!playerJsUrl.startsWith("https://")) return@runCatching null
            val sts = lines.getOrNull(2)?.trim()?.toIntOrNull()
            val visitorData = lines.getOrNull(3)?.trim()?.takeIf { it.isNotBlank() }
            val baseJs = jsFile.readText(Charsets.UTF_8)
            if (baseJs.length < MIN_VALID_BASE_JS_BYTES) return@runCatching null
            PlayerConfig(
                playerJsUrl = playerJsUrl,
                signatureTimestamp = sts,
                visitorData = visitorData,
                baseJs = baseJs
            )
        }.getOrNull()
    }

    private fun persistPlayerConfig(config: PlayerConfig) {
        val dir = cacheDir ?: return
        if (config.baseJs.length < MIN_VALID_BASE_JS_BYTES || !config.playerJsUrl.startsWith("https://")) return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val jsFile = File(dir, JS_CACHE_FILE)
            val jsTmp = File(dir, "$JS_CACHE_FILE.tmp")
            jsTmp.writeText(config.baseJs, Charsets.UTF_8)
            if (!jsTmp.renameTo(jsFile)) {
                jsTmp.copyTo(jsFile, overwrite = true)
                jsTmp.delete()
            }
            val metaFile = File(dir, META_CACHE_FILE)
            val metaTmp = File(dir, "$META_CACHE_FILE.tmp")
            val metaText = buildString {
                append(System.currentTimeMillis()).append('\n')
                append(config.playerJsUrl.replace("\n", "")).append('\n')
                append(config.signatureTimestamp?.toString().orEmpty()).append('\n')
                append(config.visitorData?.replace("\n", "").orEmpty())
            }
            metaTmp.writeText(metaText, Charsets.UTF_8)
            if (!metaTmp.renameTo(metaFile)) {
                metaTmp.copyTo(metaFile, overwrite = true)
                metaTmp.delete()
            }
        }
    }

    suspend fun getSignatureTimestamp(
        sampleVideoId: String,
        cookieHeader: String? = null
    ): Int? {
        return ensurePlayerConfig(sampleVideoId, cookieHeader)?.signatureTimestamp
    }

    suspend fun decipherFormatUrl(
        rawUrl: String?,
        rawCipher: String?,
        sampleVideoId: String,
        cookieHeader: String? = null,
        allowSlowBootstrap: Boolean = true
    ): String? {
        val intermediate = when {
            !rawUrl.isNullOrBlank() -> rawUrl
            !rawCipher.isNullOrBlank() -> decipherSignatureCipherInternal(rawCipher, sampleVideoId, cookieHeader)
            else -> null
        } ?: return null

        return transformNParamInUrl(
            url = intermediate,
            sampleVideoId = sampleVideoId,
            cookieHeader = cookieHeader,
            allowSlowBootstrap = allowSlowBootstrap || !rawCipher.isNullOrBlank()
        )
    }

    suspend fun decipherSignatureCipher(
        cipher: String,
        sampleVideoId: String,
        cookieHeader: String? = null
    ): String? {
        val urlWithSig = decipherSignatureCipherInternal(cipher, sampleVideoId, cookieHeader) ?: return null
        return transformNParamInUrl(urlWithSig, sampleVideoId, cookieHeader)
    }

    private suspend fun decipherSignatureCipherInternal(
        cipher: String,
        sampleVideoId: String,
        cookieHeader: String?
    ): String? {
        val params = parseQueryParams(cipher)
        val url = params["url"] ?: return null
        val s = params["s"] ?: return url
        val sp = params["sp"] ?: "sig"

        val config = ensurePlayerConfig(sampleVideoId, cookieHeader) ?: return null
        val cacheKey = "${config.playerJsUrl}:$s"
        val decryptedSig = sigCache[cacheKey]
            ?: solveSignatureWithRuntime(config, url, sp, s)?.also { sigCache[cacheKey] = it }
            ?: solveSignaturePureKotlin(s, config.baseJs)?.also { sigCache[cacheKey] = it }
            ?: return null

        return replaceQueryParam(url, sp, decryptedSig)
    }

    suspend fun transformNParamInUrl(
        url: String,
        sampleVideoId: String,
        cookieHeader: String? = null,
        allowSlowBootstrap: Boolean = true
    ): String {
        val queryN = extractQueryParam(url, "n")
        val pathMatch = if (queryN == null) N_PATH_PARAM_REGEX.find(url) else null
        val rawN = queryN ?: pathMatch?.groupValues?.getOrNull(1) ?: return url
        if (rawN.isBlank()) return url

        val readyRuntime = cachedRuntime?.takeIf { it.scope != null }
        if (!allowSlowBootstrap && readyRuntime == null) {
            warmupAsync(sampleVideoId)
            return url
        }

        val config = if (!allowSlowBootstrap && readyRuntime != null) {
            readyRuntime.config
        } else {
            ensurePlayerConfig(sampleVideoId, cookieHeader) ?: return url
        }
        val cacheKey = "${config.playerJsUrl}:$rawN"
        val transformed = nCache[cacheKey]
            ?: solveNWithRuntime(config, rawN)?.also { nCache[cacheKey] = it }
            ?: return url

        if (transformed.isBlank() || transformed == rawN) return url

        return if (queryN != null) {
            replaceQueryParam(url, "n", transformed)
        } else {
            val range = pathMatch!!.groups[1]!!.range
            url.replaceRange(range, URLEncoder.encode(transformed, "UTF-8"))
        }
    }

    private fun getOrBuildRuntime(config: PlayerConfig): CompiledPlayerRuntime {
        cachedRuntime?.takeIf { it.config.playerJsUrl == config.playerJsUrl }?.let { return it }
        synchronized(evalLock) {
            cachedRuntime?.takeIf { it.config.playerJsUrl == config.playerJsUrl }?.let { return it }
            val built = buildRuntimeForConfig(config)
            cachedRuntime = built
            return built
        }
    }

    private fun buildRuntimeForConfig(config: PlayerConfig): CompiledPlayerRuntime {
        val baseJs = config.baseJs
        var scope: Scriptable? = null
        var emptyIdx: Int? = null
        var revIdx: Int? = null
        lastRuntimeError = null

        val iasSigFn = findIasAlrSigFunction(baseJs)
        val iasOpClass = findIasNOpClass(baseJs) ?: findIasAlrOpClass(baseJs)

        var jsToEval = baseJs
            .replace("var window=this;", "var window=globalThis;")
            .replace("var window = this;", "var window=globalThis;")

        if (iasSigFn != null) {
            val endMatch = Regex("""\}\)\(_yt_player\);?\s*$""").find(jsToEval)
            if (endMatch != null) {
                jsToEval = jsToEval.substring(0, endMatch.range.first) +
                    ";g.__artResolveSig=$iasSigFn;" +
                    jsToEval.substring(endMatch.range.first)
            }
        }

        val cx = RhinoContext.enter()
        try {
            cx.optimizationLevel = -1 // Critical for Android ART (no bytecode classloader)
            cx.languageVersion = RhinoContext.VERSION_ES6
            val rootScope = cx.initStandardObjects()
            cx.evaluateString(rootScope, BROWSER_SHIM_JS, "yt_shim.js", 1, null)

            val evalResult = runCatching {
                cx.evaluateString(rootScope, jsToEval, "base.js", 1, null)
            }
            if (evalResult.isFailure) {
                lastRuntimeError = evalResult.exceptionOrNull()?.let { "${it::class.java.simpleName}: ${it.message}" }
            } else {
                scope = rootScope
                val ytPlayer = rootScope.get("_yt_player", rootScope) as? Scriptable
                val table = ytPlayer?.get("d", ytPlayer) as? Scriptable
                if (table != null) {
                    val len = (ScriptableObject.getProperty(table, "length") as? Number)?.toInt() ?: 0
                    for (i in 0 until len) {
                        val item = ScriptableObject.getProperty(table, i)?.toString() ?: continue
                        if (emptyIdx == null && item == "") emptyIdx = i
                        if (revIdx == null && item == "reverse") revIdx = i
                        if (emptyIdx != null && revIdx != null) break
                    }
                }
            }
        } finally {
            RhinoContext.exit()
        }

        if (emptyIdx == null || revIdx == null) {
            val parsedTable = extractStringTableFromJs(baseJs)
            if (parsedTable != null) {
                if (emptyIdx == null) emptyIdx = parsedTable.indexOf("").takeIf { it >= 0 }
                if (revIdx == null) revIdx = parsedTable.indexOf("reverse").takeIf { it >= 0 }
            }
        }

        val sigBinding = findSigBinding(baseJs, emptyIdx, revIdx)
        val nBinding = findNBinding(baseJs, emptyIdx)
        val hasIasSigFn = iasSigFn != null && scope != null

        if (lastRuntimeError == null && !hasIasSigFn && sigBinding == null && iasOpClass == null && nBinding == null) {
            lastRuntimeError = "bindings(emptyIdx=$emptyIdx,revIdx=$revIdx,iasSig=$iasSigFn,iasOp=$iasOpClass)"
        }

        return CompiledPlayerRuntime(
            config = config,
            scope = scope,
            sigBinding = sigBinding,
            nBinding = nBinding,
            iasOpClass = iasOpClass,
            hasIasSigFn = hasIasSigFn
        )
    }

    private fun solveSignatureWithRuntime(
        config: PlayerConfig,
        url: String,
        sp: String,
        sig: String
    ): String? {
        val runtime = getOrBuildRuntime(config)
        val scope = runtime.scope ?: return null

        // Strategy 1: player_ias native __artResolveSig(url, sp, encodedSig)
        if (runtime.hasIasSigFn) {
            val solved = invokeIasSigFn(scope, url, sp, sig)
            if (!solved.isNullOrBlank()) return solved
        }

        // Strategy 2: XOR or legacy direct signature function
        val binding = runtime.sigBinding ?: return null
        return invokeBinding(scope, binding, sig)
    }

    private fun solveNWithRuntime(config: PlayerConfig, nValue: String): String? {
        val runtime = getOrBuildRuntime(config)
        val scope = runtime.scope ?: return null

        // Strategy 1: player_ias native `new _yt_player[opClass](validUrl, true).get("n")`
        val opClass = runtime.iasOpClass
        if (!opClass.isNullOrBlank()) {
            val solved = invokeIasOpGetN(scope, opClass, nValue)
            if (!solved.isNullOrBlank() && solved != nValue) return solved
        }

        // Strategy 2: XOR or legacy direct n function
        val binding = runtime.nBinding ?: return null
        return invokeBinding(scope, binding, nValue)
    }

    private fun invokeIasSigFn(
        scope: Scriptable,
        url: String,
        sp: String,
        sig: String
    ): String? {
        synchronized(evalLock) {
            val cx = RhinoContext.enter()
            try {
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                val ytPlayer = scope.get("_yt_player", scope) as? Scriptable ?: return null
                val fn = ytPlayer.get("__artResolveSig", ytPlayer) as? RhinoFunction ?: return null
                val safeUrl = if (url.contains("googlevideo.com") || url.contains("youtube.com")) {
                    url
                } else {
                    "https://rr1---sn.googlevideo.com/videoplayback"
                }
                val encodedInput = URLEncoder.encode(sig, "UTF-8")
                val opInstance = fn.call(cx, scope, ytPlayer, arrayOf(safeUrl, sp, encodedInput)) as? Scriptable
                    ?: return null
                val rawOut = ScriptableObject.callMethod(cx, opInstance, "get", arrayOf(sp))
                val outStr = RhinoContext.toString(rawOut)
                if (outStr.isBlank() || outStr == "undefined" || outStr == "null") return null
                return runCatching { URLDecoder.decode(outStr, "UTF-8") }.getOrDefault(outStr)
            } catch (t: Throwable) {
                lastRuntimeError = "invokeIasSigFn: ${t::class.java.simpleName}: ${t.message}"
                return null
            } finally {
                RhinoContext.exit()
            }
        }
    }

    private fun invokeIasOpGetN(scope: Scriptable, opClass: String, nValue: String): String? {
        synchronized(evalLock) {
            val cx = RhinoContext.enter()
            try {
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                val ytPlayer = scope.get("_yt_player", scope) as? Scriptable ?: return null
                val ctor = ScriptableObject.getProperty(ytPlayer, opClass) as? RhinoFunction ?: return null
                val validUrl = "https://rr1---sn.googlevideo.com/videoplayback?n=${URLEncoder.encode(nValue, "UTF-8")}"
                val opInstance = ctor.construct(cx, scope, arrayOf(validUrl, java.lang.Boolean.TRUE))
                val rawOut = ScriptableObject.callMethod(cx, opInstance, "get", arrayOf("n"))
                val outStr = RhinoContext.toString(rawOut)
                return outStr.takeIf { it.isNotBlank() && it != "undefined" && it != "null" }
            } catch (t: Throwable) {
                lastRuntimeError = "invokeIasOpGetN: ${t::class.java.simpleName}: ${t.message}"
                return null
            } finally {
                RhinoContext.exit()
            }
        }
    }

    private fun invokeBinding(scope: Scriptable, binding: CipherBinding, input: String): String? {
        synchronized(evalLock) {
            val cx = RhinoContext.enter()
            try {
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_ES6
                val targetObj: Scriptable = if (binding.isGlobalFn) {
                    scope
                } else {
                    (scope.get("_yt_player", scope) as? Scriptable) ?: return null
                }
                val fn = targetObj.get(binding.fnName, targetObj) as? RhinoFunction ?: return null
                val args: Array<Any> = if (binding.keyArg != null) {
                    arrayOf(binding.keyArg, input)
                } else {
                    arrayOf(input)
                }
                val result = fn.call(cx, scope, targetObj, args)
                val out = RhinoContext.toString(result)
                return out.takeIf { it.isNotBlank() && it != "undefined" && it != "null" }
            } catch (_: Throwable) {
                return null
            } finally {
                RhinoContext.exit()
            }
        }
    }

    private fun fetchPlayerConfigInternal(sampleVideoId: String, cookieHeader: String?): PlayerConfig? {
        val sources = listOf(
            "https://www.youtube.com/watch?v=$sampleVideoId&bpctr=9999999999&has_verified=1" to WEB_UA,
            "https://m.youtube.com/watch?v=$sampleVideoId&bpctr=9999999999&has_verified=1" to MWEB_UA,
            "https://www.youtube.com/embed/$sampleVideoId?hl=en" to WEB_UA,
            "https://music.youtube.com/" to WEB_UA
        )

        var jsPath: String? = null
        var htmlSts: Int? = null
        var visitorData: String? = null

        for ((url, ua) in sources) {
            val html = fetchText(url, ua, cookieHeader) ?: continue
            val candidateJs = Regex(""""jsUrl"\s*:\s*"([^"]+base\.js)"""").find(html)?.groupValues?.get(1)
                ?: Regex("""(/s/player/[a-zA-Z0-9_-]+/[^"'\s]+base\.js)""").find(html)?.groupValues?.get(1)
            val candidateSts = Regex(""""STS"\s*:\s*(\d+)""").find(html)?.groupValues?.get(1)?.toIntOrNull()
            val candidateVd = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
                ?: Regex(""""visitorData"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)

            if (visitorData == null && !candidateVd.isNullOrBlank()) visitorData = candidateVd
            if (htmlSts == null && candidateSts != null) htmlSts = candidateSts
            if (jsPath == null && candidateJs != null) jsPath = candidateJs
            if (jsPath != null && htmlSts != null) break
        }

        if (jsPath == null) return null

        val normalizedJsUrl = normalizePlayerUrl(jsPath)
        val iasJsUrl = deriveIasPlayerUrl(normalizedJsUrl)

        // Prefer ES5 `player_ias` build so Rhino 1.8.1 executes 100% cleanly without ES2020 spread errors.
        // Crucially, pair `player_ias` with ITS OWN `signatureTimestamp` embedded inside the JS bundle!
        if (iasJsUrl != null) {
            val iasJs = fetchText(iasJsUrl, WEB_UA, cookieHeader = null)
            if (!iasJs.isNullOrBlank()) {
                val iasSts = extractStsFromBaseJs(iasJs) ?: htmlSts
                return PlayerConfig(
                    playerJsUrl = iasJsUrl,
                    signatureTimestamp = iasSts,
                    visitorData = visitorData,
                    baseJs = iasJs
                )
            }
        }

        val fallbackJs = fetchText(normalizedJsUrl, WEB_UA, cookieHeader = null) ?: return null
        val fallbackSts = htmlSts ?: extractStsFromBaseJs(fallbackJs)
        return PlayerConfig(
            playerJsUrl = normalizedJsUrl,
            signatureTimestamp = fallbackSts,
            visitorData = visitorData,
            baseJs = fallbackJs
        )
    }

    private fun fetchText(url: String, userAgent: String, cookieHeader: String?): String? {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
            if (!cookieHeader.isNullOrBlank()) {
                builder.header("Cookie", cookieHeader)
            }
            http.newCall(builder.build()).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    companion object {
        private const val META_CACHE_FILE = "yt_player_config_v1.meta"
        private const val JS_CACHE_FILE = "yt_player_base_v1.js"
        private const val DISK_CACHE_TTL_MS = 6L * 60L * 60_000L
        private const val MIN_VALID_BASE_JS_BYTES = 10_000

        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        private const val MWEB_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"

        private val N_PATH_PARAM_REGEX = Regex("""/n/([^/?&]+)""")

        private val SIG_FN_NAME_PATTERNS = listOf(
            Regex("""\b([a-zA-Z0-9_$]{2,})\s*=\s*function\(\s*a\s*\)\s*\{\s*a\s*=\s*a\.split\(\s*""\s*\)"""),
            Regex("""function\s+([a-zA-Z0-9_$]{2,})\(\s*a\s*\)\s*\{\s*a\s*=\s*a\.split\(\s*""\s*\)""")
        )

        private val N_FN_NAME_PATTERNS = listOf(
            Regex("""\.get\("n"\)\)\s*&&\s*\(b\s*=\s*([a-zA-Z0-9_$]+)(?:\[\d+\])?\(b\)"""),
            Regex("""b\s*=\s*([a-zA-Z0-9_$]+)(?:\[\d+\])?\(b\)\s*,\s*a\.set\("n"""")
        )

        private val BROWSER_SHIM_JS = """
            var globalThis = this;
            var window = globalThis;
            var self = globalThis;
            var location = {
              href: "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
              protocol: "https:",
              host: "www.youtube.com",
              hostname: "www.youtube.com",
              origin: "https://www.youtube.com",
              pathname: "/watch",
              search: "?v=dQw4w9WgXcQ",
              hash: ""
            };
            window.location = location;
            var _noop = function(){};
            var _dummyEl = function(){
              return {
                style: {},
                classList: { add: _noop, remove: _noop, contains: function(){ return false; } },
                setAttribute: _noop,
                getAttribute: function(){ return null; },
                removeAttribute: _noop,
                appendChild: _noop,
                removeChild: _noop,
                insertBefore: _noop,
                addEventListener: _noop,
                removeEventListener: _noop,
                getElementsByTagName: function(){ return []; },
                querySelector: function(){ return null; },
                querySelectorAll: function(){ return []; },
                cloneNode: function(){ return _dummyEl(); }
              };
            };
            var document = {
              URL: location.href,
              location: location,
              cookie: "",
              referrer: "",
              domain: "www.youtube.com",
              title: "YouTube",
              visibilityState: "visible",
              documentElement: _dummyEl(),
              head: _dummyEl(),
              body: _dummyEl(),
              createElement: _dummyEl,
              createElementNS: _dummyEl,
              createTextNode: _dummyEl,
              createDocumentFragment: _dummyEl,
              getElementById: function(){ return null; },
              getElementsByTagName: function(){ return []; },
              getElementsByClassName: function(){ return []; },
              querySelector: function(){ return null; },
              querySelectorAll: function(){ return []; },
              addEventListener: _noop,
              removeEventListener: _noop,
              currentScript: null
            };
            window.document = document;
            var navigator = {
              userAgent: "$WEB_UA",
              language: "en-US",
              languages: ["en-US", "en"],
              platform: "Win32",
              vendor: "Google Inc.",
              cookieEnabled: true,
              onLine: true,
              hardwareConcurrency: 4,
              mediaCapabilities: {
                decodingInfo: function(){ return Promise.resolve({supported:true,smooth:true,powerEfficient:true}); }
              }
            };
            window.navigator = navigator;
            var performance = {
              now: function(){ return Date.now(); },
              timing: { navigationStart: Date.now() },
              mark: _noop,
              measure: _noop
            };
            window.performance = performance;
            var XMLHttpRequest = function(){};
            XMLHttpRequest.prototype = { open: _noop, send: _noop, setRequestHeader: _noop, addEventListener: _noop, abort: _noop };
            window.XMLHttpRequest = XMLHttpRequest;
            var setTimeout = function(){ return 0; };
            var clearTimeout = _noop;
            var setInterval = function(){ return 0; };
            var clearInterval = _noop;
            var queueMicrotask = _noop;
            var requestAnimationFrame = function(){ return 0; };
            var cancelAnimationFrame = _noop;
            var addEventListener = _noop;
            var removeEventListener = _noop;
            var matchMedia = function(){ return { matches: false, addListener: _noop, removeListener: _noop, addEventListener: _noop, removeEventListener: _noop }; };
            var localStorage = { getItem: function(){ return null; }, setItem: _noop, removeItem: _noop };
            var sessionStorage = localStorage;
            var Event = function(t){ this.type = t; };
            var CustomEvent = function(t, d){ this.type = t; this.detail = d && d.detail; };
            var MutationObserver = function(){ this.observe = _noop; this.disconnect = _noop; };
            var URLSearchParams = function(init){
              var map = {};
              var order = [];
              if (typeof init === "string") {
                var q = init.charAt(0) === "?" ? init.slice(1) : init;
                if (q.length > 0) {
                  var parts = q.split("&");
                  for (var i = 0; i < parts.length; i++) {
                    var kv = parts[i];
                    if (!kv) continue;
                    var eq = kv.indexOf("=");
                    var rawK = eq >= 0 ? kv.slice(0, eq) : kv;
                    var rawV = eq >= 0 ? kv.slice(eq + 1) : "";
                    var k = rawK;
                    var v = rawV;
                    try { k = decodeURIComponent(rawK.replace(/\+/g, " ")); } catch (_e1) {}
                    try { v = decodeURIComponent(rawV.replace(/\+/g, " ")); } catch (_e2) {}
                    if (!Object.prototype.hasOwnProperty.call(map, k)) order.push(k);
                    map[k] = v;
                  }
                }
              }
              this.get = function(k){ return Object.prototype.hasOwnProperty.call(map, k) ? map[k] : null; };
              this.set = function(k, v){
                if (!Object.prototype.hasOwnProperty.call(map, k)) order.push(k);
                map[k] = String(v);
              };
              this.append = function(k, v){ this.set(k, v); };
              this.has = function(k){ return Object.prototype.hasOwnProperty.call(map, k); };
              this.delete = function(k){
                if (Object.prototype.hasOwnProperty.call(map, k)) {
                  delete map[k];
                  for (var j = order.length - 1; j >= 0; j--) {
                    if (order[j] === k) order.splice(j, 1);
                  }
                }
              };
              this.toString = function(){
                var out = [];
                for (var idx = 0; idx < order.length; idx++) {
                  var key = order[idx];
                  if (Object.prototype.hasOwnProperty.call(map, key)) {
                    out.push(encodeURIComponent(key) + "=" + encodeURIComponent(map[key]));
                  }
                }
                return out.join("&");
              };
            };
            var URL = function(u){
              var s = String(u || "");
              var hashIdx = s.indexOf("#");
              this.hash = hashIdx >= 0 ? s.slice(hashIdx) : "";
              var noHash = hashIdx >= 0 ? s.slice(0, hashIdx) : s;
              var qIdx = noHash.indexOf("?");
              var base = qIdx >= 0 ? noHash.slice(0, qIdx) : noHash;
              this.search = qIdx >= 0 ? noHash.slice(qIdx) : "";
              this.searchParams = new URLSearchParams(this.search);
              var m = base.match(/^([a-zA-Z][a-zA-Z0-9+.-]*:)\/\/([^\/?#]+)(\/.*)?$/);
              this.protocol = m ? m[1] : "";
              this.host = m ? m[2] : "";
              this.hostname = this.host.split(":")[0];
              this.origin = m ? (m[1] + "//" + m[2]) : "";
              this.pathname = m ? (m[3] || "/") : base;
              this.href = s;
              var selfUrl = this;
              this.toString = function(){
                var qs = selfUrl.searchParams.toString();
                if (m) return selfUrl.origin + selfUrl.pathname + (qs ? "?" + qs : "") + selfUrl.hash;
                return base + (qs ? "?" + qs : "") + selfUrl.hash;
              };
            };
            var ytcsi = { tick: _noop, info: _noop };
            var ytcfg = { d: function(){ return {}; }, get: function(){ return null; }, set: _noop };
            if (typeof atob === "undefined") {
              var _b64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=";
              var btoa = function(s){
                s = String(s);
                var o = "", i = 0;
                while (i < s.length) {
                  var c1 = s.charCodeAt(i++) & 255;
                  if (i === s.length) { o += _b64.charAt(c1 >> 2) + _b64.charAt((c1 & 3) << 4) + "=="; break; }
                  var c2 = s.charCodeAt(i++) & 255;
                  if (i === s.length) { o += _b64.charAt(c1 >> 2) + _b64.charAt(((c1 & 3) << 4) | (c2 >> 4)) + _b64.charAt((c2 & 15) << 2) + "="; break; }
                  var c3 = s.charCodeAt(i++) & 255;
                  o += _b64.charAt(c1 >> 2) + _b64.charAt(((c1 & 3) << 4) | (c2 >> 4)) + _b64.charAt(((c2 & 15) << 2) | (c3 >> 6)) + _b64.charAt(c3 & 63);
                }
                return o;
              };
              var atob = function(s){
                s = String(s).replace(/=+$/, "");
                var o = "", i = 0;
                while (i < s.length) {
                  var e1 = _b64.indexOf(s.charAt(i++)), e2 = _b64.indexOf(s.charAt(i++)), e3 = _b64.indexOf(s.charAt(i++)), e4 = _b64.indexOf(s.charAt(i++));
                  var n = (e1 << 18) | (e2 << 12) | ((e3 & 63) << 6) | (e4 & 63);
                  o += String.fromCharCode((n >> 16) & 255);
                  if (e3 !== -1 && e3 !== 64) o += String.fromCharCode((n >> 8) & 255);
                  if (e4 !== -1 && e4 !== 64) o += String.fromCharCode(n & 255);
                }
                return o;
              };
            }
        """.trimIndent()

        private fun normalizePlayerUrl(jsPath: String): String {
            return when {
                jsPath.startsWith("https://") -> jsPath
                jsPath.startsWith("//") -> "https:$jsPath"
                jsPath.startsWith("/") -> "https://www.youtube.com$jsPath"
                else -> "https://www.youtube.com/$jsPath"
            }
        }

        private fun deriveIasPlayerUrl(normalizedUrl: String): String? {
            if (normalizedUrl.contains("player_ias.vflset/")) return normalizedUrl
            val replaced = normalizedUrl.replace(
                Regex("""player_[^/]+\.vflset/[^/]+"""),
                "player_ias.vflset/en_US"
            )
            return replaced.takeIf { it != normalizedUrl && it.contains("player_ias.vflset/") }
        }

        private fun extractStsFromBaseJs(baseJs: String): Int? {
            return Regex("""signatureTimestamp["']?\s*[:=]\s*(\d+)""")
                .find(baseJs)?.groupValues?.get(1)?.toIntOrNull()
        }

        private fun findIasAlrSigFunction(baseJs: String): String? {
            val match = Regex(
                """([a-zA-Z0-9_$]+)=function\(([a-zA-Z0-9_$]+),([a-zA-Z0-9_$]+),([a-zA-Z0-9_$]+)\)\{[^{}]*new g\.([a-zA-Z0-9_$]+)\(\2,!0\);\2\.set\("alr","yes"\)"""
            ).find(baseJs)
            return match?.groupValues?.get(1)
        }

        private fun findIasAlrOpClass(baseJs: String): String? {
            val match = Regex(
                """([a-zA-Z0-9_$]+)=function\(([a-zA-Z0-9_$]+),([a-zA-Z0-9_$]+),([a-zA-Z0-9_$]+)\)\{[^{}]*new g\.([a-zA-Z0-9_$]+)\(\2,!0\);\2\.set\("alr","yes"\)"""
            ).find(baseJs)
            return match?.groupValues?.get(5)
        }

        private fun findIasNOpClass(baseJs: String): String? {
            val m1 = Regex("""new g\.([a-zA-Z0-9_$]+)\([a-zA-Z0-9_$]+,!0\)\)\.get\("n"\)""").find(baseJs)
            if (m1 != null) return m1.groupValues[1]
            val idx = baseJs.indexOf("/\\/n\\/([^/]+)/")
            if (idx >= 0) {
                val slice = baseJs.substring((idx - 350).coerceAtLeast(0), idx)
                val m2 = Regex("""new g\.([a-zA-Z0-9_$]+)\([a-zA-Z0-9_$]+,!0\)""").findAll(slice).lastOrNull()
                if (m2 != null) return m2.groupValues[1]
            }
            return null
        }

        private fun extractStringTableFromJs(baseJs: String): List<String>? {
            val sq = Regex("""g\.d\s*=\s*'([^']+)'\.split\(\s*(['"])([^'"]+)\2\s*\)""").find(baseJs)
            if (sq != null) {
                return sq.groupValues[1].split(sq.groupValues[3])
            }
            val dq = Regex("""g\.d\s*=\s*"([^"]+)"\.split\(\s*(['"])([^'"]+)\2\s*\)""").find(baseJs)
            if (dq != null) {
                return dq.groupValues[1].split(dq.groupValues[3])
            }
            return null
        }

        private fun findSigBinding(baseJs: String, emptyIdx: Int?, revIdx: Int?): CipherBinding? {
            // 1. 2026 string-table XOR solver (supports nested `{...}` inside helper object)
            if (emptyIdx != null && revIdx != null) {
                val helperRegex = Regex("""([a-zA-Z0-9_$]+)\s*=\s*\{((?:[^{}]|\{[^{}]*\})*)\}""")
                val revCallCheck = Regex("""\[g\.d\[\d+\^\d+\]\]\s*\(\s*\)""")
                for (helperMatch in helperRegex.findAll(baseJs)) {
                    if (!revCallCheck.containsMatchIn(helperMatch.groupValues[2])) continue
                    val helperName = helperMatch.groupValues[1]
                    val start = helperMatch.range.first
                    val windowText = baseJs.substring((start - 5000).coerceAtLeast(0), (start + 5000).coerceAtMost(baseJs.length))
                    val callPattern = Regex("""\b${Regex.escape(helperName)}\[g\.d\[([a-zA-Z0-9_$]+)\^(\d+)\]\]\(([a-zA-Z0-9_$]+),\s*\1\^(\d+)\)""")
                    for (callMatch in callPattern.findAll(windowText)) {
                        val fnRegex = Regex("""g\.([a-zA-Z0-9_$]+)\s*=\s*function\(\s*([a-zA-Z0-9_$]+)(?:\s*,\s*[a-zA-Z0-9_$]+)*\s*\)""")
                        val prefixWindow = windowText.substring(0, callMatch.range.first)
                        val fnDecl = fnRegex.findAll(prefixWindow).lastOrNull() ?: continue
                        val fnName = fnDecl.groupValues[1]
                        val xorArg = fnDecl.groupValues[2]
                        val fnSnippet = prefixWindow.substring(fnDecl.range.first) + callMatch.value
                        val splitRegex = Regex("""${Regex.escape(callMatch.groupValues[3])}\s*=\s*${Regex.escape(callMatch.groupValues[3])}\[g\.d\[${Regex.escape(xorArg)}\^(\d+)\]\]\(g\.d\[${Regex.escape(xorArg)}\^(\d+)\]\)""")
                        val splitMatch = splitRegex.find(fnSnippet) ?: continue
                        val emptyConst = splitMatch.groupValues[2].toIntOrNull() ?: continue
                        val keyArg = emptyIdx xor emptyConst
                        return CipherBinding(fnName = fnName, keyArg = keyArg, isGlobalFn = false)
                    }
                }
            }

            // 2. Legacy signature function fallback
            val legacyMatch = SIG_FN_NAME_PATTERNS.firstNotNullOfOrNull { it.find(baseJs) }
            if (legacyMatch != null) {
                return CipherBinding(fnName = legacyMatch.groupValues[1], keyArg = null, isGlobalFn = true)
            }
            return null
        }

        private fun findNBinding(baseJs: String, emptyIdx: Int?): CipherBinding? {
            // 1. 2026 string-table XOR solver anchored by `/\/n\/([^/]+)/`
            val markerIdx = baseJs.indexOf("/\\/n\\/([^/]+)/")
            if (markerIdx >= 0 && emptyIdx != null) {
                val searchStart = (markerIdx - 3500).coerceAtLeast(0)
                val searchEnd = (markerIdx + 200).coerceAtMost(baseJs.length)
                val block = baseJs.substring(searchStart, searchEnd)
                val splitPattern = Regex("""([a-zA-Z0-9_$]+)\[g\.d\[([a-zA-Z0-9_$]+)\^(\d+)\]\]\(g\.d\[\2\^(\d+)\]\)""")
                val fnDecls = Regex("""g\.([a-zA-Z0-9_$]+)\s*=\s*function\(\s*([a-zA-Z0-9_$]+)(?:\s*,\s*[a-zA-Z0-9_$]+)*\s*\)""")
                    .findAll(block).toList().asReversed()
                for (fnDecl in fnDecls) {
                    val fnName = fnDecl.groupValues[1]
                    val xorArg = fnDecl.groupValues[2]
                    val fnTail = block.substring(fnDecl.range.first)
                    val splitMatch = splitPattern.findAll(fnTail).firstOrNull { it.groupValues[2] == xorArg } ?: continue
                    val emptyConst = splitMatch.groupValues[4].toIntOrNull() ?: continue
                    val keyArg = emptyIdx xor emptyConst
                    return CipherBinding(fnName = fnName, keyArg = keyArg, isGlobalFn = false)
                }
            }

            // 2. Legacy n-transform function fallback
            val legacyMatch = N_FN_NAME_PATTERNS.firstNotNullOfOrNull { it.find(baseJs) }
            if (legacyMatch != null) {
                return CipherBinding(fnName = legacyMatch.groupValues[1], keyArg = null, isGlobalFn = true)
            }
            return null
        }

        fun parseQueryParams(raw: String): Map<String, String> {
            return raw.split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) return@mapNotNull null
                    val k = pair.substring(0, idx)
                    val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrElse { pair.substring(idx + 1) }
                    k to v
                }
                .toMap()
        }

        fun extractQueryParam(url: String, paramName: String): String? {
            val query = url.substringAfter('?', "")
            if (query.isBlank()) return null
            val match = Regex("""(?:^|&)${Regex.escape(paramName)}=([^&]+)""").find(query) ?: return null
            return runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()
        }

        fun replaceQueryParam(url: String, paramName: String, newValue: String): String {
            val encoded = URLEncoder.encode(newValue, "UTF-8")
            val regex = Regex("""([?&])${Regex.escape(paramName)}=[^&]*""")
            val match = regex.find(url)
            return if (match != null) {
                url.replaceRange(match.range, "${match.groupValues[1]}$paramName=$encoded")
            } else {
                val sep = if (url.contains("?")) "&" else "?"
                "$url$sep$paramName=$encoded"
            }
        }

        /**
         * Pure-Kotlin fast cipher evaluator for standard YouTube signature cipher helpers
         * (`reverse`, `splice`, and `swap` on `a.split("")`).
         */
        fun solveSignaturePureKotlin(sig: String, baseJs: String): String? {
            val fnMatch = SIG_FN_NAME_PATTERNS.firstNotNullOfOrNull { it.find(baseJs) } ?: return null
            val fnName = fnMatch.groupValues[1]
            val fnBody = extractJsFunctionDefinition(baseJs, fnName) ?: return null
            val helperName = Regex("""\b([a-zA-Z0-9_$]{2,})\.[a-zA-Z0-9_$]{2,}\(a""")
                .find(fnBody)?.groupValues?.getOrNull(1) ?: return null
            val helperDef = extractJsObjectDefinition(baseJs, helperName) ?: return null

            val reverseMethods = Regex("""([a-zA-Z0-9_$]+)\s*:\s*function\s*\(\s*a\s*\)\s*\{\s*a\.reverse\(\s*\)\s*\}""")
                .findAll(helperDef).map { it.groupValues[1] }.toSet()
            val spliceMethods = Regex("""([a-zA-Z0-9_$]+)\s*:\s*function\s*\(\s*a\s*,\s*b\s*\)\s*\{\s*a\.splice\(\s*0\s*,\s*b\s*\)\s*\}""")
                .findAll(helperDef).map { it.groupValues[1] }.toSet()
            val swapMethods = Regex("""([a-zA-Z0-9_$]+)\s*:\s*function\s*\(\s*a\s*,\s*b\s*\)\s*\{\s*var\s+c\s*=\s*a\[0\]""")
                .findAll(helperDef).map { it.groupValues[1] }.toSet()

            if (reverseMethods.isEmpty() && spliceMethods.isEmpty() && swapMethods.isEmpty()) return null

            val chars = sig.toCharArray().toMutableList()
            val callRegex = Regex("""${Regex.escape(helperName)}\.([a-zA-Z0-9_$]+)\(\s*a\s*(?:,\s*(\d+))?\s*\)""")
            val calls = callRegex.findAll(fnBody).toList()
            if (calls.isEmpty()) return null

            for (call in calls) {
                val method = call.groupValues[1]
                val arg = call.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
                when (method) {
                    in reverseMethods -> chars.reverse()
                    in spliceMethods -> {
                        val dropCount = arg.coerceIn(0, chars.size)
                        repeat(dropCount) { chars.removeAt(0) }
                    }
                    in swapMethods -> {
                        if (chars.isNotEmpty()) {
                            val idx = arg % chars.size
                            val tmp = chars[0]
                            chars[0] = chars[idx]
                            chars[idx] = tmp
                        }
                    }
                    else -> return null
                }
            }
            return chars.joinToString("")
        }

        private fun extractJsFunctionDefinition(js: String, fnName: String): String? {
            val escaped = Regex.escape(fnName)
            val startRegex = Regex("""(?:var\s+$escaped\s*=\s*function|\b$escaped\s*=\s*function|function\s+$escaped)\s*\([^)]*\)\s*\{""")
            val match = startRegex.find(js) ?: return null
            val openBrace = js.indexOf('{', match.range.first)
            if (openBrace < 0) return null
            val end = findMatchingBrace(js, openBrace) ?: return null
            val decl = js.substring(match.range.first, end + 1)
            return if (decl.trimStart().startsWith("function ") || decl.trimStart().startsWith("var ")) {
                "$decl;"
            } else {
                "var $decl;"
            }
        }

        private fun extractJsObjectDefinition(js: String, objName: String): String? {
            val escaped = Regex.escape(objName)
            val startRegex = Regex("""var\s+$escaped\s*=\s*\{""")
            val match = startRegex.find(js) ?: return null
            val openBrace = js.indexOf('{', match.range.first)
            if (openBrace < 0) return null
            val end = findMatchingBrace(js, openBrace) ?: return null
            return "${js.substring(match.range.first, end + 1)};"
        }

        private fun findMatchingBrace(text: String, openIndex: Int): Int? {
            var depth = 0
            var inSingle = false
            var inDouble = false
            var inRegex = false
            var escaped = false
            var i = openIndex
            while (i < text.length) {
                val c = text[i]
                if (escaped) {
                    escaped = false
                    i++
                    continue
                }
                if (c == '\\' && (inSingle || inDouble || inRegex)) {
                    escaped = true
                    i++
                    continue
                }
                when {
                    inSingle -> if (c == '\'') inSingle = false
                    inDouble -> if (c == '"') inDouble = false
                    inRegex -> if (c == '/') inRegex = false
                    c == '\'' -> inSingle = true
                    c == '"' -> inDouble = true
                    c == '{' -> depth++
                    c == '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
                i++
            }
            return null
        }
    }
}
