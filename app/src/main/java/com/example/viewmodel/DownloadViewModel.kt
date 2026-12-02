package com.example.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.DownloadEntity
import com.example.data.DownloadRepository
import com.example.network.ExtractionResult
import com.example.network.MediaFormatOption
import com.example.network.ParsedVideoMetadata
import com.example.network.VideoStreamExtractor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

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

    private val _metadataError = MutableStateFlow<String?>(null)
    val metadataError: StateFlow<String?> = _metadataError.asStateFlow()

    private val _sharedUrl = MutableStateFlow<String?>(null)
    val sharedUrl: StateFlow<String?> = _sharedUrl.asStateFlow()

    private var lastAnalyzedUrl: String = ""

    private val _videoFeed = MutableStateFlow<List<FeedItem>>(emptyList())
    val videoFeed: StateFlow<List<FeedItem>> = _videoFeed.asStateFlow()

    private val _shortsFeed = MutableStateFlow<List<FeedItem>>(emptyList())
    val shortsFeed: StateFlow<List<FeedItem>> = _shortsFeed.asStateFlow()

    private val _musicFeed = MutableStateFlow<List<FeedItem>>(getPublicAudioStreams())
    val musicFeed: StateFlow<List<FeedItem>> = _musicFeed.asStateFlow()

    private val _currentWebUrl = MutableStateFlow("https://m.youtube.com")
    val currentWebUrl: StateFlow<String> = _currentWebUrl.asStateFlow()

    fun handleSharedUrl(sharedText: String) {
        val extractedUrl = VideoStreamExtractor.normalizeUrl(sharedText)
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

    fun retryLastAnalysis() {
        if (lastAnalyzedUrl.isNotBlank()) {
            fetchVideoMetadata(lastAnalyzedUrl)
        }
    }

    fun fetchVideoMetadata(url: String) {
        lastAnalyzedUrl = url.trim()
        viewModelScope.launch {
            _isLoadingStreamDetails.value = true
            _metadataError.value = null
            _parsedVideoMetadata.value = null
            _isBottomSheetVisible.value = true

            when (val result = VideoStreamExtractor.extract(url)) {
                is ExtractionResult.Success -> {
                    _parsedVideoMetadata.value = result.metadata
                    _metadataError.value = null
                }
                is ExtractionResult.Error -> {
                    _parsedVideoMetadata.value = null
                    _metadataError.value = result.message
                }
            }

            _isLoadingStreamDetails.value = false
        }
    }

    fun startDownload(context: Context, formatOption: MediaFormatOption, customTitle: String? = null) {
        viewModelScope.launch {
            val metadata = _parsedVideoMetadata.value
            val title = (customTitle ?: metadata?.title ?: "Velo Download")
                .trim()
                .ifBlank { "Velo Download" }
            val safeTitle = title.replace("[^a-zA-Z0-9._\\-]".toRegex(), "_").take(64)
            val ext = formatOption.ext.lowercase().ifBlank {
                if (formatOption.fileType == "Audio") "m4a" else "mp4"
            }

            val workDir = File(context.filesDir, "active_downloads").apply {
                if (!exists()) mkdirs()
            }
            val workingFile = File(workDir, "${safeTitle}_${System.currentTimeMillis()}.$ext")

            val entity = DownloadEntity(
                title = title,
                sourceUrl = metadata?.sourceUrl ?: lastAnalyzedUrl,
                downloadUrl = formatOption.downloadUrl,
                audioStreamUrl = formatOption.audioStreamUrl,
                filePath = workingFile.absolutePath,
                galleryUri = "",
                mimeType = formatOption.mimeType,
                totalSize = formatOption.sizeBytes.coerceAtLeast(0L),
                downloadedSize = 0L,
                progress = 0,
                speedText = "Queued...",
                status = "QUEUED",
                errorMessage = "",
                supportsResume = true,
                formatLabel = formatOption.label,
                thumbnailUrl = metadata?.thumbnailUrl ?: "",
                mediaType = formatOption.fileType,
                duration = metadata?.duration ?: "--:--",
                timestamp = System.currentTimeMillis()
            )

            val insertedId = repository.insert(entity)
            repository.startDownload(insertedId)

            _isBottomSheetVisible.value = false
        }
    }

    fun pauseDownload(downloadId: Int) {
        repository.pauseDownload(downloadId)
    }

    fun resumeDownload(downloadId: Int) {
        repository.resumeDownload(downloadId)
    }

    fun retryDownload(downloadId: Int) {
        viewModelScope.launch {
            repository.updateStatus(downloadId, "QUEUED")
            repository.retryDownload(downloadId)
        }
    }

    fun cancelDownload(downloadId: Int) {
        repository.cancelDownload(downloadId)
    }

    fun deleteDownload(download: DownloadEntity) {
        viewModelScope.launch {
            if (download.status == "DOWNLOADING" || download.status == "QUEUED" || download.status == "MERGING") {
                repository.cancelDownload(download.id)
            }
            repository.delete(download)
        }
    }

    fun clearAllDownloads() {
        viewModelScope.launch {
            val list = allDownloads.value
            for (item in list) {
                if (item.status == "DOWNLOADING" || item.status == "QUEUED" || item.status == "MERGING") {
                    repository.cancelDownload(item.id)
                }
                repository.delete(item)
            }
        }
    }

    fun searchRealTimeYouTube(query: String) {
        // Filtering or search hook if needed
    }

    fun searchRealTimeMusic(query: String) {
        viewModelScope.launch {
            val base = getPublicAudioStreams()
            _musicFeed.value = if (query.isBlank()) {
                base
            } else {
                base.filter {
                    it.title.contains(query, ignoreCase = true) || it.channel.contains(query, ignoreCase = true)
                }
            }
        }
    }

    private fun getPublicAudioStreams(): List<FeedItem> {
        return listOf(
            FeedItem(
                id = "m1",
                title = "SoundHelix Melodic Piano Symphony",
                channel = "SoundHelix Audio Labs",
                duration = "06:12",
                views = "Public MP3",
                thumbnailUrl = "",
                mediaUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"
            ),
            FeedItem(
                id = "m2",
                title = "Acoustic Horizon Lo-Fi Waves",
                channel = "SoundHelix Audio Labs",
                duration = "07:05",
                views = "Public MP3",
                thumbnailUrl = "",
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
