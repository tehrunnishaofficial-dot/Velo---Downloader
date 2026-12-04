package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.data.DownloadEntity
import com.example.data.DownloadRepository
import com.example.network.ExtractionResult
import com.example.network.MediaFormatOption
import com.example.network.VideoStreamExtractor
import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class DownloadService : Service() {

    private class HttpBlockedException(val code: Int, message: String) : IOException(message)
    private class DetectedHlsPlaylistException(val playlistUrl: String, val playlistBody: String) : IOException("HLS stream detected")

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeJobs = ConcurrentHashMap<Int, Job>()
    private val activeCallSets = ConcurrentHashMap<Int, MutableSet<Call>>()
    private val pausedIds = ConcurrentHashMap.newKeySet<Int>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Int>()
    private val completedIds = ConcurrentHashMap.newKeySet<Int>()
    private val maxReportedProgress = ConcurrentHashMap<Int, Int>()
    private val maxReportedBytes = ConcurrentHashMap<Int, Long>()

    private lateinit var repository: DownloadRepository
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private val okHttpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .cookieJar(VideoStreamExtractor.sharedCookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * Clean cookie-less OkHttpClient for native YouTube mobile (ANDROID* / IOS) googlevideo streams
     * so stray web session cookies never trigger HTTP 403 signature rejection.
     */
    private val noCookieOkHttpClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .build()
    }

    private fun clientForUrl(url: String): OkHttpClient =
        if (VideoStreamExtractor.isGoogleVideoNativeClientUrl(url)) noCookieOkHttpClient else okHttpClient

    companion object {
        const val CHANNEL_ID = "velo_download_channel"
        const val CHANNEL_NAME = "Media Downloader"
        const val NOTIFICATION_ID_BASE = 1000
        private const val STREAM_BUFFER_SIZE = 128 * 1024 // 128 KB for maximum throughput
        private const val GOOGLE_VIDEO_CHUNK_BYTES = 4L * 1024L * 1024L // 4 MB ExoPlayer-style chunks
        private const val MAX_MIRROR_FAILOVERS = 6
        private const val HLS_CONCURRENCY = 6

        const val ACTION_START_DOWNLOAD = "com.example.action.START_DOWNLOAD"
        const val ACTION_PAUSE_DOWNLOAD = "com.example.action.PAUSE_DOWNLOAD"
        const val ACTION_RESUME_DOWNLOAD = "com.example.action.RESUME_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.example.action.CANCEL_DOWNLOAD"
        const val EXTRA_DOWNLOAD_ID = "com.example.extra.DOWNLOAD_ID"
        const val EXTRA_FORCE_REFRESH = "com.example.extra.FORCE_REFRESH"
    }

    override fun onCreate() {
        super.onCreate()
        repository = DownloadRepository(applicationContext)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) {
            val action = intent.action
            val downloadId = intent.getIntExtra(EXTRA_DOWNLOAD_ID, -1)
            val forceRefresh = intent.getBooleanExtra(EXTRA_FORCE_REFRESH, false)
            if (downloadId != -1) {
                when (action) {
                    ACTION_START_DOWNLOAD, ACTION_RESUME_DOWNLOAD -> {
                        if (completedIds.contains(downloadId)) {
                            checkStopSelf()
                            return START_NOT_STICKY
                        }
                        startForegroundForService()
                        startDownloadTask(downloadId, forceRefresh = forceRefresh)
                    }
                    ACTION_PAUSE_DOWNLOAD -> {
                        pauseDownloadTask(downloadId)
                    }
                    ACTION_CANCEL_DOWNLOAD -> {
                        cancelDownloadTask(downloadId)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun registerCall(downloadId: Int, call: Call) {
        val set = activeCallSets.getOrPut(downloadId) {
            Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
        }
        set.add(call)
    }

    private fun unregisterCall(downloadId: Int, call: Call) {
        activeCallSets[downloadId]?.remove(call)
    }

    private fun cancelAllCalls(downloadId: Int) {
        activeCallSets.remove(downloadId)?.forEach { call ->
            try { call.cancel() } catch (_: Exception) {}
        }
    }

    private fun isWifiConnected(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Exception) {
            true
        }
    }

    private fun startForegroundForService() {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Velo Downloader")
            .setContentText("High-speed background download active")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID_BASE, notification, serviceType)
    }

    private fun acquireWakeLockIfNeeded() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VeloDownloader::DownloadWakeLock")
                    .apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(30 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLockIfIdle() {
        try {
            if (activeJobs.isEmpty() && wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun getWorkingDir(): File {
        return File(filesDir, "active_downloads").apply {
            if (!exists()) mkdirs()
        }
    }

    private suspend fun reportMonotonicProgress(
        downloadId: Int,
        title: String,
        downloadedBytes: Long,
        totalBytes: Long,
        candidateProgress: Int,
        status: String,
        speedText: String,
        notify: Boolean = true
    ) {
        if (completedIds.contains(downloadId)) return
        val clamped = candidateProgress.coerceIn(1, 99)
        val safeProgress = maxReportedProgress.merge(downloadId, clamped) { old, new -> maxOf(old, new) } ?: clamped
        val safeBytes = maxReportedBytes.merge(downloadId, downloadedBytes) { old, new -> maxOf(old, new) } ?: downloadedBytes
        val safeTotal = if (totalBytes > 0L) maxOf(totalBytes, safeBytes) else safeBytes

        repository.updateProgress(
            id = downloadId,
            downloadedSize = safeBytes,
            totalSize = safeTotal,
            progress = safeProgress,
            status = status,
            speedText = speedText
        )
        if (notify) {
            showProgressNotification(downloadId, title, safeProgress, speedText)
        }
    }

    private fun startDownloadTask(downloadId: Int, forceRefresh: Boolean = false) {
        if (completedIds.contains(downloadId)) return
        pausedIds.remove(downloadId)
        cancelledIds.remove(downloadId)
        if (activeJobs[downloadId]?.isActive == true) return

        acquireWakeLockIfNeeded()

        val job = serviceScope.launch {
            val initialDownload = repository.getDownloadByIdOneShot(downloadId)
            if (initialDownload == null || initialDownload.status == "COMPLETED") {
                if (initialDownload?.status == "COMPLETED") completedIds.add(downloadId)
                activeJobs.remove(downloadId)
                checkStopSelf()
                return@launch
            }
            var download: DownloadEntity = initialDownload

            // Seed monotonic counters from current persisted values (0 on fresh/retry, saved % on resume)
            maxReportedProgress[downloadId] = download.progress.coerceIn(0, 95)
            maxReportedBytes[downloadId] = download.downloadedSize.coerceAtLeast(0L)

            try {
                if (repository.getWifiOnly() && !isWifiConnected()) {
                    pausedIds.add(downloadId)
                    repository.updateStatus(downloadId, "PAUSED")
                    showPausedNotification(downloadId, download.title, download.progress)
                    return@launch
                }

                val hasHttpSource = download.sourceUrl.isNotBlank() &&
                    (download.sourceUrl.startsWith("http://") || download.sourceUrl.startsWith("https://"))

                if (!hasHttpSource && (download.downloadUrl.isBlank() ||
                        (!download.downloadUrl.startsWith("http://") && !download.downloadUrl.startsWith("https://")))
                ) {
                    throw IOException("Invalid stream URL")
                }

                // Immediately show active state
                reportMonotonicProgress(
                    downloadId = downloadId,
                    title = download.title,
                    downloadedBytes = download.downloadedSize,
                    totalBytes = download.totalSize,
                    candidateProgress = download.progress.coerceAtLeast(1),
                    status = "DOWNLOADING",
                    speedText = if (download.downloadedSize > 0 && !forceRefresh) "Resuming..." else "Connecting..."
                )

                val triedUrls = mutableSetOf<String>()
                val triedClients = mutableSetOf<String>()
                val fallbackQueue = ArrayDeque<MediaFormatOption>()
                var fetchedFallbackRounds = 0

                // On manual Retry or expired signed URL, skip the stale/blocked URL immediately!
                val urlExpired = VideoStreamExtractor.isStreamUrlExpired(download.downloadUrl) ||
                    (download.audioStreamUrl.startsWith("http") && VideoStreamExtractor.isStreamUrlExpired(download.audioStreamUrl))
                if (hasHttpSource && (forceRefresh || urlExpired)) {
                    if (download.downloadUrl.isNotBlank()) {
                        triedUrls.add(download.downloadUrl)
                        if (forceRefresh) {
                            // Exclude the previously failed adaptive client first so Retry uses a fresh working route
                            triedClients.add(VideoStreamExtractor.detectClientKey(download.downloadUrl, download.requestUserAgent))
                        }
                    }
                    reportMonotonicProgress(
                        downloadId = downloadId,
                        title = download.title,
                        downloadedBytes = 0L,
                        totalBytes = download.totalSize,
                        candidateProgress = 1,
                        status = "DOWNLOADING",
                        speedText = "Fetching fresh link..."
                    )
                    val freshList = VideoStreamExtractor.extractFallbackOptions(
                        sourceUrl = download.sourceUrl,
                        mediaType = download.mediaType,
                        preferredLabel = download.formatLabel,
                        excludedClients = triedClients,
                        excludedUrls = triedUrls
                    )
                    fetchedFallbackRounds++
                    if (freshList.isNotEmpty()) {
                        fallbackQueue.addAll(freshList)
                        val firstFresh = fallbackQueue.removeFirst()
                        cleanupTempPartsOnly(downloadId)
                        download = applyFallbackCandidate(download, firstFresh, resetProgress = true)
                    }
                }

                var failoversUsed = 0
                while (true) {
                    ensureNotPausedOrCancelled(downloadId)
                    triedUrls.add(download.downloadUrl)
                    val currentClient = VideoStreamExtractor.detectClientKey(download.downloadUrl, download.requestUserAgent)

                    try {
                        executeRealDownload(download)
                        break // Success!
                    } catch (blocked: HttpBlockedException) {
                        if (completedIds.contains(downloadId) || !hasHttpSource || failoversUsed >= MAX_MIRROR_FAILOVERS) {
                            throw blocked
                        }
                        ensureNotPausedOrCancelled(downloadId)
                        failoversUsed++

                        // Record blocked client so we NEVER loop back onto the same broken adaptive client
                        triedClients.add(currentClient)
                        if (download.audioStreamUrl.startsWith("http")) {
                            triedUrls.add(download.audioStreamUrl)
                            triedClients.add(VideoStreamExtractor.detectClientKey(download.audioStreamUrl, download.requestUserAgent))
                        }

                        if (fallbackQueue.isEmpty() && fetchedFallbackRounds < 2) {
                            reportMonotonicProgress(
                                downloadId = downloadId,
                                title = download.title,
                                downloadedBytes = maxReportedBytes[downloadId] ?: 0L,
                                totalBytes = download.totalSize,
                                candidateProgress = maxReportedProgress[downloadId] ?: 1,
                                status = "DOWNLOADING",
                                speedText = "Optimizing stream..."
                            )
                            val excluded = if (fetchedFallbackRounds == 0) triedClients.toSet() else emptySet()
                            val discovered = VideoStreamExtractor.extractFallbackOptions(
                                sourceUrl = download.sourceUrl,
                                mediaType = download.mediaType,
                                preferredLabel = download.formatLabel,
                                excludedClients = excluded,
                                excludedUrls = triedUrls
                            )
                            fetchedFallbackRounds++
                            for (opt in discovered) {
                                if (opt.downloadUrl !in triedUrls) {
                                    fallbackQueue.addLast(opt)
                                }
                            }
                        }

                        // Pull next untried verified candidate from ranked failover queue
                        var nextCandidate: MediaFormatOption? = null
                        while (fallbackQueue.isNotEmpty()) {
                            val cand = fallbackQueue.removeFirst()
                            if (cand.downloadUrl !in triedUrls) {
                                nextCandidate = cand
                                break
                            }
                        }

                        if (nextCandidate == null) {
                            throw blocked
                        }

                        val workDir = getWorkingDir()
                        val videoPart = File(workDir, "video_$downloadId.part")
                        val videoDoneMarker = File(workDir, "video_$downloadId.done")
                        val sameVideoStream = nextCandidate.downloadUrl == download.downloadUrl
                        val keepVideo = sameVideoStream &&
                            nextCandidate.audioStreamUrl.startsWith("http") &&
                            videoDoneMarker.exists() && videoPart.exists() && videoPart.length() > 0L

                        if (!keepVideo) {
                            cleanupTempPartsOnly(downloadId)
                            maxReportedBytes[downloadId] = 0L
                        } else {
                            try { File(workDir, "audio_$downloadId.part").delete() } catch (_: Exception) {}
                        }

                        download = applyFallbackCandidate(download, nextCandidate, resetProgress = !keepVideo)
                        reportMonotonicProgress(
                            downloadId = downloadId,
                            title = download.title,
                            downloadedBytes = if (keepVideo) videoPart.length() else 0L,
                            totalBytes = download.totalSize,
                            candidateProgress = maxReportedProgress[downloadId] ?: 1,
                            status = "DOWNLOADING",
                            speedText = "Connecting..."
                        )
                    }
                }
            } catch (_: CancellationException) {
                handlePauseOrCancelCleanup(downloadId, download)
            } catch (e: Exception) {
                if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId)) {
                    handlePauseOrCancelCleanup(downloadId, download)
                } else if (!completedIds.contains(downloadId)) {
                    e.printStackTrace()
                    val errMsg = formatFriendlyError(e)
                    repository.markFailed(downloadId, errMsg)
                    showFailedNotification(downloadId, download.title, errMsg)
                }
            } finally {
                cancelAllCalls(downloadId)
                activeJobs.remove(downloadId)
                checkStopSelf()
            }
        }
        activeJobs[downloadId] = job
    }

    private suspend fun applyFallbackCandidate(
        current: DownloadEntity,
        picked: MediaFormatOption,
        resetProgress: Boolean
    ): DownloadEntity {
        val resolvedMime = picked.mimeType.substringBefore(";").trim().ifBlank { current.mimeType }
        val resolvedLabel = picked.label.ifBlank { current.formatLabel }
        val resolvedSize = if (picked.sizeBytes > 0L) picked.sizeBytes else current.totalSize
        repository.updateStreamFallback(
            id = current.id,
            downloadUrl = picked.downloadUrl,
            audioStreamUrl = picked.audioStreamUrl,
            requestUserAgent = picked.requestUserAgent,
            mimeType = resolvedMime,
            formatLabel = resolvedLabel,
            totalSize = resolvedSize,
            resetProgress = resetProgress
        )
        return current.copy(
            downloadUrl = picked.downloadUrl,
            audioStreamUrl = picked.audioStreamUrl,
            requestUserAgent = picked.requestUserAgent,
            mimeType = resolvedMime,
            formatLabel = resolvedLabel,
            totalSize = resolvedSize,
            downloadedSize = if (resetProgress) 0L else current.downloadedSize
        )
    }

    private fun formatFriendlyError(e: Exception): String {
        val raw = e.message?.trim().orEmpty()
        return when {
            e is HttpBlockedException && e.code == 403 -> "Stream restricted — tap Retry"
            e is HttpBlockedException && e.code == 410 -> "Link expired — tap Retry"
            e is HttpBlockedException && e.code == 429 -> "Rate limited — retry shortly"
            raw.contains("Unable to resolve host", ignoreCase = true) ||
                raw.contains("No address associated", ignoreCase = true) -> "No internet connection"
            raw.contains("timeout", ignoreCase = true) -> "Connection timed out"
            raw.isNotBlank() -> raw.take(48)
            else -> "Download failed — tap Retry"
        }
    }

    private suspend fun handlePauseOrCancelCleanup(downloadId: Int, download: DownloadEntity) {
        if (completedIds.contains(downloadId)) return
        if (pausedIds.contains(downloadId)) {
            val latest = repository.getDownloadByIdOneShot(downloadId)
            if (latest?.status == "COMPLETED") {
                completedIds.add(downloadId)
                return
            }
            repository.updateStatus(downloadId, "PAUSED")
            showPausedNotification(
                downloadId = downloadId,
                title = latest?.title ?: download.title,
                progress = latest?.progress ?: download.progress
            )
        } else if (cancelledIds.contains(downloadId)) {
            maxReportedProgress.remove(downloadId)
            maxReportedBytes.remove(downloadId)
            cleanupTempParts(downloadId, download.filePath)
            repository.updateStatus(downloadId, "CANCELLED")
            notificationManager.cancel(NOTIFICATION_ID_BASE + downloadId)
        }
    }

    private fun pauseDownloadTask(downloadId: Int) {
        if (completedIds.contains(downloadId)) return
        pausedIds.add(downloadId)
        cancelAllCalls(downloadId)
        activeJobs.remove(downloadId)?.cancel()

        serviceScope.launch {
            val latest = repository.getDownloadByIdOneShot(downloadId)
            if (latest != null && latest.status != "COMPLETED") {
                repository.updateStatus(downloadId, "PAUSED")
                showPausedNotification(downloadId, latest.title, latest.progress)
            }
            checkStopSelf()
        }
    }

    private fun cancelDownloadTask(downloadId: Int) {
        if (completedIds.contains(downloadId)) return
        cancelledIds.add(downloadId)
        pausedIds.remove(downloadId)
        maxReportedProgress.remove(downloadId)
        maxReportedBytes.remove(downloadId)
        cancelAllCalls(downloadId)
        activeJobs.remove(downloadId)?.cancel()

        serviceScope.launch {
            val latest = repository.getDownloadByIdOneShot(downloadId)
            if (latest?.status != "COMPLETED") {
                cleanupTempParts(downloadId, latest?.filePath ?: "")
                repository.updateStatus(downloadId, "CANCELLED")
                notificationManager.cancel(NOTIFICATION_ID_BASE + downloadId)
            }
            checkStopSelf()
        }
    }

    private suspend fun executeRealDownload(download: DownloadEntity) {
        val workDir = getWorkingDir()
        val isExtractAudio = download.audioStreamUrl == VideoStreamExtractor.EXTRACT_AUDIO_FROM_VIDEO_MARKER
        val isVideo = !isExtractAudio &&
            !download.mediaType.equals("Audio", ignoreCase = true) &&
            (download.mediaType.equals("Video", ignoreCase = true) || download.mimeType.startsWith("video/"))
        var ext = download.filePath.substringAfterLast(".", if (isVideo) "mp4" else "m4a")
            .lowercase()
            .ifBlank { if (isVideo) "mp4" else "m4a" }
        var effectiveMime = download.mimeType
            .substringBefore(";")
            .trim()
            .ifBlank { if (isVideo) "video/mp4" else "audio/mp4" }
        val allowResume = repository.getResumeEnabled()

        val isHlsByUrlOrMime = VideoStreamExtractor.isHlsUrl(download.downloadUrl) ||
            download.mimeType.contains("mpegurl", ignoreCase = true)
        val hasSeparateHlsAudio = isHlsByUrlOrMime &&
            isVideo &&
            !isExtractAudio &&
            download.audioStreamUrl.startsWith("http") &&
            VideoStreamExtractor.isHlsUrl(download.audioStreamUrl)

        var finalReadyFile: File

        if (hasSeparateHlsAudio) {
            // Dual-HLS (e.g. YouTube iOS HLS video variant + separate #EXT-X-MEDIA audio playlist)
            val (videoHlsPair, audioHlsPair) = coroutineScope {
                val vDeferred = async(Dispatchers.IO) {
                    executeHlsDownload(
                        download = download.copy(audioStreamUrl = ""),
                        workDir = workDir,
                        preFetchedBody = null,
                        dirSuffix = "vid",
                        silentProgress = false
                    )
                }
                val aDeferred = async(Dispatchers.IO) {
                    executeHlsDownload(
                        download = download.copy(
                            downloadUrl = download.audioStreamUrl,
                            audioStreamUrl = "",
                            mediaType = "Audio"
                        ),
                        workDir = workDir,
                        preFetchedBody = null,
                        dirSuffix = "aud",
                        silentProgress = true
                    )
                }
                vDeferred.await() to aDeferred.await()
            }
            ensureNotPausedOrCancelled(download.id)
            val vFile = videoHlsPair.first
            val aFile = audioHlsPair.first
            val mergedHls = File(workDir, "hls_merged_${download.id}.mp4")
            if (mergedHls.exists()) mergedHls.delete()
            reportMonotonicProgress(
                downloadId = download.id,
                title = download.title,
                downloadedBytes = vFile.length() + aFile.length(),
                totalBytes = vFile.length() + aFile.length(),
                candidateProgress = 96,
                status = "MERGING",
                speedText = "Muxing HD audio..."
            )
            val muxOk = MediaMuxerHelper.muxVideoAndAudio(vFile, aFile, mergedHls)
            if (muxOk && mergedHls.exists() && mergedHls.length() > 0L) {
                try { vFile.delete() } catch (_: Exception) {}
                try { aFile.delete() } catch (_: Exception) {}
                finalReadyFile = mergedHls
                ext = "mp4"
                effectiveMime = "video/mp4"
            } else {
                try { aFile.delete() } catch (_: Exception) {}
                finalReadyFile = vFile
                ext = videoHlsPair.second
                effectiveMime = if (ext == "ts") "video/mp2t" else "video/mp4"
            }
        } else if (isHlsByUrlOrMime) {
            val (hlsFile, hlsExt) = executeHlsDownload(download, workDir, preFetchedBody = null)
            finalReadyFile = hlsFile
            ext = hlsExt
            effectiveMime = when (hlsExt) {
                "mp3" -> "audio/mpeg"
                "m4a" -> "audio/mp4"
                "aac" -> "audio/aac"
                "ogg", "opus" -> "audio/ogg"
                "webm" -> if (isVideo) "video/webm" else "audio/webm"
                "ts" -> "video/mp2t"
                else -> "video/mp4"
            }
        } else if (download.audioStreamUrl.isNotBlank() && !isExtractAudio) {
            // Download video & audio IN PARALLEL for up to 2x speed and ZERO backwards progress jumps!
            val videoPart = File(workDir, "video_${download.id}.part")
            val videoDone = File(workDir, "video_${download.id}.done")
            val audioPart = File(workDir, "audio_${download.id}.part")
            val audioDone = File(workDir, "audio_${download.id}.done")
            val mergedFile = File(workDir, "merged_${download.id}.mp4")

            val videoBytesAtomic = AtomicLong(if (allowResume && videoPart.exists()) videoPart.length() else 0L)
            val audioBytesAtomic = AtomicLong(if (allowResume && audioPart.exists()) audioPart.length() else 0L)
            val videoTotalAtomic = AtomicLong(0L)
            val audioTotalAtomic = AtomicLong(0L)
            val lastReportMs = AtomicLong(System.currentTimeMillis())
            val periodBytes = AtomicLong(0L)

            val onDelta: suspend (Long) -> Unit = { delta ->
                val acc = periodBytes.addAndGet(delta)
                val now = System.currentTimeMillis()
                val prev = lastReportMs.get()
                if (now - prev >= 250L && lastReportMs.compareAndSet(prev, now)) {
                    val bytesInWindow = periodBytes.getAndSet(0L)
                    val elapsedSec = ((now - prev).coerceAtLeast(1L)) / 1000.0
                    val speed = formatSpeed((bytesInWindow / elapsedSec).toLong())
                    val totalDl = videoBytesAtomic.get() + audioBytesAtomic.get()
                    val vTot = videoTotalAtomic.get()
                    val aTot = audioTotalAtomic.get()
                    val knownTot = when {
                        vTot > 0L && aTot > 0L -> vTot + aTot
                        download.totalSize > 0L -> maxOf(download.totalSize, totalDl)
                        vTot > 0L -> maxOf(vTot, totalDl)
                        else -> 0L
                    }
                    val pct = if (knownTot > 0L) {
                        ((totalDl * 93L) / knownTot).toInt().coerceIn(1, 93)
                    } else 1
                    reportMonotonicProgress(
                        downloadId = download.id,
                        title = download.title,
                        downloadedBytes = totalDl,
                        totalBytes = knownTot,
                        candidateProgress = pct,
                        status = "DOWNLOADING",
                        speedText = speed
                    )
                }
            }

            coroutineScope {
                val videoJob = async(Dispatchers.IO) {
                    if (videoDone.exists() && videoPart.exists() && videoPart.length() > 0L) {
                        videoTotalAtomic.set(videoPart.length())
                        videoBytesAtomic.set(videoPart.length())
                        videoPart.length()
                    } else {
                        val written = streamPartFast(
                            download = download,
                            url = download.downloadUrl,
                            partFile = videoPart,
                            allowResume = allowResume,
                            bytesCounter = videoBytesAtomic,
                            totalHolder = videoTotalAtomic,
                            onBytesDelta = onDelta
                        )
                        videoDone.writeText("ok")
                        written
                    }
                }
                val audioJob = async(Dispatchers.IO) {
                    if (audioDone.exists() && audioPart.exists() && audioPart.length() > 0L) {
                        audioTotalAtomic.set(audioPart.length())
                        audioBytesAtomic.set(audioPart.length())
                        audioPart.length()
                    } else {
                        val written = streamPartFast(
                            download = download,
                            url = download.audioStreamUrl,
                            partFile = audioPart,
                            allowResume = allowResume,
                            bytesCounter = audioBytesAtomic,
                            totalHolder = audioTotalAtomic,
                            onBytesDelta = onDelta
                        )
                        audioDone.writeText("ok")
                        written
                    }
                }
                videoJob.await()
                audioJob.await()
            }

            ensureNotPausedOrCancelled(download.id)

            val combinedBytes = videoPart.length() + audioPart.length()
            reportMonotonicProgress(
                downloadId = download.id,
                title = download.title,
                downloadedBytes = combinedBytes,
                totalBytes = combinedBytes,
                candidateProgress = 96,
                status = "MERGING",
                speedText = "Muxing HD audio..."
            )

            val muxSuccess = MediaMuxerHelper.muxVideoAndAudio(videoPart, audioPart, mergedFile)
            if (!muxSuccess || !mergedFile.exists() || mergedFile.length() <= 0L) {
                throw IOException("Failed to merge video and audio tracks")
            }

            try { videoPart.delete() } catch (_: Exception) {}
            try { audioPart.delete() } catch (_: Exception) {}
            try { videoDone.delete() } catch (_: Exception) {}
            try { audioDone.delete() } catch (_: Exception) {}
            finalReadyFile = mergedFile
            ext = "mp4"
            effectiveMime = "video/mp4"
        } else {
            val singlePart = File(workDir, "media_${download.id}.part")
            val bytesAtomic = AtomicLong(if (allowResume && singlePart.exists()) singlePart.length() else 0L)
            val totalAtomic = AtomicLong(download.totalSize.coerceAtLeast(0L))
            val lastReportMs = AtomicLong(System.currentTimeMillis())
            val periodBytes = AtomicLong(0L)

            val hlsFallback: Pair<File, String>? = try {
                streamPartFast(
                    download = download,
                    url = download.downloadUrl,
                    partFile = singlePart,
                    allowResume = allowResume,
                    bytesCounter = bytesAtomic,
                    totalHolder = totalAtomic,
                    detectHlsInline = true,
                    onBytesDelta = { delta ->
                        periodBytes.addAndGet(delta)
                        val now = System.currentTimeMillis()
                        val prev = lastReportMs.get()
                        if (now - prev >= 250L && lastReportMs.compareAndSet(prev, now)) {
                            val bytesInWindow = periodBytes.getAndSet(0L)
                            val elapsedSec = ((now - prev).coerceAtLeast(1L)) / 1000.0
                            val speed = formatSpeed((bytesInWindow / elapsedSec).toLong())
                            val dl = bytesAtomic.get()
                            val tot = totalAtomic.get()
                            val maxPct = if (isExtractAudio) 93 else 97
                            val pct = if (tot > 0L) {
                                ((dl * maxPct.toLong()) / tot).toInt().coerceIn(1, maxPct)
                            } else 1
                            reportMonotonicProgress(
                                downloadId = download.id,
                                title = download.title,
                                downloadedBytes = dl,
                                totalBytes = tot,
                                candidateProgress = pct,
                                status = "DOWNLOADING",
                                speedText = speed
                            )
                        }
                    }
                )
                null
            } catch (hls: DetectedHlsPlaylistException) {
                try { singlePart.delete() } catch (_: Exception) {}
                executeHlsDownload(
                    download.copy(downloadUrl = hls.playlistUrl),
                    workDir,
                    preFetchedBody = hls.playlistBody
                )
            }

            ensureNotPausedOrCancelled(download.id)

            if (hlsFallback != null) {
                finalReadyFile = hlsFallback.first
                ext = hlsFallback.second
                effectiveMime = when (ext) {
                    "mp3" -> "audio/mpeg"
                    "m4a" -> "audio/mp4"
                    "aac" -> "audio/aac"
                    "ogg", "opus" -> "audio/ogg"
                    "webm" -> if (isVideo) "video/webm" else "audio/webm"
                    "ts" -> "video/mp2t"
                    else -> "video/mp4"
                }
            } else {
                val stagingExt = if (isExtractAudio) "mp4" else ext
                val tempRenamed = File(workDir, "ready_${download.id}.$stagingExt")
                if (tempRenamed.exists()) tempRenamed.delete()
                if (!singlePart.renameTo(tempRenamed)) {
                    singlePart.copyTo(tempRenamed, overwrite = true)
                    singlePart.delete()
                }
                finalReadyFile = tempRenamed
            }
        }

        ensureNotPausedOrCancelled(download.id)

        // Losslessly extract audio track when user requested video-to-audio OR an Audio download arrived in a video container
        if (!isVideo && (isExtractAudio || ext == "mp4" || ext == "ts" || MediaMuxerHelper.hasVideoTrack(finalReadyFile))) {
            val rawSize = finalReadyFile.length()
            if (rawSize > 0L) {
                val needsExtract = isExtractAudio || MediaMuxerHelper.hasVideoTrack(finalReadyFile)
                if (needsExtract || ext == "ts") {
                    reportMonotonicProgress(
                        downloadId = download.id,
                        title = download.title,
                        downloadedBytes = rawSize,
                        totalBytes = rawSize,
                        candidateProgress = 96,
                        status = "MERGING",
                        speedText = "Extracting audio..."
                    )
                    val extracted = MediaMuxerHelper.extractAudioTrackToFile(
                        sourceVideoFile = finalReadyFile,
                        outputDir = workDir,
                        baseName = "audio_extracted_${download.id}"
                    )
                    if (extracted != null && extracted.first.exists() && extracted.first.length() > 0L) {
                        val (audioFile, audioExt, audioMime) = extracted
                        try { finalReadyFile.delete() } catch (_: Exception) {}
                        finalReadyFile = audioFile
                        ext = audioExt
                        effectiveMime = audioMime
                    } else if (isExtractAudio) {
                        throw IOException("No compatible audio track found in this video")
                    }
                } else if (ext == "mp4") {
                    // Audio-only MP4 container -> save as .m4a for universal Android music player compatibility
                    val m4aRenamed = File(workDir, "audio_only_${download.id}.m4a")
                    if (m4aRenamed.exists()) m4aRenamed.delete()
                    if (finalReadyFile.renameTo(m4aRenamed)) {
                        finalReadyFile = m4aRenamed
                        ext = "m4a"
                        effectiveMime = "audio/mp4"
                    }
                }
            }
        }

        ensureNotPausedOrCancelled(download.id)

        val finalSize = finalReadyFile.length()
        if (finalSize <= 0L) {
            throw IOException("Downloaded file is empty")
        }

        effectiveMime = effectiveMime.substringBefore(";").trim()
        val autoSaveGallery = repository.getAutoSaveToGallery()
        reportMonotonicProgress(
            downloadId = download.id,
            title = download.title,
            downloadedBytes = finalSize,
            totalBytes = finalSize,
            candidateProgress = 99,
            status = "DOWNLOADING",
            speedText = if (autoSaveGallery) {
                if (isVideo) "Saving to Gallery..." else "Saving to Music..."
            } else {
                "Finalizing..."
            },
            notify = false
        )

        val (savedUri, savedPath) = if (autoSaveGallery) {
            MediaMuxerHelper.saveToPublicGalleryOrMusic(
                context = applicationContext,
                sourceFile = finalReadyFile,
                displayTitle = download.title,
                ext = ext,
                mimeType = effectiveMime,
                isVideo = isVideo
            )
        } else {
            MediaMuxerHelper.saveToAppInternalStorage(
                context = applicationContext,
                sourceFile = finalReadyFile,
                displayTitle = download.title,
                ext = ext,
                isVideo = isVideo
            )
        }

        // Mark completed BEFORE anything else so no late progress/pause can ever revert it
        completedIds.add(download.id)
        maxReportedProgress.remove(download.id)
        maxReportedBytes.remove(download.id)

        repository.markCompleted(
            id = download.id,
            finalSize = finalSize,
            galleryUri = savedUri,
            filePath = savedPath
        )

        showCompletedNotification(download.id, download.title, !isVideo, autoSaveGallery)
    }

    private suspend fun streamPartFast(
        download: DownloadEntity,
        url: String,
        partFile: File,
        allowResume: Boolean,
        bytesCounter: AtomicLong,
        totalHolder: AtomicLong,
        detectHlsInline: Boolean = false,
        allowFreshRetryOn416: Boolean = true,
        allowNoRangeRetryOn403: Boolean = true,
        allowChunkedGoogleVideo: Boolean = true,
        onBytesDelta: suspend (Long) -> Unit
    ): Long {
        ensureNotPausedOrCancelled(download.id)

        // For googlevideo.com streams (YouTube / YouTube Music), proactively stream in ExoPlayer-style
        // bounded 4 MB Range chunks (with automatic &range=start-end&rn=N fallback) to prevent HTTP 403
        // on large adaptive files and eliminate single-connection bandwidth throttling!
        if (allowChunkedGoogleVideo &&
            VideoStreamExtractor.isGoogleVideoUrl(url) &&
            !VideoStreamExtractor.isHlsUrl(url)
        ) {
            return streamGoogleVideoChunked(
                download = download,
                url = url,
                partFile = partFile,
                allowResume = allowResume,
                bytesCounter = bytesCounter,
                totalHolder = totalHolder,
                detectHlsInline = detectHlsInline,
                onBytesDelta = onBytesDelta
            )
        }

        val userAgent = VideoStreamExtractor.resolveUserAgentForUrl(url, download.requestUserAgent)
        val existingBytes = if (allowResume && partFile.exists()) partFile.length() else {
            if (!allowResume && partFile.exists()) partFile.delete()
            0L
        }

        val reqBuilder = Request.Builder().url(url)
        VideoStreamExtractor.applyPlatformHeaders(
            builder = reqBuilder,
            url = url,
            userAgent = userAgent,
            refererUrl = download.sourceUrl
        )

        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        val call = clientForUrl(url).newCall(reqBuilder.build())
        registerCall(download.id, call)
        try {
            val response = call.execute()
            response.use { resp ->
                if ((resp.code == 403 || resp.code == 410) && existingBytes > 0L && allowNoRangeRetryOn403) {
                    partFile.delete()
                    bytesCounter.set(0L)
                    return streamPartFast(
                        download = download,
                        url = url,
                        partFile = partFile,
                        allowResume = false,
                        bytesCounter = bytesCounter,
                        totalHolder = totalHolder,
                        detectHlsInline = detectHlsInline,
                        allowFreshRetryOn416 = false,
                        allowNoRangeRetryOn403 = false,
                        allowChunkedGoogleVideo = false,
                        onBytesDelta = onBytesDelta
                    )
                }

                if (resp.code == 403 || resp.code == 410 || resp.code == 429) {
                    throw HttpBlockedException(resp.code, "HTTP ${resp.code}: ${resp.message.ifBlank { "Forbidden" }}")
                }

                if (resp.code == 416 && existingBytes > 0L) {
                    val contentRange = resp.header("Content-Range")
                    val rangeTotal = contentRange?.substringAfterLast("/")?.toLongOrNull() ?: -1L
                    if (rangeTotal > 0L && existingBytes >= rangeTotal) {
                        totalHolder.set(rangeTotal)
                        bytesCounter.set(existingBytes)
                        return existingBytes
                    }
                    if (allowFreshRetryOn416) {
                        partFile.delete()
                        bytesCounter.set(0L)
                        return streamPartFast(
                            download = download,
                            url = url,
                            partFile = partFile,
                            allowResume = false,
                            bytesCounter = bytesCounter,
                            totalHolder = totalHolder,
                            detectHlsInline = detectHlsInline,
                            allowFreshRetryOn416 = false,
                            allowNoRangeRetryOn403 = allowNoRangeRetryOn403,
                            onBytesDelta = onBytesDelta
                        )
                    }
                }

                if (!resp.isSuccessful && resp.code != 206) {
                    throw IOException("HTTP ${resp.code}: ${resp.message.ifBlank { "Stream unavailable" }}")
                }

                val contentType = resp.header("Content-Type")?.lowercase() ?: ""
                val body = resp.body ?: throw IOException("Empty response body")

                // Instant inline HLS detection without any extra blocking HEAD probe
                if (detectHlsInline && (contentType.contains("mpegurl") || resp.request.url.encodedPath.lowercase().endsWith(".m3u8"))) {
                    val text = body.string()
                    if (text.contains("#EXTM3U")) {
                        throw DetectedHlsPlaylistException(resp.request.url.toString(), text)
                    }
                }

                if (contentType.contains("text/html") && body.contentLength() in 1L..512_000L) {
                    throw HttpBlockedException(403, "Server returned HTML webpage instead of media stream")
                }

                val isPartial = resp.code == 206
                val acceptRanges = isPartial ||
                    resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                repository.updateSupportsResume(download.id, acceptRanges)

                val startingOffset = if (isPartial) existingBytes else 0L
                val partTotalBytes = if (isPartial) {
                    val rangeHeader = resp.header("Content-Range")
                    val totalFromHeader = rangeHeader?.substringAfterLast("/")?.toLongOrNull() ?: -1L
                    when {
                        totalFromHeader > 0L -> totalFromHeader
                        body.contentLength() > 0L -> existingBytes + body.contentLength()
                        else -> -1L
                    }
                } else {
                    body.contentLength()
                }

                if (partTotalBytes > 0L) {
                    totalHolder.set(partTotalBytes)
                }
                bytesCounter.set(startingOffset)

                var written = startingOffset
                body.byteStream().use { input ->
                    val buffer = ByteArray(STREAM_BUFFER_SIZE)
                    val firstRead = input.read(buffer)
                    if (firstRead <= 0) {
                        return written
                    }

                    // Check magic header on fresh single download for mislabeled .m3u8 playlists
                    if (detectHlsInline && startingOffset == 0L && firstRead >= 7) {
                        val prefix = String(buffer, 0, minOf(firstRead, 64), Charsets.UTF_8).trimStart()
                        if (prefix.startsWith("#EXTM3U")) {
                            val rest = input.readBytes()
                            val fullPlaylist = String(buffer, 0, firstRead, Charsets.UTF_8) + String(rest, Charsets.UTF_8)
                            throw DetectedHlsPlaylistException(resp.request.url.toString(), fullPlaylist)
                        }
                    }

                    FileOutputStream(partFile, isPartial).use { output ->
                        output.write(buffer, 0, firstRead)
                        written += firstRead
                        bytesCounter.set(written)
                        onBytesDelta(firstRead.toLong())

                        while (true) {
                            currentCoroutineContext().ensureActive()
                            ensureNotPausedOrCancelled(download.id)

                            val read = input.read(buffer)
                            if (read == -1) break

                            output.write(buffer, 0, read)
                            written += read
                            bytesCounter.set(written)
                            onBytesDelta(read.toLong())
                        }
                        output.flush()
                    }
                }

                if (partTotalBytes > 0L && written < partTotalBytes) {
                    throw IOException("Connection interrupted at ${formatSizeShort(written)} / ${formatSizeShort(partTotalBytes)}")
                }
                return written
            }
        } finally {
            unregisterCall(download.id, call)
        }
    }

    /**
     * ExoPlayer / NewPipe style chunked range downloader for YouTube googlevideo.com streams.
     * Bypasses HTTP 403 on large (>10 MB) unbounded GET requests and avoids bandwidth throttling.
     * Automatically negotiates: (1) HTTP `Range: bytes=s-e` header -> (2) YouTube `&range=s-e&rn=N`
     * query parameter -> (3) direct unbounded GET fallback before reporting HttpBlockedException.
     */
    private suspend fun streamGoogleVideoChunked(
        download: DownloadEntity,
        url: String,
        partFile: File,
        allowResume: Boolean,
        bytesCounter: AtomicLong,
        totalHolder: AtomicLong,
        detectHlsInline: Boolean,
        onBytesDelta: suspend (Long) -> Unit
    ): Long {
        val userAgent = VideoStreamExtractor.resolveUserAgentForUrl(url, download.requestUserAgent)
        val httpClient = clientForUrl(url)
        val urlClen = url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull() ?: -1L
        var knownTotal = if (urlClen > 0L) urlClen else -1L
        if (knownTotal > 0L) {
            totalHolder.set(knownTotal)
        }

        var offset = if (allowResume && partFile.exists()) partFile.length() else {
            if (partFile.exists()) partFile.delete()
            0L
        }
        if (knownTotal > 0L && offset >= knownTotal) {
            bytesCounter.set(offset)
            return offset
        }
        bytesCounter.set(offset)
        repository.updateSupportsResume(download.id, true)

        var useQueryRange = false
        var requestSeq = 0
        var triedUnboundedFallback = false
        val buffer = ByteArray(STREAM_BUFFER_SIZE)

        while (true) {
            currentCoroutineContext().ensureActive()
            ensureNotPausedOrCancelled(download.id)

            if (knownTotal > 0L && offset >= knownTotal) {
                return offset
            }

            val chunkEnd = if (knownTotal > 0L) {
                minOf(offset + GOOGLE_VIDEO_CHUNK_BYTES - 1L, knownTotal - 1L)
            } else {
                offset + GOOGLE_VIDEO_CHUNK_BYTES - 1L
            }
            val expectedChunkLen = (chunkEnd - offset + 1L).coerceAtLeast(1L)

            var chunkSucceeded = false
            var lastBlocked: HttpBlockedException? = null
            var lastIo: IOException? = null

            for (attempt in 0..2) {
                currentCoroutineContext().ensureActive()
                ensureNotPausedOrCancelled(download.id)

                val reqUrl = if (useQueryRange) {
                    VideoStreamExtractor.withGoogleVideoRangeQuery(url, offset, chunkEnd, requestSeq++)
                } else {
                    url
                }
                val reqBuilder = Request.Builder().url(reqUrl)
                VideoStreamExtractor.applyPlatformHeaders(
                    builder = reqBuilder,
                    url = reqUrl,
                    userAgent = userAgent,
                    refererUrl = download.sourceUrl
                )
                if (!useQueryRange) {
                    reqBuilder.header("Range", "bytes=$offset-$chunkEnd")
                }

                val call = httpClient.newCall(reqBuilder.build())
                registerCall(download.id, call)
                try {
                    call.execute().use { resp ->
                        if (resp.code == 416) {
                            val totalFromRange = resp.header("Content-Range")
                                ?.substringAfterLast("/")
                                ?.toLongOrNull() ?: -1L
                            if (offset > 0L && (totalFromRange <= 0L || offset >= totalFromRange)) {
                                if (totalFromRange > 0L) totalHolder.set(totalFromRange)
                                bytesCounter.set(offset)
                                return offset
                            }
                            // Stale oversized part file -> restart from 0
                            partFile.delete()
                            offset = 0L
                            bytesCounter.set(0L)
                            lastIo = IOException("HTTP 416 range reset")
                            return@use
                        }

                        if (resp.code == 403 || resp.code == 410 || resp.code == 429) {
                            lastBlocked = HttpBlockedException(
                                resp.code,
                                "HTTP ${resp.code}: ${resp.message.ifBlank { "Forbidden" }}"
                            )
                            // Toggle between header Range and YouTube native &range= query param on first 403!
                            useQueryRange = !useQueryRange
                            if (attempt < 2) delay(150L)
                            return@use
                        }

                        if (!resp.isSuccessful && resp.code != 206) {
                            lastIo = IOException("HTTP ${resp.code}: ${resp.message.ifBlank { "Stream unavailable" }}")
                            if (attempt < 2) delay(250L)
                            return@use
                        }

                        val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
                        val body = resp.body ?: throw IOException("Empty response body")

                        if (detectHlsInline && offset == 0L &&
                            (contentType.contains("mpegurl") || resp.request.url.encodedPath.lowercase().endsWith(".m3u8"))
                        ) {
                            val text = body.string()
                            if (text.contains("#EXTM3U")) {
                                throw DetectedHlsPlaylistException(resp.request.url.toString(), text)
                            }
                        }

                        if (contentType.contains("text/html") && body.contentLength() in 1L..512_000L) {
                            throw HttpBlockedException(403, "Server returned HTML webpage instead of media stream")
                        }

                        // Parse total file size if server returned 206 Content-Range
                        if (resp.code == 206) {
                            val totalFromHeader = resp.header("Content-Range")
                                ?.substringAfterLast("/")
                                ?.toLongOrNull() ?: -1L
                            if (totalFromHeader > 0L) {
                                knownTotal = totalFromHeader
                                totalHolder.set(totalFromHeader)
                            }
                        } else if (!useQueryRange && resp.code == 200) {
                            // Server ignored Range header and sent the full stream in one response!
                            val fullLen = body.contentLength()
                            if (fullLen > 0L) {
                                knownTotal = fullLen
                                totalHolder.set(fullLen)
                            }
                            var writtenFull = 0L
                            body.byteStream().use { input ->
                                FileOutputStream(partFile, false).use { output ->
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        ensureNotPausedOrCancelled(download.id)
                                        val r = input.read(buffer)
                                        if (r == -1) break
                                        output.write(buffer, 0, r)
                                        writtenFull += r
                                        bytesCounter.set(writtenFull)
                                        onBytesDelta(r.toLong())
                                    }
                                }
                            }
                            return writtenFull
                        }

                        var chunkWritten = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile, offset > 0L).use { output ->
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    ensureNotPausedOrCancelled(download.id)
                                    val r = input.read(buffer)
                                    if (r == -1) break
                                    if (detectHlsInline && offset == 0L && chunkWritten == 0L && r >= 7) {
                                        val prefix = String(buffer, 0, minOf(r, 64), Charsets.UTF_8).trimStart()
                                        if (prefix.startsWith("#EXTM3U")) {
                                            val rest = input.readBytes()
                                            throw DetectedHlsPlaylistException(
                                                resp.request.url.toString(),
                                                String(buffer, 0, r, Charsets.UTF_8) + String(rest, Charsets.UTF_8)
                                            )
                                        }
                                    }
                                    output.write(buffer, 0, r)
                                    chunkWritten += r
                                    offset += r
                                    bytesCounter.set(offset)
                                    onBytesDelta(r.toLong())
                                }
                            }
                        }

                        chunkSucceeded = true
                        // End-of-stream check for query-range mode or unknown total length
                        if (chunkWritten == 0L || (knownTotal <= 0L && chunkWritten < expectedChunkLen)) {
                            if (offset > 0L) {
                                totalHolder.set(offset)
                            }
                            return offset
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (hls: DetectedHlsPlaylistException) {
                    throw hls
                } catch (hb: HttpBlockedException) {
                    throw hb
                } catch (io: IOException) {
                    lastIo = io
                    if (attempt < 2) delay(300L)
                } finally {
                    unregisterCall(download.id, call)
                }

                if (chunkSucceeded) break
            }

            if (!chunkSucceeded) {
                if (lastBlocked != null && offset == 0L && !triedUnboundedFallback) {
                    triedUnboundedFallback = true
                    return streamPartFast(
                        download = download,
                        url = url,
                        partFile = partFile,
                        allowResume = false,
                        bytesCounter = bytesCounter,
                        totalHolder = totalHolder,
                        detectHlsInline = detectHlsInline,
                        allowFreshRetryOn416 = false,
                        allowNoRangeRetryOn403 = false,
                        allowChunkedGoogleVideo = false,
                        onBytesDelta = onBytesDelta
                    )
                }
                throw lastBlocked ?: lastIo ?: IOException("Chunk transfer failed")
            }
        }
    }

    private data class HlsSegmentSpec(
        val index: Int,
        val url: String,
        val sequenceNumber: Long,
        val keyUri: String?,
        val ivHex: String?
    )

    private fun buildHlsRequest(url: String, userAgent: String, referer: String): Request {
        val builder = Request.Builder().url(url)
        VideoStreamExtractor.applyPlatformHeaders(
            builder = builder,
            url = url,
            userAgent = userAgent,
            refererUrl = referer
        )
        return builder.build()
    }

    private fun fetchUrlText(downloadId: Int, url: String, userAgent: String, referer: String): String {
        val call = clientForUrl(url).newCall(buildHlsRequest(url, userAgent, referer))
        registerCall(downloadId, call)
        try {
            val resp = call.execute()
            resp.use { r ->
                if (r.code == 403 || r.code == 410 || r.code == 429) {
                    throw HttpBlockedException(r.code, "HTTP ${r.code}: ${r.message.ifBlank { "Forbidden" }}")
                }
                if (!r.isSuccessful) {
                    throw IOException("HTTP ${r.code}: Playlist unavailable")
                }
                return r.body?.string() ?: throw IOException("Empty HLS playlist")
            }
        } finally {
            unregisterCall(downloadId, call)
        }
    }

    private fun fetchUrlBytesWithRetry(downloadId: Int, url: String, userAgent: String, referer: String): ByteArray {
        var lastErr: Exception? = null
        repeat(3) { attempt ->
            ensureNotPausedOrCancelled(downloadId)
            val call = clientForUrl(url).newCall(buildHlsRequest(url, userAgent, referer))
            registerCall(downloadId, call)
            try {
                val resp = call.execute()
                resp.use { r ->
                    if (r.code == 403 || r.code == 410 || r.code == 429) {
                        throw HttpBlockedException(r.code, "HTTP ${r.code}: ${r.message.ifBlank { "Forbidden" }}")
                    }
                    if (!r.isSuccessful) {
                        throw IOException("HTTP ${r.code}: Segment unavailable")
                    }
                    return r.body?.bytes() ?: throw IOException("Empty segment body")
                }
            } catch (blocked: HttpBlockedException) {
                throw blocked
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastErr = e
                if (attempt == 2) throw e
            } finally {
                unregisterCall(downloadId, call)
            }
        }
        throw lastErr ?: IOException("Segment download failed")
    }

    private suspend fun executeHlsDownload(
        download: DownloadEntity,
        workDir: File,
        preFetchedBody: String?,
        dirSuffix: String = "",
        silentProgress: Boolean = false
    ): Pair<File, String> {
        ensureNotPausedOrCancelled(download.id)
        val userAgent = VideoStreamExtractor.resolveUserAgentForUrl(download.downloadUrl, download.requestUserAgent)
        val referer = download.sourceUrl.ifBlank { download.downloadUrl }

        var mediaPlaylistUrl = download.downloadUrl
        var playlistText = preFetchedBody ?: fetchUrlText(download.id, mediaPlaylistUrl, userAgent, referer)

        // If master playlist, pick highest-bandwidth stream automatically
        if (playlistText.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            val baseHttpUrl = mediaPlaylistUrl.toHttpUrlOrNull()
            val lines = playlistText.lines()
            var bestBandwidth = -1L
            var bestVariantUrl: String? = null
            var i = 0
            while (i < lines.size) {
                val line = lines[i].trim()
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val bwMatch = Regex("BANDWIDTH=(\\d+)").find(line)
                    val bw = bwMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    var nextUrl: String? = null
                    var j = i + 1
                    while (j < lines.size) {
                        val candidate = lines[j].trim()
                        if (candidate.isNotEmpty() && !candidate.startsWith("#")) {
                            nextUrl = candidate
                            break
                        }
                        j++
                    }
                    if (nextUrl != null) {
                        val resolved = baseHttpUrl?.resolve(nextUrl)?.toString() ?: nextUrl
                        if (bw >= bestBandwidth || bestVariantUrl == null) {
                            bestBandwidth = bw
                            bestVariantUrl = resolved
                        }
                    }
                    i = j
                }
                i++
            }
            if (bestVariantUrl != null) {
                mediaPlaylistUrl = bestVariantUrl
                playlistText = fetchUrlText(download.id, mediaPlaylistUrl, userAgent, referer)
            }
        }

        val mediaBaseUrl = mediaPlaylistUrl.toHttpUrlOrNull()
        var initMapUrl: String? = null
        var mediaSeq = 0L
        var currentKeyUri: String? = null
        var currentIvHex: String? = null
        val segments = mutableListOf<HlsSegmentSpec>()

        for (rawLine in playlistText.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSeq = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    if (!uri.isNullOrBlank()) {
                        initMapUrl = mediaBaseUrl?.resolve(uri)?.toString() ?: uri
                    }
                }
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val method = Regex("METHOD=([^,\\s]+)").find(line)?.groupValues?.get(1)?.uppercase()
                    if (method == "NONE") {
                        currentKeyUri = null
                        currentIvHex = null
                    } else if (method == "AES-128") {
                        val keyRaw = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                        currentKeyUri = if (!keyRaw.isNullOrBlank()) {
                            mediaBaseUrl?.resolve(keyRaw)?.toString() ?: keyRaw
                        } else null
                        currentIvHex = Regex("IV=0[xX]([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)
                    }
                }
                !line.startsWith("#") -> {
                    val segUrl = mediaBaseUrl?.resolve(line)?.toString() ?: line
                    val idx = segments.size
                    segments.add(
                        HlsSegmentSpec(
                            index = idx,
                            url = segUrl,
                            sequenceNumber = mediaSeq + idx,
                            keyUri = currentKeyUri,
                            ivHex = currentIvHex
                        )
                    )
                }
            }
        }

        if (segments.isEmpty()) {
            throw IOException("HLS playlist contains no video segments")
        }

        val tag = if (dirSuffix.isBlank()) "${download.id}" else "${download.id}_$dirSuffix"
        val hlsDir = File(workDir, "hls_$tag").apply { if (!exists()) mkdirs() }
        val initFile = File(hlsDir, "init.seg")
        if (initMapUrl != null && (!initFile.exists() || initFile.length() <= 0L)) {
            val initBytes = fetchUrlBytesWithRetry(download.id, initMapUrl, userAgent, referer)
            initFile.writeBytes(initBytes)
        }

        val keyCache = ConcurrentHashMap<String, ByteArray>()
        val downloadedBytesAtomic = AtomicLong(if (initFile.exists()) initFile.length() else 0L)
        val completedCountAtomic = AtomicInteger(0)
        val totalSegments = segments.size

        // Count segments already completed from a previous paused session
        val pendingSegments = mutableListOf<HlsSegmentSpec>()
        for (seg in segments) {
            val f = File(hlsDir, String.format("seg_%05d.bin", seg.index))
            if (f.exists() && f.length() > 0L) {
                downloadedBytesAtomic.addAndGet(f.length())
                completedCountAtomic.incrementAndGet()
            } else {
                pendingSegments.add(seg)
            }
        }

        val lastUpdateMs = AtomicLong(System.currentTimeMillis())
        val periodBytes = AtomicLong(0L)
        val semaphore = Semaphore(HLS_CONCURRENCY)

        // Download up to 6 HLS segments in parallel for ultra-fast speeds!
        coroutineScope {
            pendingSegments.map { seg ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        ensureNotPausedOrCancelled(download.id)

                        val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
                        if (segFile.exists() && segFile.length() > 0L) return@withPermit

                        val rawBytes = fetchUrlBytesWithRetry(download.id, seg.url, userAgent, referer)
                        val finalBytes = if (!seg.keyUri.isNullOrBlank()) {
                            val keyBytes = keyCache[seg.keyUri] ?: run {
                                val fetched = fetchUrlBytesWithRetry(download.id, seg.keyUri, userAgent, referer)
                                keyCache.putIfAbsent(seg.keyUri, fetched) ?: fetched
                            }
                            decryptAes128(rawBytes, keyBytes, seg.ivHex, seg.sequenceNumber)
                        } else {
                            rawBytes
                        }

                        val tmpFile = File(hlsDir, String.format("seg_%05d.tmp", seg.index))
                        tmpFile.writeBytes(finalBytes)
                        if (segFile.exists()) segFile.delete()
                        if (!tmpFile.renameTo(segFile)) {
                            tmpFile.copyTo(segFile, overwrite = true)
                            tmpFile.delete()
                        }

                        val done = completedCountAtomic.incrementAndGet()
                        val dlTotal = downloadedBytesAtomic.addAndGet(finalBytes.size.toLong())
                        periodBytes.addAndGet(finalBytes.size.toLong())

                        val now = System.currentTimeMillis()
                        val prev = lastUpdateMs.get()
                        if (!silentProgress && (now - prev >= 250L || done == totalSegments) && lastUpdateMs.compareAndSet(prev, now)) {
                            val winBytes = periodBytes.getAndSet(0L)
                            val elapsedSec = ((now - prev).coerceAtLeast(1L)) / 1000.0
                            val speedText = formatSpeed((winBytes / elapsedSec).toLong())
                            val avgBytesPerSeg = (dlTotal / done.coerceAtLeast(1)).coerceAtLeast(1L)
                            val estTotal = maxOf(avgBytesPerSeg * totalSegments, download.totalSize, dlTotal)
                            val pct = ((done * 92) / totalSegments).coerceIn(1, 92)

                            reportMonotonicProgress(
                                downloadId = download.id,
                                title = download.title,
                                downloadedBytes = dlTotal,
                                totalBytes = estTotal,
                                candidateProgress = pct,
                                status = "DOWNLOADING",
                                speedText = "$speedText • $done/$totalSegments"
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        ensureNotPausedOrCancelled(download.id)

        return if (initMapUrl != null && initFile.exists()) {
            val mp4Out = File(workDir, "hls_ready_$tag.mp4")
            if (mp4Out.exists()) mp4Out.delete()
            FileOutputStream(mp4Out).use { out ->
                FileInputStream(initFile).use { inp -> inp.copyTo(out, STREAM_BUFFER_SIZE) }
                for (seg in segments) {
                    val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
                    if (segFile.exists()) {
                        FileInputStream(segFile).use { inp -> inp.copyTo(out, STREAM_BUFFER_SIZE) }
                    }
                }
            }
            hlsDir.deleteRecursively()
            Pair(mp4Out, "mp4")
        } else {
            val isAudioTarget = download.mediaType.equals("Audio", ignoreCase = true) ||
                download.audioStreamUrl == VideoStreamExtractor.EXTRACT_AUDIO_FROM_VIDEO_MARKER
            val firstSegPath = segments.firstOrNull()?.url?.substringBefore("?")?.substringBefore("#")?.lowercase().orEmpty()
            val firstSegFile = File(hlsDir, String.format("seg_%05d.bin", 0))
            val detectedRawAudioExt = if (isAudioTarget) {
                detectRawAudioSegmentExtension(firstSegPath, firstSegFile)
            } else {
                null
            }

            if (detectedRawAudioExt != null) {
                val audioOut = File(workDir, "hls_audio_$tag.$detectedRawAudioExt")
                if (audioOut.exists()) audioOut.delete()
                FileOutputStream(audioOut).use { out ->
                    for (seg in segments) {
                        val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
                        if (segFile.exists()) {
                            FileInputStream(segFile).use { inp -> inp.copyTo(out, STREAM_BUFFER_SIZE) }
                        }
                    }
                }
                hlsDir.deleteRecursively()
                return Pair(audioOut, detectedRawAudioExt)
            }

            val rawTs = File(workDir, "hls_raw_$tag.ts")
            if (rawTs.exists()) rawTs.delete()
            FileOutputStream(rawTs).use { out ->
                for (seg in segments) {
                    val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
                    if (segFile.exists()) {
                        FileInputStream(segFile).use { inp -> inp.copyTo(out, STREAM_BUFFER_SIZE) }
                    }
                }
            }
            hlsDir.deleteRecursively()

            if (isAudioTarget) {
                if (!silentProgress) {
                    reportMonotonicProgress(
                        downloadId = download.id,
                        title = download.title,
                        downloadedBytes = rawTs.length(),
                        totalBytes = rawTs.length(),
                        candidateProgress = 96,
                        status = "MERGING",
                        speedText = "Extracting audio..."
                    )
                }
                val extracted = MediaMuxerHelper.extractAudioTrackToFile(
                    sourceVideoFile = rawTs,
                    outputDir = workDir,
                    baseName = "hls_audio_$tag"
                )
                if (extracted != null && extracted.first.exists() && extracted.first.length() > 0L) {
                    try { rawTs.delete() } catch (_: Exception) {}
                    return Pair(extracted.first, extracted.second)
                }
            }

            if (!silentProgress) {
                reportMonotonicProgress(
                    downloadId = download.id,
                    title = download.title,
                    downloadedBytes = rawTs.length(),
                    totalBytes = rawTs.length(),
                    candidateProgress = 96,
                    status = "MERGING",
                    speedText = "Converting stream to MP4..."
                )
            }

            val mp4Out = File(workDir, "hls_ready_$tag.mp4")
            if (mp4Out.exists()) mp4Out.delete()
            val remuxed = MediaMuxerHelper.remuxTsToMp4(rawTs, mp4Out)
            if (remuxed && mp4Out.exists() && mp4Out.length() > 0L) {
                try { rawTs.delete() } catch (_: Exception) {}
                Pair(mp4Out, "mp4")
            } else {
                Pair(rawTs, "ts")
            }
        }
    }

    private fun detectRawAudioSegmentExtension(segmentPath: String, firstSegment: File): String? {
        when {
            segmentPath.endsWith(".mp3") -> return "mp3"
            segmentPath.endsWith(".ogg") || segmentPath.endsWith(".opus") -> return "ogg"
            segmentPath.endsWith(".aac") -> return "aac"
            segmentPath.endsWith(".m4a") -> return "m4a"
        }
        if (!firstSegment.exists() || firstSegment.length() < 4L) return null
        val head = ByteArray(4)
        val read = try {
            FileInputStream(firstSegment).use { it.read(head) }
        } catch (_: Exception) {
            return null
        }
        if (read < 4) return null
        val b0 = head[0].toInt() and 0xFF
        val b1 = head[1].toInt() and 0xFF
        val b2 = head[2].toInt() and 0xFF
        val b3 = head[3].toInt() and 0xFF
        // MPEG-TS sync byte 0x47 -> definitely TS container, not raw audio
        if (b0 == 0x47) return null
        // ID3 tag or MP3 frame sync (0xFF 0xFB / 0xF3 / 0xF2 / 0xFA)
        if ((b0 == 'I'.code && b1 == 'D'.code && b2 == '3'.code) ||
            (b0 == 0xFF && (b1 == 0xFB || b1 == 0xFA || b1 == 0xF3 || b1 == 0xF2))
        ) {
            return "mp3"
        }
        // Ogg / Opus container ("OggS")
        if (b0 == 'O'.code && b1 == 'g'.code && b2 == 'g'.code && b3 == 'S'.code) {
            return "ogg"
        }
        // ADTS AAC frame sync (0xFF 0xF1 / 0xF9)
        if (b0 == 0xFF && (b1 == 0xF1 || b1 == 0xF9)) {
            return "aac"
        }
        return null
    }

    private fun decryptAes128(data: ByteArray, keyBytes: ByteArray, ivHex: String?, sequenceNumber: Long): ByteArray {
        if (keyBytes.size != 16) return data
        val ivBytes = if (!ivHex.isNullOrBlank()) {
            val padded = ivHex.padStart(32, '0').takeLast(32)
            ByteArray(16) { idx -> padded.substring(idx * 2, idx * 2 + 2).toInt(16).toByte() }
        } else {
            ByteBuffer.allocate(16).apply {
                putLong(0L)
                putLong(sequenceNumber)
            }.array()
        }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(data)
    }

    private fun ensureNotPausedOrCancelled(downloadId: Int) {
        if (pausedIds.contains(downloadId) || cancelledIds.contains(downloadId)) {
            throw CancellationException("Download state changed")
        }
    }

    private fun cleanupTempPartsOnly(downloadId: Int) {
        val workDir = getWorkingDir()
        listOf(
            File(workDir, "media_$downloadId.part"),
            File(workDir, "video_$downloadId.part"),
            File(workDir, "video_$downloadId.done"),
            File(workDir, "audio_$downloadId.part"),
            File(workDir, "audio_$downloadId.done"),
            File(workDir, "merged_$downloadId.mp4"),
            File(workDir, "hls_merged_$downloadId.mp4"),
            File(workDir, "hls_raw_$downloadId.ts"),
            File(workDir, "hls_raw_${downloadId}_vid.ts"),
            File(workDir, "hls_raw_${downloadId}_aud.ts"),
            File(workDir, "hls_ready_$downloadId.mp4"),
            File(workDir, "hls_ready_${downloadId}_vid.mp4"),
            File(workDir, "hls_ready_${downloadId}_aud.mp4")
        ).forEach { file ->
            try {
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
        listOf("mp3", "m4a", "aac", "ogg", "opus").forEach { ext ->
            listOf(
                File(workDir, "hls_audio_$downloadId.$ext"),
                File(workDir, "hls_audio_${downloadId}_vid.$ext"),
                File(workDir, "hls_audio_${downloadId}_aud.$ext")
            ).forEach { file ->
                try {
                    if (file.exists()) file.delete()
                } catch (_: Exception) {
                }
            }
        }
        listOf(
            File(workDir, "hls_$downloadId"),
            File(workDir, "hls_${downloadId}_vid"),
            File(workDir, "hls_${downloadId}_aud")
        ).forEach { dir ->
            try {
                if (dir.exists()) dir.deleteRecursively()
            } catch (_: Exception) {
            }
        }
    }

    private fun cleanupTempParts(downloadId: Int, filePath: String) {
        cleanupTempPartsOnly(downloadId)
        if (filePath.isNotBlank()) {
            try {
                val f = File(filePath)
                if (f.exists()) f.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024 * 1024 -> String.format("%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024 -> String.format("%.0f KB/s", bytesPerSec / 1024.0)
            else -> "$bytesPerSec B/s"
        }
    }

    private fun formatSizeShort(bytes: Long): String = MediaMuxerHelper.formatByteSize(bytes)

    private fun showProgressNotification(downloadId: Int, title: String, progress: Int, speed: String) {
        val pauseIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_PAUSE_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            downloadId * 10 + 1,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            downloadId * 10 + 2,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val text = if (progress > 0) {
            if (speed.isNotBlank()) "$progress% • $speed" else "$progress%"
        } else {
            speed.ifBlank { "Downloading..." }
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_media_pause, "Pause", pausePendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
            .build()

        if (::repository.isInitialized && !repository.getNotificationsEnabled()) return
        notificationManager.notify(NOTIFICATION_ID_BASE + downloadId, notification)
    }

    private fun showPausedNotification(downloadId: Int, title: String, progress: Int) {
        val resumeIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_RESUME_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        val resumePendingIntent = PendingIntent.getService(
            this,
            downloadId * 10 + 3,
            resumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            downloadId * 10 + 4,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText("Paused at $progress% • Tap Resume to continue")
            .setSmallIcon(android.R.drawable.ic_media_pause)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .setOngoing(false)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_media_play, "Resume", resumePendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
            .build()

        if (::repository.isInitialized && !repository.getNotificationsEnabled()) return
        notificationManager.notify(NOTIFICATION_ID_BASE + downloadId, notification)
    }

    private fun showCompletedNotification(downloadId: Int, title: String, isAudio: Boolean, savedToGallery: Boolean) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            downloadId,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val target = when {
            !savedToGallery -> "Saved inside Velo App"
            isAudio -> "Saved to Music library"
            else -> "Saved directly to Gallery"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText("Download complete • $target")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        if (::repository.isInitialized && !repository.getNotificationsEnabled()) return
        notificationManager.notify(NOTIFICATION_ID_BASE + downloadId, notification)
    }

    private fun showFailedNotification(downloadId: Int, title: String, error: String) {
        val retryIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_START_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            putExtra(EXTRA_FORCE_REFRESH, true)
        }
        val retryPendingIntent = PendingIntent.getService(
            this,
            downloadId * 10 + 5,
            retryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Download failed: $title")
            .setContentText(error)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(android.R.drawable.ic_popup_sync, "Retry", retryPendingIntent)
            .build()

        if (::repository.isInitialized && !repository.getNotificationsEnabled()) return
        notificationManager.notify(NOTIFICATION_ID_BASE + downloadId, notification)
    }

    private fun checkStopSelf() {
        if (activeJobs.isEmpty()) {
            releaseWakeLockIfIdle()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress and controls for background media downloads"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseWakeLockIfIdle()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
