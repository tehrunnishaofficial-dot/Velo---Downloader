package com.example.data

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.service.DownloadService
import com.example.util.MediaMuxerHelper
import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest

class DownloadRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("velo_prefs", Context.MODE_PRIVATE)
    private val database = AppDatabase.getDatabase(context)
    private val downloadDao = database.downloadDao()

    val allDownloads: Flow<List<DownloadEntity>> = downloadDao.getAllDownloads()
    val privateDownloads: Flow<List<DownloadEntity>> = downloadDao.getPrivateDownloads()

    fun getIsDarkTheme(): Boolean = prefs.getBoolean("is_dark_theme", true)

    fun setIsDarkTheme(isDark: Boolean) {
        prefs.edit().putBoolean("is_dark_theme", isDark).apply()
    }

    // =========================================================================
    // PRIVATE VAULT PASSWORD & BACKUP RECOVERY SECURITY
    // =========================================================================

    fun isVaultPasswordSet(): Boolean {
        val primary = prefs.getString("vault_primary_hash", null)
        val backup = prefs.getString("vault_backup_hash", null)
        return !primary.isNullOrBlank() && !backup.isNullOrBlank()
    }

    fun setupVaultPasswords(primary: String, backup: String) {
        prefs.edit()
            .putString("vault_primary_hash", hashSecret(primary))
            .putString("vault_backup_hash", hashSecret(backup))
            .apply()
    }

    fun verifyPrimaryPassword(password: String): Boolean {
        val saved = prefs.getString("vault_primary_hash", null) ?: return false
        return saved == hashSecret(password)
    }

    fun verifyBackupPassword(backupPassword: String): Boolean {
        val saved = prefs.getString("vault_backup_hash", null) ?: return false
        return saved == hashSecret(backupPassword)
    }

    fun resetPrimaryPasswordWithBackup(backupPassword: String, newPrimary: String): Boolean {
        if (!verifyBackupPassword(backupPassword)) return false
        prefs.edit()
            .putString("vault_primary_hash", hashSecret(newPrimary))
            .apply()
        return true
    }

    private fun hashSecret(input: String): String {
        val salted = "velo_vault_v1::${input.trim()}"
        val bytes = MessageDigest.getInstance("SHA-256").digest(salted.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun hideToPrivateVault(download: DownloadEntity): Boolean {
        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
        val ext = download.filePath.substringAfterLast(".", if (isVideo) "mp4" else "m4a")
            .ifBlank { if (isVideo) "mp4" else "m4a" }
        val privatePath = MediaMuxerHelper.moveToPrivateVault(
            context = context,
            downloadId = download.id,
            galleryUri = download.galleryUri,
            filePath = download.filePath,
            ext = ext
        )
        return if (privatePath != null) {
            downloadDao.updatePrivacy(
                id = download.id,
                isPrivate = true,
                galleryUri = "",
                filePath = privatePath
            )
            true
        } else {
            false
        }
    }

    suspend fun unhideFromPrivateVault(download: DownloadEntity): Boolean {
        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
        val ext = download.filePath.substringAfterLast(".", if (isVideo) "mp4" else "m4a")
            .ifBlank { if (isVideo) "mp4" else "m4a" }
        val restored = MediaMuxerHelper.restoreFromPrivateVault(
            context = context,
            privateFilePath = download.filePath,
            displayTitle = download.title,
            ext = ext,
            mimeType = download.mimeType,
            isVideo = isVideo
        )
        return if (restored != null) {
            downloadDao.updatePrivacy(
                id = download.id,
                isPrivate = false,
                galleryUri = restored.first,
                filePath = restored.second
            )
            true
        } else {
            false
        }
    }

    // =========================================================================
    // DOWNLOAD DATABASE & FOREGROUND SERVICE OPERATIONS
    // =========================================================================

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
            java.io.File(activeDir, "hls_${download.id}").deleteRecursively()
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
