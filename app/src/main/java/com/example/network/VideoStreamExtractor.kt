package com.example.network

import android.util.Base64
import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class MediaFormatOption(
    val label: String,
    val fileType: String,      // "Video" or "Audio"
    val ext: String,           // "mp4", "m4a", "mp3", "webm", etc.
    val sizeLabel: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val audioStreamUrl: String = "",
    val mimeType: String = "video/mp4",
    val isCombined: Boolean = true,
    val requestUserAgent: String = ""
)

data class ParsedVideoMetadata(
    val title: String,
    val duration: String,
    val thumbnailUrl: String,
    val mediaType: String,
    val sourceUrl: String,
    val isShort: Boolean = false,
    val formats: List<MediaFormatOption>
)

data class VideoSearchResult(
    val id: String,
    val title: String,
    val channel: String,
    val duration: String,
    val views: String,
    val thumbnailUrl: String,
    val mediaUrl: String,
    val isShort: Boolean = false
)

sealed class ExtractionResult {
    data class Success(val metadata: ParsedVideoMetadata) : ExtractionResult()
    data class Error(val message: String) : ExtractionResult()
}

object VideoStreamExtractor {

    const val EXTRACT_AUDIO_FROM_VIDEO_MARKER = "velo://extract-audio-from-video"

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private const val ANDROID_VR_UA =
        "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    private const val IOS_UA =
        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)"
    private const val ANDROID_UA =
        "com.google.android.youtube/20.10.38 (Linux; U; Android 15) gzip"

    /**
     * Thread-safe in-memory session CookieJar shared between VideoStreamExtractor and DownloadService
     * so sites/CDNs that issue session cookies on page load allow the subsequent video/HLS download.
     */
    val sharedCookieJar: CookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val hostKey = url.host.lowercase()
            val list = store.getOrPut(hostKey) { mutableListOf() }
            synchronized(list) {
                for (c in cookies) {
                    list.removeAll { it.name == c.name && it.path == c.path }
                    if (c.expiresAt > System.currentTimeMillis()) {
                        list.add(c)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val host = url.host.lowercase()
            val matched = mutableListOf<Cookie>()
            store.forEach { (domain, cookies) ->
                if (host == domain || host.endsWith(".$domain")) {
                    synchronized(cookies) {
                        cookies.removeAll { it.expiresAt <= now }
                        matched.addAll(cookies.filter { it.matches(url) })
                    }
                }
            }
            return matched
        }
    }

    private val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(12, 3, TimeUnit.MINUTES))
        .cookieJar(sharedCookieJar)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(16, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun resolveUserAgentForUrl(url: String, preferredUa: String = ""): String {
        if (preferredUa.isNotBlank()) return preferredUa
        if (url.contains("googlevideo.com", ignoreCase = true)) {
            return when {
                url.contains("c=ANDROID_VR") -> ANDROID_VR_UA
                url.contains("c=IOS") -> IOS_UA
                url.contains("c=ANDROID") -> ANDROID_UA
                else -> DESKTOP_UA
            }
        }
        return MOBILE_UA
    }

    fun isShortUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/shorts/") ||
            lower.contains("/reel/") ||
            lower.contains("/reels/") ||
            lower.contains("tiktok.com/") ||
            lower.contains("youtube.com/shorts")
    }

    fun isMusicLink(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("music.youtube.com") ||
            lower.contains("soundcloud.com") ||
            lower.contains("bandcamp.com") ||
            lower.contains("audiomack.com") ||
            lower.contains("mixcloud.com") ||
            lower.contains("jiosaavn.com") ||
            lower.contains("saavn.com") ||
            lower.contains("gaana.com") ||
            lower.contains("wynk.in") ||
            lower.contains("spotify.com") ||
            lower.contains("music.apple.com") ||
            lower.contains("audius.co") ||
            lower.contains("pagalworld") ||
            lower.contains("pendujatt") ||
            lower.contains("mr-jatt") ||
            lower.contains("djpunjab") ||
            isAudioExtension(lower)
    }

    private fun isAudioExtension(pathOrName: String?): Boolean {
        if (pathOrName.isNullOrBlank()) return false
        val clean = pathOrName.substringBefore("?").substringBefore("#").trim().lowercase()
        return listOf(".mp3", ".m4a", ".wav", ".aac", ".ogg", ".flac", ".opus", ".amr", ".wma")
            .any { clean.endsWith(it) }
    }

    /**
     * Guarantees every downloadable video exposes a working lossless "Audio Only (M4A)" option
     * (either a verified direct audio stream or on-device audio track extraction from the video)
     * and sets mediaType = "Audio" for music-focused links so audio choices appear first.
     */
    private fun finalizeExtractedMetadata(meta: ParsedVideoMetadata, sourceUrl: String): ParsedVideoMetadata {
        val hasAudio = meta.formats.any { it.fileType == "Audio" }
        val musicLink = isMusicLink(sourceUrl)
        val updatedFormats = if (!hasAudio) {
            val videoFormats = meta.formats.filter { it.fileType == "Video" }
            // Prefer the lightest direct combined MP4 stream so audio extraction is fast and uses minimal data
            val bestSource = videoFormats
                .filter { it.isCombined && it.ext.equals("mp4", ignoreCase = true) && !isHlsUrl(it.downloadUrl) }
                .minByOrNull { if (it.sizeBytes > 0L) it.sizeBytes else Long.MAX_VALUE }
                ?: videoFormats
                    .filter { it.isCombined && !isHlsUrl(it.downloadUrl) }
                    .minByOrNull { if (it.sizeBytes > 0L) it.sizeBytes else Long.MAX_VALUE }
                ?: videoFormats.firstOrNull { it.audioStreamUrl.startsWith("http") }
                ?: videoFormats.lastOrNull()

            if (bestSource != null) {
                val extractOption = if (bestSource.audioStreamUrl.startsWith("http")) {
                    MediaFormatOption(
                        label = "M4A Audio (Direct Stream)",
                        fileType = "Audio",
                        ext = "m4a",
                        sizeLabel = "Original Audio",
                        sizeBytes = 0L,
                        downloadUrl = bestSource.audioStreamUrl,
                        mimeType = "audio/mp4",
                        isCombined = true,
                        requestUserAgent = bestSource.requestUserAgent
                    )
                } else {
                    val estLabel = if (bestSource.sizeBytes > 0L) {
                        "From ${MediaMuxerHelper.formatByteSize(bestSource.sizeBytes)} video"
                    } else {
                        "Auto-Extract Audio"
                    }
                    MediaFormatOption(
                        label = "M4A Audio (Extract from Video)",
                        fileType = "Audio",
                        ext = "m4a",
                        sizeLabel = estLabel,
                        sizeBytes = bestSource.sizeBytes.coerceAtLeast(0L),
                        downloadUrl = bestSource.downloadUrl,
                        audioStreamUrl = EXTRACT_AUDIO_FROM_VIDEO_MARKER,
                        mimeType = "audio/mp4",
                        isCombined = false,
                        requestUserAgent = bestSource.requestUserAgent
                    )
                }
                if (musicLink) listOf(extractOption) + meta.formats else meta.formats + extractOption
            } else {
                meta.formats
            }
        } else {
            meta.formats
        }

        val finalMediaType = if (musicLink && updatedFormats.any { it.fileType == "Audio" }) {
            "Audio"
        } else {
            meta.mediaType
        }
        return meta.copy(
            mediaType = finalMediaType,
            formats = updatedFormats
        )
    }

    suspend fun extract(rawInput: String): ExtractionResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeUrl(rawInput)
            ?: return@withContext ExtractionResult.Error("Please enter a valid http:// or https:// video or audio link.")

        val detectedShort = isShortUrl(cleanUrl)

        try {
            // 1. Check if the URL is a YouTube / YouTube Music link (including Shorts, Live & embeds)
            val ytVideoId = extractYoutubeVideoId(cleanUrl)
            if (ytVideoId != null) {
                val ytResult = extractYouTubeStreams(ytVideoId, cleanUrl, detectedShort)
                if (ytResult != null && ytResult.formats.isNotEmpty()) {
                    return@withContext ExtractionResult.Success(finalizeExtractedMetadata(ytResult, cleanUrl))
                }
                return@withContext ExtractionResult.Error(
                    "Could not extract playable streams for this YouTube link (mirrors blocked or restricted). Please try again or try another link."
                )
            }

            // 1b. Direct HLS (.m3u8) playlist URL pasted from Chrome
            if (isHlsUrl(cleanUrl)) {
                val hlsOptions = parseHlsPlaylistToOptions(
                    playlistUrl = cleanUrl,
                    refererUrl = cleanUrl,
                    userAgent = MOBILE_UA
                )
                if (hlsOptions.isNotEmpty()) {
                    return@withContext ExtractionResult.Success(
                        finalizeExtractedMetadata(
                            ParsedVideoMetadata(
                                title = extractTitleFromUrl(cleanUrl),
                                duration = hlsOptions.first().sizeLabel.takeIf { it.contains(":") } ?: "--:--",
                                thumbnailUrl = "",
                                mediaType = "Video",
                                sourceUrl = cleanUrl,
                                isShort = detectedShort,
                                formats = hlsOptions
                            ),
                            cleanUrl
                        )
                    )
                }
            }

            // 2. Probe URL directly (HEAD -> Range: bytes=0-0 -> GET header peek)
            val directProbe = probeMediaUrl(cleanUrl, MOBILE_UA)
            if (directProbe != null && isHlsMime(directProbe.mimeType, directProbe.finalUrl)) {
                val hlsOptions = parseHlsPlaylistToOptions(
                    playlistUrl = directProbe.finalUrl,
                    refererUrl = cleanUrl,
                    userAgent = MOBILE_UA
                )
                if (hlsOptions.isNotEmpty()) {
                    return@withContext ExtractionResult.Success(
                        finalizeExtractedMetadata(
                            ParsedVideoMetadata(
                                title = directProbe.fileName?.substringBeforeLast(".") ?: extractTitleFromUrl(directProbe.finalUrl),
                                duration = "--:--",
                                thumbnailUrl = "",
                                mediaType = "Video",
                                sourceUrl = cleanUrl,
                                isShort = detectedShort,
                                formats = hlsOptions
                            ),
                            cleanUrl
                        )
                    )
                }
            }
            if (directProbe != null && isDirectDownloadableMedia(directProbe.mimeType, directProbe.finalUrl, directProbe.fileName)) {
                return@withContext ExtractionResult.Success(
                    finalizeExtractedMetadata(
                        buildNativeFormatMetadata(
                            sourceUrl = cleanUrl,
                            downloadUrl = directProbe.finalUrl,
                            mimeType = directProbe.mimeType,
                            contentLength = directProbe.contentLength,
                            fileName = directProbe.fileName,
                            isShort = detectedShort,
                            userAgent = MOBILE_UA
                        ),
                        cleanUrl
                    )
                )
            }

            // 2b. Dedicated fast platform extractors (Twitter/X, TikTok, Reddit, Vimeo, Dailymotion, Bandcamp, SoundCloud)
            val platformResult = extractDedicatedSocialPlatform(cleanUrl, detectedShort)
            if (platformResult != null && platformResult.formats.isNotEmpty()) {
                return@withContext ExtractionResult.Success(finalizeExtractedMetadata(platformResult, cleanUrl))
            }

            // 3. Scrape webpage HTML / OpenGraph (video & audio) / <video> / <audio> / JSON / Base64 / iframes / HLS
            val scrapedResult = scrapeWebPageMedia(cleanUrl, detectedShort, userAgent = MOBILE_UA)
                ?: scrapeWebPageMedia(cleanUrl, detectedShort, userAgent = DESKTOP_UA)
            if (scrapedResult != null && scrapedResult.formats.isNotEmpty()) {
                return@withContext ExtractionResult.Success(finalizeExtractedMetadata(scrapedResult, cleanUrl))
            }

            // 4. Try Cobalt API instances (supports video AND audio MP3 mode for SoundCloud, YouTube Music, IG, TikTok, etc.)
            val cobaltResult = queryCobaltInstances(cleanUrl, detectedShort)
            if (cobaltResult != null && cobaltResult.formats.isNotEmpty()) {
                return@withContext ExtractionResult.Success(finalizeExtractedMetadata(cobaltResult, cleanUrl))
            }

            // 5. Native-Link Fallback
            if (directProbe != null && !directProbe.mimeType.startsWith("text/html") && !directProbe.mimeType.contains("xhtml")) {
                return@withContext ExtractionResult.Success(
                    finalizeExtractedMetadata(
                        buildNativeFormatMetadata(
                            sourceUrl = cleanUrl,
                            downloadUrl = directProbe.finalUrl,
                            mimeType = directProbe.mimeType,
                            contentLength = directProbe.contentLength,
                            fileName = directProbe.fileName,
                            isShort = detectedShort,
                            userAgent = MOBILE_UA
                        ),
                        cleanUrl
                    )
                )
            }

            if (hasExplicitMediaExtension(cleanUrl)) {
                val inferredMime = normalizeMimeType("", cleanUrl)
                return@withContext ExtractionResult.Success(
                    finalizeExtractedMetadata(
                        buildNativeFormatMetadata(
                            sourceUrl = cleanUrl,
                            downloadUrl = cleanUrl,
                            mimeType = inferredMime,
                            contentLength = directProbe?.contentLength ?: -1L,
                            fileName = null,
                            isShort = detectedShort,
                            userAgent = MOBILE_UA
                        ),
                        cleanUrl
                    )
                )
            }

            ExtractionResult.Error(
                "No downloadable video or audio stream was found at this webpage. Some DRM-protected players block direct downloading, or paste the direct video/stream link."
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ExtractionResult.Error("Failed to analyze link: ${e.message ?: "Network error"}")
        }
    }

    private fun buildNativeFormatMetadata(
        sourceUrl: String,
        downloadUrl: String,
        mimeType: String,
        contentLength: Long,
        fileName: String?,
        isShort: Boolean,
        userAgent: String
    ): ParsedVideoMetadata {
        val isAudio = mimeType.startsWith("audio/") ||
            isAudioExtension(fileName) ||
            isAudioExtension(downloadUrl) ||
            isAudioExtension(sourceUrl)
        val ext = resolveExtension(mimeType, fileName?.takeIf { it.contains(".") } ?: downloadUrl, isAudio)
        val resolvedMime = if (isAudio) {
            normalizeMimeType(mimeType.takeIf { it.startsWith("audio/") } ?: "", "file.$ext")
        } else {
            normalizeMimeType(mimeType, fileName?.takeIf { it.contains(".") } ?: downloadUrl)
        }
        val title = fileName?.substringBeforeLast(".")?.takeIf { it.isNotBlank() }
            ?: extractTitleFromUrl(downloadUrl)
        val sizeLabel = if (contentLength > 0L) {
            MediaMuxerHelper.formatByteSize(contentLength)
        } else {
            "Original Link Size"
        }
        val option = MediaFormatOption(
            label = if (isAudio) "Original Audio (${ext.uppercase()})" else "Original Video (${ext.uppercase()})",
            fileType = if (isAudio) "Audio" else "Video",
            ext = ext,
            sizeLabel = sizeLabel,
            sizeBytes = contentLength,
            downloadUrl = downloadUrl,
            mimeType = resolvedMime,
            isCombined = true,
            requestUserAgent = userAgent
        )
        return ParsedVideoMetadata(
            title = title,
            duration = "--:--",
            thumbnailUrl = "",
            mediaType = option.fileType,
            sourceUrl = sourceUrl,
            isShort = isShort,
            formats = listOf(option)
        )
    }

    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val matcher = Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE).matcher(trimmed)
        val extracted = if (matcher.find()) {
            matcher.group().trimEnd('.', ',', ';', ')', ']', '>', '\'', '"')
        } else if (trimmed.contains(".") && !trimmed.contains(" ")) {
            "https://$trimmed"
        } else {
            return null
        }

        // Unwrap Chrome Google search redirect URLs (google.com/url?q=...) or Google AMP links
        val parsed = extracted.toHttpUrlOrNull()
        if (parsed != null && parsed.host.contains("google.", ignoreCase = true)) {
            if (parsed.encodedPath == "/url") {
                val target = parsed.queryParameter("q") ?: parsed.queryParameter("url")
                if (!target.isNullOrBlank() && target.startsWith("http")) {
                    return target
                }
            }
            if (parsed.encodedPath.startsWith("/amp/s/")) {
                return "https://" + parsed.encodedPath.removePrefix("/amp/s/")
            }
            if (parsed.encodedPath.startsWith("/amp/")) {
                return "https://" + parsed.encodedPath.removePrefix("/amp/")
            }
        }

        // Unwrap YouTube attribution links (youtube.com/attribution_link?u=...)
        if (parsed != null && parsed.host.contains("youtube.com", ignoreCase = true) && parsed.encodedPath == "/attribution_link") {
            val inner = parsed.queryParameter("u")
            if (!inner.isNullOrBlank()) {
                return if (inner.startsWith("http")) inner else "https://www.youtube.com$inner"
            }
        }

        // Convert Google Drive share links to direct download URLs
        if (parsed != null && parsed.host.equals("drive.google.com", ignoreCase = true)) {
            val m = Pattern.compile("/file/d/([a-zA-Z0-9_-]+)").matcher(parsed.encodedPath)
            if (m.find()) {
                val fileId = m.group(1)
                if (!fileId.isNullOrBlank()) {
                    return "https://drive.google.com/uc?export=download&id=$fileId"
                }
            }
        }

        // Convert Dropbox preview links (?dl=0) to direct downloads (?dl=1)
        if (parsed != null && parsed.host.contains("dropbox.com", ignoreCase = true)) {
            if (parsed.queryParameter("dl") != "1") {
                return parsed.newBuilder().setQueryParameter("dl", "1").build().toString()
            }
        }
        return extracted
    }

    fun extractYoutubeVideoId(url: String): String? {
        val patterns = listOf(
            "(?:https?://)?(?:www\\.|m\\.|music\\.)?youtube\\.com/watch\\?(?:.*&)?v=([a-zA-Z0-9_-]{11})",
            "(?:https?://)?(?:www\\.)?youtu\\.be/([a-zA-Z0-9_-]{11})",
            "(?:https?://)?(?:www\\.|m\\.)?youtube\\.com/shorts/([a-zA-Z0-9_-]{11})",
            "(?:https?://)?(?:www\\.|m\\.)?youtube\\.com/embed/([a-zA-Z0-9_-]{11})",
            "(?:https?://)?(?:www\\.|m\\.)?youtube\\.com/live/([a-zA-Z0-9_-]{11})"
        )
        for (p in patterns) {
            val m = Pattern.compile(p).matcher(url)
            if (m.find()) return m.group(1)
        }
        return null
    }

    // =========================================================================
    // REAL YOUTUBE VIDEO & SHORTS SEARCH (INNERTUBE WEB + PIPED FALLBACK)
    // =========================================================================

    suspend fun searchVideos(query: String, shortsOnly: Boolean = false): List<VideoSearchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = if (shortsOnly && !query.contains("shorts", ignoreCase = true)) {
            "${query.trim()} #shorts"
        } else {
            query.trim()
        }
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val pipedResults = searchPipedInstances(cleanQuery, shortsOnly)
        if (pipedResults.isNotEmpty()) {
            return@withContext pipedResults
        }

        val webResults = searchYoutubeInnertube(cleanQuery, shortsOnly)
        if (webResults.isNotEmpty()) {
            return@withContext webResults
        }

        emptyList()
    }

    private fun searchPipedInstances(query: String, shortsOnly: Boolean): List<VideoSearchResult> {
        val instances = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee"
        )
        val encoded = URLEncoder.encode(query, "UTF-8")
        for (base in instances) {
            try {
                val req = Request.Builder()
                    .url("$base/search?q=$encoded&filter=videos")
                    .header("User-Agent", DESKTOP_UA)
                    .build()
                val resp = client.newCall(req).execute()
                val body = resp.body?.string()
                resp.close()
                if (!resp.isSuccessful || body.isNullOrBlank()) continue

                val json = JSONObject(body)
                val items = json.optJSONArray("items") ?: continue
                val results = mutableListOf<VideoSearchResult>()
                for (i in 0 until items.length()) {
                    val obj = items.optJSONObject(i) ?: continue
                    val itemUrl = obj.optString("url", "")
                    if (itemUrl.isBlank()) continue
                    val isShort = obj.optBoolean("isShort", false) || itemUrl.contains("/shorts/")
                    val durationSec = obj.optLong("duration", 0L)
                    if (shortsOnly && !isShort && durationSec > 65L) continue

                    val fullUrl = if (itemUrl.startsWith("http")) itemUrl else "https://www.youtube.com$itemUrl"
                    val videoId = extractYoutubeVideoId(fullUrl) ?: continue
                    val title = obj.optString("title", "Video")
                    val channel = obj.optString("uploaderName", "YouTube")
                    val thumb = obj.optString("thumbnail", "https://img.youtube.com/vi/$videoId/hqdefault.jpg")
                    val viewsCount = obj.optLong("views", -1L)
                    val viewsText = if (viewsCount >= 0) formatViewCount(viewsCount) else ""

                    results.add(
                        VideoSearchResult(
                            id = videoId,
                            title = title,
                            channel = channel,
                            duration = formatDurationSeconds(durationSec),
                            views = viewsText,
                            thumbnailUrl = thumb,
                            mediaUrl = if (isShort) "https://www.youtube.com/shorts/$videoId" else "https://www.youtube.com/watch?v=$videoId",
                            isShort = isShort
                        )
                    )
                    if (results.size >= 15) break
                }
                if (results.isNotEmpty()) return results
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun searchYoutubeInnertube(query: String, shortsOnly: Boolean): List<VideoSearchResult> {
        return try {
            val payload = JSONObject().apply {
                put("query", query)
                put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB")
                            put("clientVersion", "2.20250101.00.00")
                            put("hl", "en")
                            put("gl", "US")
                        }
                    )
                )
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .header("User-Agent", DESKTOP_UA)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val resp = client.newCall(req).execute()
            val body = resp.body?.string()
            resp.close()
            if (!resp.isSuccessful || body.isNullOrBlank()) return emptyList()

            val results = mutableListOf<VideoSearchResult>()
            val seen = mutableSetOf<String>()
            val pattern = Pattern.compile(
                "\"videoId\":\"([a-zA-Z0-9_-]{11})\".*?\"title\":\\{\"runs\":\\[\\{\"text\":\"([^\"]+)\"",
                Pattern.DOTALL
            )
            val matcher = pattern.matcher(body)
            while (matcher.find() && results.size < 12) {
                val vid = matcher.group(1) ?: continue
                if (!seen.add(vid)) continue
                val title = unescapeUrl(matcher.group(2) ?: "YouTube Video")
                val isShort = shortsOnly || title.contains("#shorts", ignoreCase = true)
                results.add(
                    VideoSearchResult(
                        id = vid,
                        title = title,
                        channel = "YouTube",
                        duration = if (isShort) "Short" else "--:--",
                        views = "",
                        thumbnailUrl = "https://img.youtube.com/vi/$vid/hqdefault.jpg",
                        mediaUrl = if (isShort) "https://www.youtube.com/shorts/$vid" else "https://www.youtube.com/watch?v=$vid",
                        isShort = isShort
                    )
                )
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }

    // =========================================================================
    // YOUTUBE INNERTUBE, PIPED, INVIDIOUS & COBALT STREAM EXTRACTION
    // =========================================================================

    private data class InnertubeClientConfig(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null
    )

    private suspend fun extractYouTubeStreams(
        videoId: String,
        originalUrl: String,
        detectedShort: Boolean
    ): ParsedVideoMetadata? {
        // Prefer ANDROID_VR first, then TVHTML5_SIMPLY_EMBEDDED_PLAYER, then IOS, then ANDROID.
        // Crucially: verify returned stream URLs are NOT HTTP 403 before accepting!
        val clients = listOf(
            InnertubeClientConfig(
                clientName = "ANDROID_VR",
                clientVersion = "1.61.48",
                clientIdHeader = "28",
                userAgent = ANDROID_VR_UA,
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32
            ),
            InnertubeClientConfig(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                clientIdHeader = "85",
                userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/537.36 Chrome/94.0.4606.31 TV Safari/537.36"
            ),
            InnertubeClientConfig(
                clientName = "IOS",
                clientVersion = "20.10.4",
                clientIdHeader = "5",
                userAgent = IOS_UA,
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            ),
            InnertubeClientConfig(
                clientName = "ANDROID",
                clientVersion = "20.10.38",
                clientIdHeader = "3",
                userAgent = ANDROID_UA,
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                osName = "Android",
                osVersion = "15",
                androidSdkVersion = 35
            )
        )

        for (cfg in clients) {
            val parsed = queryInnertubePlayer(videoId, originalUrl, cfg, detectedShort)
            if (parsed != null && parsed.formats.isNotEmpty()) {
                return parsed
            }
        }

        // Fallback 1: Piped public instances (proxied playable streams without googlevideo 403!)
        val piped = queryPipedInstances(videoId, originalUrl, detectedShort)
        if (piped != null && piped.formats.isNotEmpty()) {
            return piped
        }

        // Fallback 2: Invidious public instances (proxied & direct streams)
        val invidious = queryInvidiousInstances(videoId, originalUrl, detectedShort)
        if (invidious != null && invidious.formats.isNotEmpty()) {
            return invidious
        }

        // Fallback 3: Cobalt API instances
        val cobalt = queryCobaltInstances(originalUrl, detectedShort)
        if (cobalt != null && cobalt.formats.isNotEmpty()) {
            return cobalt
        }

        return null
    }

    private fun verifyStreamPlayable(url: String, userAgent: String): Boolean {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-63")
                .header("Accept", "*/*")
                .build()
            val resp = client.newCall(req).execute()
            val ok = resp.code == 206 || resp.isSuccessful
            resp.close()
            ok
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun queryInnertubePlayer(
        videoId: String,
        originalUrl: String,
        cfg: InnertubeClientConfig,
        detectedShort: Boolean
    ): ParsedVideoMetadata? {
        return try {
            val clientObj = JSONObject().apply {
                put("clientName", cfg.clientName)
                put("clientVersion", cfg.clientVersion)
                put("hl", "en")
                put("gl", "US")
                cfg.deviceMake?.let { put("deviceMake", it) }
                cfg.deviceModel?.let { put("deviceModel", it) }
                cfg.osName?.let { put("osName", it) }
                cfg.osVersion?.let { put("osVersion", it) }
                cfg.androidSdkVersion?.let { put("androidSdkVersion", it) }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().put("client", clientObj))
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", cfg.userAgent)
                .header("X-YouTube-Client-Name", cfg.clientIdHeader)
                .header("X-YouTube-Client-Version", cfg.clientVersion)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val resp = client.newCall(req).execute()
            val bodyStr = resp.body?.string()
            resp.close()
            if (!resp.isSuccessful || bodyStr.isNullOrBlank()) return null

            val root = JSONObject(bodyStr)
            val streamingData = root.optJSONObject("streamingData") ?: return null
            val videoDetails = root.optJSONObject("videoDetails")

            val title = videoDetails?.optString("title")?.takeIf { it.isNotBlank() }
                ?: fetchYoutubeOEmbedTitle(originalUrl).first.ifBlank { "YouTube Video ($videoId)" }
            val lengthSec = videoDetails?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
            val durationStr = formatDurationSeconds(lengthSec)
            val isShort = detectedShort || (lengthSec in 1L..60L && title.contains("#short", ignoreCase = true))

            val thumbnails = videoDetails?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val thumbUrl = if (thumbnails != null && thumbnails.length() > 0) {
                thumbnails.getJSONObject(thumbnails.length() - 1).optString("url", "")
            } else {
                "https://img.youtube.com/vi/$videoId/hqdefault.jpg"
            }

            data class RawStream(
                val itag: Int,
                val url: String,
                val mimeType: String,
                val qualityLabel: String,
                val height: Int,
                val bitrate: Long,
                val contentLength: Long,
                val hasAudio: Boolean,
                val hasVideo: Boolean
            )

            fun parseArray(arr: JSONArray?, combined: Boolean): List<RawStream> {
                if (arr == null) return emptyList()
                val list = mutableListOf<RawStream>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val streamUrl = obj.optString("url", "")
                    if (streamUrl.isBlank()) continue
                    val mimeRaw = obj.optString("mimeType", "")
                    val mimeBase = mimeRaw.substringBefore(";").trim()
                    val isVideo = mimeBase.startsWith("video/")
                    val isAudio = mimeBase.startsWith("audio/")
                    val contentLen = obj.optString("contentLength", "").toLongOrNull() ?: 0L
                    val bitrate = obj.optLong("bitrate", 0L)
                    val approxMs = obj.optString("approxDurationMs", "").toLongOrNull() ?: (lengthSec * 1000L)
                    val estimatedOrExactLen = if (contentLen > 0) contentLen else if (bitrate > 0 && approxMs > 0) (bitrate * approxMs) / 8000L else 0L
                    val qualityLabel = obj.optString("qualityLabel", "")
                    val height = obj.optInt("height", 0)
                    list.add(
                        RawStream(
                            itag = obj.optInt("itag", 0),
                            url = streamUrl,
                            mimeType = mimeRaw,
                            qualityLabel = qualityLabel,
                            height = height,
                            bitrate = bitrate,
                            contentLength = estimatedOrExactLen,
                            hasAudio = combined || isAudio,
                            hasVideo = isVideo
                        )
                    )
                }
                return list
            }

            val combinedStreams = parseArray(streamingData.optJSONArray("formats"), combined = true)
            val adaptiveStreams = parseArray(streamingData.optJSONArray("adaptiveFormats"), combined = false)
            val hlsManifestUrl = streamingData.optString("hlsManifestUrl", "")

            // Verify at least one stream URL actually allows Range download (catches HTTP 403 immediately!)
            val testStreamUrl = combinedStreams.firstOrNull()?.url ?: adaptiveStreams.firstOrNull()?.url
            if (testStreamUrl == null || !verifyStreamPlayable(testStreamUrl, cfg.userAgent)) {
                if (hlsManifestUrl.startsWith("http")) {
                    val hlsFormats = parseHlsPlaylistToOptions(hlsManifestUrl, originalUrl, cfg.userAgent)
                    if (hlsFormats.isNotEmpty()) {
                        return ParsedVideoMetadata(
                            title = title,
                            duration = durationStr,
                            thumbnailUrl = thumbUrl,
                            mediaType = "Video",
                            sourceUrl = originalUrl,
                            isShort = isShort,
                            formats = hlsFormats
                        )
                    }
                }
                return null
            }

            val allAudioMp4 = adaptiveStreams
                .filter { !it.hasVideo && it.hasAudio && it.mimeType.contains("audio/mp4", ignoreCase = true) }
                .sortedByDescending { it.bitrate }
            // Verify adaptive audio URL separately because YouTube sometimes allows combined itag 18 (206)
            // while returning HTTP 403 on adaptive audio-only URLs (PO token enforcement)!
            val verifiedAdaptiveM4a = allAudioMp4.firstOrNull { verifyStreamPlayable(it.url, cfg.userAgent) }
            val bestM4aSize = if (verifiedAdaptiveM4a != null) {
                if (verifiedAdaptiveM4a.contentLength > 0) {
                    verifiedAdaptiveM4a.contentLength
                } else {
                    probeMediaUrl(verifiedAdaptiveM4a.url, cfg.userAgent)?.contentLength ?: 0L
                }
            } else 0L

            val options = mutableListOf<MediaFormatOption>()
            val seenVideoQualities = mutableSetOf<String>()

            // 1. Combined MP4 streams (also collect best lightweight verified one for audio extraction fallback)
            var lightestPlayableCombined: Pair<RawStream, Long>? = null
            for (s in combinedStreams.sortedByDescending { it.height }) {
                val qLabel = s.qualityLabel.ifBlank { "${s.height}p" }
                val bytes = if (s.contentLength > 0) s.contentLength else (probeMediaUrl(s.url, cfg.userAgent)?.contentLength ?: 0L)
                if (lightestPlayableCombined == null || (s.height in 1..480 && s.height < lightestPlayableCombined!!.first.height)) {
                    lightestPlayableCombined = s to bytes
                }
                val key = "direct_$qLabel"
                if (seenVideoQualities.add(key)) {
                    options.add(
                        MediaFormatOption(
                            label = "$qLabel MP4 (Fast Direct)",
                            fileType = "Video",
                            ext = "mp4",
                            sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                            sizeBytes = bytes,
                            downloadUrl = s.url,
                            mimeType = "video/mp4",
                            isCombined = true,
                            requestUserAgent = cfg.userAgent
                        )
                    )
                }
            }

            // 2. Adaptive H.264 MP4 streams paired with verified M4A audio
            val adaptiveMp4Videos = adaptiveStreams
                .filter {
                    it.hasVideo &&
                        it.mimeType.contains("video/mp4", ignoreCase = true) &&
                        (it.mimeType.contains("avc1", ignoreCase = true) || !it.mimeType.contains("av01", ignoreCase = true))
                }
                .sortedByDescending { it.height }

            if (verifiedAdaptiveM4a != null) {
                for (v in adaptiveMp4Videos) {
                    val qLabel = v.qualityLabel.ifBlank { "${v.height}p" }
                    if (v.height < 240) continue
                    if (combinedStreams.any { it.height == v.height }) continue
                    if (!seenVideoQualities.add("adaptive_${v.height}")) continue

                    val vBytes = if (v.contentLength > 0) v.contentLength else (probeMediaUrl(v.url, cfg.userAgent)?.contentLength ?: 0L)
                    val totalBytes = if (vBytes > 0 && bestM4aSize > 0) vBytes + bestM4aSize else vBytes

                    options.add(
                        MediaFormatOption(
                            label = "$qLabel MP4 (HD Video + Audio)",
                            fileType = "Video",
                            ext = "mp4",
                            sizeLabel = MediaMuxerHelper.formatByteSize(totalBytes),
                            sizeBytes = totalBytes,
                            downloadUrl = v.url,
                            audioStreamUrl = verifiedAdaptiveM4a.url,
                            mimeType = "video/mp4",
                            isCombined = false,
                            requestUserAgent = cfg.userAgent
                        )
                    )
                }
            }

            // 3. Verified Audio streams (prefer M4A AAC first because it plays universally on Android & Music tab!)
            val addedAudio = mutableSetOf<String>()
            var addedDirectAudioCount = 0
            val sortedAudioCandidates = adaptiveStreams
                .filter { !it.hasVideo && it.hasAudio }
                .sortedWith(
                    compareByDescending<RawStream> { it.mimeType.contains("audio/mp4", ignoreCase = true) }
                        .thenByDescending { it.bitrate }
                )

            var audioAdaptiveVerifiedOk: Boolean? = if (verifiedAdaptiveM4a != null) true else null
            for (a in sortedAudioCandidates) {
                val isMp4Audio = a.mimeType.contains("audio/mp4", ignoreCase = true)
                val ext = if (isMp4Audio) "m4a" else "webm"
                val kbps = (a.bitrate / 1000L).coerceAtLeast(48)
                val key = "${ext}_${kbps / 32}"
                if (!addedAudio.add(key)) continue

                // Verify at least one direct adaptive audio URL passes 206 OK (avoids 403 failures when user taps Audio!)
                val playable = if (a.url == verifiedAdaptiveM4a?.url) {
                    true
                } else if (audioAdaptiveVerifiedOk == true && isMp4Audio) {
                    true
                } else {
                    val ok = verifyStreamPlayable(a.url, cfg.userAgent)
                    if (ok && isMp4Audio) audioAdaptiveVerifiedOk = true
                    ok
                }
                if (!playable) continue

                val bytes = if (a.contentLength > 0) a.contentLength else (probeMediaUrl(a.url, cfg.userAgent)?.contentLength ?: 0L)
                options.add(
                    MediaFormatOption(
                        label = "${ext.uppercase()} Audio ($kbps kbps)",
                        fileType = "Audio",
                        ext = ext,
                        sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                        sizeBytes = bytes,
                        downloadUrl = a.url,
                        mimeType = if (isMp4Audio) "audio/mp4" else "audio/webm",
                        isCombined = true,
                        requestUserAgent = cfg.userAgent
                    )
                )
                addedDirectAudioCount++
                if (addedDirectAudioCount >= 4) break
            }

            // If adaptive audio URLs were 403-blocked on this YouTube client, provide fast lossless
            // on-device audio extraction from the verified playable combined MP4 stream!
            if (addedDirectAudioCount == 0 && lightestPlayableCombined != null) {
                val (src, srcBytes) = lightestPlayableCombined!!
                val estLabel = if (srcBytes > 0L) {
                    "From ${MediaMuxerHelper.formatByteSize(srcBytes)} video"
                } else {
                    "Auto-Extract Audio"
                }
                options.add(
                    MediaFormatOption(
                        label = "M4A Audio (Fast Extract from Video)",
                        fileType = "Audio",
                        ext = "m4a",
                        sizeLabel = estLabel,
                        sizeBytes = srcBytes.coerceAtLeast(0L),
                        downloadUrl = src.url,
                        audioStreamUrl = EXTRACT_AUDIO_FROM_VIDEO_MARKER,
                        mimeType = "audio/mp4",
                        isCombined = false,
                        requestUserAgent = cfg.userAgent
                    )
                )
            }

            if (options.isEmpty()) return null

            val isMusic = isMusicLink(originalUrl)
            ParsedVideoMetadata(
                title = title,
                duration = durationStr,
                thumbnailUrl = thumbUrl,
                mediaType = if (isMusic) "Audio" else "Video",
                sourceUrl = originalUrl,
                isShort = isShort,
                formats = options
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private suspend fun queryPipedInstances(
        videoId: String,
        originalUrl: String,
        detectedShort: Boolean
    ): ParsedVideoMetadata? {
        val instances = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee"
        )
        for (base in instances) {
            try {
                val req = Request.Builder()
                    .url("$base/streams/$videoId")
                    .header("User-Agent", DESKTOP_UA)
                    .build()
                val resp = client.newCall(req).execute()
                val bodyStr = resp.body?.string()
                resp.close()
                if (!resp.isSuccessful || bodyStr.isNullOrBlank()) continue

                val json = JSONObject(bodyStr)
                val title = json.optString("title", "").ifBlank { "YouTube Video ($videoId)" }
                val durationSec = json.optLong("duration", 0L)
                val thumb = json.optString("thumbnailUrl", "https://img.youtube.com/vi/$videoId/hqdefault.jpg")
                val isShort = detectedShort || (durationSec in 1L..60L && title.contains("#short", ignoreCase = true))

                val videoArr = json.optJSONArray("videoStreams") ?: JSONArray()
                val audioArr = json.optJSONArray("audioStreams") ?: JSONArray()

                var bestM4aUrl = ""
                var bestM4aBytes = 0L
                val audioOptions = mutableListOf<MediaFormatOption>()
                for (i in 0 until audioArr.length()) {
                    val a = audioArr.optJSONObject(i) ?: continue
                    val u = a.optString("url", "")
                    if (u.isBlank()) continue
                    val format = a.optString("format", "M4A").lowercase()
                    val bitrate = a.optLong("bitrate", 128000L)
                    val len = a.optLong("contentLength", 0L)
                    if (format.contains("m4a") && bestM4aUrl.isBlank()) {
                        bestM4aUrl = u
                        bestM4aBytes = len
                    }
                    audioOptions.add(
                        MediaFormatOption(
                            label = "${format.uppercase()} Audio (${bitrate / 1000} kbps)",
                            fileType = "Audio",
                            ext = if (format.contains("m4a")) "m4a" else "webm",
                            sizeLabel = MediaMuxerHelper.formatByteSize(len),
                            sizeBytes = len,
                            downloadUrl = u,
                            mimeType = if (format.contains("m4a")) "audio/mp4" else "audio/webm",
                            isCombined = true,
                            requestUserAgent = DESKTOP_UA
                        )
                    )
                }

                val videoOptions = mutableListOf<MediaFormatOption>()
                val seen = mutableSetOf<String>()
                for (i in 0 until videoArr.length()) {
                    val v = videoArr.optJSONObject(i) ?: continue
                    val u = v.optString("url", "")
                    if (u.isBlank()) continue
                    val format = v.optString("format", "MPEG_4")
                    if (!format.contains("MPEG_4", ignoreCase = true) && !format.contains("MP4", ignoreCase = true)) continue
                    val quality = v.optString("quality", "Video")
                    val videoOnly = v.optBoolean("videoOnly", false)
                    val vBytes = v.optLong("contentLength", 0L)
                    if (!seen.add("${quality}_$videoOnly")) continue

                    val totalBytes = if (videoOnly && bestM4aBytes > 0 && vBytes > 0) vBytes + bestM4aBytes else vBytes
                    videoOptions.add(
                        MediaFormatOption(
                            label = if (videoOnly) "$quality MP4 (Video + Audio)" else "$quality MP4 (Direct)",
                            fileType = "Video",
                            ext = "mp4",
                            sizeLabel = MediaMuxerHelper.formatByteSize(totalBytes),
                            sizeBytes = totalBytes,
                            downloadUrl = u,
                            audioStreamUrl = if (videoOnly) bestM4aUrl else "",
                            mimeType = "video/mp4",
                            isCombined = !videoOnly,
                            requestUserAgent = DESKTOP_UA
                        )
                    )
                }

                val firstCandidate = videoOptions.firstOrNull()?.downloadUrl ?: audioOptions.firstOrNull()?.downloadUrl
                if (firstCandidate != null && verifyStreamPlayable(firstCandidate, DESKTOP_UA)) {
                    val all = videoOptions + audioOptions
                    if (all.isNotEmpty()) {
                        return ParsedVideoMetadata(
                            title = title,
                            duration = formatDurationSeconds(durationSec),
                            thumbnailUrl = thumb,
                            mediaType = "Video",
                            sourceUrl = originalUrl,
                            isShort = isShort,
                            formats = all
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private suspend fun queryInvidiousInstances(
        videoId: String,
        originalUrl: String,
        detectedShort: Boolean
    ): ParsedVideoMetadata? {
        val instances = listOf(
            "https://inv.nadeko.net",
            "https://yewtu.be",
            "https://invidious.nerdvpn.de"
        )
        for (base in instances) {
            try {
                val req = Request.Builder()
                    .url("$base/api/v1/videos/$videoId?local=true")
                    .header("User-Agent", DESKTOP_UA)
                    .build()
                val resp = client.newCall(req).execute()
                val bodyStr = resp.body?.string()
                resp.close()
                if (!resp.isSuccessful || bodyStr.isNullOrBlank()) continue

                val json = JSONObject(bodyStr)
                val title = json.optString("title", "").ifBlank { "YouTube Video ($videoId)" }
                val lengthSec = json.optLong("lengthSeconds", 0L)
                val thumb = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"
                val formatStreams = json.optJSONArray("formatStreams") ?: JSONArray()
                val options = mutableListOf<MediaFormatOption>()

                for (i in 0 until formatStreams.length()) {
                    val fs = formatStreams.optJSONObject(i) ?: continue
                    val rawUrl = fs.optString("url", "")
                    if (rawUrl.isBlank()) continue
                    val resolvedUrl = if (rawUrl.startsWith("http")) rawUrl else "$base$rawUrl"
                    val qualityLabel = fs.optString("qualityLabel", "Video")
                    val container = fs.optString("container", "mp4").lowercase()
                    val probe = probeMediaUrl(resolvedUrl, DESKTOP_UA)
                    val bytes = probe?.contentLength ?: -1L

                    options.add(
                        MediaFormatOption(
                            label = "$qualityLabel ${container.uppercase()} (Proxy Direct)",
                            fileType = "Video",
                            ext = container,
                            sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                            sizeBytes = bytes,
                            downloadUrl = resolvedUrl,
                            mimeType = "video/$container",
                            isCombined = true,
                            requestUserAgent = DESKTOP_UA
                        )
                    )
                }

                // Also include proxied Invidious audio-only streams from adaptiveFormats
                val adaptiveArr = json.optJSONArray("adaptiveFormats") ?: JSONArray()
                val seenAudio = mutableSetOf<String>()
                for (i in 0 until adaptiveArr.length()) {
                    val af = adaptiveArr.optJSONObject(i) ?: continue
                    val type = af.optString("type", "").lowercase()
                    if (!type.startsWith("audio/")) continue
                    val rawUrl = af.optString("url", "")
                    if (rawUrl.isBlank()) continue
                    val resolvedUrl = if (rawUrl.startsWith("http")) rawUrl else "$base$rawUrl"
                    val isM4a = type.contains("audio/mp4")
                    val ext = if (isM4a) "m4a" else "webm"
                    val bitrateKbps = (af.optString("bitrate", "128000").toLongOrNull() ?: 128000L) / 1000L
                    if (!seenAudio.add("${ext}_${bitrateKbps / 32}")) continue
                    val bytes = af.optString("clen", "-1").toLongOrNull() ?: -1L
                    options.add(
                        MediaFormatOption(
                            label = "${ext.uppercase()} Audio (${bitrateKbps.coerceAtLeast(48)} kbps)",
                            fileType = "Audio",
                            ext = ext,
                            sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                            sizeBytes = bytes.coerceAtLeast(0L),
                            downloadUrl = resolvedUrl,
                            mimeType = if (isM4a) "audio/mp4" else "audio/webm",
                            isCombined = true,
                            requestUserAgent = DESKTOP_UA
                        )
                    )
                    if (seenAudio.size >= 3) break
                }

                if (options.isNotEmpty() && verifyStreamPlayable(options.first().downloadUrl, DESKTOP_UA)) {
                    return ParsedVideoMetadata(
                        title = title,
                        duration = formatDurationSeconds(lengthSec),
                        thumbnailUrl = thumb,
                        mediaType = if (isMusicLink(originalUrl)) "Audio" else "Video",
                        sourceUrl = originalUrl,
                        isShort = detectedShort,
                        formats = options
                    )
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    // =========================================================================
    // DIRECT URL PROBING & GENERIC HTML / SOCIAL VIDEO SCRAPING
    // =========================================================================

    data class ProbeResult(
        val finalUrl: String,
        val contentLength: Long,
        val mimeType: String,
        val fileName: String?,
        val acceptRanges: Boolean
    )

    fun probeMediaUrl(url: String, userAgent: String = MOBILE_UA, refererUrl: String = ""): ProbeResult? {
        fun Request.Builder.applyHeaders(): Request.Builder {
            header("User-Agent", userAgent)
            header("Accept", "*/*")
            if (refererUrl.startsWith("http")) {
                header("Referer", refererUrl)
                refererUrl.toHttpUrlOrNull()?.let { u ->
                    header("Origin", "${u.scheme}://${u.host}")
                }
            }
            return this
        }

        // 1. Try HEAD
        try {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .applyHeaders()
                .build()
            val headResp = client.newCall(headReq).execute()
            val finalUrl = headResp.request.url.toString()
            val contentType = headResp.header("Content-Type")?.substringBefore(";")?.trim()?.lowercase() ?: ""
            val contentLength = headResp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = headResp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            val disposition = headResp.header("Content-Disposition")
            val isSuccess = headResp.isSuccessful
            headResp.close()

            if (isSuccess && (contentLength > 0 || !contentType.startsWith("text/html"))) {
                return ProbeResult(
                    finalUrl = finalUrl,
                    contentLength = contentLength,
                    mimeType = normalizeMimeType(contentType, finalUrl),
                    fileName = parseFileNameFromDisposition(disposition),
                    acceptRanges = acceptRanges
                )
            }
        } catch (_: Exception) {
        }

        // 2. Fallback to GET with Range: bytes=0-0
        try {
            val rangeReq = Request.Builder()
                .url(url)
                .applyHeaders()
                .header("Range", "bytes=0-0")
                .build()
            val resp = client.newCall(rangeReq).execute()
            val finalUrl = resp.request.url.toString()
            val contentType = resp.header("Content-Type")?.substringBefore(";")?.trim()?.lowercase() ?: ""
            val contentRange = resp.header("Content-Range")
            val totalFromRange = contentRange?.substringAfterLast("/")?.toLongOrNull() ?: -1L
            val contentLength = if (totalFromRange > 0) {
                totalFromRange
            } else {
                resp.header("Content-Length")?.toLongOrNull() ?: -1L
            }
            val disposition = resp.header("Content-Disposition")
            val acceptRanges = resp.code == 206 ||
                resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            val ok = resp.isSuccessful || resp.code == 206
            resp.close()

            if (ok) {
                return ProbeResult(
                    finalUrl = finalUrl,
                    contentLength = contentLength,
                    mimeType = normalizeMimeType(contentType, finalUrl),
                    fileName = parseFileNameFromDisposition(disposition),
                    acceptRanges = acceptRanges
                )
            }
        } catch (_: Exception) {
        }

        // 3. Final GET header peek
        return try {
            val getReq = Request.Builder()
                .url(url)
                .applyHeaders()
                .build()
            val resp = client.newCall(getReq).execute()
            val finalUrl = resp.request.url.toString()
            val contentType = resp.header("Content-Type")?.substringBefore(";")?.trim()?.lowercase() ?: ""
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val disposition = resp.header("Content-Disposition")
            val ok = resp.isSuccessful
            resp.close()

            if (ok) {
                ProbeResult(
                    finalUrl = finalUrl,
                    contentLength = contentLength,
                    mimeType = normalizeMimeType(contentType, finalUrl),
                    fileName = parseFileNameFromDisposition(disposition),
                    acceptRanges = false
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun isHlsUrl(url: String): Boolean {
        val clean = url.substringBefore("?").substringBefore("#").lowercase()
        return clean.endsWith(".m3u8") || clean.endsWith(".m3u")
    }

    private fun isHlsMime(mimeType: String, url: String): Boolean {
        val m = mimeType.lowercase()
        return isHlsUrl(url) ||
            m.contains("mpegurl") ||
            m.contains("application/x-mpegurl") ||
            m.contains("vnd.apple.mpegurl")
    }

    private fun parseHlsPlaylistToOptions(
        playlistUrl: String,
        refererUrl: String,
        userAgent: String
    ): List<MediaFormatOption> {
        return try {
            val req = Request.Builder()
                .url(playlistUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
                .apply {
                    if (refererUrl.startsWith("http")) header("Referer", refererUrl)
                }
                .build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string() ?: ""
            val resolvedPlaylistUrl = resp.request.url.toString()
            resp.close()
            if (!resp.isSuccessful || !body.contains("#EXTM3U")) return emptyList()

            val baseUrl = resolvedPlaylistUrl.toHttpUrlOrNull()
            val lines = body.lines().map { it.trim() }

            if (body.contains("#EXT-X-STREAM-INF")) {
                val variants = mutableListOf<Triple<Int, Long, String>>() // height, bandwidth, url
                for (i in lines.indices) {
                    val line = lines[i]
                    if (line.startsWith("#EXT-X-STREAM-INF")) {
                        val bw = Pattern.compile("BANDWIDTH=(\\d+)").matcher(line).let {
                            if (it.find()) it.group(1)?.toLongOrNull() ?: 0L else 0L
                        }
                        val resHeight = Pattern.compile("RESOLUTION=\\d+x(\\d+)").matcher(line).let {
                            if (it.find()) it.group(1)?.toIntOrNull() ?: 0 else 0
                        }
                        var nextUri: String? = null
                        for (j in (i + 1) until lines.size) {
                            val cand = lines[j]
                            if (cand.isNotEmpty() && !cand.startsWith("#")) {
                                nextUri = baseUrl?.resolve(cand)?.toString() ?: cand
                                break
                            }
                        }
                        if (!nextUri.isNullOrBlank()) {
                            variants.add(Triple(resHeight, bw, nextUri))
                        }
                    }
                }

                if (variants.isEmpty()) return emptyList()

                // Estimate total duration from top variant's media playlist for real MB calculation
                val sorted = variants.sortedWith(compareByDescending<Triple<Int, Long, String>> { it.first }.thenByDescending { it.second })
                val topDurationSec = fetchHlsDurationSeconds(sorted.first().third, refererUrl, userAgent)

                val seenLabels = mutableSetOf<String>()
                return sorted.mapNotNull { (height, bw, variantUrl) ->
                    val qLabel = when {
                        height > 0 -> "${height}p MP4 (HLS Stream)"
                        bw > 0 -> "${bw / 1000}kbps MP4 (HLS Stream)"
                        else -> "Original MP4 (HLS Stream)"
                    }
                    if (!seenLabels.add(qLabel)) return@mapNotNull null
                    val estBytes = if (bw > 0 && topDurationSec > 0.0) {
                        ((bw * topDurationSec) / 8.0).toLong()
                    } else -1L
                    MediaFormatOption(
                        label = qLabel,
                        fileType = "Video",
                        ext = "mp4",
                        sizeLabel = if (estBytes > 0) "~${MediaMuxerHelper.formatByteSize(estBytes)}" else "HLS Video Stream",
                        sizeBytes = estBytes.coerceAtLeast(0L),
                        downloadUrl = variantUrl,
                        mimeType = "video/mp4",
                        isCombined = true,
                        requestUserAgent = userAgent
                    )
                }
            } else {
                // Single media playlist directly
                var totalDurationSec = 0.0
                for (l in lines) {
                    if (l.startsWith("#EXTINF:")) {
                        val sec = l.removePrefix("#EXTINF:").substringBefore(",").trim().toDoubleOrNull() ?: 0.0
                        totalDurationSec += sec
                    }
                }
                val durText = if (totalDurationSec > 0) formatDurationSeconds(totalDurationSec.toLong()) else "HLS Stream"
                listOf(
                    MediaFormatOption(
                        label = "Original MP4 (HLS • $durText)",
                        fileType = "Video",
                        ext = "mp4",
                        sizeLabel = "HLS Video Stream",
                        sizeBytes = 0L,
                        downloadUrl = resolvedPlaylistUrl,
                        mimeType = "video/mp4",
                        isCombined = true,
                        requestUserAgent = userAgent
                    )
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchHlsDurationSeconds(mediaPlaylistUrl: String, refererUrl: String, userAgent: String): Double {
        return try {
            val req = Request.Builder()
                .url(mediaPlaylistUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
                .apply {
                    if (refererUrl.startsWith("http")) header("Referer", refererUrl)
                }
                .build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string() ?: ""
            resp.close()
            if (!resp.isSuccessful || body.isBlank()) return 0.0
            var total = 0.0
            for (line in body.lines()) {
                val t = line.trim()
                if (t.startsWith("#EXTINF:")) {
                    total += t.removePrefix("#EXTINF:").substringBefore(",").trim().toDoubleOrNull() ?: 0.0
                }
            }
            total
        } catch (_: Exception) {
            0.0
        }
    }

    private suspend fun extractDedicatedSocialPlatform(
        url: String,
        detectedShort: Boolean
    ): ParsedVideoMetadata? {
        val lower = url.lowercase()
        return try {
            when {
                lower.contains("twitter.com/") || lower.contains("x.com/") -> {
                    val m = Pattern.compile("(?:twitter\\.com|x\\.com)/([^/]+)/status/(\\d+)", Pattern.CASE_INSENSITIVE).matcher(url)
                    if (m.find()) {
                        val apiUrl = "https://api.vxtwitter.com/${m.group(1)}/status/${m.group(2)}"
                        val req = Request.Builder().url(apiUrl).header("User-Agent", DESKTOP_UA).build()
                        val resp = client.newCall(req).execute()
                        val body = resp.body?.string()
                        resp.close()
                        if (resp.isSuccessful && !body.isNullOrBlank()) {
                            val json = JSONObject(body)
                            val title = json.optString("text", "").take(90).ifBlank { "X Video" }
                            val mediaArr = json.optJSONArray("media_extended") ?: JSONArray()
                            val opts = mutableListOf<MediaFormatOption>()
                            var thumb = ""
                            for (i in 0 until mediaArr.length()) {
                                val item = mediaArr.optJSONObject(i) ?: continue
                                val type = item.optString("type", "")
                                if (type == "video" || type == "gif") {
                                    val mUrl = item.optString("url", "")
                                    if (thumb.isBlank()) thumb = item.optString("thumbnail_url", "")
                                    if (mUrl.startsWith("http")) {
                                        val probe = probeMediaUrl(mUrl, DESKTOP_UA, url)
                                        val bytes = probe?.contentLength ?: -1L
                                        opts.add(
                                            MediaFormatOption(
                                                label = "HD MP4 Video${if (opts.isNotEmpty()) " #${opts.size + 1}" else ""}",
                                                fileType = "Video",
                                                ext = "mp4",
                                                sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                                sizeBytes = bytes,
                                                downloadUrl = mUrl,
                                                mimeType = "video/mp4",
                                                isCombined = true,
                                                requestUserAgent = DESKTOP_UA
                                            )
                                        )
                                    }
                                }
                            }
                            if (opts.isNotEmpty()) {
                                return ParsedVideoMetadata(title, "--:--", thumb, "Video", url, detectedShort, opts)
                            }
                        }
                    }
                    null
                }

                lower.contains("tiktok.com/") -> {
                    val apiUrl = "https://www.tikwm.com/api/?url=${URLEncoder.encode(url, "UTF-8")}&hd=1"
                    val req = Request.Builder().url(apiUrl).header("User-Agent", DESKTOP_UA).build()
                    val resp = client.newCall(req).execute()
                    val body = resp.body?.string()
                    resp.close()
                    if (resp.isSuccessful && !body.isNullOrBlank()) {
                        val root = JSONObject(body)
                        val data = root.optJSONObject("data")
                        if (data != null) {
                            val title = data.optString("title", "").ifBlank { "TikTok Video" }
                            val thumb = data.optString("cover", "")
                            val dur = formatDurationSeconds(data.optLong("duration", 0L))
                            val opts = mutableListOf<MediaFormatOption>()
                            val hdPlay = data.optString("hdplay", "")
                            val play = data.optString("play", "")
                            val music = data.optString("music", "")
                            if (hdPlay.startsWith("http")) {
                                val bytes = data.optLong("hd_size", -1L).let { if (it > 0) it else (probeMediaUrl(hdPlay, DESKTOP_UA)?.contentLength ?: -1L) }
                                opts.add(MediaFormatOption("HD MP4 (No Watermark)", "Video", "mp4", MediaMuxerHelper.formatByteSize(bytes), bytes, hdPlay, mimeType = "video/mp4", requestUserAgent = DESKTOP_UA))
                            }
                            if (play.startsWith("http") && play != hdPlay) {
                                val bytes = data.optLong("size", -1L).let { if (it > 0) it else (probeMediaUrl(play, DESKTOP_UA)?.contentLength ?: -1L) }
                                opts.add(MediaFormatOption("Standard MP4 (No Watermark)", "Video", "mp4", MediaMuxerHelper.formatByteSize(bytes), bytes, play, mimeType = "video/mp4", requestUserAgent = DESKTOP_UA))
                            }
                            if (music.startsWith("http")) {
                                val bytes = probeMediaUrl(music, DESKTOP_UA)?.contentLength ?: -1L
                                opts.add(MediaFormatOption("Original Audio (MP3)", "Audio", "mp3", MediaMuxerHelper.formatByteSize(bytes), bytes, music, mimeType = "audio/mpeg", requestUserAgent = DESKTOP_UA))
                            }
                            if (opts.isNotEmpty()) {
                                return ParsedVideoMetadata(title, dur, thumb, "Video", url, true, opts)
                            }
                        }
                    }
                    null
                }

                lower.contains("reddit.com/") && lower.contains("/comments/") -> {
                    val jsonUrl = url.substringBefore("?").trimEnd('/') + ".json"
                    val req = Request.Builder().url(jsonUrl).header("User-Agent", "android:velo.downloader:v1.0").build()
                    val resp = client.newCall(req).execute()
                    val body = resp.body?.string()
                    resp.close()
                    if (resp.isSuccessful && !body.isNullOrBlank()) {
                        val arr = JSONArray(body)
                        val post = arr.optJSONObject(0)?.optJSONObject("data")?.optJSONArray("children")
                            ?.optJSONObject(0)?.optJSONObject("data")
                        val title = post?.optString("title", "Reddit Video") ?: "Reddit Video"
                        val thumb = post?.optString("thumbnail", "")?.takeIf { it.startsWith("http") } ?: ""
                        val redditVideo = post?.optJSONObject("secure_media")?.optJSONObject("reddit_video")
                            ?: post?.optJSONObject("media")?.optJSONObject("reddit_video")
                        if (redditVideo != null) {
                            val opts = mutableListOf<MediaFormatOption>()
                            val hls = redditVideo.optString("hls_url", "").replace("&amp;", "&")
                            val fallback = redditVideo.optString("fallback_url", "").replace("&amp;", "&")
                            if (hls.startsWith("http")) {
                                opts += parseHlsPlaylistToOptions(hls, url, DESKTOP_UA)
                            }
                            if (fallback.startsWith("http")) {
                                val bytes = probeMediaUrl(fallback, DESKTOP_UA, url)?.contentLength ?: -1L
                                val height = redditVideo.optInt("height", 720)
                                opts.add(MediaFormatOption("${height}p MP4 (Direct)", "Video", "mp4", MediaMuxerHelper.formatByteSize(bytes), bytes, fallback, mimeType = "video/mp4", requestUserAgent = DESKTOP_UA))
                            }
                            if (opts.isNotEmpty()) {
                                return ParsedVideoMetadata(title, formatDurationSeconds(redditVideo.optLong("duration", 0L)), thumb, "Video", url, detectedShort, opts)
                            }
                        }
                    }
                    null
                }

                lower.contains("vimeo.com/") -> {
                    val m = Pattern.compile("vimeo\\.com/(?:video/)?(\\d+)").matcher(url)
                    if (m.find()) {
                        val cfgUrl = "https://player.vimeo.com/video/${m.group(1)}/config"
                        val req = Request.Builder().url(cfgUrl).header("User-Agent", DESKTOP_UA).header("Referer", "https://vimeo.com/").build()
                        val resp = client.newCall(req).execute()
                        val body = resp.body?.string()
                        resp.close()
                        if (resp.isSuccessful && !body.isNullOrBlank()) {
                            val json = JSONObject(body)
                            val video = json.optJSONObject("video")
                            val title = video?.optString("title", "Vimeo Video") ?: "Vimeo Video"
                            val dur = formatDurationSeconds(video?.optLong("duration", 0L) ?: 0L)
                            val thumb = video?.optJSONObject("thumbs")?.optString("base", "") ?: ""
                            val prog = json.optJSONObject("request")?.optJSONObject("files")?.optJSONArray("progressive")
                            val opts = mutableListOf<MediaFormatOption>()
                            if (prog != null) {
                                for (i in 0 until prog.length()) {
                                    val p = prog.optJSONObject(i) ?: continue
                                    val pUrl = p.optString("url", "")
                                    val q = p.optString("quality", "${p.optInt("height", 720)}p")
                                    if (pUrl.startsWith("http")) {
                                        val bytes = probeMediaUrl(pUrl, DESKTOP_UA, url)?.contentLength ?: -1L
                                        opts.add(MediaFormatOption("$q MP4 (Vimeo Direct)", "Video", "mp4", MediaMuxerHelper.formatByteSize(bytes), bytes, pUrl, mimeType = "video/mp4", requestUserAgent = DESKTOP_UA))
                                    }
                                }
                            }
                            if (opts.isNotEmpty()) {
                                return ParsedVideoMetadata(title, dur, thumb, "Video", url, detectedShort, opts.sortedByDescending { it.sizeBytes })
                            }
                        }
                    }
                    null
                }

                lower.contains("dailymotion.com/video/") || lower.contains("dai.ly/") -> {
                    val m = Pattern.compile("(?:dailymotion\\.com/video/|dai\\.ly/)([a-zA-Z0-9]+)").matcher(url)
                    if (m.find()) {
                        val metaUrl = "https://www.dailymotion.com/player/metadata/video/${m.group(1)}"
                        val req = Request.Builder().url(metaUrl).header("User-Agent", DESKTOP_UA).build()
                        val resp = client.newCall(req).execute()
                        val body = resp.body?.string()
                        resp.close()
                        if (resp.isSuccessful && !body.isNullOrBlank()) {
                            val json = JSONObject(body)
                            val title = json.optString("title", "Dailymotion Video")
                            val dur = formatDurationSeconds(json.optLong("duration", 0L))
                            val thumb = json.optJSONObject("posters")?.optString("720", "") ?: ""
                            val autoArr = json.optJSONObject("qualities")?.optJSONArray("auto")
                            val hlsUrl = autoArr?.optJSONObject(0)?.optString("url", "") ?: ""
                            if (hlsUrl.startsWith("http")) {
                                val opts = parseHlsPlaylistToOptions(hlsUrl, url, DESKTOP_UA)
                                if (opts.isNotEmpty()) {
                                    return ParsedVideoMetadata(title, dur, thumb, "Video", url, detectedShort, opts)
                                }
                            }
                        }
                    }
                    null
                }

                lower.contains("bandcamp.com/") -> {
                    val req = Request.Builder().url(url).header("User-Agent", DESKTOP_UA).build()
                    val resp = client.newCall(req).execute()
                    val html = resp.body?.string() ?: ""
                    resp.close()
                    if (resp.isSuccessful && html.isNotBlank()) {
                        val title = extractMetaContent(html, "og:title") ?: extractHtmlTitle(html) ?: "Bandcamp Track"
                        val thumb = extractMetaContent(html, "og:image") ?: ""
                        val decodedHtml = html.replace("&quot;", "\"").replace("\\/", "/")
                        val mp3Matcher = Pattern.compile("\"mp3-128\"\\s*:\\s*\"(https?://[^\"]+)\"").matcher(decodedHtml)
                        val opts = mutableListOf<MediaFormatOption>()
                        val seen = mutableSetOf<String>()
                        var idx = 1
                        while (mp3Matcher.find() && opts.size < 10) {
                            val streamUrl = unescapeUrl(mp3Matcher.group(1) ?: continue)
                            if (!seen.add(streamUrl)) continue
                            val bytes = probeMediaUrl(streamUrl, DESKTOP_UA, url)?.contentLength ?: -1L
                            val label = if (opts.isEmpty()) "MP3 Audio (128 kbps)" else "Track #$idx MP3 (128 kbps)"
                            opts.add(
                                MediaFormatOption(
                                    label = label,
                                    fileType = "Audio",
                                    ext = "mp3",
                                    sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                    sizeBytes = bytes.coerceAtLeast(0L),
                                    downloadUrl = streamUrl,
                                    mimeType = "audio/mpeg",
                                    isCombined = true,
                                    requestUserAgent = DESKTOP_UA
                                )
                            )
                            idx++
                        }
                        if (opts.isNotEmpty()) {
                            return ParsedVideoMetadata(title, "--:--", thumb, "Audio", url, false, opts)
                        }
                    }
                    null
                }

                lower.contains("soundcloud.com/") -> {
                    extractSoundCloudAudio(url)
                }

                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractSoundCloudAudio(rawUrl: String): ParsedVideoMetadata? {
        return try {
            val pageReq = Request.Builder()
                .url(rawUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                .build()
            val pageResp = client.newCall(pageReq).execute()
            val html = pageResp.body?.string() ?: ""
            val resolvedUrl = pageResp.request.url.toString()
            pageResp.close()
            if (html.isBlank()) return null

            val title = extractMetaContent(html, "og:title") ?: extractHtmlTitle(html) ?: "SoundCloud Audio"
            val thumb = extractMetaContent(html, "og:image") ?: ""

            // Find SoundCloud progressive/hls transcoding URLs embedded in hydration JSON
            val transcodingUrls = mutableListOf<Pair<String, Boolean>>() // url to isProgressive
            val tMatcher = Pattern.compile(
                "\"url\"\\s*:\\s*\"(https://api-v2\\.soundcloud\\.com/media/soundcloud:tracks:[^\"]+)\"[^}]*\"protocol\"\\s*:\\s*\"([^\"]+)\""
            ).matcher(html)
            while (tMatcher.find()) {
                val tUrl = unescapeUrl(tMatcher.group(1) ?: continue)
                val proto = tMatcher.group(2) ?: ""
                transcodingUrls.add(tUrl to proto.equals("progressive", ignoreCase = true))
            }
            if (transcodingUrls.isEmpty()) return null

            // Locate public web client_id from SoundCloud's JS asset bundles
            var clientId: String? = null
            val scriptMatcher = Pattern.compile("src=\"(https://a-v2\\.sndcdn\\.com/assets/[^\"]+\\.js)\"").matcher(html)
            val scripts = mutableListOf<String>()
            while (scriptMatcher.find()) {
                scriptMatcher.group(1)?.let { scripts.add(it) }
            }
            for (scriptUrl in scripts.takeLast(5).reversed()) {
                val jsReq = Request.Builder().url(scriptUrl).header("User-Agent", DESKTOP_UA).build()
                val jsResp = client.newCall(jsReq).execute()
                val js = jsResp.body?.string() ?: ""
                jsResp.close()
                val cidMatch = Pattern.compile("client_id\\s*[:=]\\s*\"([a-zA-Z0-9]{24,40})\"").matcher(js)
                if (cidMatch.find()) {
                    clientId = cidMatch.group(1)
                    break
                }
            }
            if (clientId.isNullOrBlank()) return null

            val opts = mutableListOf<MediaFormatOption>()
            for ((tUrl, isProgressive) in transcodingUrls.sortedByDescending { it.second }) {
                val sep = if (tUrl.contains("?")) "&" else "?"
                val apiReq = Request.Builder()
                    .url("${tUrl}${sep}client_id=$clientId")
                    .header("User-Agent", DESKTOP_UA)
                    .header("Referer", resolvedUrl)
                    .build()
                val apiResp = client.newCall(apiReq).execute()
                val apiBody = apiResp.body?.string() ?: ""
                apiResp.close()
                if (!apiResp.isSuccessful || apiBody.isBlank()) continue
                val mediaUrl = JSONObject(apiBody).optString("url", "")
                if (!mediaUrl.startsWith("http")) continue
                val bytes = if (isProgressive) (probeMediaUrl(mediaUrl, DESKTOP_UA, resolvedUrl)?.contentLength ?: -1L) else -1L
                val isOpus = tUrl.contains("opus", ignoreCase = true)
                val ext = if (isOpus) "ogg" else "mp3"
                val mime = if (isOpus) "audio/ogg" else "audio/mpeg"
                opts.add(
                    MediaFormatOption(
                        label = if (isProgressive) "${ext.uppercase()} Audio (Direct)" else "${ext.uppercase()} Audio (Stream)",
                        fileType = "Audio",
                        ext = ext,
                        sizeLabel = if (bytes > 0L) MediaMuxerHelper.formatByteSize(bytes) else "SoundCloud Audio",
                        sizeBytes = bytes.coerceAtLeast(0L),
                        downloadUrl = mediaUrl,
                        mimeType = mime,
                        isCombined = true,
                        requestUserAgent = DESKTOP_UA
                    )
                )
                if (isProgressive) break
            }
            if (opts.isNotEmpty()) {
                ParsedVideoMetadata(title, "--:--", thumb, "Audio", rawUrl, false, opts)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun scrapeWebPageMedia(
        url: String,
        detectedShort: Boolean,
        refererUrl: String = "",
        depth: Int = 0,
        userAgent: String = MOBILE_UA
    ): ParsedVideoMetadata? = coroutineScope {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .apply {
                    if (refererUrl.startsWith("http")) {
                        header("Referer", refererUrl)
                        refererUrl.toHttpUrlOrNull()?.let { r ->
                            header("Origin", "${r.scheme}://${r.host}")
                        }
                    }
                }
                .build()
            val resp = client.newCall(req).execute()
            val html = resp.body?.string() ?: ""
            val finalUrl = resp.request.url.toString()
            resp.close()
            if (html.isBlank()) return@coroutineScope null

            val baseHttp = finalUrl.toHttpUrlOrNull()
            fun resolveCandidate(raw: String?): String? {
                if (raw.isNullOrBlank()) return null
                val unescaped = unescapeUrl(raw)
                if (unescaped.startsWith("data:") || unescaped.startsWith("blob:") || unescaped.startsWith("javascript:")) {
                    return null
                }
                return baseHttp?.resolve(unescaped)?.toString()
                    ?: if (unescaped.startsWith("http")) unescaped else null
            }

            val title = extractMetaContent(html, "og:title")
                ?: extractMetaContent(html, "twitter:title")
                ?: extractHtmlTitle(html)
                ?: extractTitleFromUrl(finalUrl)

            val thumb = resolveCandidate(
                extractMetaContent(html, "og:image") ?: extractMetaContent(html, "twitter:image")
            ) ?: ""

            val candidateUrls = linkedSetOf<Pair<String, String>>()

            // 1. Meta tags (video, audio & HLS)
            listOf("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream").forEach { prop ->
                resolveCandidate(extractMetaContent(html, prop))?.let { u ->
                    candidateUrls.add(u to "HD Video")
                }
            }
            listOf("og:audio:secure_url", "og:audio:url", "og:audio").forEach { prop ->
                resolveCandidate(extractMetaContent(html, prop))?.let { u ->
                    candidateUrls.add(u to "Audio Stream")
                }
            }

            // 2. HTML5 <video>, <audio>, and <source> tags (src, data-src, data-audio, data-mp3)
            val sourcePattern = Pattern.compile(
                "<(?:video|audio|source)[^>]+(?:src|data-src|data-audio|data-mp3)=[\"']([^\"']+)[\"']",
                Pattern.CASE_INSENSITIVE
            )
            val sourceMatcher = sourcePattern.matcher(html)
            while (sourceMatcher.find()) {
                val tag = sourceMatcher.group(0)?.lowercase().orEmpty()
                val hint = if (tag.startsWith("<audio") || tag.contains("data-audio") || tag.contains("data-mp3")) {
                    "Audio Stream"
                } else {
                    "Video Stream"
                }
                resolveCandidate(sourceMatcher.group(1))?.let { u ->
                    candidateUrls.add(u to hint)
                }
            }

            // 3. Common JS / JSON / HTML5 player keys (video, HLS & music/audio players)
            val jsonKeys = listOf(
                "playable_url_quality_hd" to "HD Quality MP4",
                "browser_native_hd_url" to "HD Quality MP4",
                "playable_url" to "Standard Quality MP4",
                "browser_native_sd_url" to "SD Quality MP4",
                "contentUrl" to "Detected Media",
                "hlsUrl" to "HLS Video",
                "hls_url" to "HLS Video",
                "hls" to "HLS Video",
                "videoUrl" to "Video Stream",
                "video_url" to "Video Stream",
                "audioUrl" to "Audio Stream",
                "audio_url" to "Audio Stream",
                "mp3Url" to "MP3 Audio",
                "mp3_url" to "MP3 Audio",
                "mp3-128" to "MP3 Audio (128 kbps)",
                "mp3" to "MP3 Audio",
                "m4a" to "M4A Audio",
                "songUrl" to "Song Audio",
                "song_url" to "Song Audio",
                "musicUrl" to "Music Audio",
                "music_url" to "Music Audio",
                "trackUrl" to "Track Audio",
                "track_url" to "Track Audio",
                "previewUrl" to "Audio Preview",
                "preview_url" to "Audio Preview",
                "mediaUrl" to "Detected Media",
                "media_url" to "Detected Media",
                "downloadUrl" to "Direct Download",
                "download_url" to "Direct Download",
                "streamUrl" to "Detected Media",
                "stream_url" to "Detected Media",
                "manifestUrl" to "HLS Video",
                "mp4" to "HD MP4",
                "downloadAddr" to "Direct Video",
                "playAddr" to "Direct Video",
                "audio" to "Audio Stream",
                "file" to "Player Stream",
                "src" to "Player Stream"
            )
            for ((key, hint) in jsonKeys) {
                val p = Pattern.compile("[\"']?$key[\"']?\\s*:\\s*[\"']([^\"'\\\\]*(?:\\\\.[^\"'\\\\]*)*)[\"']")
                val m = p.matcher(html)
                while (m.find()) {
                    val raw = m.group(1) ?: continue
                    val resolved = resolveCandidate(raw) ?: continue
                    val lower = resolved.substringBefore("?").lowercase()
                    if (lower.endsWith(".js") || lower.endsWith(".css") || lower.endsWith(".png") ||
                        lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".svg") ||
                        lower.endsWith(".webp") || lower.endsWith(".woff2") || lower.endsWith(".json")
                    ) {
                        continue
                    }
                    if (isHlsUrl(resolved) || hasExplicitMediaExtension(resolved) ||
                        key !in listOf("file", "src", "audio", "mp3", "m4a", "downloadUrl", "download_url")
                    ) {
                        candidateUrls.add(resolved to hint)
                    }
                }
            }

            // 4. Direct media URLs anywhere in HTML / JS scripts (Video + Audio + HLS)
            val mediaRegex = Pattern.compile(
                "(https?:\\\\?/\\\\?/[^\"'\\s<>\\\\]+\\.(?:m3u8|mp4|m4a|mp3|aac|wav|ogg|flac|opus|webm|mkv|mov)(?:\\?[^\"'\\s<>]*)?)",
                Pattern.CASE_INSENSITIVE
            )
            val mediaMatcher = mediaRegex.matcher(html)
            var count = 0
            while (mediaMatcher.find() && count < 16) {
                resolveCandidate(mediaMatcher.group(1))?.let { u ->
                    candidateUrls.add(u to "Detected Media")
                    count++
                }
            }

            // 4b. URL-encoded media links inside query params (?url=https%3A%2F%2F...mp3/m3u8)
            val encodedMatcher = Pattern.compile(
                "(https?%3A%2F%2F[^\"'\\s<>&]+\\.(?:m3u8|mp4|m4a|mp3|aac|wav|ogg|flac|opus|webm|mkv|mov)(?:%3F[^\"'\\s<>&]*)?)",
                Pattern.CASE_INSENSITIVE
            ).matcher(html)
            var encCount = 0
            while (encodedMatcher.find() && encCount < 6) {
                try {
                    val decoded = URLDecoder.decode(encodedMatcher.group(1), "UTF-8")
                    resolveCandidate(decoded)?.let { u ->
                        candidateUrls.add(u to "Embedded Stream")
                        encCount++
                    }
                } catch (_: Exception) {}
            }

            // 4c. Base64-encoded stream URLs inside atob("...")
            val atobMatcher = Pattern.compile("atob\\([\"']([A-Za-z0-9+/=]{20,600})[\"']\\)").matcher(html)
            var atobCount = 0
            while (atobMatcher.find() && atobCount < 6) {
                try {
                    val decoded = String(Base64.decode(atobMatcher.group(1), Base64.DEFAULT), Charsets.UTF_8).trim()
                    if (decoded.startsWith("http") && (isHlsUrl(decoded) || hasExplicitMediaExtension(decoded))) {
                        resolveCandidate(decoded)?.let { u ->
                            candidateUrls.add(u to "Player Stream")
                            atobCount++
                        }
                    }
                } catch (_: Exception) {}
            }

            // 4d. Direct <a href="...mp4/mkv/mp3/m4a/wav/flac/ogg/aac"> download links
            val anchorMatcher = Pattern.compile(
                "<a[^>]+href=[\"']([^\"']+\\.(?:mp4|mkv|webm|mov|mp3|m4a|aac|wav|ogg|flac|opus|m3u8)(?:\\?[^\"']*)?)[\"']",
                Pattern.CASE_INSENSITIVE
            ).matcher(html)
            var anchorCount = 0
            while (anchorMatcher.find() && anchorCount < 8) {
                resolveCandidate(anchorMatcher.group(1))?.let { u ->
                    candidateUrls.add(u to "Direct Download Link")
                    anchorCount++
                }
            }

            if (candidateUrls.isNotEmpty()) {
                val resolvedOptions = mutableListOf<MediaFormatOption>()
                val hlsSeen = mutableSetOf<String>()

                // Handle HLS candidates in parallel for speed
                val hlsParsed = candidateUrls
                    .filter { isHlsUrl(it.first) }
                    .map { it.first }
                    .filter { hlsSeen.add(it) }
                    .take(3)
                    .map { candUrl ->
                        async { parseHlsPlaylistToOptions(candUrl, finalUrl, userAgent) }
                    }.awaitAll().flatten()
                resolvedOptions += hlsParsed

                // Probe direct non-HLS media candidates in parallel
                val directProbed = candidateUrls
                    .filterNot { isHlsUrl(it.first) }
                    .take(10)
                    .map { (candidateUrl, labelHint) ->
                        async {
                            val probe = probeMediaUrl(candidateUrl, userAgent, finalUrl)
                            if (probe != null && isHlsMime(probe.mimeType, probe.finalUrl)) {
                                parseHlsPlaylistToOptions(probe.finalUrl, finalUrl, userAgent)
                            } else if (probe != null && !probe.mimeType.startsWith("text/html") &&
                                !probe.mimeType.contains("javascript") &&
                                !probe.mimeType.startsWith("image/") &&
                                !probe.mimeType.startsWith("text/css")
                            ) {
                                val isAudio = probe.mimeType.startsWith("audio/") ||
                                    isAudioExtension(probe.fileName) ||
                                    isAudioExtension(probe.finalUrl) ||
                                    isAudioExtension(candidateUrl)
                                val ext = resolveExtension(
                                    probe.mimeType,
                                    probe.fileName?.takeIf { it.contains(".") } ?: candidateUrl,
                                    isAudio
                                )
                                val finalMime = if (isAudio) {
                                    normalizeMimeType(probe.mimeType.takeIf { it.startsWith("audio/") } ?: "", "file.$ext")
                                } else {
                                    probe.mimeType
                                }
                                listOf(
                                    MediaFormatOption(
                                        label = when (labelHint) {
                                            "Detected Media", "Direct Download Link", "Direct Download", "Player Stream" ->
                                                if (isAudio) "Audio (${ext.uppercase()})" else "Video (${ext.uppercase()})"
                                            else -> labelHint
                                        },
                                        fileType = if (isAudio) "Audio" else "Video",
                                        ext = ext,
                                        sizeLabel = MediaMuxerHelper.formatByteSize(probe.contentLength),
                                        sizeBytes = probe.contentLength,
                                        downloadUrl = probe.finalUrl,
                                        mimeType = finalMime,
                                        isCombined = true,
                                        requestUserAgent = userAgent
                                    )
                                )
                            } else emptyList()
                        }
                    }.awaitAll().flatten()

                val allOptions = (directProbed + resolvedOptions).distinctBy { it.downloadUrl }
                if (allOptions.isNotEmpty()) {
                    return@coroutineScope ParsedVideoMetadata(
                        title = title,
                        duration = "--:--",
                        thumbnailUrl = thumb,
                        mediaType = allOptions.first().fileType,
                        sourceUrl = url,
                        isShort = detectedShort,
                        formats = allOptions
                    )
                }
            }

            // 5. Embedded YouTube video inside webpage
            val ytEmbedMatcher = Pattern.compile(
                "(?:youtube\\.com|youtube-nocookie\\.com)/embed/([a-zA-Z0-9_-]{11})",
                Pattern.CASE_INSENSITIVE
            ).matcher(html)
            if (ytEmbedMatcher.find()) {
                val embedId = ytEmbedMatcher.group(1)
                if (!embedId.isNullOrBlank()) {
                    val ytResult = extractYouTubeStreams(embedId, "https://www.youtube.com/watch?v=$embedId", detectedShort)
                    if (ytResult != null && ytResult.formats.isNotEmpty()) {
                        return@coroutineScope ytResult
                    }
                }
            }

            // 6. Follow embedded player <iframe> sources (depth < 3)
            if (depth < 3) {
                val iframePattern = Pattern.compile(
                    "<iframe[^>]+(?:src|data-src)=[\"']([^\"']+)[\"']",
                    Pattern.CASE_INSENSITIVE
                )
                val iframeMatcher = iframePattern.matcher(html)
                val iframeUrls = mutableListOf<String>()
                while (iframeMatcher.find() && iframeUrls.size < 4) {
                    val iframeUrl = resolveCandidate(iframeMatcher.group(1)) ?: continue
                    val lower = iframeUrl.lowercase()
                    if (lower.contains("googletagmanager") ||
                        lower.contains("doubleclick") ||
                        lower.contains("googlesyndication") ||
                        lower.contains("facebook.com/plugins") ||
                        lower.contains("about:blank") ||
                        lower.contains("recaptcha") ||
                        lower.contains("ads.")
                    ) {
                        continue
                    }
                    iframeUrls.add(iframeUrl)
                }

                for (iframeUrl in iframeUrls) {
                    // Check if iframe URL itself carries a direct video/m3u8 query parameter
                    val parsedIframe = iframeUrl.toHttpUrlOrNull()
                    if (parsedIframe != null) {
                        for (param in listOf("url", "file", "src", "video", "stream", "m3u8")) {
                            val v = parsedIframe.queryParameter(param)
                            if (!v.isNullOrBlank() && v.startsWith("http") && isHlsUrl(v)) {
                                val hlsOpts = parseHlsPlaylistToOptions(v, iframeUrl, userAgent)
                                if (hlsOpts.isNotEmpty()) {
                                    return@coroutineScope ParsedVideoMetadata(title, "--:--", thumb, "Video", url, detectedShort, hlsOpts)
                                }
                            }
                        }
                    }

                    val nested = scrapeWebPageMedia(
                        url = iframeUrl,
                        detectedShort = detectedShort,
                        refererUrl = finalUrl,
                        depth = depth + 1,
                        userAgent = userAgent
                    )
                    if (nested != null && nested.formats.isNotEmpty()) {
                        return@coroutineScope nested.copy(
                            title = if (nested.title == "Velo Media Download") title else nested.title,
                            thumbnailUrl = nested.thumbnailUrl.ifBlank { thumb },
                            sourceUrl = url
                        )
                    }
                }
            }

            null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryCobaltInstances(url: String, detectedShort: Boolean): ParsedVideoMetadata? {
        val endpoints = listOf(
            "https://api.cobalt.tools/",
            "https://cobalt-api.kwiatekmiki.com/",
            "https://cobalt-api.meowing.de/",
            "https://cbl.imput.net/"
        )
        val preferAudio = isMusicLink(url)

        fun executeCobalt(endpoint: String, audioOnly: Boolean): Pair<String, List<MediaFormatOption>>? {
            return try {
                val jsonPayload = JSONObject().apply {
                    put("url", url)
                    put("filenameStyle", "basic")
                    if (audioOnly) {
                        put("downloadMode", "audio")
                        put("audioFormat", "mp3")
                        put("audioBitrate", "128")
                    } else {
                        put("videoQuality", "1080")
                    }
                }
                val req = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("User-Agent", DESKTOP_UA)
                    .post(jsonPayload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val resp = client.newCall(req).execute()
                val resStr = resp.body?.string()
                resp.close()
                if (!resp.isSuccessful || resStr.isNullOrBlank()) return null

                val resJson = JSONObject(resStr)
                val status = resJson.optString("status", "")
                val options = mutableListOf<MediaFormatOption>()

                if (status == "tunnel" || status == "redirect" || status == "stream") {
                    val streamUrl = resJson.optString("url", "")
                    if (streamUrl.isNotBlank()) {
                        val probe = probeMediaUrl(streamUrl, DESKTOP_UA)
                        val bytes = probe?.contentLength ?: -1L
                        val isAudio = audioOnly || (probe?.mimeType?.startsWith("audio/") == true) ||
                            isAudioExtension(probe?.fileName) || isAudioExtension(streamUrl)
                        val ext = if (audioOnly) "mp3" else resolveExtension(probe?.mimeType ?: "", streamUrl, isAudio)
                        val mime = if (audioOnly) "audio/mpeg" else normalizeMimeType(probe?.mimeType ?: "", "file.$ext")
                        options.add(
                            MediaFormatOption(
                                label = if (isAudio) "Audio (${ext.uppercase()})" else "HD Video (${ext.uppercase()})",
                                fileType = if (isAudio) "Audio" else "Video",
                                ext = ext,
                                sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                sizeBytes = bytes.coerceAtLeast(0L),
                                downloadUrl = streamUrl,
                                mimeType = mime,
                                isCombined = true,
                                requestUserAgent = DESKTOP_UA
                            )
                        )
                    }
                } else if (status == "picker") {
                    val pickerArr = resJson.optJSONArray("picker") ?: JSONArray()
                    for (i in 0 until pickerArr.length()) {
                        val item = pickerArr.optJSONObject(i) ?: continue
                        val u = item.optString("url", "")
                        if (u.isBlank()) continue
                        val type = item.optString("type", if (audioOnly) "audio" else "video")
                        val isAudio = audioOnly || type == "audio"
                        val probe = probeMediaUrl(u, DESKTOP_UA)
                        val bytes = probe?.contentLength ?: -1L
                        val mime = probe?.mimeType ?: if (isAudio) "audio/mpeg" else "video/mp4"
                        val ext = resolveExtension(mime, u, isAudio)
                        options.add(
                            MediaFormatOption(
                                label = "${type.replaceFirstChar { it.uppercase() }} #${i + 1} (${ext.uppercase()})",
                                fileType = if (isAudio) "Audio" else "Video",
                                ext = ext,
                                sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                sizeBytes = bytes.coerceAtLeast(0L),
                                downloadUrl = u,
                                mimeType = mime,
                                isCombined = true,
                                requestUserAgent = DESKTOP_UA
                            )
                        )
                    }
                    val pickerAudio = resJson.optString("audio", "")
                    if (pickerAudio.startsWith("http")) {
                        val bytes = probeMediaUrl(pickerAudio, DESKTOP_UA)?.contentLength ?: -1L
                        options.add(
                            MediaFormatOption(
                                label = "Audio (MP3)",
                                fileType = "Audio",
                                ext = "mp3",
                                sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                sizeBytes = bytes.coerceAtLeast(0L),
                                downloadUrl = pickerAudio,
                                mimeType = "audio/mpeg",
                                isCombined = true,
                                requestUserAgent = DESKTOP_UA
                            )
                        )
                    }
                }
                if (options.isNotEmpty()) {
                    val filename = resJson.optString("filename", "").substringBeforeLast(".")
                        .ifBlank { extractTitleFromUrl(url) }
                    filename to options
                } else null
            } catch (_: Exception) {
                null
            }
        }

        for (endpoint in endpoints) {
            val primary = executeCobalt(endpoint, audioOnly = preferAudio)
            if (primary != null) {
                val allOpts = primary.second.toMutableList()
                // If we fetched video mode and got no audio option, also grab MP3 audio mode from the same working node
                if (!preferAudio && allOpts.none { it.fileType == "Audio" }) {
                    executeCobalt(endpoint, audioOnly = true)?.second?.let { audioOpts ->
                        allOpts += audioOpts
                    }
                }
                return ParsedVideoMetadata(
                    title = primary.first,
                    duration = "--:--",
                    thumbnailUrl = "",
                    mediaType = if (preferAudio) "Audio" else allOpts.first().fileType,
                    sourceUrl = url,
                    isShort = detectedShort,
                    formats = allOpts.distinctBy { it.downloadUrl }
                )
            } else if (preferAudio) {
                // Retry auto mode in case the instance rejects audio-only on this domain
                val fallback = executeCobalt(endpoint, audioOnly = false)
                if (fallback != null) {
                    return ParsedVideoMetadata(
                        title = fallback.first,
                        duration = "--:--",
                        thumbnailUrl = "",
                        mediaType = "Audio",
                        sourceUrl = url,
                        isShort = detectedShort,
                        formats = fallback.second
                    )
                }
            }
        }
        return null
    }

    private fun fetchYoutubeOEmbedTitle(url: String): Pair<String, String> {
        return try {
            val oembedUrl = "https://www.youtube.com/oembed?url=$url&format=json"
            val req = Request.Builder().url(oembedUrl).build()
            val resp = client.newCall(req).execute()
            val body = resp.body?.string()
            resp.close()
            if (resp.isSuccessful && body != null) {
                val json = JSONObject(body)
                Pair(json.optString("title", ""), json.optString("thumbnail_url", ""))
            } else Pair("", "")
        } catch (_: Exception) {
            Pair("", "")
        }
    }

    private fun hasExplicitMediaExtension(url: String): Boolean {
        val lowerPath = url.substringBefore("?").substringBefore("#").lowercase()
        return listOf(".mp4", ".mkv", ".webm", ".mov", ".avi", ".3gp", ".ts", ".m4v", ".flv", ".mp3", ".m4a", ".aac", ".wav", ".ogg", ".flac", ".opus", ".amr", ".wma")
            .any { lowerPath.endsWith(it) }
    }

    private fun isDirectDownloadableMedia(mimeType: String, url: String, fileName: String? = null): Boolean {
        if (mimeType.startsWith("video/") || mimeType.startsWith("audio/")) return true
        if (!fileName.isNullOrBlank() && hasExplicitMediaExtension(fileName)) return true
        val hasMediaExt = hasExplicitMediaExtension(url)
        return hasMediaExt || mimeType == "application/octet-stream" || mimeType.startsWith("binary/")
    }

    private fun normalizeMimeType(rawMime: String, url: String): String {
        if (rawMime.startsWith("video/") || rawMime.startsWith("audio/")) return rawMime
        val lower = url.substringBefore("?").lowercase()
        return when {
            lower.endsWith(".mp4") || lower.endsWith(".m4v") -> "video/mp4"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".avi") -> "video/x-msvideo"
            lower.endsWith(".3gp") -> "video/3gpp"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".ogg") || lower.endsWith(".opus") -> "audio/ogg"
            lower.endsWith(".aac") -> "audio/aac"
            lower.endsWith(".flac") -> "audio/flac"
            else -> rawMime.ifBlank { "video/mp4" }
        }
    }

    private fun resolveExtension(mimeType: String, url: String, isAudio: Boolean): String {
        val pathExt = url.substringBefore("?").substringAfterLast(".", "").lowercase()
        if (pathExt in listOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts", "flv", "mp3", "m4a", "wav", "aac", "ogg", "flac", "opus")) {
            return pathExt
        }
        return when {
            mimeType.contains("webm") -> "webm"
            mimeType.contains("mpeg") -> "mp3"
            mimeType.contains("audio/mp4") || mimeType.contains("aac") -> "m4a"
            mimeType.contains("wav") -> "wav"
            mimeType.contains("ogg") -> "ogg"
            mimeType.contains("flac") -> "flac"
            mimeType.contains("quicktime") -> "mov"
            mimeType.contains("matroska") -> "mkv"
            isAudio -> "m4a"
            else -> "mp4"
        }
    }

    private fun parseFileNameFromDisposition(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null
        val m = Pattern.compile("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE).matcher(disposition)
        return if (m.find()) {
            try {
                URLDecoder.decode(m.group(1), "UTF-8")
            } catch (_: Exception) {
                m.group(1)
            }
        } else null
    }

    private fun extractMetaContent(html: String, propertyName: String): String? {
        val p1 = Pattern.compile("<meta[^>]+(?:property|name)=[\"']$propertyName[\"'][^>]+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
        val m1 = p1.matcher(html)
        if (m1.find()) return decodeHtmlEntities(m1.group(1) ?: "")
        val p2 = Pattern.compile("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']$propertyName[\"']", Pattern.CASE_INSENSITIVE)
        val m2 = p2.matcher(html)
        if (m2.find()) return decodeHtmlEntities(m2.group(1) ?: "")
        return null
    }

    private fun extractHtmlTitle(html: String): String? {
        val m = Pattern.compile("<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
        return if (m.find()) decodeHtmlEntities(m.group(1)?.trim() ?: "").takeIf { it.isNotBlank() } else null
    }

    private fun decodeHtmlEntities(str: String): String {
        return str.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    private fun unescapeUrl(raw: String): String {
        return raw.replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()
    }

    private fun extractTitleFromUrl(url: String): String {
        return try {
            val last = url.substringBefore("?").substringAfterLast("/").substringBeforeLast(".")
            val decoded = URLDecoder.decode(last, "UTF-8").replace("_", " ").replace("-", " ").trim()
            if (decoded.length >= 2) decoded else "Velo Media Download"
        } catch (_: Exception) {
            "Velo Media Download"
        }
    }

    private fun formatDurationSeconds(seconds: Long): String {
        if (seconds <= 0L) return "--:--"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format("%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }

    private fun formatViewCount(views: Long): String {
        return when {
            views >= 1_000_000L -> String.format("%.1fM views", views / 1_000_000.0)
            views >= 1_000L -> String.format("%.1fK views", views / 1_000.0)
            else -> "$views views"
        }
    }
}
