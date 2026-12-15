package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        VideoClipEntity::class,
        ImportedLutEntity::class,
        GradePresetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CineFlowDatabase : RoomDatabase() {
    abstract fun videoClipDao(): VideoClipDao
    abstract fun importedLutDao(): ImportedLutDao
    abstract fun gradePresetDao(): GradePresetDao

    companion object {
        @Volatile
        private var INSTANCE: CineFlowDatabase? = null

        fun getInstance(context: Context): CineFlowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CineFlowDatabase::class.java,
                    "cineflow_studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
