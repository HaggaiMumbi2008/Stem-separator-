package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ProjectEntity::class, ModelPackEntity::class],
    version = 1,
    exportSchema = false
)
abstract class StemxDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun modelPackDao(): ModelPackDao

    companion object {
        @Volatile
        private var INSTANCE: StemxDatabase? = null

        fun getInstance(context: Context): StemxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StemxDatabase::class.java,
                    "stemx_ai_offline.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
