package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.JobStatus
import com.example.domain.model.MusicTheoryAnalysis
import com.example.domain.model.SeparationProject
import com.example.domain.model.SeparationQuality
import com.example.domain.model.TempoAnalysis
import kotlinx.serialization.json.Json

@Entity(tableName = "separation_projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceFileName: String,
    val sourceUriString: String,
    val sourceSampleRate: Int,
    val sourceChannels: Int,
    val durationMs: Long,
    val qualityName: String,
    val engineSummary: String,
    val statusName: String,
    val progress: Float,
    val progressStage: String,
    val vocalsPath: String,
    val drumsPath: String,
    val melodyPath: String,
    val mixPath: String,
    val mixWaveformJson: String,
    val vocalsWaveformJson: String,
    val drumsWaveformJson: String,
    val melodyWaveformJson: String,
    val tempoAnalysisJson: String?,
    val theoryAnalysisJson: String?,
    val processingTimeMs: Long,
    val peakMemoryMb: Float,
    val errorMessage: String?,
    val createdAtMs: Long
) {
    fun toDomain(json: Json = StemxJson): SeparationProject {
        return SeparationProject(
            id = id,
            title = title,
            sourceFileName = sourceFileName,
            sourceUriString = sourceUriString,
            sourceSampleRate = sourceSampleRate,
            sourceChannels = sourceChannels,
            durationMs = durationMs,
            quality = runCatching { SeparationQuality.valueOf(qualityName) }
                .getOrDefault(SeparationQuality.HIGH_QUALITY),
            engineSummary = engineSummary,
            status = runCatching { JobStatus.valueOf(statusName) }
                .getOrDefault(JobStatus.COMPLETED),
            progress = progress,
            progressStage = progressStage,
            vocalsPath = vocalsPath,
            drumsPath = drumsPath,
            melodyPath = melodyPath,
            mixPath = mixPath,
            mixWaveform = decodeFloatList(json, mixWaveformJson),
            vocalsWaveform = decodeFloatList(json, vocalsWaveformJson),
            drumsWaveform = decodeFloatList(json, drumsWaveformJson),
            melodyWaveform = decodeFloatList(json, melodyWaveformJson),
            tempoAnalysis = tempoAnalysisJson?.let {
                runCatching { json.decodeFromString<TempoAnalysis>(it) }.getOrNull()
            },
            theoryAnalysis = theoryAnalysisJson?.let {
                runCatching { json.decodeFromString<MusicTheoryAnalysis>(it) }.getOrNull()
            },
            processingTimeMs = processingTimeMs,
            peakMemoryMb = peakMemoryMb,
            errorMessage = errorMessage,
            createdAtMs = createdAtMs
        )
    }

    companion object {
        val StemxJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun decodeFloatList(json: Json, raw: String): List<Float> {
            if (raw.isBlank()) return emptyList()
            return runCatching { json.decodeFromString<List<Float>>(raw) }.getOrDefault(emptyList())
        }

        fun fromDomain(project: SeparationProject, json: Json = StemxJson): ProjectEntity {
            return ProjectEntity(
                id = project.id,
                title = project.title,
                sourceFileName = project.sourceFileName,
                sourceUriString = project.sourceUriString,
                sourceSampleRate = project.sourceSampleRate,
                sourceChannels = project.sourceChannels,
                durationMs = project.durationMs,
                qualityName = project.quality.name,
                engineSummary = project.engineSummary,
                statusName = project.status.name,
                progress = project.progress,
                progressStage = project.progressStage,
                vocalsPath = project.vocalsPath,
                drumsPath = project.drumsPath,
                melodyPath = project.melodyPath,
                mixPath = project.mixPath,
                mixWaveformJson = json.encodeToString(project.mixWaveform),
                vocalsWaveformJson = json.encodeToString(project.vocalsWaveform),
                drumsWaveformJson = json.encodeToString(project.drumsWaveform),
                melodyWaveformJson = json.encodeToString(project.melodyWaveform),
                tempoAnalysisJson = project.tempoAnalysis?.let { json.encodeToString(it) },
                theoryAnalysisJson = project.theoryAnalysis?.let { json.encodeToString(it) },
                processingTimeMs = project.processingTimeMs,
                peakMemoryMb = project.peakMemoryMb,
                errorMessage = project.errorMessage,
                createdAtMs = project.createdAtMs
            )
        }
    }
}
