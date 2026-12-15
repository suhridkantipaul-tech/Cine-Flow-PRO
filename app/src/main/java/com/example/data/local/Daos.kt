package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoClipDao {
    @Query("SELECT * FROM video_clips ORDER BY createdAtMs DESC")
    fun observeAllClips(): Flow<List<VideoClipEntity>>

    @Query("SELECT * FROM video_clips WHERE id = :id LIMIT 1")
    suspend fun getClipById(id: Long): VideoClipEntity?

    @Query("SELECT * FROM video_clips WHERE mediaStoreUri = :uri LIMIT 1")
    suspend fun getClipByUri(uri: String): VideoClipEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClip(entity: VideoClipEntity): Long

    @Update
    suspend fun updateClip(entity: VideoClipEntity)

    @Query("DELETE FROM video_clips WHERE id = :id")
    suspend fun deleteClipById(id: Long)
}

@Dao
interface ImportedLutDao {
    @Query("SELECT * FROM imported_luts ORDER BY importedAtMs DESC")
    fun observeImportedLuts(): Flow<List<ImportedLutEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLut(entity: ImportedLutEntity)

    @Query("DELETE FROM imported_luts WHERE id = :id")
    suspend fun deleteLutById(id: String)
}

@Dao
interface GradePresetDao {
    @Query("SELECT * FROM grade_presets ORDER BY createdAtMs DESC")
    fun observePresets(): Flow<List<GradePresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(entity: GradePresetEntity): Long

    @Query("DELETE FROM grade_presets WHERE id = :id")
    suspend fun deletePresetById(id: Long)
}
