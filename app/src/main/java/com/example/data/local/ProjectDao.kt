package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM separation_projects ORDER BY createdAtMs DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM separation_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: String): ProjectEntity?

    @Query("SELECT * FROM separation_projects WHERE statusName = 'INTERRUPTED' ORDER BY createdAtMs DESC LIMIT 1")
    fun observeLatestInterrupted(): Flow<ProjectEntity?>

    @Query("UPDATE separation_projects SET statusName = 'INTERRUPTED' WHERE statusName = 'PROCESSING'")
    suspend fun markStaleProcessingAsInterrupted()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(entity: ProjectEntity)

    @Query("DELETE FROM separation_projects WHERE id = :id")
    suspend fun deleteById(id: String)
}
