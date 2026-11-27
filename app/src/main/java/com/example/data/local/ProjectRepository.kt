package com.example.data.local

import android.content.Context
import com.example.domain.model.ModelPackInfo
import com.example.domain.model.SeparationProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class ProjectRepository(
    private val context: Context,
    private val projectDao: ProjectDao,
    private val modelPackDao: ModelPackDao
) {
    val allProjects: Flow<List<SeparationProject>> =
        projectDao.observeAllProjects().map { list -> list.map { it.toDomain() } }

    val latestInterruptedProject: Flow<SeparationProject?> =
        projectDao.observeLatestInterrupted().map { it?.toDomain() }

    val allModelPacks: Flow<List<ModelPackInfo>> =
        modelPackDao.observeAllPacks().map { list -> list.map { it.toDomain() } }

    fun getProjectDir(projectId: String): File {
        return File(context.filesDir, "projects/$projectId").apply { mkdirs() }
    }

    fun getModelsDir(): File {
        return File(context.filesDir, "models").apply { mkdirs() }
    }

    suspend fun markStaleJobsInterrupted() = withContext(Dispatchers.IO) {
        projectDao.markStaleProcessingAsInterrupted()
    }

    suspend fun saveProject(project: SeparationProject) = withContext(Dispatchers.IO) {
        projectDao.upsertProject(ProjectEntity.fromDomain(project))
    }

    suspend fun getProjectById(id: String): SeparationProject? = withContext(Dispatchers.IO) {
        projectDao.getProjectById(id)?.toDomain()
    }

    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        projectDao.deleteById(projectId)
        File(context.filesDir, "projects/$projectId").deleteRecursively()
    }

    suspend fun getModelPacksOnce(): List<ModelPackInfo> = withContext(Dispatchers.IO) {
        modelPackDao.getAllPacksOnce().map { it.toDomain() }
    }

    suspend fun upsertModelPack(pack: ModelPackInfo) = withContext(Dispatchers.IO) {
        modelPackDao.upsertPack(ModelPackEntity.fromDomain(pack))
    }

    suspend fun setActiveVocalPack(id: String) = withContext(Dispatchers.IO) {
        modelPackDao.setActiveVocalPack(id)
    }

    suspend fun setActiveFullStemPack(id: String) = withContext(Dispatchers.IO) {
        modelPackDao.setActiveFullStemPack(id)
    }

    suspend fun deleteImportedModelPack(pack: ModelPackInfo) = withContext(Dispatchers.IO) {
        if (!pack.isBuiltIn) {
            modelPackDao.deleteImportedPack(pack.id)
            runCatching { File(pack.filePath).delete() }
        }
    }
}
