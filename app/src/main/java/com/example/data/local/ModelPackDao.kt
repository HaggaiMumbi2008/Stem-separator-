package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ModelPackDao {
    @Query("SELECT * FROM model_packs ORDER BY isBuiltIn DESC, name ASC")
    fun observeAllPacks(): Flow<List<ModelPackEntity>>

    @Query("SELECT * FROM model_packs")
    suspend fun getAllPacksOnce(): List<ModelPackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPack(pack: ModelPackEntity)

    @Query("UPDATE model_packs SET isActiveForVocals = (id = :id)")
    suspend fun setActiveVocalPack(id: String)

    @Query("UPDATE model_packs SET isActiveForFullStems = (id = :id)")
    suspend fun setActiveFullStemPack(id: String)

    @Query("DELETE FROM model_packs WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteImportedPack(id: String)
}
