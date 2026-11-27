package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.ai.OfflineModelImporter
import com.example.audio.ai.OnnxModelInspector
import com.example.audio.ai.OnnxProtoBuilder
import com.example.audio.ai.OnnxStemSeparator
import com.example.audio.analysis.MusicTheoryAnalyzer
import com.example.audio.analysis.TempoAnalyzer
import com.example.audio.dsp.NativeDspBridge
import com.example.audio.io.ApkExporter
import com.example.audio.io.AudioDecoder
import com.example.audio.io.WavCodec
import com.example.audio.io.WavExporter
import com.example.audio.playback.PlaybackUiState
import com.example.audio.playback.StemAudioPlayer
import com.example.data.local.EngineSettings
import com.example.data.local.PreferencesRepository
import com.example.data.local.ProjectRepository
import com.example.data.local.StemxDatabase
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.JobStatus
import com.example.domain.model.ModelPackInfo
import com.example.domain.model.SeparationProject
import com.example.domain.model.SeparationQuality
import com.example.domain.model.StemType
import com.example.domain.model.WavBitDepth
import com.example.service.SeparationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

data class StudioUiState(
    val activeProject: SeparationProject? = null,
    val isProcessing: Boolean = false,
    val isImportingModel: Boolean = false,
    val isExporting: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val nativeDspLoaded: Boolean = NativeDspBridge.isNativeLoaded
)

class StemxViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val db = StemxDatabase.getInstance(appContext)
    private val projectRepo = ProjectRepository(appContext, db.projectDao(), db.modelPackDao())
    private val prefsRepo = PreferencesRepository(appContext)
    private val separator = OnnxStemSeparator()
    private val player = StemAudioPlayer(viewModelScope)

    private val _studioState = MutableStateFlow(StudioUiState())
    val studioState: StateFlow<StudioUiState> = _studioState.asStateFlow()

    val playbackState: StateFlow<PlaybackUiState> = player.state

    val settings: StateFlow<EngineSettings> = prefsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EngineSettings())

    val projectHistory: StateFlow<List<SeparationProject>> = projectRepo.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val interruptedProject: StateFlow<SeparationProject?> = projectRepo.latestInterruptedProject
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val modelPacks: StateFlow<List<ModelPackInfo>> = projectRepo.allModelPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var separationJob: Job? = null
    private val tapTimestampsMs = ArrayDeque<Long>()

    init {
        viewModelScope.launch {
            projectRepo.markStaleJobsInterrupted()
            ensureBuiltInOnnxRegistered()
        }
        SeparationService.onCancelRequested = { cancelSeparation() }
    }

    private suspend fun ensureBuiltInOnnxRegistered() = withContext(Dispatchers.IO) {
        val (coreFile, _) = OnnxProtoBuilder.ensureCoreModelFile(projectRepo.getModelsDir())
        val existing = projectRepo.getModelPacksOnce()
        val hasBuiltIn = existing.any { it.isBuiltIn }
        if (!hasBuiltIn) {
            val info = OnnxModelInspector.inspectOnnxFile(
                file = coreFile,
                displayName = "STEMX Core ONNX v1",
                isBuiltIn = true,
                customLicense = "Apache-2.0 / Built-in Offline Neural-DSP"
            )
            projectRepo.upsertModelPack(info)
        }
    }

    fun importAndSeparateAudio(uri: Uri) {
        if (_studioState.value.isProcessing) return
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val projectId = UUID.randomUUID().toString().take(12)
        val projectDir = projectRepo.getProjectDir(projectId)
        val displayName = AudioDecoder.queryDisplayName(appContext, uri)
        val cleanTitle = displayName.substringBeforeLast('.').ifBlank { "Untitled Track" }

        // Copy raw source audio locally for 100% offline recovery even if SAF permission expires
        viewModelScope.launch {
            val cachedSource = File(projectDir, "source_audio.bin")
            withContext(Dispatchers.IO) {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(cachedSource).use { output ->
                        input.copyTo(output, 65536)
                    }
                }
            }
            startSeparationJob(
                projectId = projectId,
                title = cleanTitle,
                sourceFileName = displayName,
                sourceUri = Uri.fromFile(cachedSource),
                existingProject = null
            )
        }
    }

    fun resumeInterruptedProject(project: SeparationProject) {
        if (_studioState.value.isProcessing) return
        val projectDir = projectRepo.getProjectDir(project.id)
        val cachedSource = File(projectDir, "source_audio.bin")
        val uriToUse = if (cachedSource.exists()) {
            Uri.fromFile(cachedSource)
        } else {
            Uri.parse(project.sourceUriString)
        }
        startSeparationJob(
            projectId = project.id,
            title = project.title,
            sourceFileName = project.sourceFileName,
            sourceUri = uriToUse,
            existingProject = project
        )
    }

    private fun startSeparationJob(
        projectId: String,
        title: String,
        sourceFileName: String,
        sourceUri: Uri,
        existingProject: SeparationProject?
    ) {
        separationJob?.cancel()
        player.stop()

        val curSettings = settings.value
        val packs = modelPacks.value
        val activeVocalPack = packs.firstOrNull { it.isActiveForVocals }
            ?: packs.firstOrNull { it.isBuiltIn }
            ?: run {
                _studioState.update { it.copy(errorBanner = "ONNX core engine initializing, please retry.") }
                return
            }
        val activeFullPack = packs.firstOrNull { it.isActiveForFullStems } ?: activeVocalPack

        val initialProject = (existingProject ?: SeparationProject(
            id = projectId,
            title = title,
            sourceFileName = sourceFileName,
            sourceUriString = sourceUri.toString(),
            sourceSampleRate = 44100,
            sourceChannels = 2,
            durationMs = 0L,
            quality = curSettings.quality,
            engineSummary = activeVocalPack.name,
            status = JobStatus.PROCESSING,
            progress = 0.02f,
            progressStage = "Decoding audio stream offline..."
        )).copy(
            status = JobStatus.PROCESSING,
            quality = curSettings.quality,
            progress = 0.02f,
            progressStage = "Decoding audio stream offline...",
            errorMessage = null
        )

        _studioState.update {
            it.copy(
                activeProject = initialProject,
                isProcessing = true,
                errorBanner = null,
                statusBanner = null
            )
        }

        separationJob = viewModelScope.launch {
            try {
                projectRepo.saveProject(initialProject)
                SeparationService.updateProgress(appContext, title, "Decoding audio...", 4)

                val (originalAudio, inferenceAudio) = withContext(Dispatchers.IO) {
                    AudioDecoder.decodeToInferenceAudio(appContext, sourceUri)
                }

                val decodedProject = initialProject.copy(
                    sourceSampleRate = originalAudio.sampleRate,
                    sourceChannels = originalAudio.channels,
                    durationMs = originalAudio.durationMs,
                    progress = 0.08f,
                    progressStage = "Initializing ONNX Runtime (${curSettings.executionProvider.label})..."
                )
                _studioState.update { it.copy(activeProject = decodedProject) }
                projectRepo.saveProject(decodedProject)

                val outputDir = projectRepo.getProjectDir(projectId)
                val sepOutput = separator.separateToThreeStems(
                    audio = inferenceAudio,
                    outputDir = outputDir,
                    quality = curSettings.quality,
                    vocalPack = activeVocalPack,
                    fullStemPack = activeFullPack,
                    executionProvider = curSettings.executionProvider,
                    threads = curSettings.inferenceThreads
                ) { prog, stage ->
                    val updated = decodedProject.copy(
                        progress = prog,
                        progressStage = stage
                    )
                    _studioState.update { it.copy(activeProject = updated) }
                    SeparationService.updateProgress(
                        appContext,
                        title,
                        stage,
                        (prog * 100f).roundToInt()
                    )
                }

                // Run offline BPM/Tempo + Music Theory analysis on the separated stems
                val analyzingProject = decodedProject.copy(
                    progress = 0.94f,
                    progressStage = "Analyzing BPM, beat grid, key, scale & chords..."
                )
                _studioState.update { it.copy(activeProject = analyzingProject) }
                SeparationService.updateProgress(appContext, title, "Analyzing BPM & music theory...", 95)

                val (tempo, theory) = withContext(Dispatchers.Default) {
                    val drumsDec = WavCodec.readWav(sepOutput.drumsFile)
                    val melodyDec = WavCodec.readWav(sepOutput.melodyFile)
                    val vocalsDec = WavCodec.readWav(sepOutput.vocalsFile)
                    val t = TempoAnalyzer.analyze(inferenceAudio, drumsDec)
                    val th = MusicTheoryAnalyzer.analyze(melodyDec, vocalsDec)
                    t to th
                }

                val completed = analyzingProject.copy(
                    status = JobStatus.COMPLETED,
                    progress = 1f,
                    progressStage = "Separation complete",
                    engineSummary = sepOutput.engineUsedSummary,
                    vocalsPath = sepOutput.vocalsFile.absolutePath,
                    drumsPath = sepOutput.drumsFile.absolutePath,
                    melodyPath = sepOutput.melodyFile.absolutePath,
                    mixPath = sepOutput.mixFile.absolutePath,
                    mixWaveform = sepOutput.mixWaveform,
                    vocalsWaveform = sepOutput.vocalsWaveform,
                    drumsWaveform = sepOutput.drumsWaveform,
                    melodyWaveform = sepOutput.melodyWaveform,
                    tempoAnalysis = tempo,
                    theoryAnalysis = theory,
                    processingTimeMs = sepOutput.processingTimeMs,
                    peakMemoryMb = sepOutput.peakMemoryMb
                )

                projectRepo.saveProject(completed)
                _studioState.update {
                    it.copy(
                        activeProject = completed,
                        isProcessing = false,
                        statusBanner = "Separated 3 synchronized stems in ${sepOutput.processingTimeMs / 1000f}s"
                    )
                }
                player.loadStems(
                    completed.vocalsPath,
                    completed.drumsPath,
                    completed.melodyPath,
                    completed.mixPath
                )
            } catch (_: CancellationException) {
                val cancelled = initialProject.copy(
                    status = JobStatus.CANCELLED,
                    progressStage = "Cancelled by user"
                )
                projectRepo.saveProject(cancelled)
                _studioState.update {
                    it.copy(
                        activeProject = cancelled,
                        isProcessing = false,
                        statusBanner = "Separation cancelled."
                    )
                }
            } catch (t: Throwable) {
                val failed = initialProject.copy(
                    status = JobStatus.FAILED,
                    errorMessage = t.message ?: "Audio separation failed",
                    progressStage = "Failed"
                )
                projectRepo.saveProject(failed)
                _studioState.update {
                    it.copy(
                        activeProject = failed,
                        isProcessing = false,
                        errorBanner = t.message ?: "Audio decoding or separation failed"
                    )
                }
            } finally {
                SeparationService.stopService(appContext)
            }
        }
    }

    fun cancelSeparation() {
        separationJob?.cancel()
        separationJob = null
    }

    fun loadProjectFromHistory(project: SeparationProject) {
        if (_studioState.value.isProcessing) return
        viewModelScope.launch {
            _studioState.update {
                it.copy(activeProject = project, errorBanner = null, statusBanner = null)
            }
            if (project.status == JobStatus.COMPLETED) {
                player.loadStems(
                    project.vocalsPath,
                    project.drumsPath,
                    project.melodyPath,
                    project.mixPath
                )
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            if (_studioState.value.activeProject?.id == projectId) {
                player.stop()
                _studioState.update { it.copy(activeProject = null) }
            }
            projectRepo.deleteProject(projectId)
        }
    }

    fun updateManualBpm(newBpm: Float) {
        val cur = _studioState.value.activeProject ?: return
        val tempo = cur.tempoAnalysis ?: return
        val clamped = ((newBpm.coerceIn(30f, 300f)) * 10f).roundToInt() / 10f
        val updated = cur.copy(
            tempoAnalysis = tempo.copy(manualBpmOverride = clamped)
        )
        _studioState.update { it.copy(activeProject = updated) }
        viewModelScope.launch { projectRepo.saveProject(updated) }
    }

    fun resetManualBpm() {
        val cur = _studioState.value.activeProject ?: return
        val tempo = cur.tempoAnalysis ?: return
        val updated = cur.copy(tempoAnalysis = tempo.copy(manualBpmOverride = null))
        _studioState.update { it.copy(activeProject = updated) }
        viewModelScope.launch { projectRepo.saveProject(updated) }
    }

    fun registerTapTempo() {
        val now = System.currentTimeMillis()
        val last = tapTimestampsMs.lastOrNull()
        if (last != null && now - last > 2500L) {
            tapTimestampsMs.clear()
        }
        tapTimestampsMs.addLast(now)
        while (tapTimestampsMs.size > 6) tapTimestampsMs.removeFirst()
        if (tapTimestampsMs.size >= 2) {
            val intervals = tapTimestampsMs.zipWithNext { a, b -> (b - a).toFloat() }
            val avgMs = intervals.average().toFloat().coerceAtLeast(200f)
            val bpm = (60_000f / avgMs).coerceIn(40f, 240f)
            updateManualBpm(bpm)
        }
    }

    // --- Playback Controls ---
    fun togglePlayPause() = player.togglePlayPause()
    fun seekToFraction(fraction: Float) = player.seekToFraction(fraction)
    fun setCompareOriginalMix(enabled: Boolean) = player.setCompareOriginalMix(enabled)
    fun setMasterVolume(volume: Float) = player.setMasterVolume(volume)
    fun setStemVolume(stemIndex: Int, volume: Float) = player.setStemVolume(stemIndex, volume)
    fun toggleStemMute(stemIndex: Int) = player.toggleStemMute(stemIndex)
    fun toggleStemSolo(stemIndex: Int) = player.toggleStemSolo(stemIndex)

    // --- Export Controls ---
    fun exportStems(stems: List<StemType>, bitDepth: WavBitDepth, preserveOriginalSampleRate: Boolean) {
        val project = _studioState.value.activeProject ?: return
        if (project.status != JobStatus.COMPLETED) return
        viewModelScope.launch {
            _studioState.update { it.copy(isExporting = true, errorBanner = null, statusBanner = null) }
            try {
                val res = WavExporter.exportStems(
                    context = appContext,
                    project = project,
                    stemsToExport = stems,
                    bitDepth = bitDepth,
                    preserveOriginalSampleRate = preserveOriginalSampleRate
                )
                _studioState.update {
                    it.copy(
                        isExporting = false,
                        statusBanner = "Exported ${res.exportedFiles.size} WAV file(s) to ${res.destinationLabel}"
                    )
                }
            } catch (t: Throwable) {
                _studioState.update {
                    it.copy(
                        isExporting = false,
                        errorBanner = "Export failed: ${t.message}"
                    )
                }
            }
        }
    }

    fun exportAppApk() {
        viewModelScope.launch {
            _studioState.update { it.copy(isExporting = true, errorBanner = null, statusBanner = null) }
            try {
                val res = ApkExporter.exportCurrentApkToDownloads(appContext)
                val sizeMb = "%.1f MB".format(res.sizeBytes / (1024f * 1024f))
                _studioState.update {
                    it.copy(
                        isExporting = false,
                        statusBanner = "Saved APK ($sizeMb) to ${res.destinationLabel}"
                    )
                }
            } catch (t: Throwable) {
                _studioState.update {
                    it.copy(
                        isExporting = false,
                        errorBanner = "APK export failed: ${t.message}"
                    )
                }
            }
        }
    }

    // --- Settings & Offline Model Pack Manager ---
    fun setQuality(quality: SeparationQuality) {
        viewModelScope.launch { prefsRepo.setQuality(quality) }
    }

    fun setExportBitDepth(bitDepth: WavBitDepth) {
        viewModelScope.launch { prefsRepo.setExportBitDepth(bitDepth) }
    }

    fun setPreserveSampleRate(preserve: Boolean) {
        viewModelScope.launch { prefsRepo.setPreserveOriginalSampleRate(preserve) }
    }

    fun setExecutionProvider(provider: ExecutionProvider) {
        viewModelScope.launch {
            separator.releaseSessions()
            prefsRepo.setExecutionProvider(provider)
        }
    }

    fun setInferenceThreads(threads: Int) {
        viewModelScope.launch {
            separator.releaseSessions()
            prefsRepo.setInferenceThreads(threads)
        }
    }

    fun importOfflineModelPack(uri: Uri) {
        viewModelScope.launch {
            _studioState.update { it.copy(isImportingModel = true, errorBanner = null, statusBanner = null) }
            try {
                val pack = OfflineModelImporter.importFromUri(appContext, uri, projectRepo.getModelsDir())
                projectRepo.upsertModelPack(pack)
                _studioState.update {
                    it.copy(
                        isImportingModel = false,
                        statusBanner = "Imported offline model: ${pack.name} (${pack.architecture.displayName})"
                    )
                }
            } catch (t: Throwable) {
                _studioState.update {
                    it.copy(
                        isImportingModel = false,
                        errorBanner = t.message ?: "Failed to import ONNX model pack"
                    )
                }
            }
        }
    }

    fun activatePackForVocals(packId: String) {
        viewModelScope.launch {
            separator.releaseSessions()
            projectRepo.setActiveVocalPack(packId)
        }
    }

    fun activatePackForFullStems(packId: String) {
        viewModelScope.launch {
            separator.releaseSessions()
            projectRepo.setActiveFullStemPack(packId)
        }
    }

    fun deleteModelPack(pack: ModelPackInfo) {
        viewModelScope.launch {
            separator.releaseSessions()
            projectRepo.deleteImportedModelPack(pack)
        }
    }

    fun dismissBanners() {
        _studioState.update { it.copy(statusBanner = null, errorBanner = null) }
    }

    override fun onCleared() {
        super.onCleared()
        separationJob?.cancel()
        player.release()
        separator.releaseSessions()
        SeparationService.onCancelRequested = null
    }
}
