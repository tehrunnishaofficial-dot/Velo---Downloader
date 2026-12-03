package com.example.data

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.service.DownloadService
import kotlinx.coroutines.flow.Flow

class DownloadRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("velo_prefs", Context.MODE_PRIVATE)
    private val database = AppDatabase.getDatabase(context)
    private val downloadDao = database.downloadDao()

    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.getAllDownloads()

    fun getIsDarkTheme(): Boolean = prefs.getBoolean("is_dark_theme", true)

    fun setIsDarkTheme(isDark: Boolean) {
        prefs.edit().putBoolean("is_dark_theme", isDark).apply()
    }

    fun getDownloadById(id: Int): Flow<DownloadEntity?> = downloadDao.getDownloadById(id)

    suspend fun getDownloadByIdOneShot(id: Int): DownloadEntity? = downloadDao.getDownloadByIdOneShot(id)

    suspend fun insert(download: DownloadEntity): Int {
        return downloadDao.insertDownload(download).toInt()
    }

    suspend fun update(download: DownloadEntity) {
        downloadDao.updateDownload(download)
    }

    suspend fun updateProgress(
        id: Int,
        downloadedSize: Long,
        totalSize: Long,
        progress: Int,
        status: String,
        speedText: String = ""
    ) {
        downloadDao.updateProgress(id, downloadedSize, totalSize, progress, status, speedText)
    }

    suspend fun updateStatus(id: Int, status: String) {
        downloadDao.updateStatus(id, status)
    }

    suspend fun markFailed(id: Int, errorMessage: String) {
        downloadDao.markFailed(id, errorMessage)
    }

    suspend fun markCompleted(id: Int, finalSize: Long, galleryUri: String, filePath: String) {
        downloadDao.markCompleted(id, finalSize, galleryUri, filePath)
    }

    suspend fun updateSupportsResume(id: Int, supportsResume: Boolean) {
        downloadDao.updateSupportsResume(id, supportsResume)
    }

    suspend fun updateStreamUrls(
        id: Int,
        downloadUrl: String,
        audioStreamUrl: String,
        requestUserAgent: String
    ) {
        downloadDao.updateStreamUrls(id, downloadUrl, audioStreamUrl, requestUserAgent)
    }

    suspend fun delete(download: DownloadEntity) {
        cleanupLocalAndMediaFiles(download)
        downloadDao.deleteDownload(download)
    }

    suspend fun deleteById(id: Int) {
        downloadDao.getDownloadByIdOneShot(id)?.let { cleanupLocalAndMediaFiles(it) }
        downloadDao.deleteDownloadById(id)
    }

    private fun cleanupLocalAndMediaFiles(download: DownloadEntity) {
        try {
            if (download.galleryUri.startsWith("content://")) {
                context.contentResolver.delete(android.net.Uri.parse(download.galleryUri), null, null)
            }
        } catch (_: Exception) {
        }
        try {
            if (download.filePath.isNotBlank()) {
                val file = java.io.File(download.filePath)
                if (file.exists()) file.delete()
            }
        } catch (_: Exception) {
        }
        try {
            val activeDir = java.io.File(context.filesDir, "active_downloads")
            listOf(
                "media_${download.id}.part",
                "video_${download.id}.part",
                "audio_${download.id}.part",
                "merged_${download.id}.mp4"
            ).forEach { name ->
                val f = java.io.File(activeDir, name)
                if (f.exists()) f.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun startDownload(downloadId: Int) {
        dispatchServiceAction(DownloadService.ACTION_START_DOWNLOAD, downloadId, foreground = true)
    }

    fun pauseDownload(downloadId: Int) {
        dispatchServiceAction(DownloadService.ACTION_PAUSE_DOWNLOAD, downloadId, foreground = false)
    }

    fun resumeDownload(downloadId: Int) {
        dispatchServiceAction(DownloadService.ACTION_RESUME_DOWNLOAD, downloadId, foreground = true)
    }

    fun cancelDownload(downloadId: Int) {
        dispatchServiceAction(DownloadService.ACTION_CANCEL_DOWNLOAD, downloadId, foreground = false)
    }

    fun retryDownload(downloadId: Int) {
        dispatchServiceAction(DownloadService.ACTION_START_DOWNLOAD, downloadId, foreground = true)
    }

    private fun dispatchServiceAction(actionName: String, downloadId: Int, foreground: Boolean) {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = actionName
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, downloadId)
        }
        try {
            if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
