package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads WHERE isPrivate = 0 ORDER BY timestamp DESC")
    fun getAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE isPrivate = 1 ORDER BY timestamp DESC")
    fun getPrivateDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    fun getDownloadById(id: Int): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getDownloadByIdOneShot(id: Int): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(download: DownloadEntity): Long

    @Update
    suspend fun updateDownload(download: DownloadEntity)

    @Query(
        "UPDATE downloads SET " +
            "downloadedSize = CASE WHEN status = 'COMPLETED' THEN downloadedSize WHEN :downloadedSize > downloadedSize THEN :downloadedSize ELSE downloadedSize END, " +
            "totalSize = CASE WHEN status = 'COMPLETED' THEN totalSize WHEN :totalSize > totalSize THEN :totalSize ELSE totalSize END, " +
            "progress = CASE WHEN status = 'COMPLETED' THEN 100 WHEN :progress > progress THEN :progress ELSE progress END, " +
            "status = CASE WHEN status = 'COMPLETED' THEN 'COMPLETED' ELSE :status END, " +
            "speedText = CASE WHEN status = 'COMPLETED' THEN '' ELSE :speedText END, " +
            "errorMessage = '' " +
            "WHERE id = :id"
    )
    suspend fun updateProgress(
        id: Int,
        downloadedSize: Long,
        totalSize: Long,
        progress: Int,
        status: String,
        speedText: String
    )

    @Query("UPDATE downloads SET downloadedSize = 0, progress = 0, status = 'DOWNLOADING', speedText = 'Restarting...', errorMessage = '' WHERE id = :id AND status != 'COMPLETED'")
    suspend fun resetForRetry(id: Int)

    @Query("UPDATE downloads SET galleryUri = :galleryUri, filePath = :filePath WHERE id = :id")
    suspend fun updateMediaLocation(id: Int, galleryUri: String, filePath: String)

    @Query("UPDATE downloads SET status = :status, speedText = '' WHERE id = :id AND status != 'COMPLETED'")
    suspend fun updateStatus(id: Int, status: String)

    @Query("UPDATE downloads SET status = 'FAILED', speedText = '', errorMessage = :errorMessage WHERE id = :id")
    suspend fun markFailed(id: Int, errorMessage: String)

    @Query("UPDATE downloads SET downloadedSize = :finalSize, totalSize = :finalSize, progress = 100, status = 'COMPLETED', speedText = '', errorMessage = '', galleryUri = :galleryUri, filePath = :filePath WHERE id = :id")
    suspend fun markCompleted(id: Int, finalSize: Long, galleryUri: String, filePath: String)

    @Query("UPDATE downloads SET supportsResume = :supportsResume WHERE id = :id")
    suspend fun updateSupportsResume(id: Int, supportsResume: Boolean)

    @Query("UPDATE downloads SET downloadUrl = :downloadUrl, audioStreamUrl = :audioStreamUrl, requestUserAgent = :requestUserAgent, errorMessage = '' WHERE id = :id")
    suspend fun updateStreamUrls(id: Int, downloadUrl: String, audioStreamUrl: String, requestUserAgent: String)

    @Query(
        "UPDATE downloads SET " +
            "downloadUrl = :downloadUrl, " +
            "audioStreamUrl = :audioStreamUrl, " +
            "requestUserAgent = :requestUserAgent, " +
            "mimeType = :mimeType, " +
            "formatLabel = :formatLabel, " +
            "totalSize = CASE WHEN :totalSize > 0 THEN :totalSize ELSE totalSize END, " +
            "downloadedSize = CASE WHEN :resetProgress = 1 THEN 0 ELSE downloadedSize END, " +
            "errorMessage = '' " +
            "WHERE id = :id AND status != 'COMPLETED'"
    )
    suspend fun updateStreamFallback(
        id: Int,
        downloadUrl: String,
        audioStreamUrl: String,
        requestUserAgent: String,
        mimeType: String,
        formatLabel: String,
        totalSize: Long,
        resetProgress: Int
    )

    @Query("UPDATE downloads SET isPrivate = :isPrivate, galleryUri = :galleryUri, filePath = :filePath WHERE id = :id")
    suspend fun updatePrivacy(id: Int, isPrivate: Boolean, galleryUri: String, filePath: String)

    @Query("UPDATE downloads SET title = :title, galleryUri = :galleryUri, filePath = :filePath WHERE id = :id")
    suspend fun renameDownload(id: Int, title: String, galleryUri: String, filePath: String)

    @Query("UPDATE downloads SET duration = :duration WHERE id = :id")
    suspend fun updateDuration(id: Int, duration: String)

    @Delete
    suspend fun deleteDownload(download: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownloadById(id: Int)
}
