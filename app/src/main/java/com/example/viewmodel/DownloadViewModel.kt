package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.DownloadEntity
import com.example.data.DownloadRepository
import com.example.network.ExtractionResult
import com.example.network.MediaFormatOption
import com.example.network.ParsedVideoMetadata
import com.example.network.VideoStreamExtractor
import com.example.util.LeftoverGalleryScanResult
import com.example.util.VaultHideResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    private val _hasLoadedDownloads = MutableStateFlow(false)
    val hasLoadedDownloads: StateFlow<Boolean> = _hasLoadedDownloads.asStateFlow()

    val allDownloads: StateFlow<List<DownloadEntity>> = repository.allDownloads
        .onEach { _hasLoadedDownloads.value = true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val privateDownloads: StateFlow<List<DownloadEntity>> = repository.privateDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isVaultConfigured = MutableStateFlow(repository.isVaultPasswordSet())
    val isVaultConfigured: StateFlow<Boolean> = _isVaultConfigured.asStateFlow()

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

    private val _isSearchingVideos = MutableStateFlow(false)
    val isSearchingVideos: StateFlow<Boolean> = _isSearchingVideos.asStateFlow()

    private val _videoSearchError = MutableStateFlow<String?>(null)
    val videoSearchError: StateFlow<String?> = _videoSearchError.asStateFlow()

    private val _shortsFeed = MutableStateFlow<List<FeedItem>>(emptyList())
    val shortsFeed: StateFlow<List<FeedItem>> = _shortsFeed.asStateFlow()

    private val _musicFeed = MutableStateFlow<List<FeedItem>>(getPublicAudioStreams())
    val musicFeed: StateFlow<List<FeedItem>> = _musicFeed.asStateFlow()

    private val _currentWebUrl = MutableStateFlow("https://m.youtube.com")
    val currentWebUrl: StateFlow<String> = _currentWebUrl.asStateFlow()

    private val _isDarkTheme = MutableStateFlow(repository.getIsDarkTheme())
    val isDarkTheme: StateFlow<Boolean> = _isDarkTheme.asStateFlow()

    private val _autoSaveToGallery = MutableStateFlow(repository.getAutoSaveToGallery())
    val autoSaveToGallery: StateFlow<Boolean> = _autoSaveToGallery.asStateFlow()

    private val _resumeEnabled = MutableStateFlow(repository.getResumeEnabled())
    val resumeEnabled: StateFlow<Boolean> = _resumeEnabled.asStateFlow()

    private val _wifiOnly = MutableStateFlow(repository.getWifiOnly())
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _notificationsEnabled = MutableStateFlow(repository.getNotificationsEnabled())
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    fun setDarkTheme(isDark: Boolean) {
        _isDarkTheme.value = isDark
        repository.setIsDarkTheme(isDark)
    }

    fun setAutoSaveToGallery(enabled: Boolean) {
        _autoSaveToGallery.value = enabled
        repository.setAutoSaveToGallery(enabled)
    }

    fun setResumeEnabled(enabled: Boolean) {
        _resumeEnabled.value = enabled
        repository.setResumeEnabled(enabled)
    }

    fun setWifiOnly(enabled: Boolean) {
        _wifiOnly.value = enabled
        repository.setWifiOnly(enabled)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        _notificationsEnabled.value = enabled
        repository.setNotificationsEnabled(enabled)
    }

    fun exportDownloadToGallery(download: DownloadEntity, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                repository.exportToPublicGallery(download)
            }
            onResult(ok)
        }
    }

    fun renameDownload(download: DownloadEntity, newTitle: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                repository.renameDownload(download, newTitle)
            }
            onResult(ok)
        }
    }

    fun updateDownloadDuration(id: Int, duration: String) {
        if (duration.isBlank() || duration == "--:--") return
        viewModelScope.launch(Dispatchers.IO) {
            repository.updateDuration(id, duration)
        }
    }

    fun setupVaultPasswords(primary: String, backup: String) {
        repository.setupVaultPasswords(primary, backup)
        _isVaultConfigured.value = true
    }

    fun verifyVaultPrimaryPassword(password: String): Boolean {
        return repository.verifyPrimaryPassword(password)
    }

    fun resetVaultPasswordWithBackup(backupPassword: String, newPrimary: String): Boolean {
        val ok = repository.resetPrimaryPasswordWithBackup(backupPassword, newPrimary)
        if (ok) {
            _isVaultConfigured.value = repository.isVaultPasswordSet()
        }
        return ok
    }

    fun hideToPrivateVault(download: DownloadEntity, onResult: (VaultHideResult) -> Unit = {}) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.hideToPrivateVault(download)
            }
            onResult(result)
        }
    }

    fun finalizeHideAfterDeleteConsent(
        download: DownloadEntity,
        stagedVaultPath: String,
        pendingUris: List<Uri>,
        pendingDiskPaths: List<String>,
        onResult: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                repository.finalizeHideAfterDeleteConsent(
                    download = download,
                    stagedVaultPath = stagedVaultPath,
                    pendingUris = pendingUris,
                    pendingDiskPaths = pendingDiskPaths
                )
            }
            onResult(ok)
        }
    }

    fun abortPendingVaultHide(stagedVaultPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.abortPendingVaultHide(stagedVaultPath)
        }
    }

    fun scanAndPurgeLeftoverGalleryCopies(
        privateItems: List<DownloadEntity>,
        onResult: (LeftoverGalleryScanResult) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repository.scanAndPurgeLeftoverGalleryCopies(privateItems)
            }
            onResult(result)
        }
    }

    fun finalizeLeftoverGalleryCleanup(
        uris: List<Uri>,
        diskPaths: List<String>,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.finalizeLeftoverGalleryCleanup(uris, diskPaths)
            }
            onComplete()
        }
    }

    fun unhideFromPrivateVault(download: DownloadEntity, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                repository.unhideFromPrivateVault(download)
            }
            onResult(ok)
        }
    }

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

    private var lastStartedKey: String = ""
    private var lastStartedTimeMs: Long = 0L

    fun startDownload(context: Context, formatOption: MediaFormatOption, customTitle: String? = null) {
        val dedupKey = "${formatOption.downloadUrl}|${formatOption.label}"
        val now = System.currentTimeMillis()
        if (dedupKey == lastStartedKey && (now - lastStartedTimeMs) < 1500L) {
            _isBottomSheetVisible.value = false
            return
        }
        lastStartedKey = dedupKey
        lastStartedTimeMs = now

        // Close sheet immediately on UI thread for zero-latency feel
        _isBottomSheetVisible.value = false

        val metadata = _parsedVideoMetadata.value
        val title = (customTitle ?: metadata?.title ?: "Velo Download")
            .trim()
            .ifBlank { "Velo Download" }
        val safeTitle = title.replace("[^a-zA-Z0-9._\\-]".toRegex(), "_").take(64)
        val ext = formatOption.ext.lowercase().ifBlank {
            if (formatOption.fileType == "Audio") "m4a" else "mp4"
        }
        val source = metadata?.sourceUrl ?: lastAnalyzedUrl
        val isShortItem = (metadata?.isShort == true || VideoStreamExtractor.isShortUrl(source)) &&
            formatOption.fileType == "Video"

        viewModelScope.launch(Dispatchers.IO) {
            val workDir = File(context.filesDir, "active_downloads").apply {
                if (!exists()) mkdirs()
            }
            val workingFile = File(workDir, "${safeTitle}_$now.$ext")

            val entity = DownloadEntity(
                title = title,
                sourceUrl = source,
                downloadUrl = formatOption.downloadUrl,
                audioStreamUrl = formatOption.audioStreamUrl,
                requestUserAgent = formatOption.requestUserAgent,
                filePath = workingFile.absolutePath,
                galleryUri = "",
                mimeType = formatOption.mimeType,
                totalSize = formatOption.sizeBytes.coerceAtLeast(0L),
                downloadedSize = 0L,
                progress = 1,
                speedText = "Starting...",
                status = "DOWNLOADING",
                errorMessage = "",
                supportsResume = true,
                isShort = isShortItem,
                formatLabel = formatOption.label,
                thumbnailUrl = metadata?.thumbnailUrl ?: "",
                mediaType = formatOption.fileType,
                duration = metadata?.duration ?: "--:--",
                timestamp = now
            )

            val insertedId = repository.insert(entity)
            repository.startDownload(insertedId)
        }
    }

    fun pauseDownload(downloadId: Int) {
        repository.pauseDownload(downloadId)
    }

    fun resumeDownload(downloadId: Int) {
        repository.resumeDownload(downloadId)
    }

    fun retryDownload(downloadId: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.resetForRetry(downloadId)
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

    fun searchRealTimeYouTube(query: String, shortsOnly: Boolean = false) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            _videoFeed.value = emptyList()
            _videoSearchError.value = null
            return
        }
        viewModelScope.launch {
            _isSearchingVideos.value = true
            _videoSearchError.value = null
            val found = VideoStreamExtractor.searchVideos(trimmed, shortsOnly)
            _videoFeed.value = found.map { r ->
                FeedItem(
                    id = r.id,
                    title = r.title,
                    channel = r.channel,
                    duration = r.duration,
                    views = r.views,
                    thumbnailUrl = r.thumbnailUrl,
                    mediaUrl = r.mediaUrl,
                    isShort = r.isShort
                )
            }
            if (found.isEmpty()) {
                _videoSearchError.value = "No videos found for \"$trimmed\". You can also paste any direct video link above."
            }
            _isSearchingVideos.value = false
        }
    }

    fun clearVideoSearch() {
        _videoFeed.value = emptyList()
        _videoSearchError.value = null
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

    private fun getPublicAudioStreams(): List<FeedItem> = emptyList()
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
