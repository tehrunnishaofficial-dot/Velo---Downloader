package com.example.network

import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class MediaFormatOption(
    val label: String,
    val fileType: String,      // "Video" or "Audio"
    val ext: String,           // "mp4", "m4a", "mp3", "webm"
    val sizeLabel: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val audioStreamUrl: String = "", // Non-empty when adaptive video needs audio track muxing
    val mimeType: String = "video/mp4",
    val isCombined: Boolean = true
)

data class ParsedVideoMetadata(
    val title: String,
    val duration: String,
    val thumbnailUrl: String,
    val mediaType: String,
    val sourceUrl: String,
    val formats: List<MediaFormatOption>
)

sealed class ExtractionResult {
    data class Success(val metadata: ParsedVideoMetadata) : ExtractionResult()
    data class Error(val message: String) : ExtractionResult()
}

object VideoStreamExtractor {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun extract(rawInput: String): ExtractionResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeUrl(rawInput)
            ?: return@withContext ExtractionResult.Error("Please enter a valid http:// or https:// video or audio link.")

        try {
            // 1. Check if the URL is a YouTube link
            val ytVideoId = extractYoutubeVideoId(cleanUrl)
            if (ytVideoId != null) {
                val ytResult = extractYouTubeStreams(ytVideoId, cleanUrl)
                if (ytResult != null && ytResult.formats.isNotEmpty()) {
                    return@withContext ExtractionResult.Success(ytResult)
                }
                return@withContext ExtractionResult.Error(
                    "Could not extract streams for this YouTube video. It may be private, age-restricted, or temporarily blocked on this network."
                )
            }

            // 2. Probe URL directly via HEAD / Range to check if it's already a direct video/audio file
            val directProbe = probeMediaUrl(cleanUrl)
            if (directProbe != null && isDirectMediaMime(directProbe.mimeType, cleanUrl)) {
                val isAudio = directProbe.mimeType.startsWith("audio/") ||
                    cleanUrl.substringBefore("?").lowercase().let {
                        it.endsWith(".mp3") || it.endsWith(".m4a") || it.endsWith(".wav") || it.endsWith(".aac") || it.endsWith(".ogg")
                    }
                val ext = resolveExtension(directProbe.mimeType, cleanUrl, isAudio)
                val title = directProbe.fileName?.takeIf { it.isNotBlank() }
                    ?: extractTitleFromUrl(cleanUrl)
                val sizeLabel = MediaMuxerHelper.formatByteSize(directProbe.contentLength)
                val option = MediaFormatOption(
                    label = if (isAudio) "Original Audio (${ext.uppercase()})" else "Original Video (${ext.uppercase()})",
                    fileType = if (isAudio) "Audio" else "Video",
                    ext = ext,
                    sizeLabel = sizeLabel,
                    sizeBytes = directProbe.contentLength,
                    downloadUrl = directProbe.finalUrl,
                    mimeType = directProbe.mimeType,
                    isCombined = true
                )
                return@withContext ExtractionResult.Success(
                    ParsedVideoMetadata(
                        title = title,
                        duration = "--:--",
                        thumbnailUrl = "",
                        mediaType = option.fileType,
                        sourceUrl = cleanUrl,
                        formats = listOf(option)
                    )
                )
            }

            // 3. Try scraping webpage HTML / OpenGraph / embedded JSON video URLs
            val scrapedResult = scrapeWebPageMedia(cleanUrl)
            if (scrapedResult != null && scrapedResult.formats.isNotEmpty()) {
                return@withContext ExtractionResult.Success(scrapedResult)
            }

            // 4. Try Cobalt API instances for social video URLs (Instagram, TikTok, X, FB, Reddit, Vimeo, etc.)
            val cobaltResult = queryCobaltInstances(cleanUrl)
            if (cobaltResult != null && cobaltResult.formats.isNotEmpty()) {
                return@withContext ExtractionResult.Success(cobaltResult)
            }

            ExtractionResult.Error(
                "No downloadable video or audio stream was found at this link. Some platforms require login or use DRM protection."
            )
        } catch (e: Exception) {
            e.printStackTrace()
            ExtractionResult.Error("Failed to analyze link: ${e.message ?: "Network error"}")
        }
    }

    fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val matcher = Pattern.compile("https?://[^\\s]+", Pattern.CASE_INSENSITIVE).matcher(trimmed)
        if (matcher.find()) {
            return matcher.group()
        }
        if (trimmed.contains(".") && !trimmed.contains(" ")) {
            return "https://$trimmed"
        }
        return null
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
    // YOUTUBE INNERTUBE & PIPED REAL STREAM EXTRACTION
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

    private suspend fun extractYouTubeStreams(videoId: String, originalUrl: String): ParsedVideoMetadata? {
        val clients = listOf(
            InnertubeClientConfig(
                clientName = "ANDROID_VR",
                clientVersion = "1.61.48",
                clientIdHeader = "28",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32
            ),
            InnertubeClientConfig(
                clientName = "IOS",
                clientVersion = "20.10.4",
                clientIdHeader = "5",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            ),
            InnertubeClientConfig(
                clientName = "ANDROID",
                clientVersion = "20.10.38",
                clientIdHeader = "3",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 15) gzip",
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                osName = "Android",
                osVersion = "15",
                androidSdkVersion = 35
            )
        )

        for (cfg in clients) {
            val parsed = queryInnertubePlayer(videoId, originalUrl, cfg)
            if (parsed != null && parsed.formats.isNotEmpty()) {
                return parsed
            }
        }

        // Fallback to Piped public instances if Innertube is blocked
        val piped = queryPipedInstances(videoId, originalUrl)
        if (piped != null && piped.formats.isNotEmpty()) {
            return piped
        }

        return null
    }

    private suspend fun queryInnertubePlayer(
        videoId: String,
        originalUrl: String,
        cfg: InnertubeClientConfig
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

            // Probe streams whose contentLength was 0 to get real bytes via HEAD
            val allAudioMp4 = adaptiveStreams
                .filter { !it.hasVideo && it.hasAudio && it.mimeType.contains("audio/mp4", ignoreCase = true) }
                .sortedByDescending { it.bitrate }
            val bestM4a = allAudioMp4.firstOrNull()
            val bestM4aSize = if (bestM4a != null) {
                if (bestM4a.contentLength > 0) bestM4a.contentLength else (probeMediaUrl(bestM4a.url)?.contentLength ?: 0L)
            } else 0L

            val options = mutableListOf<MediaFormatOption>()
            val seenVideoQualities = mutableSetOf<String>()

            // 1. Add direct combined MP4 streams (already have video + audio, fastest & zero-mux)
            for (s in combinedStreams.sortedByDescending { it.height }) {
                val qLabel = s.qualityLabel.ifBlank { "${s.height}p" }
                val bytes = if (s.contentLength > 0) s.contentLength else (probeMediaUrl(s.url)?.contentLength ?: 0L)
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
                            isCombined = true
                        )
                    )
                }
            }

            // 2. Add adaptive H.264 MP4 streams paired with best M4A audio (real 1080p/720p/480p with sound!)
            val adaptiveMp4Videos = adaptiveStreams
                .filter {
                    it.hasVideo &&
                        it.mimeType.contains("video/mp4", ignoreCase = true) &&
                        (it.mimeType.contains("avc1", ignoreCase = true) || !it.mimeType.contains("av01", ignoreCase = true))
                }
                .sortedByDescending { it.height }

            for (v in adaptiveMp4Videos) {
                val qLabel = v.qualityLabel.ifBlank { "${v.height}p" }
                if (v.height < 240) continue
                // Skip if we already have a direct combined stream at this exact height
                if (combinedStreams.any { it.height == v.height }) continue
                if (!seenVideoQualities.add("adaptive_${v.height}")) continue

                val vBytes = if (v.contentLength > 0) v.contentLength else (probeMediaUrl(v.url)?.contentLength ?: 0L)
                val totalBytes = if (bestM4a != null && vBytes > 0 && bestM4aSize > 0) vBytes + bestM4aSize else vBytes

                options.add(
                    MediaFormatOption(
                        label = "$qLabel MP4 (HD Video + Audio)",
                        fileType = "Video",
                        ext = "mp4",
                        sizeLabel = MediaMuxerHelper.formatByteSize(totalBytes),
                        sizeBytes = totalBytes,
                        downloadUrl = v.url,
                        audioStreamUrl = bestM4a?.url ?: "",
                        mimeType = "video/mp4",
                        isCombined = bestM4a == null
                    )
                )
            }

            // 3. Add real audio streams (M4A & WebM)
            val addedAudio = mutableSetOf<String>()
            for (a in adaptiveStreams.filter { !it.hasVideo && it.hasAudio }.sortedByDescending { it.bitrate }) {
                val isMp4Audio = a.mimeType.contains("audio/mp4", ignoreCase = true)
                val ext = if (isMp4Audio) "m4a" else "webm"
                val kbps = (a.bitrate / 1000L).coerceAtLeast(48)
                val key = "${ext}_${kbps / 32}"
                if (!addedAudio.add(key)) continue
                val bytes = if (a.contentLength > 0) a.contentLength else (probeMediaUrl(a.url)?.contentLength ?: 0L)
                options.add(
                    MediaFormatOption(
                        label = "${ext.uppercase()} Audio (${kbps} kbps)",
                        fileType = "Audio",
                        ext = ext,
                        sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                        sizeBytes = bytes,
                        downloadUrl = a.url,
                        mimeType = if (isMp4Audio) "audio/mp4" else "audio/webm",
                        isCombined = true
                    )
                )
            }

            if (options.isEmpty()) return null

            ParsedVideoMetadata(
                title = title,
                duration = durationStr,
                thumbnailUrl = thumbUrl,
                mediaType = "Video",
                sourceUrl = originalUrl,
                formats = options
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private suspend fun queryPipedInstances(videoId: String, originalUrl: String): ParsedVideoMetadata? {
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
                            isCombined = true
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
                            isCombined = !videoOnly
                        )
                    )
                }

                val all = videoOptions + audioOptions
                if (all.isNotEmpty()) {
                    return ParsedVideoMetadata(
                        title = title,
                        duration = formatDurationSeconds(durationSec),
                        thumbnailUrl = thumb,
                        mediaType = "Video",
                        sourceUrl = originalUrl,
                        formats = all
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

    fun probeMediaUrl(url: String): ProbeResult? {
        // First try HEAD
        try {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "*/*")
                .build()
            val headResp = client.newCall(headReq).execute()
            val finalUrl = headResp.request.url.toString()
            val contentType = headResp.header("Content-Type")?.substringBefore(";")?.trim()?.lowercase() ?: ""
            val contentLength = headResp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = headResp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            val disposition = headResp.header("Content-Disposition")
            val isSuccess = headResp.isSuccessful
            headResp.close()

            if (isSuccess && contentLength > 0) {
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

        // Fallback to GET with Range: bytes=0-0 (many CDNs block HEAD or omit Content-Length on HEAD)
        return try {
            val rangeReq = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Range", "bytes=0-0")
                .header("Accept", "*/*")
                .build()
            val resp = client.newCall(rangeReq).execute()
            val finalUrl = resp.request.url.toString()
            val contentType = resp.header("Content-Type")?.substringBefore(";")?.trim()?.lowercase() ?: ""
            val contentRange = resp.header("Content-Range") // e.g., bytes 0-0/12345678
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
                ProbeResult(
                    finalUrl = finalUrl,
                    contentLength = contentLength,
                    mimeType = normalizeMimeType(contentType, finalUrl),
                    fileName = parseFileNameFromDisposition(disposition),
                    acceptRanges = acceptRanges
                )
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun scrapeWebPageMedia(url: String): ParsedVideoMetadata? = coroutineScope {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            val resp = client.newCall(req).execute()
            val html = resp.body?.string() ?: ""
            val finalUrl = resp.request.url.toString()
            resp.close()
            if (html.isBlank()) return@coroutineScope null

            val title = extractMetaContent(html, "og:title")
                ?: extractMetaContent(html, "twitter:title")
                ?: extractHtmlTitle(html)
                ?: extractTitleFromUrl(finalUrl)

            val thumb = extractMetaContent(html, "og:image")
                ?: extractMetaContent(html, "twitter:image")
                ?: ""

            val candidateUrls = linkedSetOf<Pair<String, String>>() // Pair(url, labelHint)

            // OpenGraph & Twitter video meta tags
            listOf("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream").forEach { prop ->
                extractMetaContent(html, prop)?.let { u ->
                    if (u.startsWith("http") && !u.contains(".m3u8")) {
                        candidateUrls.add(unescapeUrl(u) to "HD Video")
                    }
                }
            }

            // HTML5 <video> and <source> tags
            val sourcePattern = Pattern.compile("<(?:video|source)[^>]+src=[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
            val sourceMatcher = sourcePattern.matcher(html)
            while (sourceMatcher.find()) {
                val u = unescapeUrl(sourceMatcher.group(1) ?: continue)
                if (!u.contains(".m3u8")) {
                    candidateUrls.add(u to "Video Stream")
                }
            }

            // JSON keys commonly used by social/video sites
            val jsonKeys = listOf(
                "playable_url_quality_hd" to "HD Quality MP4",
                "browser_native_hd_url" to "HD Quality MP4",
                "playable_url" to "Standard Quality MP4",
                "browser_native_sd_url" to "SD Quality MP4",
                "contentUrl" to "Video Stream",
                "video_url" to "Video Stream",
                "downloadAddr" to "Direct Video",
                "playAddr" to "Direct Video"
            )
            for ((key, hint) in jsonKeys) {
                val p = Pattern.compile("\"$key\"\\s*:\\s*\"(https?[^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
                val m = p.matcher(html)
                while (m.find()) {
                    val u = unescapeUrl(m.group(1) ?: continue)
                    if (!u.contains(".m3u8")) {
                        candidateUrls.add(u to hint)
                    }
                }
            }

            // Generic direct .mp4 / .mp3 / .m4a / .webm URLs embedded in HTML/JSON
            val mediaRegex = Pattern.compile("(https?:\\\\?/\\\\?/[^\"'\\s<>\\\\]+\\.(?:mp4|m4a|mp3|webm)(?:\\?[^\"'\\s<>]*)?)", Pattern.CASE_INSENSITIVE)
            val mediaMatcher = mediaRegex.matcher(html)
            var count = 0
            while (mediaMatcher.find() && count < 8) {
                val u = unescapeUrl(mediaMatcher.group(1) ?: continue)
                candidateUrls.add(u to "Detected Media")
                count++
            }

            if (candidateUrls.isEmpty()) return@coroutineScope null

            // Probe up to 6 candidates in parallel to verify reachability and real MB sizes!
            val probed = candidateUrls.take(6).map { (candidateUrl, labelHint) ->
                async {
                    val probe = probeMediaUrl(candidateUrl)
                    if (probe != null && isDirectMediaMime(probe.mimeType, candidateUrl)) {
                        val isAudio = probe.mimeType.startsWith("audio/") ||
                            candidateUrl.substringBefore("?").lowercase().let { it.endsWith(".mp3") || it.endsWith(".m4a") }
                        val ext = resolveExtension(probe.mimeType, candidateUrl, isAudio)
                        MediaFormatOption(
                            label = if (labelHint == "Detected Media") {
                                if (isAudio) "Audio (${ext.uppercase()})" else "Video (${ext.uppercase()})"
                            } else labelHint,
                            fileType = if (isAudio) "Audio" else "Video",
                            ext = ext,
                            sizeLabel = MediaMuxerHelper.formatByteSize(probe.contentLength),
                            sizeBytes = probe.contentLength,
                            downloadUrl = probe.finalUrl,
                            mimeType = probe.mimeType,
                            isCombined = true
                        )
                    } else null
                }
            }.awaitAll().filterNotNull().distinctBy { it.downloadUrl }

            if (probed.isEmpty()) return@coroutineScope null

            ParsedVideoMetadata(
                title = title,
                duration = "--:--",
                thumbnailUrl = thumb,
                mediaType = probed.first().fileType,
                sourceUrl = url,
                formats = probed
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryCobaltInstances(url: String): ParsedVideoMetadata? {
        val endpoints = listOf(
            "https://api.cobalt.tools/",
            "https://cobalt-api.kwiatekmiki.com/"
        )
        for (endpoint in endpoints) {
            try {
                val jsonPayload = JSONObject().apply {
                    put("url", url)
                    put("videoQuality", "1080")
                    put("filenameStyle", "basic")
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
                if (!resp.isSuccessful || resStr.isNullOrBlank()) continue

                val resJson = JSONObject(resStr)
                val status = resJson.optString("status", "")
                val options = mutableListOf<MediaFormatOption>()

                if (status == "tunnel" || status == "redirect" || status == "stream") {
                    val streamUrl = resJson.optString("url", "")
                    if (streamUrl.isNotBlank()) {
                        val probe = probeMediaUrl(streamUrl)
                        val bytes = probe?.contentLength ?: -1L
                        val mime = probe?.mimeType ?: "video/mp4"
                        val isAudio = mime.startsWith("audio/")
                        val ext = resolveExtension(mime, streamUrl, isAudio)
                        options.add(
                            MediaFormatOption(
                                label = if (isAudio) "Audio (${ext.uppercase()})" else "HD Video (${ext.uppercase()})",
                                fileType = if (isAudio) "Audio" else "Video",
                                ext = ext,
                                sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                sizeBytes = bytes,
                                downloadUrl = streamUrl,
                                mimeType = mime,
                                isCombined = true
                            )
                        )
                    }
                } else if (status == "picker") {
                    val pickerArr = resJson.optJSONArray("picker") ?: JSONArray()
                    for (i in 0 until pickerArr.length()) {
                        val item = pickerArr.optJSONObject(i) ?: continue
                        val u = item.optString("url", "")
                        if (u.isBlank()) continue
                        val type = item.optString("type", "video")
                        val isAudio = type == "audio"
                        val probe = probeMediaUrl(u)
                        val bytes = probe?.contentLength ?: -1L
                        val mime = probe?.mimeType ?: if (isAudio) "audio/mp4" else "video/mp4"
                        val ext = resolveExtension(mime, u, isAudio)
                        options.add(
                            MediaFormatOption(
                                label = "${type.replaceFirstChar { it.uppercase() }} #${i + 1} (${ext.uppercase()})",
                                fileType = if (isAudio) "Audio" else "Video",
                                ext = ext,
                                sizeLabel = MediaMuxerHelper.formatByteSize(bytes),
                                sizeBytes = bytes,
                                downloadUrl = u,
                                mimeType = mime,
                                isCombined = true
                            )
                        )
                    }
                }

                if (options.isNotEmpty()) {
                    val filename = resJson.optString("filename", "").substringBeforeLast(".")
                        .ifBlank { extractTitleFromUrl(url) }
                    return ParsedVideoMetadata(
                        title = filename,
                        duration = "--:--",
                        thumbnailUrl = "",
                        mediaType = options.first().fileType,
                        sourceUrl = url,
                        formats = options
                    )
                }
            } catch (_: Exception) {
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

    private fun isDirectMediaMime(mimeType: String, url: String): Boolean {
        if (mimeType.startsWith("video/") || mimeType.startsWith("audio/")) return true
        val lowerPath = url.substringBefore("?").lowercase()
        val hasMediaExt = listOf(".mp4", ".mkv", ".webm", ".mov", ".avi", ".3gp", ".mp3", ".m4a", ".aac", ".wav", ".ogg", ".flac")
            .any { lowerPath.endsWith(it) }
        return hasMediaExt && (mimeType == "application/octet-stream" || mimeType.isBlank() || mimeType.startsWith("binary/"))
    }

    private fun normalizeMimeType(rawMime: String, url: String): String {
        if (rawMime.startsWith("video/") || rawMime.startsWith("audio/")) return rawMime
        val lower = url.substringBefore("?").lowercase()
        return when {
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".aac") -> "audio/aac"
            else -> rawMime.ifBlank { "video/mp4" }
        }
    }

    private fun resolveExtension(mimeType: String, url: String, isAudio: Boolean): String {
        val pathExt = url.substringBefore("?").substringAfterLast(".", "").lowercase()
        if (pathExt in listOf("mp4", "mkv", "webm", "mov", "mp3", "m4a", "wav", "aac", "ogg", "flac")) {
            return pathExt
        }
        return when {
            mimeType.contains("webm") -> "webm"
            mimeType.contains("mpeg") -> "mp3"
            mimeType.contains("audio/mp4") || mimeType.contains("aac") -> "m4a"
            mimeType.contains("wav") -> "wav"
            mimeType.contains("ogg") -> "ogg"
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
}
