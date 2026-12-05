package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.service.DownloadService
import com.example.util.LeftoverGalleryScanResult
import com.example.util.MediaMuxerHelper
import com.example.util.PrivateVaultStorage
import com.example.util.VaultHideResult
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

    fun getAutoSaveToGallery(): Boolean = prefs.getBoolean("auto_save_gallery", true)

    fun setAutoSaveToGallery(enabled: Boolean) {
        prefs.edit().putBoolean("auto_save_gallery", enabled).apply()
    }

    fun getResumeEnabled(): Boolean = prefs.getBoolean("resume_enabled", true)

    fun setResumeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("resume_enabled", enabled).apply()
    }

    fun getWifiOnly(): Boolean = prefs.getBoolean("wifi_only", false)

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean("wifi_only", enabled).apply()
    }

    fun getNotificationsEnabled(): Boolean = prefs.getBoolean("notifications_enabled", true)

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("notifications_enabled", enabled).apply()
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

    suspend fun hideToPrivateVault(download: DownloadEntity): VaultHideResult {
        val result = PrivateVaultStorage.hideToPrivateVault(context = context, download = download)
        if (result is VaultHideResult.Hidden) {
            downloadDao.updatePrivacy(
                id = download.id,
                isPrivate = true,
                galleryUri = "",
                filePath = result.privateFilePath
            )
        }
        return result
    }

    suspend fun finalizeHideAfterDeleteConsent(
        download: DownloadEntity,
        stagedVaultPath: String,
        pendingUris: List<Uri>,
        pendingDiskPaths: List<String>
    ): Boolean {
        val fullyRemoved = PrivateVaultStorage.finalizeAfterDeleteConsent(
            context = context,
            downloadId = download.id,
            stagedVaultPath = stagedVaultPath,
            pendingUris = pendingUris,
            pendingDiskPaths = pendingDiskPaths
        )
        return if (fullyRemoved) {
            downloadDao.updatePrivacy(
                id = download.id,
                isPrivate = true,
                galleryUri = "",
                filePath = stagedVaultPath
            )
            true
        } else {
            PrivateVaultStorage.abortStagedHide(stagedVaultPath)
            false
        }
    }

    fun abortPendingVaultHide(stagedVaultPath: String) {
        PrivateVaultStorage.abortStagedHide(stagedVaultPath)
    }

    suspend fun scanAndPurgeLeftoverGalleryCopies(
        privateDownloads: List<DownloadEntity>
    ): LeftoverGalleryScanResult {
        val migrated = PrivateVaultStorage.migrateLegacyVaultFiles(context, privateDownloads)
        for ((id, newPath) in migrated) {
            downloadDao.updatePrivacy(
                id = id,
                isPrivate = true,
                galleryUri = "",
                filePath = newPath
            )
        }
        val refreshed = if (migrated.isNotEmpty()) {
            val pathMap = migrated.toMap()
            privateDownloads.map { item ->
                val updatedPath = pathMap[item.id]
                if (updatedPath != null) item.copy(filePath = updatedPath, galleryUri = "") else item
            }
        } else {
            privateDownloads
        }
        return PrivateVaultStorage.scanAndPurgeLeftoverPublicCopies(context, refreshed)
    }

    fun finalizeLeftoverGalleryCleanup(uris: List<Uri>, diskPaths: List<String>) {
        PrivateVaultStorage.finalizeLeftoverCleanup(context, uris, diskPaths)
    }

    suspend fun unhideFromPrivateVault(download: DownloadEntity): Boolean {
        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
        val ext = PrivateVaultStorage.resolveOriginalExtension(
            privateFilePath = download.filePath,
            mimeType = download.mimeType,
            isVideo = isVideo
        )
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

    suspend fun exportToPublicGallery(download: DownloadEntity): Boolean {
        if (MediaMuxerHelper.isSavedInPublicMediaStore(download.galleryUri)) return true
        val src = java.io.File(download.filePath)
        if (!src.exists() || src.length() <= 0L) return false
        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
        val ext = src.extension.lowercase().ifBlank { if (isVideo) "mp4" else "m4a" }
        val (newUri, newPath) = MediaMuxerHelper.saveToPublicGalleryOrMusic(
            context = context,
            sourceFile = src,
            displayTitle = download.title,
            ext = ext,
            mimeType = download.mimeType,
            isVideo = isVideo
        )
        downloadDao.updateMediaLocation(download.id, newUri, newPath)
        return true
    }

    suspend fun renameDownload(download: DownloadEntity, newTitle: String): Boolean {
        val trimmed = newTitle.trim()
        if (trimmed.isBlank()) return false
        val isVideo = download.mediaType == "Video" || download.mimeType.startsWith("video/")
        val defaultExt = download.mimeType.substringAfter("/", if (isVideo) "mp4" else "m4a")
            .lowercase()
            .ifBlank { if (isVideo) "mp4" else "m4a" }
        val baseWithoutExt = trimmed.removeSuffix(".$defaultExt")
            .removeSuffix(".${defaultExt.uppercase()}")
            .trim()
            .ifBlank { trimmed }
        val (newUri, newPath) = MediaMuxerHelper.renameMediaFile(
            context = context,
            galleryUri = download.galleryUri,
            filePath = download.filePath,
            newTitle = baseWithoutExt,
            defaultExt = defaultExt
        )
        downloadDao.renameDownload(
            id = download.id,
            title = baseWithoutExt,
            galleryUri = newUri,
            filePath = newPath
        )
        return true
    }

    suspend fun updateDuration(id: Int, duration: String) {
        downloadDao.updateDuration(id, duration)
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

    suspend fun resetForRetry(id: Int) {
        downloadDao.resetForRetry(id)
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

    suspend fun updateStreamFallback(
        id: Int,
        downloadUrl: String,
        audioStreamUrl: String,
        requestUserAgent: String,
        mimeType: String,
        formatLabel: String,
        totalSize: Long,
        resetProgress: Boolean
    ) {
        downloadDao.updateStreamFallback(
            id = id,
            downloadUrl = downloadUrl,
            audioStreamUrl = audioStreamUrl,
            requestUserAgent = requestUserAgent,
            mimeType = mimeType,
            formatLabel = formatLabel,
            totalSize = totalSize,
            resetProgress = if (resetProgress) 1 else 0
        )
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
                if (file.exists()) {
                    file.delete()
                    if (!PrivateVaultStorage.isVaultPath(download.filePath)) {
                        PrivateVaultStorage.refreshMediaStoreAfterDelete(context, listOf(download.filePath))
                    }
                }
            }
        } catch (_: Exception) {
        }
        PrivateVaultStorage.cancelDownloadNotification(context, download.id)
        try {
            val activeDir = java.io.File(context.filesDir, "active_downloads")
            listOf(
                "media_${download.id}.part",
                "video_${download.id}.part",
                "audio_${download.id}.part",
                "merged_${download.id}.mp4",
                "hls_raw_${download.id}.ts",
                "hls_ready_${download.id}.mp4"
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
        dispatchServiceAction(DownloadService.ACTION_START_DOWNLOAD, downloadId, foreground = true, forceRefresh = true)
    }

    private fun dispatchServiceAction(
        actionName: String,
        downloadId: Int,
        foreground: Boolean,
        forceRefresh: Boolean = false
    ) {
        val intent = Intent(context, DownloadService::class.java).apply {
            action = actionName
            putExtra(DownloadService.EXTRA_DOWNLOAD_ID, downloadId)
            if (forceRefresh) {
                putExtra(DownloadService.EXTRA_FORCE_REFRESH, true)
            }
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
