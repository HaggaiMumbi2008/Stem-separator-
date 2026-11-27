package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.playback.PlaybackUiState
import com.example.audio.playback.StemTrackControl
import com.example.data.local.EngineSettings
import com.example.domain.model.JobStatus
import com.example.domain.model.SeparationProject
import com.example.domain.model.SeparationQuality
import com.example.domain.model.StemType
import com.example.domain.model.WavBitDepth
import com.example.ui.StudioUiState
import com.example.ui.components.InteractiveWaveformTimeline
import com.example.ui.components.SegmentedLedMeter
import com.example.ui.components.formatTimecodeMs
import com.example.ui.theme.ConsoleBorder
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceHigh
import com.example.ui.theme.ConsoleSurfaceHighest
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.DrumsAmber
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MelodyViolet
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VocalsCyan
import kotlin.math.roundToInt

@Composable
fun StudioScreen(
    studioState: StudioUiState,
    playbackState: PlaybackUiState,
    settings: EngineSettings,
    interruptedProject: SeparationProject?,
    onImportAudioClick: () -> Unit,
    onResumeInterrupted: (SeparationProject) -> Unit,
    onCancelSeparation: () -> Unit,
    onSelectQuality: (SeparationQuality) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onToggleCompareMix: (Boolean) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onStemVolumeChange: (Int, Float) -> Unit,
    onToggleStemMute: (Int) -> Unit,
    onToggleStemSolo: (Int) -> Unit,
    onExportStems: (List<StemType>, WavBitDepth, Boolean) -> Unit,
    onChangeBitDepth: (WavBitDepth) -> Unit,
    onChangePreserveSampleRate: (Boolean) -> Unit,
    onDownloadApkClick: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    var exportModalStems by remember { mutableStateOf<List<StemType>?>(null) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Studio Console Header
            item {
                StudioHeaderBar(
                    nativeDspLoaded = studioState.nativeDspLoaded,
                    isProcessing = studioState.isProcessing,
                    isExporting = studioState.isExporting,
                    onImportClick = onImportAudioClick,
                    onDownloadApkClick = onDownloadApkClick
                )
            }

            // Status / Error Banner
            if (studioState.errorBanner != null || studioState.statusBanner != null) {
                item {
                    val isError = studioState.errorBanner != null
                    val msg = studioState.errorBanner ?: studioState.statusBanner.orEmpty()
                    Surface(
                        color = if (isError) CoralError.copy(alpha = 0.14f) else EmeraldSuccess.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (isError) CoralError.copy(alpha = 0.4f) else EmeraldSuccess.copy(alpha = 0.4f),
                                RoundedCornerShape(12.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = if (isError) CoralError else EmeraldSuccess,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissBanner,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss message", tint = TextSecondary)
                            }
                        }
                    }
                }
            }

            // Interrupted Job Recovery Card
            if (interruptedProject != null && !studioState.isProcessing) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ConsoleSurfaceHigh),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, DrumsAmber.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = DrumsAmber
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Interrupted Session Found",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = DrumsAmber
                                )
                                Text(
                                    text = interruptedProject.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledTonalButton(
                                onClick = { onResumeInterrupted(interruptedProject) },
                                modifier = Modifier.testTag("resume_interrupted_button")
                            ) {
                                Text("Recover")
                            }
                        }
                    }
                }
            }

            // Quality Preset Selector
            item {
                QualityPresetCard(
                    selected = settings.quality,
                    enabled = !studioState.isProcessing,
                    onSelect = onSelectQuality
                )
            }

            // Active Processing Progress Card
            if (studioState.isProcessing && studioState.activeProject != null) {
                item {
                    ProcessingProgressCard(
                        project = studioState.activeProject,
                        onCancel = onCancelSeparation
                    )
                }
            }

            // Empty / First-Launch Hero State OR Active Synchronized 3-Stem DAW Workspace
            val active = studioState.activeProject
            if (active == null || (active.status != JobStatus.COMPLETED && !studioState.isProcessing)) {
                item {
                    EmptyStudioHeroCard(
                        onImportClick = onImportAudioClick,
                        onDownloadApkClick = onDownloadApkClick
                    )
                }
            } else if (active.status == JobStatus.COMPLETED) {
                item {
                    TrackTelemetryCard(project = active)
                }
                item {
                    MasterTransportCard(
                        playbackState = playbackState,
                        onTogglePlayPause = onTogglePlayPause,
                        onToggleCompareMix = onToggleCompareMix,
                        onMasterVolumeChange = onMasterVolumeChange,
                        onExportAllClick = { exportModalStems = listOf(StemType.VOCALS, StemType.DRUMS, StemType.MELODY) }
                    )
                }
                item {
                    val playFrac = if (playbackState.durationMs > 0) {
                        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    val beats = active.tempoAnalysis?.beatPositionsSec ?: emptyList()

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StemTrackStrip(
                            stemType = StemType.VOCALS,
                            subtitle = "Lead, Harmonies, Doubles & Natural Breaths",
                            accentColor = VocalsCyan,
                            control = playbackState.vocals,
                            waveform = active.vocalsWaveform,
                            playheadFraction = playFrac,
                            beatPositionsSec = beats,
                            durationMs = playbackState.durationMs,
                            onSeekFraction = onSeekFraction,
                            onToggleSolo = { onToggleStemSolo(0) },
                            onToggleMute = { onToggleStemMute(0) },
                            onVolumeChange = { onStemVolumeChange(0, it) },
                            onExportClick = { exportModalStems = listOf(StemType.VOCALS) },
                            tagPrefix = "vocals"
                        )
                        StemTrackStrip(
                            stemType = StemType.DRUMS,
                            subtitle = "Kick, Snare, Hi-Hats, Cymbals, Claps & Percussion",
                            accentColor = DrumsAmber,
                            control = playbackState.drums,
                            waveform = active.drumsWaveform,
                            playheadFraction = playFrac,
                            beatPositionsSec = beats,
                            durationMs = playbackState.durationMs,
                            onSeekFraction = onSeekFraction,
                            onToggleSolo = { onToggleStemSolo(1) },
                            onToggleMute = { onToggleStemMute(1) },
                            onVolumeChange = { onStemVolumeChange(1, it) },
                            onExportClick = { exportModalStems = listOf(StemType.DRUMS) },
                            tagPrefix = "drums"
                        )
                        StemTrackStrip(
                            stemType = StemType.MELODY,
                            subtitle = "Bass, Piano, Synths, Guitars, Strings, Pads & Brass",
                            accentColor = MelodyViolet,
                            control = playbackState.melody,
                            waveform = active.melodyWaveform,
                            playheadFraction = playFrac,
                            beatPositionsSec = beats,
                            durationMs = playbackState.durationMs,
                            onSeekFraction = onSeekFraction,
                            onToggleSolo = { onToggleStemSolo(2) },
                            onToggleMute = { onToggleStemMute(2) },
                            onVolumeChange = { onStemVolumeChange(2, it) },
                            onExportClick = { exportModalStems = listOf(StemType.MELODY) },
                            tagPrefix = "melody"
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    // Export Options Dialog
    val pendingStems = exportModalStems
    if (pendingStems != null && studioState.activeProject != null) {
        ExportWavDialog(
            project = studioState.activeProject,
            stems = pendingStems,
            selectedBitDepth = settings.exportBitDepth,
            preserveOriginalSampleRate = settings.preserveOriginalSampleRate,
            isExporting = studioState.isExporting,
            onSelectBitDepth = onChangeBitDepth,
            onTogglePreserveRate = onChangePreserveSampleRate,
            onConfirmExport = {
                onExportStems(pendingStems, settings.exportBitDepth, settings.preserveOriginalSampleRate)
                exportModalStems = null
            },
            onDismiss = { exportModalStems = null }
        )
    }
}

@Composable
private fun StudioHeaderBar(
    nativeDspLoaded: Boolean,
    isProcessing: Boolean,
    isExporting: Boolean,
    onImportClick: () -> Unit,
    onDownloadApkClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "STEMX AI",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = EmeraldSuccess.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.border(1.dp, EmeraldSuccess.copy(alpha = 0.4f), RoundedCornerShape(50))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Offline status",
                            tint = EmeraldSuccess,
                            modifier = Modifier.size(11.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "100% OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldSuccess
                        )
                    }
                }
            }
            Text(
                text = if (nativeDspLoaded) "ONNX Runtime + C++ NDK DSP Ready" else "ONNX Runtime + Kotlin DSP Ready",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDownloadApkClick,
                enabled = !isExporting,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("download_apk_header_button")
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = "Download APK", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("APK", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = onImportClick,
                enabled = !isProcessing,
                colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = ObsidianBg),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("header_import_audio_button")
            ) {
                Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun QualityPresetCard(
    selected: SeparationQuality,
    enabled: Boolean,
    onSelect: (SeparationQuality) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Tune, contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "SEPARATION ENGINE QUALITY",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SeparationQuality.entries.forEach { preset ->
                    val isSelected = preset == selected
                    FilterChip(
                        selected = isSelected,
                        onClick = { if (enabled) onSelect(preset) },
                        enabled = enabled,
                        label = {
                            Text(
                                text = when (preset) {
                                    SeparationQuality.FAST -> "FAST"
                                    SeparationQuality.HIGH_QUALITY -> "HIGH"
                                    SeparationQuality.MAXIMUM_QUALITY -> "MAX"
                                },
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyanPrimary.copy(alpha = 0.2f),
                            selectedLabelColor = CyanPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quality_chip_${preset.name.lowercase()}")
                    )
                }
            }
            Text(
                text = selected.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun ProcessingProgressCard(
    project: SeparationProject,
    onCancel: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurfaceHigh),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, CyanPrimary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Separating On-Device...",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyanPrimary
                    )
                    Text(
                        text = project.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "${(project.progress * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.titleLarge,
                    color = CyanPrimary
                )
            }
            LinearProgressIndicator(
                progress = { project.progress.coerceIn(0f, 1f) },
                color = CyanPrimary,
                trackColor = ConsoleSurfaceHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = project.progressStage,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralError),
                    modifier = Modifier.testTag("cancel_separation_button")
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
private fun EmptyStudioHeroCard(
    onImportClick: () -> Unit,
    onDownloadApkClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(18.dp))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_studio_hero_1795716614051),
                    contentDescription = "STEMX AI dark audio mastering prism",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ConsoleSurface.copy(alpha = 0.94f))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Studio-Grade Offline Stem Isolation",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "VOCALS • DRUMS • MELODY — Zero cloud, zero latency",
                        style = MaterialTheme.typography.bodySmall,
                        color = CyanPrimary
                    )
                }
            }

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Import any WAV, FLAC, MP3, or M4A recording from local storage. STEMX AI separates three phase-aligned WAV stems, tracks BPM & tempo shifts, and analyzes key, scale, and chord progressions completely offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Button(
                    onClick = onImportClick,
                    colors = ButtonDefaults.buttonColors(containerColor = CyanPrimary, contentColor = ObsidianBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("import_audio_button")
                ) {
                    Icon(Icons.Default.AudioFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Import Audio Track from Device", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onDownloadApkClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("download_apk_hero_button")
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, tint = EmeraldSuccess)
                    Spacer(Modifier.width(8.dp))
                    Text("Download Offline APK to Downloads", color = EmeraldSuccess)
                }
            }
        }
    }
}

@Composable
private fun TrackTelemetryCard(project: SeparationProject) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${project.sourceSampleRate} Hz • ${project.sourceChannels}ch • ${formatTimecodeMs(project.durationMs)} • ${project.engineSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val bpmText = project.tempoAnalysis?.let { "${it.effectiveBpm} BPM" } ?: "-- BPM"
                val keyText = project.theoryAnalysis?.keyLabel ?: "-- Key"
                TelemetryPill(label = bpmText, color = DrumsAmber)
                TelemetryPill(label = keyText, color = MelodyViolet)
                TelemetryPill(
                    label = "${(project.processingTimeMs / 1000f).let { "%.1fs".format(it) }} • ${project.peakMemoryMb.roundToInt()} MB",
                    color = EmeraldSuccess
                )
            }
        }
    }
}

@Composable
private fun TelemetryPill(label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun MasterTransportCard(
    playbackState: PlaybackUiState,
    onTogglePlayPause: () -> Unit,
    onToggleCompareMix: (Boolean) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onExportAllClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurfaceHigh),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = CyanPrimary,
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Pause playback" else "Play synchronized stems",
                                tint = ObsidianBg,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "${formatTimecodeMs(playbackState.positionMs)} / ${formatTimecodeMs(playbackState.durationMs)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = if (playbackState.compareOriginalMix) "Monitoring: ORIGINAL MIX" else "Monitoring: 3-STEM SYNC MIX",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (playbackState.compareOriginalMix) DrumsAmber else EmeraldSuccess
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = playbackState.compareOriginalMix,
                        onClick = { onToggleCompareMix(!playbackState.compareOriginalMix) },
                        label = { Text("A/B Mix", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("ab_compare_button")
                    )
                    Button(
                        onClick = onExportAllClick,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = ObsidianBg),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("export_all_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MASTER", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.width(10.dp))
                Slider(
                    value = playbackState.masterVolume,
                    onValueChange = onMasterVolumeChange,
                    valueRange = 0f..1.5f,
                    colors = SliderDefaults.colors(thumbColor = CyanPrimary, activeTrackColor = CyanPrimary),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${(playbackState.masterVolume * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun StemTrackStrip(
    stemType: StemType,
    subtitle: String,
    accentColor: Color,
    control: StemTrackControl,
    waveform: List<Float>,
    playheadFraction: Float,
    beatPositionsSec: List<Float>,
    durationMs: Long,
    onSeekFraction: (Float) -> Unit,
    onToggleSolo: () -> Unit,
    onToggleMute: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onExportClick: () -> Unit,
    tagPrefix: String
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (control.isSolo) accentColor else ConsoleBorder,
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = stemType.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = accentColor
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // SOLO BUTTON
                    Surface(
                        onClick = onToggleSolo,
                        shape = RoundedCornerShape(8.dp),
                        color = if (control.isSolo) DrumsAmber else ConsoleSurfaceHighest,
                        modifier = Modifier
                            .size(48.dp)
                            .border(1.dp, if (control.isSolo) DrumsAmber else ConsoleBorder, RoundedCornerShape(8.dp))
                            .testTag("solo_${tagPrefix}_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "S",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (control.isSolo) ObsidianBg else TextPrimary
                            )
                        }
                    }

                    // MUTE BUTTON
                    Surface(
                        onClick = onToggleMute,
                        shape = RoundedCornerShape(8.dp),
                        color = if (control.isMuted) CoralError else ConsoleSurfaceHighest,
                        modifier = Modifier
                            .size(48.dp)
                            .border(1.dp, if (control.isMuted) CoralError else ConsoleBorder, RoundedCornerShape(8.dp))
                            .testTag("mute_${tagPrefix}_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "M",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (control.isMuted) ObsidianBg else TextPrimary
                            )
                        }
                    }

                    IconButton(
                        onClick = onExportClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("export_${tagPrefix}_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Export ${stemType.label} WAV",
                            tint = accentColor
                        )
                    }
                }
            }

            InteractiveWaveformTimeline(
                peaks = waveform,
                playheadFraction = playheadFraction,
                beatPositionsSec = beatPositionsSec,
                durationMs = durationMs,
                accentColor = if (control.isMuted) TextMuted else accentColor,
                onSeekFraction = onSeekFraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SegmentedLedMeter(
                    level = if (control.isMuted) 0f else control.meterLevel,
                    accentColor = accentColor,
                    modifier = Modifier.width(104.dp)
                )
                Spacer(Modifier.width(10.dp))
                Slider(
                    value = control.volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${(control.volume * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun ExportWavDialog(
    project: SeparationProject,
    stems: List<StemType>,
    selectedBitDepth: WavBitDepth,
    preserveOriginalSampleRate: Boolean,
    isExporting: Boolean,
    onSelectBitDepth: (WavBitDepth) -> Unit,
    onTogglePreserveRate: (Boolean) -> Unit,
    onConfirmExport: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ConsoleSurfaceHigh,
        title = {
            Text(
                text = if (stems.size > 1) "Export All Synchronized Stems" else "Export ${stems.first().label} WAV",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Stereo lossless WAV saved offline to Music/STEMX AI/${project.title.take(24)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text("BIT DEPTH", style = MaterialTheme.typography.labelMedium, color = CyanPrimary)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    WavBitDepth.entries.forEach { bd ->
                        FilterChip(
                            selected = bd == selectedBitDepth,
                            onClick = { onSelectBitDepth(bd) },
                            label = { Text(bd.label) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_bitdepth_${bd.bits}")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Preserve Original Sample Rate",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Source: ${project.sourceSampleRate} Hz",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    Switch(
                        checked = preserveOriginalSampleRate,
                        onCheckedChange = onTogglePreserveRate,
                        modifier = Modifier.testTag("preserve_samplerate_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmExport,
                enabled = !isExporting,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = ObsidianBg),
                modifier = Modifier.testTag("confirm_export_button")
            ) {
                Text(if (isExporting) "Exporting..." else "Export WAV", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
