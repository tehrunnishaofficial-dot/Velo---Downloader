package com.example.util

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.data.DownloadEntity
import java.io.File
import kotlin.math.abs

data class LocalSong(
    val uniqueKey: String,
    val id: Long,
    val title: String,
    val artist: String,
    val uri: Uri,
    val albumArtUri: Uri? = null,
    val filePath: String,
    val mimeType: String,
    val duration: Long,
    val size: Long,
    val dateModified: Long = 0L,
    val isAppDownload: Boolean = false
) {
    val cleanArtist: String
        get() = when {
            artist.isNotBlank() &&
                !artist.equals("<unknown>", ignoreCase = true) &&
                !artist.equals("Unknown Artist", ignoreCase = true) -> artist
            isAppDownload -> "Velo Download"
            else -> "Local Audio"
        }

    val formatTag: String
        get() = when {
            filePath.contains('.') -> filePath.substringAfterLast('.').uppercase().take(4)
            mimeType.contains("mpeg", ignoreCase = true) -> "MP3"
            mimeType.contains("mp4", ignoreCase = true) || mimeType.contains("m4a", ignoreCase = true) -> "M4A"
            mimeType.contains("ogg", ignoreCase = true) -> "OGG"
            mimeType.contains("flac", ignoreCase = true) -> "FLAC"
            mimeType.contains("wav", ignoreCase = true) -> "WAV"
            mimeType.contains("webm", ignoreCase = true) || mimeType.contains("opus", ignoreCase = true) -> "OPUS"
            else -> "AUDIO"
        }

    val displaySubtitle: String
        get() = "$cleanArtist • $formatTag"
}

enum class MusicSortOption(val label: String) {
    TITLE_ASC("A–Z"),
    NEWEST("Newest"),
    DURATION_DESC("Longest")
}

fun formatTrackMillis(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%02d:%02d", mins, secs)
}

private fun normalizeTrackKey(raw: String): String {
    return raw
        .substringBeforeLast(".")
        .replace(Regex("_[0-9]{4,6}$"), "") // Strip Velo random suffix (_12345)
        .replace(Regex("\\(\\d+\\)$"), "") // Strip browser copy suffix (1), (2)
        .replace(Regex("[^a-zA-Z0-9]+"), " ")
        .trim()
        .lowercase()
}

private fun isUriReadable(context: Context, uri: Uri, filePath: String): Boolean {
    if (filePath.isNotBlank()) {
        val f = File(filePath)
        if (f.exists() && f.length() > 512L && f.canRead()) return true
    }
    return try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            afd.length != 0L
        } ?: false
    } catch (_: Exception) {
        false
    }
}

private fun parseDurationLabelToMillis(label: String): Long {
    val parts = label.trim().split(":").mapNotNull { it.toLongOrNull() }
    return when (parts.size) {
        2 -> (parts[0] * 60L + parts[1]) * 1000L
        3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
        else -> 0L
    }
}

fun loadDeduplicatedSongs(
    context: Context,
    hasMediaPermission: Boolean,
    appAudioDownloads: List<DownloadEntity>
): List<LocalSong> {
    val result = mutableListOf<LocalSong>()
    val seenUris = mutableSetOf<String>()
    val seenPaths = mutableSetOf<String>()
    val seenTitleSize = mutableSetOf<String>()
    val seenTitleDur = mutableListOf<Pair<String, Long>>()

    fun tryAddUnique(candidate: LocalSong) {
        val uriKey = candidate.uri.toString().lowercase()
        if (!seenUris.add(uriKey)) return

        val pathKey = candidate.filePath.trim().lowercase()
        if (pathKey.isNotEmpty() && !seenPaths.add(pathKey)) return

        val normTitle = normalizeTrackKey(candidate.title).ifBlank { uriKey }
        if (candidate.size > 0L) {
            val sizeKey = "$normTitle|${candidate.size}"
            if (!seenTitleSize.add(sizeKey)) return
        }

        val durSec = (candidate.duration / 1000L).coerceAtLeast(0L)
        val duplicateByTitleAndDur = seenTitleDur.any { (t, d) ->
            t == normTitle && (
                (d > 0L && durSec > 0L && abs(d - durSec) <= 2L) ||
                    (d == 0L || durSec == 0L)
                )
        }
        if (duplicateByTitleAndDur) return

        // Verify readability so ghost/deleted MediaStore rows never cause playback failure
        if (!isUriReadable(context, candidate.uri, candidate.filePath)) return

        seenTitleDur.add(normTitle to durSec)
        result.add(candidate)
    }

    if (hasMediaPermission) {
        for (song in queryLocalMediaStoreSongs(context)) {
            tryAddUnique(song)
        }
    }

    for (dl in appAudioDownloads) {
        if (dl.isPrivate || PrivateVaultStorage.isVaultPath(dl.filePath)) continue
        val uri = when {
            dl.galleryUri.startsWith("content://") -> Uri.parse(dl.galleryUri)
            dl.filePath.isNotBlank() && File(dl.filePath).exists() -> Uri.fromFile(File(dl.filePath))
            else -> continue
        }
        val file = if (dl.filePath.isNotBlank()) File(dl.filePath) else null
        val sizeBytes = when {
            file != null && file.exists() -> file.length()
            dl.downloadedSize > 0L -> dl.downloadedSize
            else -> dl.totalSize
        }
        if (sizeBytes <= 512L) continue

        val thumbUri = dl.thumbnailUrl
            .takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("content://") }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }

        tryAddUnique(
            LocalSong(
                uniqueKey = "dl_${dl.id}",
                id = -dl.id.toLong(),
                title = dl.title.ifBlank { "Audio Track" },
                artist = "Velo Download",
                uri = uri,
                albumArtUri = thumbUri,
                filePath = dl.filePath,
                mimeType = dl.mimeType.ifBlank { "audio/mp4" },
                duration = parseDurationLabelToMillis(dl.duration),
                size = sizeBytes,
                dateModified = file?.lastModified()?.div(1000L) ?: (dl.timestamp / 1000L),
                isAppDownload = true
            )
        )
    }

    return result
}

fun queryLocalMediaStoreSongs(context: Context): List<LocalSong> {
    val songs = mutableListOf<LocalSong>()
    val albumArtBaseUri = Uri.parse("content://media/external/audio/albumart")
    try {
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DATA
        )
        val selectionParts = mutableListOf(
            "${MediaStore.Audio.Media.SIZE} > 1024",
            "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DURATION} >= 3000)"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selectionParts.add("${MediaStore.Audio.Media.IS_PENDING} = 0")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            selectionParts.add("${MediaStore.Audio.Media.IS_TRASHED} = 0")
        }
        val selection = selectionParts.joinToString(" AND ")

        context.contentResolver.query(
            uri,
            projection,
            selection,
            null,
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val displayCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                val displayName = if (displayCol >= 0) cursor.getString(displayCol)?.trim().orEmpty() else ""
                val cleanTitle = rawTitle
                    .ifBlank { displayName.substringBeforeLast(".") }
                    .ifBlank { "Unknown Track" }
                val artist = cursor.getString(artistCol)?.trim()
                    ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    ?: "Unknown Artist"
                val albumId = if (albumCol >= 0) cursor.getLong(albumCol) else -1L
                val duration = cursor.getLong(durCol).coerceAtLeast(0L)
                val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else "audio/*"
                val dateModified = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                val path = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""

                val lowerPath = path.lowercase()
                if (lowerPath.contains("/ringtones/") ||
                    lowerPath.contains("/notifications/") ||
                    lowerPath.contains("/alarms/") ||
                    lowerPath.contains("/.trashed")
                ) {
                    continue
                }

                val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                val artUri = if (albumId > 0L) ContentUris.withAppendedId(albumArtBaseUri, albumId) else null

                songs.add(
                    LocalSong(
                        uniqueKey = "ms_$id",
                        id = id,
                        title = cleanTitle.replace(Regex("_[0-9]{4,6}$"), ""),
                        artist = artist,
                        uri = contentUri,
                        albumArtUri = artUri,
                        filePath = path,
                        mimeType = mime.ifBlank { "audio/*" },
                        duration = duration,
                        size = size,
                        dateModified = dateModified,
                        isAppDownload = lowerPath.contains("velodownloader")
                    )
                )
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return songs
}
