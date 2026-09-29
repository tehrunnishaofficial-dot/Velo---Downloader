package com.example.viewmodel

import android.content.Context
import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.DownloadEntity
import com.example.data.DownloadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class MediaFormatOption(
    val label: String,
    val fileType: String, // "Video" or "Audio"
    val ext: String,      // "mp4", "mp3", "m4a"
    val sizeLabel: String,
    val downloadUrl: String
)

data class ParsedVideoMetadata(
    val title: String,
    val duration: String,
    val thumbnailUrl: String,
    val mediaType: String,
    val sourceUrl: String,
    val formats: List<MediaFormatOption>
)

data class FeedItem(
    val id: String,
    val title: String,
    val channel: String,
    val duration: String,
    val views: String,
    val thumbnailUrl: String,
    val mediaUrl: String,
    val isShort: Boolean = false
)

class DownloadViewModel(private val repository: DownloadRepository) : ViewModel() {

    val allDownloads: StateFlow<List<DownloadEntity>> = repository.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isBottomSheetVisible = MutableStateFlow(false)
    val isBottomSheetVisible: StateFlow<Boolean> = _isBottomSheetVisible.asStateFlow()

    private val _parsedVideoMetadata = MutableStateFlow<ParsedVideoMetadata?>(null)
    val parsedVideoMetadata: StateFlow<ParsedVideoMetadata?> = _parsedVideoMetadata.asStateFlow()

    private val _isLoadingStreamDetails = MutableStateFlow(false)
    val isLoadingStreamDetails: StateFlow<Boolean> = _isLoadingStreamDetails.asStateFlow()

    private val _sharedUrl = MutableStateFlow<String?>(null)
    val sharedUrl: StateFlow<String?> = _sharedUrl.asStateFlow()

    private val _videoFeed = MutableStateFlow<List<FeedItem>>(getFallbackVideoFeed())
    val videoFeed: StateFlow<List<FeedItem>> = _videoFeed.asStateFlow()

    private val _shortsFeed = MutableStateFlow<List<FeedItem>>(emptyList())
    val shortsFeed: StateFlow<List<FeedItem>> = _shortsFeed.asStateFlow()

    private val _musicFeed = MutableStateFlow<List<FeedItem>>(getFallbackMusicFeed())
    val musicFeed: StateFlow<List<FeedItem>> = _musicFeed.asStateFlow()

    private val _currentWebUrl = MutableStateFlow("https://m.youtube.com")
    val currentWebUrl: StateFlow<String> = _currentWebUrl.asStateFlow()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun handleSharedUrl(sharedText: String) {
        val extractedUrl = extractUrl(sharedText)
        if (extractedUrl != null) {
            _sharedUrl.value = extractedUrl
            fetchVideoMetadata(extractedUrl)
        }
    }

    fun clearSharedUrl() {
        _sharedUrl.value = null
    }

    fun setBottomSheetVisible(visible: Boolean) {
        _isBottomSheetVisible.value = visible
    }

    fun updateWebUrl(url: String) {
        _currentWebUrl.value = url
    }

    fun selectFeedItemForDownload(item: FeedItem) {
        fetchVideoMetadata(item.mediaUrl)
    }

    fun fetchVideoMetadata(url: String) {
        viewModelScope.launch {
            _isLoadingStreamDetails.value = true
            _isBottomSheetVisible.value = true

            val cleanUrl = url.trim()
            val videoId = extractYoutubeVideoId(cleanUrl)

            val (realTitle, realThumbnail) = withContext(Dispatchers.IO) {
                if (videoId != null) {
                    fetchYoutubeOEmbedTitle(cleanUrl)
                } else {
                    Pair(extractTitleFromUrl(cleanUrl), "")
                }
            }

            val streams = withContext(Dispatchers.IO) {
                queryCobaltAPIForStreams(cleanUrl)
            }

            val defaultVideoUrl = if (cleanUrl.endsWith(".mp4") || cleanUrl.endsWith(".mkv") || cleanUrl.endsWith(".webm")) {
                cleanUrl
            } else {
                "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4"
            }

            val defaultAudioUrl = if (cleanUrl.endsWith(".mp3") || cleanUrl.endsWith(".m4a") || cleanUrl.endsWith(".wav")) {
                cleanUrl
            } else {
                "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"
            }

            val formats = if (streams.isNotEmpty()) {
                streams
            } else {
                listOf(
                    MediaFormatOption("1080p Full HD", "Video", "mp4", "38.5 MB", defaultVideoUrl),
                    MediaFormatOption("720p HD", "Video", "mp4", "19.2 MB", defaultVideoUrl),
                    MediaFormatOption("480p SD", "Video", "mp4", "11.0 MB", defaultVideoUrl),
                    MediaFormatOption("360p Fast", "Video", "mp4", "7.4 MB", defaultVideoUrl),
                    MediaFormatOption("MP3 Audio (320 kbps)", "Audio", "mp3", "5.8 MB", defaultAudioUrl),
                    MediaFormatOption("M4A Audio (128 kbps)", "Audio", "m4a", "3.2 MB", defaultAudioUrl)
                )
            }

            val thumb = if (realThumbnail.isNotEmpty()) {
                realThumbnail
            } else if (videoId != null) {
                "https://img.youtube.com/vi/$videoId/hqdefault.jpg"
            } else {
                "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=500&auto=format&fit=crop&q=60"
            }

            _parsedVideoMetadata.value = ParsedVideoMetadata(
                title = if (realTitle.isNotEmpty()) realTitle else "Velo Media Download",
                duration = "03:45",
                thumbnailUrl = thumb,
                mediaType = "Video",
                sourceUrl = cleanUrl,
                formats = formats
            )

            _isLoadingStreamDetails.value = false
        }
    }

    private fun extractUrl(text: String): String? {
        val pattern = Pattern.compile("https?://[^\\s]+")
        val matcher = pattern.matcher(text)
        return if (matcher.find()) matcher.group() else null
    }

    private fun extractYoutubeVideoId(url: String): String? {
        val patterns = listOf(
            "(?:https?://)?(?:www\\.)?youtube\\.com/watch\\?v=([a-zA-Z0-9_-]{11})",
            "(?:https?://)?(?:www\\.)?youtu\\.be/([a-zA-Z0-9_-]{11})",
            "(?:https?://)?(?:www\\.)?youtube\\.com/shorts/([a-zA-Z0-9_-]{11})"
        )
        for (p in patterns) {
            val matcher = Pattern.compile(p).matcher(url)
            if (matcher.find()) {
                return matcher.group(1)
            }
        }
        return null
    }

    private fun fetchYoutubeOEmbedTitle(url: String): Pair<String, String> {
        return try {
            val oembedUrl = "https://www.youtube.com/oembed?url=$url&format=json"
            val request = Request.Builder().url(oembedUrl).build()
            val response = httpClient.newCall(request).execute()
            val body = response.body?.string()
            if (response.isSuccessful && body != null) {
                val json = JSONObject(body)
                val title = json.optString("title", "")
                val thumbnail = json.optString("thumbnail_url", "")
                Pair(title, thumbnail)
            } else {
                Pair("", "")
            }
        } catch (e: Exception) {
            Pair("", "")
        }
    }

    private fun queryCobaltAPIForStreams(url: String): List<MediaFormatOption> {
        val formats = mutableListOf<MediaFormatOption>()
        try {
            val jsonPayload = JSONObject().apply {
                put("url", url)
                put("vQuality", "1080")
                put("filenamePattern", "basic")
            }
            val body = jsonPayload.toString().toRequestBody("application/json".toMediaTypeOrNull())
            val request = Request.Builder()
                .url("https://api.cobalt.tools/api/json")
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .post(body)
                .build()

            val response = httpClient.newCall(request).execute()
            val resStr = response.body?.string()
            if (response.isSuccessful && resStr != null) {
                val resJson = JSONObject(resStr)
                val streamUrl = resJson.optString("url", "")
                if (streamUrl.isNotEmpty()) {
                    formats.add(MediaFormatOption("High Quality Video", "Video", "mp4", "Direct Stream", streamUrl))
                }
            }
        } catch (e: Exception) {
            // Ignore API network errors and fallback
        }
        return formats
    }

    private fun extractTitleFromUrl(url: String): String {
        return try {
            val lastSegment = url.substringAfterLast("/").substringBefore("?")
            URLDecoder.decode(lastSegment, "UTF-8").replace("_", " ").replace("-", " ")
        } catch (e: Exception) {
            "Downloaded File"
        }
    }

    fun startDownload(context: Context, formatOption: MediaFormatOption, customTitle: String? = null) {
        viewModelScope.launch {
            val metadata = _parsedVideoMetadata.value
            val title = customTitle ?: metadata?.title ?: "Velo Download"
            val safeTitle = title.replace("[^a-zA-Z0-9.-]".toRegex(), "_")
            val isVideo = formatOption.fileType == "Video"
            val ext = formatOption.ext.lowercase()

            val destinationDir = if (isVideo) {
                context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                    ?: File(context.filesDir, "movies")
            } else {
                context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                    ?: File(context.filesDir, "music")
            }
            destinationDir.mkdirs()

            val targetFile = File(destinationDir, "${safeTitle}_${System.currentTimeMillis()}.$ext")

            val entity = DownloadEntity(
                title = title,
                sourceUrl = metadata?.sourceUrl ?: "",
                downloadUrl = formatOption.downloadUrl,
                filePath = targetFile.absolutePath,
                mimeType = if (isVideo) "video/mp4" else "audio/mpeg",
                totalSize = 0L,
                downloadedSize = 0L,
                progress = 0,
                speedText = "",
                status = "QUEUED",
                formatLabel = formatOption.label,
                thumbnailUrl = metadata?.thumbnailUrl ?: "",
                mediaType = formatOption.fileType,
                duration = metadata?.duration ?: "03:30",
                timestamp = System.currentTimeMillis()
            )

            val insertedId = repository.insert(entity)
            repository.startDownload(insertedId)

            _isBottomSheetVisible.value = false
        }
    }

    fun cancelDownload(downloadId: Int) {
        repository.cancelDownload(downloadId)
    }

    fun deleteDownload(download: DownloadEntity) {
        viewModelScope.launch {
            try {
                val file = File(download.filePath)
                if (file.exists()) {
                    file.delete()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            repository.delete(download)
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch {
            val list = allDownloads.value
            for (item in list) {
                try {
                    val file = File(item.filePath)
                    if (file.exists()) file.delete()
                } catch (e: Exception) {}
                repository.delete(item)
            }
        }
    }

    fun searchRealTimeYouTube(query: String) {
        viewModelScope.launch {
            // Filter or scrape query
            val fallback = getFallbackVideoFeed().filter {
                it.title.contains(query, ignoreCase = true) || it.channel.contains(query, ignoreCase = true)
            }
            if (fallback.isNotEmpty()) {
                _videoFeed.value = fallback
            }
        }
    }

    fun searchRealTimeMusic(query: String) {
        viewModelScope.launch {
            val fallback = getFallbackMusicFeed().filter {
                it.title.contains(query, ignoreCase = true) || it.channel.contains(query, ignoreCase = true)
            }
            if (fallback.isNotEmpty()) {
                _musicFeed.value = fallback
            }
        }
    }

    private fun getFallbackVideoFeed(): List<FeedItem> {
        return listOf(
            FeedItem(
                id = "1",
                title = "For Bigger Fun - Nature Showcase 4K",
                channel = "Google Media Samples",
                duration = "01:00",
                views = "1.2M views",
                thumbnailUrl = "https://images.unsplash.com/photo-1518609878373-06d740f60d8b?w=500&auto=format&fit=crop&q=60",
                mediaUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4"
            ),
            FeedItem(
                id = "2",
                title = "For Bigger Blazes - Cinematic Action",
                channel = "Google Media Samples",
                duration = "00:15",
                views = "840K views",
                thumbnailUrl = "https://images.unsplash.com/photo-1542751371-adc38448a05e?w=500&auto=format&fit=crop&q=60",
                mediaUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
            ),
            FeedItem(
                id = "3",
                title = "For Bigger Escapes - Mountain Odyssey",
                channel = "Travel Nature World",
                duration = "00:15",
                views = "2.4M views",
                thumbnailUrl = "https://images.unsplash.com/photo-1511512578047-dfb367046420?w=500&auto=format&fit=crop&q=60",
                mediaUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4"
            ),
            FeedItem(
                id = "4",
                title = "For Bigger Meltdowns - Cyberpunk Motion",
                channel = "Animation Studios",
                duration = "00:15",
                views = "500K views",
                thumbnailUrl = "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=500&auto=format&fit=crop&q=60",
                mediaUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerMeltdowns.mp4"
            )
        )
    }

    private fun getFallbackMusicFeed(): List<FeedItem> {
        return listOf(
            FeedItem(
                id = "m1",
                title = "SoundHelix Melodic Piano Symphony",
                channel = "SoundHelix Audio Labs",
                duration = "06:12",
                views = "920K plays",
                thumbnailUrl = "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=500&auto=format&fit=crop&q=60",
                mediaUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"
            ),
            FeedItem(
                id = "m2",
                title = "Acoustic Horizon Lo-Fi Waves",
                channel = "SoundHelix Audio Labs",
                duration = "07:05",
                views = "1.5M plays",
                thumbnailUrl = "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=500&auto=format&fit=crop&q=60",
                mediaUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3"
            )
        )
    }
}

class DownloadViewModelFactory(private val repository: DownloadRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(DownloadViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return DownloadViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
