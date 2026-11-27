package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.ModelArchitecture
import com.example.domain.model.ModelPackInfo

@Entity(tableName = "model_packs")
data class ModelPackEntity(
    @PrimaryKey val id: String,
    val name: String,
    val architectureName: String,
    val filePath: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val licenseSummary: String,
    val inputName: String,
    val inputShape: String,
    val outputName: String,
    val outputShape: String,
    val nFft: Int,
    val hopLength: Int,
    val dimF: Int,
    val dimT: Int,
    val chunkSamples: Int,
    val isBuiltIn: Boolean,
    val isActiveForVocals: Boolean,
    val isActiveForFullStems: Boolean,
    val notes: String
) {
    fun toDomain(): ModelPackInfo = ModelPackInfo(
        id = id,
        name = name,
        architecture = runCatching { ModelArchitecture.valueOf(architectureName) }
            .getOrDefault(ModelArchitecture.STEMX_CORE_ONNX),
        filePath = filePath,
        fileSizeBytes = fileSizeBytes,
        sha256 = sha256,
        licenseSummary = licenseSummary,
        inputName = inputName,
        inputShape = inputShape,
        outputName = outputName,
        outputShape = outputShape,
        nFft = nFft,
        hopLength = hopLength,
        dimF = dimF,
        dimT = dimT,
        chunkSamples = chunkSamples,
        isBuiltIn = isBuiltIn,
        isActiveForVocals = isActiveForVocals,
        isActiveForFullStems = isActiveForFullStems,
        notes = notes
    )

    companion object {
        fun fromDomain(info: ModelPackInfo): ModelPackEntity = ModelPackEntity(
            id = info.id,
            name = info.name,
            architectureName = info.architecture.name,
            filePath = info.filePath,
            fileSizeBytes = info.fileSizeBytes,
            sha256 = info.sha256,
            licenseSummary = info.licenseSummary,
            inputName = info.inputName,
            inputShape = info.inputShape,
            outputName = info.outputName,
            outputShape = info.outputShape,
            nFft = info.nFft,
            hopLength = info.hopLength,
            dimF = info.dimF,
            dimT = info.dimT,
            chunkSamples = info.chunkSamples,
            isBuiltIn = info.isBuiltIn,
            isActiveForVocals = info.isActiveForVocals,
            isActiveForFullStems = info.isActiveForFullStems,
            notes = info.notes
        )
    }
}
