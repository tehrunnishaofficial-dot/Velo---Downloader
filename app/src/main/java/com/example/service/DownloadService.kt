package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.data.DownloadEntity
import com.example.data.DownloadRepository
import com.example.network.ExtractionResult
import com.example.network.VideoStreamExtractor
import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class DownloadService : Service() {

    private class HttpBlockedException(val code: Int, message: String) : IOException(message)

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeJobs = ConcurrentHashMap<Int, Job>()
    private val activeCalls = ConcurrentHashMap<Int, Call>()
    private val pausedIds = ConcurrentHashMap.newKeySet<Int>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Int>()

    private lateinit var repository: DownloadRepository
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "velo_download_channel"
        const val CHANNEL_NAME = "Media Downloader"
        const val NOTIFICATION_ID_BASE = 1000

        const val ACTION_START_DOWNLOAD = "com.example.action.START_DOWNLOAD"
        const val ACTION_PAUSE_DOWNLOAD = "com.example.action.PAUSE_DOWNLOAD"
        const val ACTION_RESUME_DOWNLOAD = "com.example.action.RESUME_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.example.action.CANCEL_DOWNLOAD"
        const val EXTRA_DOWNLOAD_ID = "com.example.extra.DOWNLOAD_ID"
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
            if (downloadId != -1) {
                when (action) {
                    ACTION_START_DOWNLOAD, ACTION_RESUME_DOWNLOAD -> {
                        startForegroundForService()
                        startDownloadTask(downloadId)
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

    private fun startForegroundForService() {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Velo Downloader")
            .setContentText("Downloading media in background...")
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

    private fun startDownloadTask(downloadId: Int) {
        pausedIds.remove(downloadId)
        cancelledIds.remove(downloadId)
        if (activeJobs.containsKey(downloadId)) return

        acquireWakeLockIfNeeded()

        val job = serviceScope.launch {
            var download = repository.getDownloadByIdOneShot(downloadId)
            if (download == null) {
                activeJobs.remove(downloadId)
                checkStopSelf()
                return@launch
            }

            try {
                if (download.downloadUrl.isBlank() ||
                    (!download.downloadUrl.startsWith("http://") && !download.downloadUrl.startsWith("https://"))
                ) {
                    throw IOException("Invalid stream URL")
                }

                repository.updateStatus(downloadId, "DOWNLOADING")
                showProgressNotification(
                    downloadId = downloadId,
                    title = download.title,
                    progress = download.progress.coerceIn(0, 99),
                    speed = if (download.downloadedSize > 0) "Resuming..." else "Connecting..."
                )

                try {
                    executeRealDownload(download)
                } catch (blocked: HttpBlockedException) {
                    // Automatic 403 / 410 mirror refresh from sourceUrl
                    if (download.sourceUrl.isNotBlank() &&
                        (download.sourceUrl.startsWith("http://") || download.sourceUrl.startsWith("https://"))
                    ) {
                        ensureNotPausedOrCancelled(downloadId)
                        repository.updateProgress(
                            id = downloadId,
                            downloadedSize = 0L,
                            totalSize = download.totalSize,
                            progress = 0,
                            status = "DOWNLOADING",
                            speedText = "Refreshing mirror..."
                        )
                        val refreshed = refreshBlockedStream(download)
                        if (refreshed != null) {
                            cleanupTempPartsOnly(downloadId)
                            download = refreshed
                            executeRealDownload(download)
                        } else {
                            throw blocked
                        }
                    } else {
                        throw blocked
                    }
                }
            } catch (_: CancellationException) {
                if (pausedIds.contains(downloadId)) {
                    val latest = repository.getDownloadByIdOneShot(downloadId)
                    repository.updateStatus(downloadId, "PAUSED")
                    showPausedNotification(
                        downloadId = downloadId,
                        title = latest?.title ?: download.title,
                        progress = latest?.progress ?: download.progress
                    )
                } else if (cancelledIds.contains(downloadId)) {
                    cleanupTempParts(downloadId, download.filePath)
                    repository.updateStatus(downloadId, "CANCELLED")
                    notificationManager.cancel(NOTIFICATION_ID_BASE + downloadId)
                }
            } catch (e: Exception) {
                when {
                    pausedIds.contains(downloadId) -> {
                        val latest = repository.getDownloadByIdOneShot(downloadId)
                        repository.updateStatus(downloadId, "PAUSED")
                        showPausedNotification(
                            downloadId = downloadId,
                            title = latest?.title ?: download.title,
                            progress = latest?.progress ?: download.progress
                        )
                    }
                    cancelledIds.contains(downloadId) -> {
                        cleanupTempParts(downloadId, download.filePath)
                        repository.updateStatus(downloadId, "CANCELLED")
                        notificationManager.cancel(NOTIFICATION_ID_BASE + downloadId)
                    }
                    else -> {
                        e.printStackTrace()
                        val errMsg = e.message?.takeIf { it.isNotBlank() } ?: "Download connection failed"
                        repository.markFailed(downloadId, errMsg)
                        showFailedNotification(downloadId, download.title, errMsg)
                    }
                }
            } finally {
                activeCalls.remove(downloadId)
                activeJobs.remove(downloadId)
                checkStopSelf()
            }
        }
        activeJobs[downloadId] = job
    }

    private suspend fun refreshBlockedStream(download: DownloadEntity): DownloadEntity? {
        return try {
            when (val res = VideoStreamExtractor.extract(download.sourceUrl)) {
                is ExtractionResult.Success -> {
                    val formats = res.metadata.formats
                    val sameType = formats.filter { it.fileType == download.mediaType }
                    val picked = sameType.firstOrNull {
                        it.label.equals(download.formatLabel, ignoreCase = true)
                    } ?: sameType.firstOrNull {
                        it.isCombined
                    } ?: sameType.firstOrNull() ?: formats.firstOrNull()

                    if (picked != null) {
                        repository.updateStreamUrls(
                            id = download.id,
                            downloadUrl = picked.downloadUrl,
                            audioStreamUrl = picked.audioStreamUrl,
                            requestUserAgent = picked.requestUserAgent
                        )
                        download.copy(
                            downloadUrl = picked.downloadUrl,
                            audioStreamUrl = picked.audioStreamUrl,
                            requestUserAgent = picked.requestUserAgent
                        )
                    } else null
                }
                is ExtractionResult.Error -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun pauseDownloadTask(downloadId: Int) {
        pausedIds.add(downloadId)
        activeCalls.remove(downloadId)?.cancel()
        activeJobs.remove(downloadId)?.cancel()

        serviceScope.launch {
            val latest = repository.getDownloadByIdOneShot(downloadId)
            repository.updateStatus(downloadId, "PAUSED")
            if (latest != null) {
                showPausedNotification(downloadId, latest.title, latest.progress)
            }
            checkStopSelf()
        }
    }

    private fun cancelDownloadTask(downloadId: Int) {
        cancelledIds.add(downloadId)
        pausedIds.remove(downloadId)
        activeCalls.remove(downloadId)?.cancel()
        activeJobs.remove(downloadId)?.cancel()

        serviceScope.launch {
            val latest = repository.getDownloadByIdOneShot(downloadId)
            cleanupTempParts(downloadId, latest?.filePath ?: "")
            repository.updateStatus(downloadId, "CANCELLED")
            notificationManager.cancel(NOTIFICATION_ID_BASE + downloadId)
            checkStopSelf()
        }
    }

    private suspend fun executeRealDownload(download: DownloadEntity) {
        val workDir = getWorkingDir()
        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
        var ext = download.filePath.substringAfterLast(".", if (isVideo) "mp4" else "m4a")
            .lowercase()
            .ifBlank { if (isVideo) "mp4" else "m4a" }
        var effectiveMime = download.mimeType

        val urlClean = download.downloadUrl.substringBefore("?").lowercase()
        val looksHlsByUrlOrMime = urlClean.endsWith(".m3u8") ||
            urlClean.endsWith(".m3u") ||
            download.downloadUrl.contains(".m3u8", ignoreCase = true) ||
            download.mimeType.contains("mpegurl", ignoreCase = true)

        val isHlsStream = if (looksHlsByUrlOrMime) {
            true
        } else if (download.audioStreamUrl.isBlank() &&
            !download.downloadUrl.contains("googlevideo.com", ignoreCase = true)
        ) {
            val ua = VideoStreamExtractor.resolveUserAgentForUrl(download.downloadUrl, download.requestUserAgent)
            val probe = VideoStreamExtractor.probeMediaUrl(download.downloadUrl, ua, download.sourceUrl)
            probe?.mimeType?.contains("mpegurl", ignoreCase = true) == true
        } else {
            false
        }

        val finalReadyFile: File

        if (isHlsStream) {
            val (hlsFile, hlsExt) = executeHlsDownload(download, workDir)
            finalReadyFile = hlsFile
            ext = hlsExt
            if (hlsExt == "ts") {
                effectiveMime = "video/mp2t"
            } else if (hlsExt == "mp4") {
                effectiveMime = "video/mp4"
            }
        } else if (download.audioStreamUrl.isNotBlank()) {
            val videoPart = File(workDir, "video_${download.id}.part")
            val audioPart = File(workDir, "audio_${download.id}.part")
            val mergedFile = File(workDir, "merged_${download.id}.mp4")

            val audioUa = VideoStreamExtractor.resolveUserAgentForUrl(download.audioStreamUrl, download.requestUserAgent)
            val audioProbe = VideoStreamExtractor.probeMediaUrl(download.audioStreamUrl, audioUa)
            val audioEstimatedTotal = (audioProbe?.contentLength ?: 0L).coerceAtLeast(0L)
            val knownCombinedTotal = download.totalSize.coerceAtLeast(0L)

            val videoWritten = streamWithRangeResume(
                download = download,
                url = download.downloadUrl,
                partFile = videoPart,
                baseDownloadedOffset = 0L,
                overrideKnownTotal = knownCombinedTotal
            )

            ensureNotPausedOrCancelled(download.id)

            val audioWritten = streamWithRangeResume(
                download = download,
                url = download.audioStreamUrl,
                partFile = audioPart,
                baseDownloadedOffset = videoWritten,
                overrideKnownTotal = if (knownCombinedTotal > 0) knownCombinedTotal else (videoWritten + audioEstimatedTotal)
            )

            ensureNotPausedOrCancelled(download.id)

            val combinedBytes = videoWritten + audioWritten
            repository.updateProgress(
                id = download.id,
                downloadedSize = combinedBytes,
                totalSize = combinedBytes,
                progress = 96,
                status = "MERGING",
                speedText = "Muxing audio..."
            )
            showProgressNotification(download.id, download.title, 96, "Combining video & audio...")

            val muxSuccess = MediaMuxerHelper.muxVideoAndAudio(videoPart, audioPart, mergedFile)
            if (!muxSuccess || !mergedFile.exists() || mergedFile.length() <= 0L) {
                throw IOException("Failed to merge video and audio tracks")
            }

            try { videoPart.delete() } catch (_: Exception) {}
            try { audioPart.delete() } catch (_: Exception) {}
            finalReadyFile = mergedFile
        } else {
            val singlePart = File(workDir, "media_${download.id}.part")
            streamWithRangeResume(
                download = download,
                url = download.downloadUrl,
                partFile = singlePart,
                baseDownloadedOffset = 0L,
                overrideKnownTotal = download.totalSize.coerceAtLeast(0L)
            )

            ensureNotPausedOrCancelled(download.id)

            val tempRenamed = File(workDir, "ready_${download.id}.$ext")
            if (tempRenamed.exists()) tempRenamed.delete()
            if (!singlePart.renameTo(tempRenamed)) {
                singlePart.copyTo(tempRenamed, overwrite = true)
                singlePart.delete()
            }
            finalReadyFile = tempRenamed
        }

        ensureNotPausedOrCancelled(download.id)

        val finalSize = finalReadyFile.length()
        val (galleryUri, savedPath) = MediaMuxerHelper.saveToPublicGalleryOrMusic(
            context = applicationContext,
            sourceFile = finalReadyFile,
            displayTitle = download.title,
            ext = ext,
            mimeType = effectiveMime,
            isVideo = isVideo
        )

        repository.markCompleted(
            id = download.id,
            finalSize = finalSize,
            galleryUri = galleryUri,
            filePath = savedPath
        )

        showCompletedNotification(download.id, download.title, !isVideo)
    }

    private data class HlsSegmentSpec(
        val index: Int,
        val url: String,
        val sequenceNumber: Long,
        val keyUri: String?,
        val ivHex: String?
    )

    private fun buildHlsRequest(url: String, userAgent: String, referer: String): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
        if (referer.startsWith("http") && !url.contains("googlevideo.com", ignoreCase = true)) {
            builder.header("Referer", referer)
            referer.toHttpUrlOrNull()?.let { r ->
                builder.header("Origin", "${r.scheme}://${r.host}")
            }
        }
        return builder.build()
    }

    private fun fetchUrlText(downloadId: Int, url: String, userAgent: String, referer: String): String {
        val call = okHttpClient.newCall(buildHlsRequest(url, userAgent, referer))
        activeCalls[downloadId] = call
        val resp = call.execute()
        resp.use { r ->
            if (r.code == 403 || r.code == 410) {
                throw HttpBlockedException(r.code, "HTTP ${r.code}: ${r.message.ifBlank { "Forbidden" }}")
            }
            if (!r.isSuccessful) {
                throw IOException("HTTP ${r.code}: Playlist unavailable")
            }
            return r.body?.string() ?: throw IOException("Empty HLS playlist")
        }
    }

    private fun fetchUrlBytes(downloadId: Int, url: String, userAgent: String, referer: String): ByteArray {
        val call = okHttpClient.newCall(buildHlsRequest(url, userAgent, referer))
        activeCalls[downloadId] = call
        val resp = call.execute()
        resp.use { r ->
            if (r.code == 403 || r.code == 410) {
                throw HttpBlockedException(r.code, "HTTP ${r.code}: ${r.message.ifBlank { "Forbidden" }}")
            }
            if (!r.isSuccessful) {
                throw IOException("HTTP ${r.code}: Segment unavailable")
            }
            return r.body?.bytes() ?: throw IOException("Empty segment body")
        }
    }

    private suspend fun executeHlsDownload(download: DownloadEntity, workDir: File): Pair<File, String> {
        ensureNotPausedOrCancelled(download.id)
        val userAgent = VideoStreamExtractor.resolveUserAgentForUrl(download.downloadUrl, download.requestUserAgent)
        val referer = download.sourceUrl.ifBlank { download.downloadUrl }

        var mediaPlaylistUrl = download.downloadUrl
        var playlistText = fetchUrlText(download.id, mediaPlaylistUrl, userAgent, referer)

        // If master playlist, select the highest-bandwidth stream automatically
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

        val hlsDir = File(workDir, "hls_${download.id}").apply { if (!exists()) mkdirs() }
        val initFile = File(hlsDir, "init.seg")
        if (initMapUrl != null && (!initFile.exists() || initFile.length() <= 0L)) {
            val initBytes = fetchUrlBytes(download.id, initMapUrl, userAgent, referer)
            initFile.writeBytes(initBytes)
        }

        val keyCache = mutableMapOf<String, ByteArray>()
        var downloadedBytes = if (initFile.exists()) initFile.length() else 0L
        var completedCount = 0
        val totalSegments = segments.size

        // Count segments already completed from a previous paused session
        for (seg in segments) {
            val f = File(hlsDir, String.format("seg_%05d.bin", seg.index))
            if (f.exists() && f.length() > 0L) {
                downloadedBytes += f.length()
                completedCount++
            }
        }

        var lastUpdateMillis = System.currentTimeMillis()
        var bytesInPeriod = 0L
        var speedText = ""

        for (seg in segments) {
            currentCoroutineContext().ensureActive()
            ensureNotPausedOrCancelled(download.id)

            val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
            if (segFile.exists() && segFile.length() > 0L) {
                continue
            }

            val rawBytes = fetchUrlBytes(download.id, seg.url, userAgent, referer)
            val finalBytes = if (!seg.keyUri.isNullOrBlank()) {
                val keyBytes = keyCache.getOrPut(seg.keyUri) {
                    fetchUrlBytes(download.id, seg.keyUri, userAgent, referer)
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

            completedCount++
            downloadedBytes += finalBytes.size
            bytesInPeriod += finalBytes.size

            val avgBytesPerSeg = (downloadedBytes / completedCount.coerceAtLeast(1)).coerceAtLeast(1L)
            val estimatedTotal = (avgBytesPerSeg * totalSegments)
                .coerceAtLeast(download.totalSize)
                .coerceAtLeast(downloadedBytes)
            val progressPct = ((completedCount * 90) / totalSegments).coerceIn(1, 90)

            val now = System.currentTimeMillis()
            if (now - lastUpdateMillis >= 450L || completedCount == totalSegments) {
                val elapsedSec = ((now - lastUpdateMillis).coerceAtLeast(1L)) / 1000.0
                speedText = formatSpeed((bytesInPeriod / elapsedSec).toLong())
                bytesInPeriod = 0L
                lastUpdateMillis = now

                repository.updateProgress(
                    id = download.id,
                    downloadedSize = downloadedBytes,
                    totalSize = estimatedTotal,
                    progress = progressPct,
                    status = "DOWNLOADING",
                    speedText = "$speedText • $completedCount/$totalSegments"
                )
                showProgressNotification(
                    downloadId = download.id,
                    title = download.title,
                    progress = progressPct,
                    speed = "$speedText ($completedCount/$totalSegments)"
                )
            }
        }

        ensureNotPausedOrCancelled(download.id)

        return if (initMapUrl != null && initFile.exists()) {
            // fMP4 HLS stream -> concatenate init + fragments directly into MP4
            val mp4Out = File(workDir, "hls_ready_${download.id}.mp4")
            if (mp4Out.exists()) mp4Out.delete()
            FileOutputStream(mp4Out).use { out ->
                FileInputStream(initFile).use { inp -> inp.copyTo(out, 32 * 1024) }
                for (seg in segments) {
                    val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
                    if (segFile.exists()) {
                        FileInputStream(segFile).use { inp -> inp.copyTo(out, 32 * 1024) }
                    }
                }
            }
            hlsDir.deleteRecursively()
            Pair(mp4Out, "mp4")
        } else {
            // MPEG-TS HLS stream -> concatenate and remux to MP4
            val rawTs = File(workDir, "hls_raw_${download.id}.ts")
            if (rawTs.exists()) rawTs.delete()
            FileOutputStream(rawTs).use { out ->
                for (seg in segments) {
                    val segFile = File(hlsDir, String.format("seg_%05d.bin", seg.index))
                    if (segFile.exists()) {
                        FileInputStream(segFile).use { inp -> inp.copyTo(out, 32 * 1024) }
                    }
                }
            }
            hlsDir.deleteRecursively()

            repository.updateProgress(
                id = download.id,
                downloadedSize = rawTs.length(),
                totalSize = rawTs.length(),
                progress = 95,
                status = "MERGING",
                speedText = "Converting stream to MP4..."
            )
            showProgressNotification(download.id, download.title, 95, "Converting HLS to MP4...")

            val mp4Out = File(workDir, "hls_ready_${download.id}.mp4")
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

    private suspend fun streamWithRangeResume(
        download: DownloadEntity,
        url: String,
        partFile: File,
        baseDownloadedOffset: Long,
        overrideKnownTotal: Long,
        allowFreshRetryOn416: Boolean = true,
        allowNoRangeRetryOn403: Boolean = true
    ): Long {
        ensureNotPausedOrCancelled(download.id)

        val userAgent = VideoStreamExtractor.resolveUserAgentForUrl(url, download.requestUserAgent)
        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")

        if (download.sourceUrl.startsWith("http") && !url.contains("googlevideo.com", ignoreCase = true)) {
            reqBuilder.header("Referer", download.sourceUrl)
            download.sourceUrl.toHttpUrlOrNull()?.let { r ->
                reqBuilder.header("Origin", "${r.scheme}://${r.host}")
            }
        }

        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        val call = okHttpClient.newCall(reqBuilder.build())
        activeCalls[download.id] = call

        val response = call.execute()
        response.use { resp ->
            if ((resp.code == 403 || resp.code == 410) && existingBytes > 0L && allowNoRangeRetryOn403) {
                partFile.delete()
                return streamWithRangeResume(
                    download = download,
                    url = url,
                    partFile = partFile,
                    baseDownloadedOffset = baseDownloadedOffset,
                    overrideKnownTotal = overrideKnownTotal,
                    allowFreshRetryOn416 = false,
                    allowNoRangeRetryOn403 = false
                )
            }

            if (resp.code == 403 || resp.code == 410) {
                throw HttpBlockedException(resp.code, "HTTP ${resp.code}: ${resp.message.ifBlank { "Forbidden" }}")
            }

            if (resp.code == 416 && existingBytes > 0L) {
                val contentRange = resp.header("Content-Range")
                val rangeTotal = contentRange?.substringAfterLast("/")?.toLongOrNull() ?: -1L
                if (rangeTotal > 0L && existingBytes >= rangeTotal) {
                    return existingBytes
                }
                if (allowFreshRetryOn416) {
                    partFile.delete()
                    return streamWithRangeResume(
                        download = download,
                        url = url,
                        partFile = partFile,
                        baseDownloadedOffset = baseDownloadedOffset,
                        overrideKnownTotal = overrideKnownTotal,
                        allowFreshRetryOn416 = false,
                        allowNoRangeRetryOn403 = allowNoRangeRetryOn403
                    )
                }
            }

            if (!resp.isSuccessful && resp.code != 206) {
                throw IOException("HTTP ${resp.code}: ${resp.message.ifBlank { "Stream unavailable" }}")
            }

            val body = resp.body ?: throw IOException("Empty response body")
            val isPartial = resp.code == 206
            val acceptRanges = isPartial ||
                resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            repository.updateSupportsResume(download.id, acceptRanges)

            val startingOffset: Long
            val partTotalBytes: Long
            if (isPartial) {
                startingOffset = existingBytes
                val rangeHeader = resp.header("Content-Range")
                val totalFromHeader = rangeHeader?.substringAfterLast("/")?.toLongOrNull() ?: -1L
                partTotalBytes = when {
                    totalFromHeader > 0L -> totalFromHeader
                    body.contentLength() > 0L -> existingBytes + body.contentLength()
                    else -> -1L
                }
            } else {
                startingOffset = 0L
                partTotalBytes = body.contentLength()
            }

            val effectiveCombinedTotal = when {
                overrideKnownTotal > 0L -> overrideKnownTotal
                partTotalBytes > 0L -> baseDownloadedOffset + partTotalBytes
                else -> -1L
            }

            var currentPartBytes = startingOffset
            var lastUpdateMillis = System.currentTimeMillis()
            var bytesInPeriod = 0L
            var speedText = ""

            body.byteStream().use { input ->
                FileOutputStream(partFile, isPartial).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        ensureNotPausedOrCancelled(download.id)

                        val read = input.read(buffer)
                        if (read == -1) break

                        output.write(buffer, 0, read)
                        currentPartBytes += read
                        bytesInPeriod += read

                        val now = System.currentTimeMillis()
                        if (now - lastUpdateMillis >= 500L) {
                            val elapsedSec = (now - lastUpdateMillis) / 1000.0
                            if (elapsedSec > 0) {
                                speedText = formatSpeed((bytesInPeriod / elapsedSec).toLong())
                            }
                            bytesInPeriod = 0L
                            lastUpdateMillis = now

                            val totalDownloadedSoFar = baseDownloadedOffset + currentPartBytes
                            val progressPct = if (effectiveCombinedTotal > 0L) {
                                val maxPct = if (download.audioStreamUrl.isNotBlank()) 95 else 99
                                ((totalDownloadedSoFar * maxPct) / effectiveCombinedTotal).toInt().coerceIn(0, maxPct)
                            } else {
                                0
                            }

                            repository.updateProgress(
                                id = download.id,
                                downloadedSize = totalDownloadedSoFar,
                                totalSize = effectiveCombinedTotal.coerceAtLeast(totalDownloadedSoFar),
                                progress = progressPct,
                                status = "DOWNLOADING",
                                speedText = speedText
                            )

                            showProgressNotification(
                                downloadId = download.id,
                                title = download.title,
                                progress = progressPct,
                                speed = speedText
                            )
                        }
                    }
                    output.flush()
                }
            }

            val finalDownloaded = baseDownloadedOffset + currentPartBytes
            val progressPct = if (download.audioStreamUrl.isNotBlank()) 95 else 99
            repository.updateProgress(
                id = download.id,
                downloadedSize = finalDownloaded,
                totalSize = effectiveCombinedTotal.coerceAtLeast(finalDownloaded),
                progress = progressPct,
                status = "DOWNLOADING",
                speedText = speedText
            )

            return currentPartBytes
        }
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
            File(workDir, "audio_$downloadId.part"),
            File(workDir, "merged_$downloadId.mp4"),
            File(workDir, "hls_raw_$downloadId.ts"),
            File(workDir, "hls_ready_$downloadId.mp4")
        ).forEach { file ->
            try {
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
        try {
            val hlsDir = File(workDir, "hls_$downloadId")
            if (hlsDir.exists()) hlsDir.deleteRecursively()
        } catch (_: Exception) {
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

        notificationManager.notify(NOTIFICATION_ID_BASE + downloadId, notification)
    }

    private fun showCompletedNotification(downloadId: Int, title: String, isAudio: Boolean) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            downloadId,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val target = if (isAudio) "Saved to Music library" else "Saved directly to Gallery"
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

        notificationManager.notify(NOTIFICATION_ID_BASE + downloadId, notification)
    }

    private fun showFailedNotification(downloadId: Int, title: String, error: String) {
        val retryIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_START_DOWNLOAD
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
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
