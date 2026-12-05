package com.example.util

import android.app.NotificationManager
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.DownloadEntity
import com.example.service.DownloadService
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Result of attempting to hide a media item exclusively inside Velo's Private Vault.
 * Guarantees we never report a video as "hidden" while a public Gallery copy still exists.
 */
sealed class VaultHideResult {
    data class Hidden(
        val privateFilePath: String,
        val removedPublicCount: Int
    ) : VaultHideResult()

    data class NeedsDeleteConsent(
        val intentSender: IntentSender,
        val stagedVaultPath: String,
        val pendingUris: List<Uri>,
        val pendingDiskPaths: List<String>
    ) : VaultHideResult()

    data class Failed(val reason: String) : VaultHideResult()
}

/**
 * Result of scanning public VeloDownloader folders for any leftover Gallery copies of already-hidden items.
 */
data class LeftoverGalleryScanResult(
    val autoDeletedCount: Int,
    val consentRequiredUris: List<Uri>,
    val consentDiskPaths: List<String>,
    val intentSender: IntentSender?
)

private data class PublicMediaMatch(
    val uri: Uri,
    val diskPath: String,
    val displayName: String,
    val sizeBytes: Long
)

object PrivateVaultStorage {
    const val VAULT_DIR_NAME = "private_vault"
    private const val VAULT_FILE_EXT = "vlt"
    private const val COPY_BUFFER_SIZE = 64 * 1024

    fun ensureVaultDir(context: Context): File {
        val dir = File(context.filesDir, VAULT_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            runCatching { nomedia.createNewFile() }
        }
        return dir
    }

    fun isVaultPath(path: String): Boolean {
        if (path.isBlank()) return false
        val normalized = path.replace('\\', '/').lowercase()
        return normalized.contains("/$VAULT_DIR_NAME/") || normalized.endsWith(".$VAULT_FILE_EXT")
    }

    /**
     * Recovers the original media extension encoded inside vault filenames (`vault_<id>_<ext>_<ts>.vlt`)
     * or falls back cleanly to legacy `.mp4` / MIME type mapping.
     */
    fun resolveOriginalExtension(privateFilePath: String, mimeType: String, isVideo: Boolean): String {
        val fileName = File(privateFilePath).name
        if (fileName.endsWith(".$VAULT_FILE_EXT", ignoreCase = true)) {
            val base = fileName.removeSuffix(".$VAULT_FILE_EXT")
            val parts = base.split("_")
            if (parts.size >= 4 && parts[0] == "vault") {
                val encodedExt = parts[2].lowercase().filter { it.isLetterOrDigit() }
                if (encodedExt.length in 2..5) return encodedExt
            }
        } else {
            val directExt = fileName.substringAfterLast(".", "").lowercase()
            if (directExt.length in 2..5 && directExt != VAULT_FILE_EXT) return directExt
        }

        val mime = mimeType.substringBefore(";").trim().lowercase()
        return when (mime) {
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "video/quicktime" -> "mov"
            "video/mp2t" -> "ts"
            "video/3gpp" -> "3gp"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
            "audio/aac" -> "aac"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/flac" -> "flac"
            "audio/webm" -> "webm"
            else -> if (isVideo) "mp4" else "m4a"
        }
    }

    /**
     * Moves a completed download into app-private `.vlt` vault storage (with `.nomedia`)
     * and removes EVERY public MediaStore row & physical disk copy so the file is completely
     * invisible outside Velo's Private Vault.
     *
     * On Android 10+ (API 29+) when system consent is required to delete a MediaStore row
     * (e.g. after reinstall or OEM gallery ownership), returns [VaultHideResult.NeedsDeleteConsent]
     * with an official [IntentSender] (using [MediaStore.createDeleteRequest] on API 30+).
     */
    fun hideToPrivateVault(
        context: Context,
        download: DownloadEntity
    ): VaultHideResult {
        val isVideo = download.mediaType.equals("Video", ignoreCase = true) ||
            download.mimeType.startsWith("video/", ignoreCase = true)
        val cleanExt = resolveSourceExtension(download, isVideo)
        val vaultDir = ensureVaultDir(context)
        val destFile = File(
            vaultDir,
            "vault_${download.id}_${cleanExt}_${System.currentTimeMillis()}.$VAULT_FILE_EXT"
        )

        val resolver = context.contentResolver
        val primaryUri = if (download.galleryUri.startsWith("content://")) {
            runCatching { Uri.parse(download.galleryUri) }.getOrNull()
        } else null

        // 1. Inspect primary MediaStore row BEFORE deleting anything
        val primaryMeta = if (primaryUri != null && MediaMuxerHelper.isSavedInPublicMediaStore(download.galleryUri)) {
            queryUriMetadata(context, primaryUri)
        } else null

        // 2. Copy file safely into private vault with byte-size verification
        var copied = false
        var expectedSize = primaryMeta?.sizeBytes?.takeIf { it > 0L } ?: -1L
        try {
            if (primaryUri != null) {
                if (expectedSize <= 0L) {
                    expectedSize = runCatching {
                        resolver.openAssetFileDescriptor(primaryUri, "r")?.use { it.length } ?: -1L
                    }.getOrDefault(-1L)
                }
                resolver.openInputStream(primaryUri)?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = COPY_BUFFER_SIZE)
                        output.fd.sync()
                    }
                    copied = destFile.exists() && destFile.length() > 0L
                }
            }
            if (!copied && download.filePath.isNotBlank()) {
                val src = File(download.filePath)
                if (src.exists() && src.isFile && src.length() > 0L) {
                    expectedSize = src.length()
                    FileInputStream(src).use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = COPY_BUFFER_SIZE)
                            output.fd.sync()
                        }
                    }
                    copied = destFile.exists() && destFile.length() > 0L
                }
            }
            if (!copied) {
                // Last-chance lookup in public VeloDownloader folders by title + size
                val fallbackMatch = findMatchingPublicRows(
                    context = context,
                    title = download.title,
                    exactDisplayName = null,
                    exactDiskPath = download.filePath.takeIf { it.isNotBlank() },
                    exactSizeBytes = download.downloadedSize.takeIf { it > 1024L } ?: download.totalSize
                ).firstOrNull()
                if (fallbackMatch != null) {
                    expectedSize = fallbackMatch.sizeBytes
                    resolver.openInputStream(fallbackMatch.uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            input.copyTo(output, bufferSize = COPY_BUFFER_SIZE)
                            output.fd.sync()
                        }
                        copied = destFile.exists() && destFile.length() > 0L
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            runCatching { if (destFile.exists()) destFile.delete() }
            return VaultHideResult.Failed("Could not copy file into Private Vault")
        }

        val copiedSize = destFile.length()
        if (!copied || copiedSize <= 0L || (expectedSize > 0L && copiedSize < expectedSize)) {
            runCatching { if (destFile.exists()) destFile.delete() }
            return VaultHideResult.Failed("Source file not found or incomplete")
        }

        // 3. Collect ALL public MediaStore URIs & physical disk paths representing this file
        val candidateUris = LinkedHashMap<String, Uri>()
        val candidateDiskPaths = LinkedHashSet<String>()

        if (primaryUri != null && MediaMuxerHelper.isSavedInPublicMediaStore(primaryUri.toString())) {
            val normalized = normalizeToExternalUri(primaryUri)
            candidateUris[normalized.toString()] = normalized
            if (primaryUri.toString() != normalized.toString()) {
                candidateUris[primaryUri.toString()] = primaryUri
            }
        }
        primaryMeta?.diskPath?.takeIf { it.isNotBlank() }?.let { candidateDiskPaths.add(it) }

        if (download.filePath.isNotBlank() && !isVaultPath(download.filePath)) {
            candidateDiskPaths.add(download.filePath)
        }

        val matchingRows = findMatchingPublicRows(
            context = context,
            title = download.title,
            exactDisplayName = primaryMeta?.displayName,
            exactDiskPath = primaryMeta?.diskPath ?: download.filePath.takeIf { it.isNotBlank() },
            exactSizeBytes = copiedSize
        )
        for (row in matchingRows) {
            val norm = normalizeToExternalUri(row.uri)
            candidateUris[norm.toString()] = norm
            if (row.diskPath.isNotBlank()) {
                candidateDiskPaths.add(row.diskPath)
            }
        }

        // Also check direct legacy public folder path for displayName if known
        primaryMeta?.displayName?.takeIf { it.isNotBlank() }?.let { dName ->
            val folders = listOf(
                Environment.DIRECTORY_MOVIES,
                Environment.DIRECTORY_MUSIC,
                Environment.DIRECTORY_DOWNLOADS
            )
            for (folder in folders) {
                @Suppress("DEPRECATION")
                val f = File(File(Environment.getExternalStoragePublicDirectory(folder), "VeloDownloader"), dName)
                if (f.exists()) candidateDiskPaths.add(f.absolutePath)
            }
        }

        // 4. Attempt silent permanent removal of all public MediaStore rows
        val remainingUris = mutableListOf<Uri>()
        val seenRemainingIds = HashSet<String>()
        var recoverableSender: IntentSender? = null
        var removedCount = 0

        for (uri in candidateUris.values) {
            val outcome = tryDeletePublicUriSilently(context, uri)
            when {
                outcome.deletedOrGone -> {
                    removedCount++
                }
                else -> {
                    val canonical = normalizeToExternalUri(uri)
                    val dedupId = canonical.toString()
                    if (isMediaStoreUriStillPresent(context, canonical) && seenRemainingIds.add(dedupId)) {
                        remainingUris.add(canonical)
                        if (recoverableSender == null && outcome.recoverableIntentSender != null) {
                            recoverableSender = outcome.recoverableIntentSender
                        }
                    }
                }
            }
        }

        // 5. Delete non-vault local & physical files (and legacy MediaStore _data rows)
        for (path in candidateDiskPaths) {
            deletePhysicalFileAndLegacyRow(context, path, destFile.absolutePath)
        }
        cleanupTempDownloadArtifacts(context, download.id)

        // 6. Re-verify if any remaining URI vanished once physical file was removed
        val stillPresentUris = remainingUris.filter { isMediaStoreUriStillPresent(context, it) }

        if (stillPresentUris.isNotEmpty()) {
            val consentSender = buildSystemDeleteConsentSender(context, stillPresentUris, recoverableSender)
            if (consentSender != null) {
                return VaultHideResult.NeedsDeleteConsent(
                    intentSender = consentSender,
                    stagedVaultPath = destFile.absolutePath,
                    pendingUris = stillPresentUris,
                    pendingDiskPaths = candidateDiskPaths.toList()
                )
            }
            // Could not get OS delete consent and public copy is STILL present — abort so user isn't misled!
            runCatching { if (destFile.exists()) destFile.delete() }
            return VaultHideResult.Failed("Android blocked removing this video from Gallery. Grant media permission and retry.")
        }

        // 7. Broadcast refresh to Gallery / MediaScanner & clear completed download notification
        refreshMediaStoreAfterDelete(context, candidateDiskPaths.toList())
        cancelDownloadNotification(context, download.id)

        return VaultHideResult.Hidden(
            privateFilePath = destFile.absolutePath,
            removedPublicCount = removedCount
        )
    }

    /**
     * Completes a hide operation after the user taps "Allow" on Android's system delete dialog.
     */
    fun finalizeAfterDeleteConsent(
        context: Context,
        downloadId: Int,
        stagedVaultPath: String,
        pendingUris: List<Uri>,
        pendingDiskPaths: List<String>
    ): Boolean {
        val vaultFile = File(stagedVaultPath)
        if (!vaultFile.exists() || vaultFile.length() <= 0L) return false

        // On API 29 RecoverableSecurityException grants temporary permission; execute delete again now
        for (uri in pendingUris) {
            if (isMediaStoreUriStillPresent(context, uri)) {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
        }

        for (path in pendingDiskPaths) {
            deletePhysicalFileAndLegacyRow(context, path, stagedVaultPath)
        }
        cleanupTempDownloadArtifacts(context, downloadId)
        refreshMediaStoreAfterDelete(context, pendingDiskPaths)
        cancelDownloadNotification(context, downloadId)

        // Confirm none of the public URIs are still visible in Gallery
        val anyRemaining = pendingUris.any { isMediaStoreUriStillPresent(context, it) }
        return !anyRemaining
    }

    fun abortStagedHide(stagedVaultPath: String) {
        if (stagedVaultPath.isBlank()) return
        runCatching {
            val f = File(stagedVaultPath)
            if (f.exists() && isVaultPath(f.absolutePath)) {
                f.delete()
            }
        }
    }

    /**
     * Finds and deletes any leftover public Gallery / Music / Downloads copies that match
     * already-hidden Private Vault files (fixes items hidden by earlier app versions or duplicates).
     */
    fun scanAndPurgeLeftoverPublicCopies(
        context: Context,
        privateDownloads: List<DownloadEntity>
    ): LeftoverGalleryScanResult {
        ensureVaultDir(context)
        if (privateDownloads.isEmpty()) {
            return LeftoverGalleryScanResult(0, emptyList(), emptyList(), null)
        }

        val foundUris = LinkedHashMap<String, Uri>()
        val foundPaths = LinkedHashSet<String>()

        for (item in privateDownloads) {
            val vaultFile = if (item.filePath.isNotBlank()) File(item.filePath) else null
            val actualSize = when {
                vaultFile != null && vaultFile.exists() && vaultFile.length() > 1024L -> vaultFile.length()
                item.downloadedSize > 1024L -> item.downloadedSize
                item.totalSize > 1024L -> item.totalSize
                else -> -1L
            }
            if (actualSize <= 1024L) continue

            val matches = findMatchingPublicRows(
                context = context,
                title = item.title,
                exactDisplayName = null,
                exactDiskPath = null,
                exactSizeBytes = actualSize
            )
            for (m in matches) {
                val norm = normalizeToExternalUri(m.uri)
                foundUris[norm.toString()] = norm
                if (m.diskPath.isNotBlank()) foundPaths.add(m.diskPath)
            }
        }

        if (foundUris.isEmpty()) {
            return LeftoverGalleryScanResult(0, emptyList(), emptyList(), null)
        }

        var autoDeleted = 0
        val needsConsent = mutableListOf<Uri>()
        var recoverableSender: IntentSender? = null

        for (uri in foundUris.values) {
            val res = tryDeletePublicUriSilently(context, uri)
            if (res.deletedOrGone) {
                autoDeleted++
            } else if (isMediaStoreUriStillPresent(context, uri)) {
                needsConsent.add(uri)
                if (recoverableSender == null && res.recoverableIntentSender != null) {
                    recoverableSender = res.recoverableIntentSender
                }
            }
        }

        for (path in foundPaths) {
            if (!isVaultPath(path)) {
                runCatching {
                    val f = File(path)
                    if (f.exists() && f.isFile) f.delete()
                }
            }
        }

        val stillPresent = needsConsent.filter { isMediaStoreUriStillPresent(context, it) }
        if (autoDeleted > 0) {
            refreshMediaStoreAfterDelete(context, foundPaths.toList())
        }

        val sender = if (stillPresent.isNotEmpty()) {
            buildSystemDeleteConsentSender(context, stillPresent, recoverableSender)
        } else null

        return LeftoverGalleryScanResult(
            autoDeletedCount = autoDeleted,
            consentRequiredUris = stillPresent,
            consentDiskPaths = foundPaths.toList(),
            intentSender = sender
        )
    }

    /**
     * Completes cleanup after user approves batch deletion of leftover Gallery copies.
     */
    fun finalizeLeftoverCleanup(
        context: Context,
        uris: List<Uri>,
        diskPaths: List<String>
    ) {
        for (uri in uris) {
            if (isMediaStoreUriStillPresent(context, uri)) {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
        }
        for (path in diskPaths) {
            deletePhysicalFileAndLegacyRow(context, path, excludeAbsolutePath = "")
        }
        refreshMediaStoreAfterDelete(context, diskPaths)
    }

    /**
     * Migrates any legacy plain-extension files inside `private_vault/` (e.g. `vault_1_123.mp4`)
     * to opaque `.vlt` filenames and returns updated `(downloadId, newPath)` pairs.
     */
    fun migrateLegacyVaultFiles(
        context: Context,
        privateDownloads: List<DownloadEntity>
    ): List<Pair<Int, String>> {
        ensureVaultDir(context)
        val migrated = mutableListOf<Pair<Int, String>>()
        for (item in privateDownloads) {
            val path = item.filePath
            if (path.isBlank() || path.endsWith(".$VAULT_FILE_EXT", ignoreCase = true)) continue
            val oldFile = File(path)
            if (!oldFile.exists() || !oldFile.isFile) continue
            if (!oldFile.absolutePath.replace('\\', '/').contains("/$VAULT_DIR_NAME/")) continue

            val isVideo = item.mediaType.equals("Video", ignoreCase = true) ||
                item.mimeType.startsWith("video/", ignoreCase = true)
            val ext = oldFile.extension.lowercase().filter { it.isLetterOrDigit() }
                .takeIf { it.length in 2..5 }
                ?: resolveOriginalExtension(path, item.mimeType, isVideo)
            val newFile = File(
                oldFile.parentFile,
                "vault_${item.id}_${ext}_${System.currentTimeMillis()}.$VAULT_FILE_EXT"
            )
            if (runCatching { oldFile.renameTo(newFile) }.getOrDefault(false) && newFile.exists()) {
                migrated.add(item.id to newFile.absolutePath)
            }
        }
        return migrated
    }

    fun cancelDownloadNotification(context: Context, downloadId: Int) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(DownloadService.NOTIFICATION_ID_BASE + downloadId)
        }
    }

    fun refreshMediaStoreAfterDelete(context: Context, diskPaths: List<String>) {
        val validPaths = diskPaths
            .filter { it.isNotBlank() && !isVaultPath(it) }
            .distinct()
        if (validPaths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(
                    context.applicationContext,
                    validPaths.toTypedArray(),
                    null,
                    null
                )
            }
        }
        val resolver = context.contentResolver
        runCatching { resolver.notifyChange(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null) }
        runCatching { resolver.notifyChange(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, null) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { resolver.notifyChange(MediaStore.Downloads.EXTERNAL_CONTENT_URI, null) }
        }
    }

    private data class SilentDeleteOutcome(
        val deletedOrGone: Boolean,
        val recoverableIntentSender: IntentSender? = null
    )

    private fun tryDeletePublicUriSilently(context: Context, uri: Uri): SilentDeleteOutcome {
        val resolver = context.contentResolver
        var recoverable: IntentSender? = null

        val variants = buildList {
            add(uri)
            val norm = normalizeToExternalUri(uri)
            if (norm != uri) add(norm)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val primary = normalizeToExternalPrimaryUri(uri)
                if (primary != null && primary != uri && primary != norm) add(primary)
            }
        }

        for (candidate in variants) {
            try {
                val deleted = resolver.delete(candidate, null, null)
                if (deleted > 0 && !isMediaStoreUriStillPresent(context, candidate)) {
                    return SilentDeleteOutcome(deletedOrGone = true)
                }
            } catch (rse: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && rse is RecoverableSecurityException) {
                    if (recoverable == null) {
                        recoverable = rse.userAction.actionIntent.intentSender
                    }
                }
            } catch (_: Exception) {
            }
        }

        val stillPresent = isMediaStoreUriStillPresent(context, normalizeToExternalUri(uri))
        return SilentDeleteOutcome(
            deletedOrGone = !stillPresent,
            recoverableIntentSender = recoverable
        )
    }

    private fun buildSystemDeleteConsentSender(
        context: Context,
        uris: List<Uri>,
        recoverableFallback: IntentSender?
    ): IntentSender? {
        if (uris.isEmpty()) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // MediaStore.createDeleteRequest permanently deletes from Gallery (bypasses Recently Deleted!)
            val pi = runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, uris)
            }.getOrNull()
            if (pi != null) return pi.intentSender
        }
        return recoverableFallback
    }

    private fun isMediaStoreUriStillPresent(context: Context, uri: Uri): Boolean {
        val resolver = context.contentResolver
        val rowExists = runCatching {
            val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.IS_TRASHED)
            } else {
                arrayOf(MediaStore.MediaColumns._ID)
            }
            resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    false
                } else {
                    // Even if moved to IS_TRASHED by an OEM, consider it still present so user can permanently delete!
                    true
                }
            } ?: false
        }.getOrDefault(false)

        if (rowExists) return true

        // Secondary check via openAssetFileDescriptor
        return runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length != 0L
            } ?: false
        }.getOrDefault(false)
    }

    private fun normalizeToExternalUri(uri: Uri): Uri {
        val raw = uri.toString()
        val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return uri
        return when {
            raw.contains("/video/media/") -> ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
            raw.contains("/audio/media/") -> ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            raw.contains("/downloads/") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            else -> uri
        }
    }

    private fun normalizeToExternalPrimaryUri(uri: Uri): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val raw = uri.toString()
        val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return null
        return when {
            raw.contains("/video/media/") ->
                ContentUris.withAppendedId(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
            raw.contains("/audio/media/") ->
                ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
            raw.contains("/downloads/") ->
                ContentUris.withAppendedId(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
            else -> null
        }
    }

    private fun queryUriMetadata(context: Context, uri: Uri): PublicMediaMatch? {
        return runCatching {
            @Suppress("DEPRECATION")
            val projection = arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATA
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dataIdx = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                    PublicMediaMatch(
                        uri = uri,
                        diskPath = if (dataIdx >= 0) c.getString(dataIdx).orEmpty() else "",
                        displayName = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else "",
                        sizeBytes = if (sizeIdx >= 0) c.getLong(sizeIdx) else -1L
                    )
                } else null
            }
        }.getOrNull()
    }

    private fun findMatchingPublicRows(
        context: Context,
        title: String,
        exactDisplayName: String?,
        exactDiskPath: String?,
        exactSizeBytes: Long
    ): List<PublicMediaMatch> {
        val results = mutableListOf<PublicMediaMatch>()
        val seen = HashSet<String>()
        val cleanTitlePrefix = sanitizeTitlePrefix(title)
        val normalizedTitle = normalizeCompareKey(title)

        val collections = buildList {
            add(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            }
        }

        @Suppress("DEPRECATION")
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
        }.toTypedArray()

        for (collection in collections) {
            runCatching {
                context.contentResolver.query(collection, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    } else -1

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val dName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else -1L
                        val data = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                        val rel = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""

                        val inVeloFolder = rel.contains("VeloDownloader", ignoreCase = true) ||
                            data.contains("/VeloDownloader/", ignoreCase = true)

                        val exactPathHit = !exactDiskPath.isNullOrBlank() &&
                            data.isNotBlank() &&
                            data.equals(exactDiskPath, ignoreCase = true)

                        val exactNameHit = !exactDisplayName.isNullOrBlank() &&
                            dName.isNotBlank() &&
                            dName.equals(exactDisplayName, ignoreCase = true) &&
                            (inVeloFolder || (exactSizeBytes > 1024L && size == exactSizeBytes))

                        val sameSizeHit = exactSizeBytes > 1024L && size == exactSizeBytes
                        val nameStem = dName.substringBeforeLast(".")
                        val veloNameHit = inVeloFolder && sameSizeHit && (
                            (cleanTitlePrefix.length >= 3 && nameStem.startsWith(cleanTitlePrefix, ignoreCase = true)) ||
                                (normalizedTitle.length >= 3 && normalizeCompareKey(nameStem) == normalizedTitle)
                            )

                        if (exactPathHit || exactNameHit || veloNameHit) {
                            val rowUri = ContentUris.withAppendedId(collection, id)
                            if (seen.add(rowUri.toString())) {
                                results.add(
                                    PublicMediaMatch(
                                        uri = rowUri,
                                        diskPath = data,
                                        displayName = dName,
                                        sizeBytes = size
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
        return results
    }

    private fun deletePhysicalFileAndLegacyRow(
        context: Context,
        path: String,
        excludeAbsolutePath: String
    ) {
        if (path.isBlank() || isVaultPath(path) || path == excludeAbsolutePath) return
        runCatching {
            val f = File(path)
            if (f.exists() && f.isFile) {
                f.delete()
            }
        }
        // Clean legacy MediaStore rows indexed strictly by _data
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            val where = "${MediaStore.MediaColumns.DATA} = ?"
            val args = arrayOf(path)
            runCatching { context.contentResolver.delete(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, where, args) }
            runCatching { context.contentResolver.delete(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, where, args) }
            runCatching { context.contentResolver.delete(MediaStore.Files.getContentUri("external"), where, args) }
        }
    }

    private fun cleanupTempDownloadArtifacts(context: Context, downloadId: Int) {
        runCatching {
            val activeDir = File(context.filesDir, "active_downloads")
            if (!activeDir.exists()) return
            listOf(
                "media_$downloadId.part",
                "video_$downloadId.part",
                "video_$downloadId.done",
                "audio_$downloadId.part",
                "audio_$downloadId.done",
                "merged_$downloadId.mp4",
                "hls_merged_$downloadId.mp4",
                "hls_raw_$downloadId.ts",
                "hls_raw_${downloadId}_vid.ts",
                "hls_raw_${downloadId}_aud.ts",
                "hls_ready_$downloadId.mp4",
                "hls_ready_${downloadId}_vid.mp4",
                "hls_ready_${downloadId}_aud.mp4"
            ).forEach { name ->
                val f = File(activeDir, name)
                if (f.exists()) f.delete()
            }
            listOf("hls_$downloadId", "hls_${downloadId}_vid", "hls_${downloadId}_aud").forEach { dirName ->
                val d = File(activeDir, dirName)
                if (d.exists()) d.deleteRecursively()
            }
        }
    }

    private fun resolveSourceExtension(download: DownloadEntity, isVideo: Boolean): String {
        val fromPath = download.filePath.substringAfterLast(".", "").lowercase()
            .filter { it.isLetterOrDigit() }
            .takeIf { it.length in 2..5 && it != VAULT_FILE_EXT }
        if (fromPath != null) return fromPath
        return resolveOriginalExtension("", download.mimeType, isVideo)
    }

    private fun sanitizeTitlePrefix(displayTitle: String): String {
        return displayTitle
            .replace("[^a-zA-Z0-9._\\- ]".toRegex(), "_")
            .trim()
            .take(24)
    }

    private fun normalizeCompareKey(raw: String): String {
        return raw
            .substringBeforeLast(".")
            .replace(Regex("_[0-9]{4,6}$"), "")
            .replace(Regex("\\(\\d+\\)$"), "")
            .replace(Regex("[^a-zA-Z0-9]+"), "")
            .lowercase()
    }
}
