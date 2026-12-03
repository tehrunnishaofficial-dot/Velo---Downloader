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

    @Query("UPDATE downloads SET downloadedSize = :downloadedSize, totalSize = :totalSize, progress = :progress, status = :status, speedText = :speedText, errorMessage = '' WHERE id = :id")
    suspend fun updateProgress(
        id: Int,
        downloadedSize: Long,
        totalSize: Long,
        progress: Int,
        status: String,
        speedText: String
    )

    @Query("UPDATE downloads SET status = :status, speedText = '' WHERE id = :id")
    suspend fun updateStatus(id: Int, status: String)

    @Query("UPDATE downloads SET status = 'FAILED', speedText = '', errorMessage = :errorMessage WHERE id = :id")
    suspend fun markFailed(id: Int, errorMessage: String)

    @Query("UPDATE downloads SET downloadedSize = :finalSize, totalSize = :finalSize, progress = 100, status = 'COMPLETED', speedText = '', errorMessage = '', galleryUri = :galleryUri, filePath = :filePath WHERE id = :id")
    suspend fun markCompleted(id: Int, finalSize: Long, galleryUri: String, filePath: String)

    @Query("UPDATE downloads SET supportsResume = :supportsResume WHERE id = :id")
    suspend fun updateSupportsResume(id: Int, supportsResume: Boolean)

    @Query("UPDATE downloads SET downloadUrl = :downloadUrl, audioStreamUrl = :audioStreamUrl, requestUserAgent = :requestUserAgent, errorMessage = '' WHERE id = :id")
    suspend fun updateStreamUrls(id: Int, downloadUrl: String, audioStreamUrl: String, requestUserAgent: String)

    @Query("UPDATE downloads SET isPrivate = :isPrivate, galleryUri = :galleryUri, filePath = :filePath WHERE id = :id")
    suspend fun updatePrivacy(id: Int, isPrivate: Boolean, galleryUri: String, filePath: String)

    @Delete
    suspend fun deleteDownload(download: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownloadById(id: Int)
}
