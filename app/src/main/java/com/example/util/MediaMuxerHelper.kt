package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

object MediaMuxerHelper {

    /**
     * Combines a video-only MP4 file and an audio-only M4A file into a single playable MP4
     * using Android's native MediaExtractor and MediaMuxer.
     */
    fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File): Boolean {
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null

        return try {
            videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }

            val videoTrackIndex = findTrackIndex(videoExtractor, "video/")
            val audioTrackIndex = findTrackIndex(audioExtractor, "audio/")

            if (videoTrackIndex < 0 || audioTrackIndex < 0) {
                return false
            }

            videoExtractor.selectTrack(videoTrackIndex)
            audioExtractor.selectTrack(audioTrackIndex)

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIndex)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIndex)

            outputFile.parentFile?.mkdirs()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val muxerVideoTrack = muxer.addTrack(videoFormat)
            val muxerAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferSize = 1024 * 1024 // 1 MB buffer
            val buffer = ByteBuffer.allocate(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            copyTrackSamples(videoExtractor, muxer, muxerVideoTrack, buffer, bufferInfo)
            copyTrackSamples(audioExtractor, muxer, muxerAudioTrack, buffer, bufferInfo)

            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { videoExtractor?.release() } catch (_: Exception) {}
            try { audioExtractor?.release() } catch (_: Exception) {}
        }
    }

    /**
     * Remuxes a concatenated MPEG-TS (.ts) HLS stream into a standard playable MP4 container.
     */
    fun remuxTsToMp4(tsFile: File, outputMp4: File): Boolean {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        return try {
            extractor = MediaExtractor().apply { setDataSource(tsFile.absolutePath) }
            val trackCount = extractor.trackCount
            if (trackCount <= 0) return false

            outputMp4.parentFile?.mkdirs()
            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val trackMap = mutableMapOf<Int, Int>()
            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val muxTrack = muxer.addTrack(format)
                    trackMap[i] = muxTrack
                }
            }
            if (trackMap.isEmpty()) return false

            muxer.start()
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()
            while (true) {
                val sampleTrack = extractor.sampleTrackIndex
                if (sampleTrack < 0) break
                val targetTrack = trackMap[sampleTrack]
                if (targetTrack != null) {
                    buffer.clear()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    bufferInfo.offset = 0
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(targetTrack, buffer, bufferInfo)
                }
                extractor.advance()
            }
            outputMp4.exists() && outputMp4.length() > 0L
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor?.release() } catch (_: Exception) {}
        }
    }

    /**
     * Extracts the audio track losslessly from a downloaded video container (.mp4, .mkv, .webm, .ts, .mov)
     * into a standalone playable audio file (.m4a, .mp3, or .webm) using Android's native MediaExtractor & MediaMuxer.
     * Returns Triple(outputFile, extension, mimeType), or null if no compatible audio track exists.
     */
    fun extractAudioTrackToFile(
        sourceVideoFile: File,
        outputDir: File,
        baseName: String
    ): Triple<File, String, String>? {
        if (!sourceVideoFile.exists() || sourceVideoFile.length() <= 0L) return null
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        return try {
            outputDir.mkdirs()
            extractor = MediaExtractor().apply { setDataSource(sourceVideoFile.absolutePath) }
            val audioTrackIndex = findTrackIndex(extractor, "audio/")
            if (audioTrackIndex < 0) return null

            val audioFormat = extractor.getTrackFormat(audioTrackIndex)
            val trackMime = (audioFormat.getString(MediaFormat.KEY_MIME) ?: "").lowercase()
            extractor.selectTrack(audioTrackIndex)

            val buffer = ByteBuffer.allocate(1024 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()

            // Case 1: Raw MP3 track inside container -> stream samples directly to .mp3 (universally playable)
            if (trackMime == "audio/mpeg" || trackMime == "audio/mp3") {
                val mp3Out = File(outputDir, "$baseName.mp3")
                if (mp3Out.exists()) mp3Out.delete()
                FileOutputStream(mp3Out).use { fos ->
                    val rawBytes = ByteArray(1024 * 1024)
                    while (true) {
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        buffer.position(0)
                        buffer.get(rawBytes, 0, size)
                        fos.write(rawBytes, 0, size)
                        extractor.advance()
                    }
                }
                return if (mp3Out.exists() && mp3Out.length() > 0L) {
                    Triple(mp3Out, "mp3", "audio/mpeg")
                } else null
            }

            // Case 2: Opus / Vorbis audio -> mux into WebM (or OGG on API 29+ for Opus)
            if (trackMime.contains("opus") || trackMime.contains("vorbis")) {
                val useOgg = trackMime.contains("opus") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                val targetExt = if (useOgg) "ogg" else "webm"
                val targetMime = if (useOgg) "audio/ogg" else "audio/webm"
                val muxFormat = if (useOgg) {
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
                } else {
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                }
                val outFile = File(outputDir, "$baseName.$targetExt")
                if (outFile.exists()) outFile.delete()
                muxer = MediaMuxer(outFile.absolutePath, muxFormat)
                val outTrack = muxer.addTrack(audioFormat)
                muxer.start()
                copyTrackSamplesMonotonic(extractor, muxer, outTrack, buffer, bufferInfo)
                muxer.stop()
                muxer.release()
                muxer = null
                return if (outFile.exists() && outFile.length() > 0L) {
                    Triple(outFile, targetExt, targetMime)
                } else null
            }

            // Case 3: AAC / MP4A / other MP4-compatible audio -> mux into standalone .m4a (audio/mp4)
            val m4aOut = File(outputDir, "$baseName.m4a")
            if (m4aOut.exists()) m4aOut.delete()
            muxer = MediaMuxer(m4aOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(audioFormat)
            muxer.start()
            copyTrackSamplesMonotonic(extractor, muxer, outTrack, buffer, bufferInfo)
            muxer.stop()
            muxer.release()
            muxer = null
            if (m4aOut.exists() && m4aOut.length() > 0L) {
                Triple(m4aOut, "m4a", "audio/mp4")
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor?.release() } catch (_: Exception) {}
        }
    }

    /**
     * Checks whether a media file actually contains a video track (useful to detect video files
     * downloaded when the user requested an Audio file).
     */
    fun hasVideoTrack(file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        var extractor: MediaExtractor? = null
        return try {
            extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
            findTrackIndex(extractor, "video/") >= 0
        } catch (_: Exception) {
            false
        } finally {
            try { extractor?.release() } catch (_: Exception) {}
        }
    }

    private fun copyTrackSamplesMonotonic(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        var lastPtsUs = -1L
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val rawPts = extractor.sampleTime
            val safePts = when {
                rawPts < 0L -> (lastPtsUs + 1L).coerceAtLeast(0L)
                lastPtsUs >= 0L && rawPts < lastPtsUs -> lastPtsUs
                else -> rawPts
            }
            lastPtsUs = safePts

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = safePts
            bufferInfo.flags = extractor.sampleFlags

            muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix)) {
                return i
            }
        }
        return -1
    }

    private fun copyTrackSamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxerTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo
    ) {
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            bufferInfo.offset = 0
            bufferInfo.size = sampleSize
            bufferInfo.presentationTimeUs = extractor.sampleTime
            bufferInfo.flags = extractor.sampleFlags

            muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }

    /**
     * Moves a completed video/short out of public Gallery into the app-private Private Vault folder
     * so other gallery/file apps cannot see it while locked.
     */
    fun moveToPrivateVault(
        context: Context,
        downloadId: Int,
        galleryUri: String,
        filePath: String,
        ext: String
    ): String? {
        val vaultDir = File(context.filesDir, "private_vault").apply { if (!exists()) mkdirs() }
        val cleanExt = ext.lowercase().removePrefix(".").ifBlank { "mp4" }
        val destFile = File(vaultDir, "vault_${downloadId}_${System.currentTimeMillis()}.$cleanExt")

        return try {
            var copied = false
            if (galleryUri.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(galleryUri))?.use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                    copied = destFile.exists() && destFile.length() > 0L
                }
            }
            if (!copied && filePath.isNotBlank()) {
                val src = File(filePath)
                if (src.exists() && src.length() > 0L) {
                    src.copyTo(destFile, overwrite = true)
                    copied = destFile.exists() && destFile.length() > 0L
                }
            }

            if (!copied) {
                if (destFile.exists()) destFile.delete()
                return null
            }

            // Remove public Gallery copy now that private vault copy is verified
            if (galleryUri.startsWith("content://")) {
                try {
                    context.contentResolver.delete(Uri.parse(galleryUri), null, null)
                } catch (_: Exception) {
                }
            }
            if (filePath.isNotBlank()) {
                try {
                    val f = File(filePath)
                    if (f.exists() && f.absolutePath != destFile.absolutePath) f.delete()
                } catch (_: Exception) {
                }
            }

            destFile.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Restores a file from the Private Vault back into the public Android Gallery or Music library.
     */
    fun restoreFromPrivateVault(
        context: Context,
        privateFilePath: String,
        displayTitle: String,
        ext: String,
        mimeType: String,
        isVideo: Boolean
    ): Pair<String, String>? {
        val src = File(privateFilePath)
        if (!src.exists() || src.length() <= 0L) return null
        return saveToPublicGalleryOrMusic(
            context = context,
            sourceFile = src,
            displayTitle = displayTitle,
            ext = ext,
            mimeType = mimeType,
            isVideo = isVideo
        )
    }

    /**
     * Saves the completed file strictly inside app-private persistent storage (NOT added to Android Gallery)
     * when the user turns OFF "Auto-Save to Gallery" in Settings.
     */
    fun saveToAppInternalStorage(
        context: Context,
        sourceFile: File,
        displayTitle: String,
        ext: String,
        isVideo: Boolean
    ): Pair<String, String> {
        val cleanTitle = displayTitle
            .replace("[^a-zA-Z0-9._\\- ]".toRegex(), "_")
            .trim()
            .take(64)
            .ifEmpty { "Velo_${System.currentTimeMillis()}" }
        val cleanExt = ext.lowercase().removePrefix(".").ifEmpty { if (isVideo) "mp4" else "m4a" }
        val subFolder = if (isVideo) "videos" else "audio"
        val targetDir = File(File(context.filesDir, "velo_saved_media"), subFolder).apply {
            if (!exists()) mkdirs()
        }
        val destFile = File(targetDir, "${cleanTitle}_${System.currentTimeMillis() % 100000}.$cleanExt")
        try {
            if (!sourceFile.renameTo(destFile)) {
                sourceFile.copyTo(destFile, overwrite = true)
                sourceFile.delete()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        val finalFile = if (destFile.exists() && destFile.length() > 0L) destFile else sourceFile
        val uriStr = try {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                finalFile
            ).toString()
        } catch (_: Exception) {
            Uri.fromFile(finalFile).toString()
        }
        return Pair(uriStr, finalFile.absolutePath)
    }

    /**
     * Exports an existing app-stored file to the public Android Gallery or Music library on demand.
     */
    fun isSavedInPublicMediaStore(galleryUri: String): Boolean {
        return galleryUri.startsWith("content://media/")
    }

    /**
     * Saves the completed file directly into the public Android Gallery (Movies/VeloDownloader)
     * or Music library (Music/VeloDownloader) via MediaStore on API 29+, or public storage + MediaScanner on older APIs.
     */
    fun saveToPublicGalleryOrMusic(
        context: Context,
        sourceFile: File,
        displayTitle: String,
        ext: String,
        mimeType: String,
        isVideo: Boolean
    ): Pair<String, String> {
        val cleanTitle = displayTitle
            .replace("[^a-zA-Z0-9._\\- ]".toRegex(), "_")
            .trim()
            .take(64)
            .ifEmpty { "Velo_${System.currentTimeMillis()}" }
        val cleanExt = ext.lowercase().removePrefix(".").ifEmpty { if (isVideo) "mp4" else "m4a" }
        val baseMime = mimeType.substringBefore(";").trim().lowercase()
        val safeMime = if (isVideo) {
            when {
                cleanExt == "mp4" || cleanExt == "m4v" -> "video/mp4"
                cleanExt == "webm" -> "video/webm"
                cleanExt == "mkv" -> "video/x-matroska"
                cleanExt == "mov" -> "video/quicktime"
                cleanExt == "ts" -> "video/mp2t"
                cleanExt == "3gp" -> "video/3gpp"
                baseMime.startsWith("video/") -> baseMime
                else -> "video/mp4"
            }
        } else {
            when (cleanExt) {
                "mp3" -> "audio/mpeg"
                "m4a", "mp4" -> "audio/mp4"
                "aac" -> "audio/aac"
                "wav" -> "audio/wav"
                "ogg", "opus" -> "audio/ogg"
                "flac" -> "audio/flac"
                "amr" -> "audio/amr"
                "webm" -> "audio/webm"
                else -> if (baseMime.startsWith("audio/")) baseMime else "audio/mp4"
            }
        }
        val fileName = "${cleanTitle}_${System.currentTimeMillis() % 100000}.$cleanExt"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val targetCandidates = if (isVideo) {
                listOf(
                    Triple(
                        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        "${Environment.DIRECTORY_MOVIES}/VeloDownloader",
                        safeMime
                    )
                )
            } else {
                buildList {
                    // Android 10-15 strictly validates MIME types on MediaStore.Audio.Media;
                    // try standard Audio collection first, then Downloads fallback for opus/webm.
                    add(
                        Triple(
                            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                            "${Environment.DIRECTORY_MUSIC}/VeloDownloader",
                            safeMime
                        )
                    )
                    if (safeMime == "audio/aac") {
                        add(
                            Triple(
                                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                                "${Environment.DIRECTORY_MUSIC}/VeloDownloader",
                                "audio/mp4"
                            )
                        )
                    }
                    if (cleanExt == "webm" || cleanExt == "opus") {
                        add(
                            Triple(
                                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                                "${Environment.DIRECTORY_DOWNLOADS}/VeloDownloader",
                                safeMime
                            )
                        )
                    }
                }
            }

            for ((collection, relativeFolder, candidateMime) in targetCandidates) {
                var insertedUri: Uri? = null
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, candidateMime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                        if (!isVideo && collection.toString().contains("/audio/")) {
                            put(MediaStore.Audio.Media.TITLE, displayTitle.trim().take(120).ifEmpty { cleanTitle })
                            put(MediaStore.Audio.Media.IS_MUSIC, 1)
                        }
                    }

                    insertedUri = resolver.insert(collection, values)
                    if (insertedUri != null) {
                        resolver.openOutputStream(insertedUri)?.use { outStream ->
                            FileInputStream(sourceFile).use { inStream ->
                                inStream.copyTo(outStream, bufferSize = 64 * 1024)
                            }
                        } ?: throw IllegalStateException("Could not open MediaStore output stream")

                        val completedValues = ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        resolver.update(insertedUri, completedValues, null, null)

                        try {
                            sourceFile.delete()
                        } catch (_: Exception) {}

                        return Pair(insertedUri.toString(), sourceFile.absolutePath)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    insertedUri?.let { orphan ->
                        runCatching { resolver.delete(orphan, null, null) }
                    }
                }
            }
        } else {
            try {
                val baseDir = Environment.getExternalStoragePublicDirectory(
                    if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
                )
                val targetDir = File(baseDir, "VeloDownloader")
                if (!targetDir.exists()) targetDir.mkdirs()

                val destFile = File(targetDir, fileName)
                FileInputStream(sourceFile).use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }

                try {
                    sourceFile.delete()
                } catch (_: Exception) {}

                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(destFile.absolutePath),
                    arrayOf(safeMime),
                    null
                )

                val fileUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    destFile
                )
                return Pair(fileUri.toString(), destFile.absolutePath)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // Permanent app-private fallback (never leave completed audio/video in active_downloads temp dir!)
        return saveToAppInternalStorage(
            context = context,
            sourceFile = sourceFile,
            displayTitle = displayTitle,
            ext = cleanExt,
            isVideo = isVideo
        )
    }

    fun formatByteSize(bytes: Long): String {
        if (bytes <= 0L) return "Unknown size"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format("%.2f GB", gb)
            mb >= 1.0 -> String.format("%.1f MB", mb)
            kb >= 1.0 -> String.format("%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun openInExternalPlayerOrGallery(context: Context, galleryUri: String, filePath: String, mimeType: String): Boolean {
        return try {
            val uri = when {
                galleryUri.startsWith("content://") -> Uri.parse(galleryUri)
                filePath.isNotEmpty() && File(filePath).exists() -> {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(filePath))
                }
                galleryUri.isNotEmpty() -> Uri.parse(galleryUri)
                else -> return false
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open with"))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun shareMediaFile(
        context: Context,
        galleryUri: String,
        filePath: String,
        mimeType: String,
        title: String
    ): Boolean {
        return try {
            val uri = when {
                galleryUri.startsWith("content://") -> Uri.parse(galleryUri)
                filePath.isNotEmpty() && File(filePath).exists() -> {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(filePath))
                }
                else -> return false
            }
            val safeMime = mimeType.ifBlank { "*/*" }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = safeMime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Share $title"))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun renameMediaFile(
        context: Context,
        galleryUri: String,
        filePath: String,
        newTitle: String,
        defaultExt: String
    ): Pair<String, String> {
        val cleanBase = newTitle
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim('.', ' ')
            .ifBlank { "Velo_Media" }
            .take(80)

        var updatedUri = galleryUri
        var updatedPath = filePath

        // 1. Update public MediaStore DISPLAY_NAME when owned
        if (isSavedInPublicMediaStore(galleryUri)) {
            runCatching {
                val parsed = Uri.parse(galleryUri)
                val ext = defaultExt.trimStart('.').ifBlank { "mp4" }
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "$cleanBase.$ext")
                    put(android.provider.MediaStore.MediaColumns.TITLE, cleanBase)
                }
                context.contentResolver.update(parsed, values, null, null)
            }
        }

        // 2. Rename physical file on disk if present & writable
        if (filePath.isNotBlank()) {
            val oldFile = File(filePath)
            if (oldFile.exists() && oldFile.isFile) {
                val ext = oldFile.extension.ifBlank { defaultExt.trimStart('.').ifBlank { "mp4" } }
                var candidate = File(oldFile.parentFile, "$cleanBase.$ext")
                if (candidate.absolutePath != oldFile.absolutePath) {
                    if (candidate.exists()) {
                        candidate = File(oldFile.parentFile, "${cleanBase}_${System.currentTimeMillis() % 10000}.$ext")
                    }
                    if (runCatching { oldFile.renameTo(candidate) }.getOrDefault(false)) {
                        updatedPath = candidate.absolutePath
                        if (galleryUri.startsWith("content://${context.packageName}.fileprovider")) {
                            updatedUri = runCatching {
                                FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    candidate
                                ).toString()
                            }.getOrDefault(updatedUri)
                        }
                    }
                }
            }
        }

        return updatedUri to updatedPath
    }

    fun resolveActualFileSize(
        context: Context,
        galleryUri: String,
        filePath: String,
        fallbackBytes: Long
    ): Long {
        if (filePath.isNotBlank()) {
            val f = File(filePath)
            if (f.exists() && f.length() > 0L) return f.length()
        }
        if (galleryUri.startsWith("content://")) {
            val len = runCatching {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(galleryUri), "r")?.use { afd ->
                    if (afd.length > 0L) afd.length else -1L
                } ?: -1L
            }.getOrDefault(-1L)
            if (len > 0L) return len
        }
        return fallbackBytes.coerceAtLeast(0L)
    }

    fun extractFormattedDuration(
        context: Context,
        galleryUri: String,
        filePath: String
    ): String? {
        val retriever = android.media.MediaMetadataRetriever()
        var fis: FileInputStream? = null
        return try {
            val bound = when {
                filePath.isNotBlank() && File(filePath).exists() && File(filePath).canRead() -> {
                    val f = File(filePath)
                    if (PrivateVaultStorage.isVaultPath(filePath)) {
                        fis = FileInputStream(f)
                        retriever.setDataSource(fis.fd)
                    } else {
                        runCatching { retriever.setDataSource(filePath) }.onFailure {
                            fis = FileInputStream(f)
                            retriever.setDataSource(fis!!.fd)
                        }
                    }
                    true
                }
                galleryUri.startsWith("content://") -> {
                    retriever.setDataSource(context, Uri.parse(galleryUri))
                    true
                }
                else -> false
            }
            if (!bound) return null
            val ms = retriever
                .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: return null
            if (ms <= 0L) return null
            val totalSec = ms / 1000L
            val hrs = totalSec / 3600L
            val mins = (totalSec % 3600L) / 60L
            val secs = totalSec % 60L
            if (hrs > 0L) String.format("%d:%02d:%02d", hrs, mins, secs)
            else String.format("%02d:%02d", mins, secs)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
            runCatching { fis?.close() }
        }
    }

    fun extractVideoFrameBitmap(
        context: Context,
        galleryUri: String,
        filePath: String
    ): android.graphics.Bitmap? {
        val retriever = android.media.MediaMetadataRetriever()
        var fis: FileInputStream? = null
        return try {
            when {
                filePath.isNotBlank() && File(filePath).exists() && File(filePath).canRead() -> {
                    val f = File(filePath)
                    if (PrivateVaultStorage.isVaultPath(filePath)) {
                        fis = FileInputStream(f)
                        retriever.setDataSource(fis.fd)
                    } else {
                        runCatching { retriever.setDataSource(filePath) }.onFailure {
                            fis = FileInputStream(f)
                            retriever.setDataSource(fis!!.fd)
                        }
                    }
                }
                galleryUri.startsWith("content://") -> {
                    retriever.setDataSource(context, Uri.parse(galleryUri))
                }
                else -> return null
            }
            retriever.getFrameAtTime(1_000_000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
            runCatching { fis?.close() }
        }
    }
}

