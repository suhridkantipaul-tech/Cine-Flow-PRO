package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "video_clips")
data class VideoClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaStoreUri: String,
    val title: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    val bitrateMbps: Int,
    val colorProfile: String,
    val bitDepth: String,
    val colorFormat: String,
    val hasPortraitMaskData: Boolean,
    val maskSidecarPath: String?,
    val activeLutId: String?,
    val lutIntensity: Float,
    val colorGradeJson: String,
    val lensEffectsJson: String,
    val portraitBlurIntensity: Float,
    val createdAtMs: Long,
    val fileSizeBytes: Long
)

@Entity(tableName = "imported_luts")
data class ImportedLutEntity(
    @PrimaryKey val id: String,
    val name: String,
    val categoryName: String,
    val cubeSize: Int,
    val localFilePath: String,
    val importedAtMs: Long
)

@Entity(tableName = "grade_presets")
data class GradePresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorGradeJson: String,
    val lensEffectsJson: String,
    val lutId: String?,
    val lutIntensity: Float,
    val createdAtMs: Long
)
