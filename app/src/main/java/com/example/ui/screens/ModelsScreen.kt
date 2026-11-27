package com.example.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EngineSettings
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.ModelPackInfo
import com.example.ui.theme.ConsoleBorder
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceHigh
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.DrumsAmber
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MelodyViolet
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ModelsScreen(
    modelPacks: List<ModelPackInfo>,
    settings: EngineSettings,
    isImporting: Boolean,
    isExportingApk: Boolean,
    statusMessage: String?,
    onImportModelPackClick: () -> Unit,
    onDownloadApkClick: () -> Unit,
    onActivateForVocals: (String) -> Unit,
    onActivateForFullStems: (String) -> Unit,
    onDeletePack: (ModelPackInfo) -> Unit,
    onSelectExecutionProvider: (ExecutionProvider) -> Unit,
    onChangeThreads: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = "Offline AI Models & Engine",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Text(
                    text = "ONNX Runtime local inference • Zero network model downloads",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            // Hardware Acceleration & Thread Control
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Memory, contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("ONNX RUNTIME EXECUTION", style = MaterialTheme.typography.labelMedium, color = CyanPrimary)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExecutionProvider.entries.forEach { ep ->
                                FilterChip(
                                    selected = ep == settings.executionProvider,
                                    onClick = { onSelectExecutionProvider(ep) },
                                    label = { Text(ep.label) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ep_chip_${ep.name.lowercase()}")
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Intra-Op CPU Threads: ${settings.inferenceThreads}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onChangeThreads((settings.inferenceThreads - 1).coerceAtLeast(1)) },
                                    modifier = Modifier.testTag("threads_minus_button")
                                ) { Text("-") }
                                OutlinedButton(
                                    onClick = { onChangeThreads((settings.inferenceThreads + 1).coerceAtMost(8)) },
                                    modifier = Modifier.testTag("threads_plus_button")
                                ) { Text("+") }
                            }
                        }
                    }
                }
            }

            // Offline Model Pack Import Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ConsoleSurfaceHigh),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MelodyViolet.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Offline Pro Model-Pack Importer",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Large checkpoints (BS-RoFormer, MelBand-RoFormer, HTDemucs 4-stem, UVR Kim_Vocal_2) exceed APK bundle limits and carry dataset-specific license terms. Import exported .onnx or .zip packs directly from device storage without internet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Button(
                            onClick = onImportModelPackClick,
                            enabled = !isImporting,
                            colors = ButtonDefaults.buttonColors(containerColor = MelodyViolet, contentColor = ObsidianBg),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("import_model_pack_button")
                        ) {
                            Icon(Icons.Default.AddCircleOutline, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isImporting) "Validating ONNX Tensor Graph..." else "Import Local .onnx / .zip Model Pack",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Installed Model Packs List
            items(modelPacks, key = { it.id }) { pack ->
                ModelPackCard(
                    pack = pack,
                    onActivateForVocals = { onActivateForVocals(pack.id) },
                    onActivateForFullStems = { onActivateForFullStems(pack.id) },
                    onDelete = { onDeletePack(pack) }
                )
            }

            // Offline APK Package Export Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EmeraldSuccess.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Offline APK Package Backup",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Save a copy of the installed STEMX AI offline APK directly to your device's Downloads folder without internet access.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        if (statusMessage != null) {
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldSuccess
                            )
                        }
                        Button(
                            onClick = onDownloadApkClick,
                            enabled = !isExportingApk,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess, contentColor = ObsidianBg),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("download_apk_models_button")
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isExportingApk) "Saving APK..." else "Download APK to Downloads",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Open Source Foundations & License Audit
            item {
                OpenSourceAuditCard()
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun ModelPackCard(
    pack: ModelPackInfo,
    onActivateForVocals: () -> Unit,
    onActivateForFullStems: () -> Unit,
    onDelete: () -> Unit
) {
    val sizeMb = "%.2f MB".format(pack.fileSizeBytes / (1024f * 1024f))
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (pack.isActiveForVocals || pack.isActiveForFullStems) CyanPrimary.copy(alpha = 0.6f) else ConsoleBorder,
                RoundedCornerShape(16.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(pack.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(pack.architecture.displayName, style = MaterialTheme.typography.bodySmall, color = CyanPrimary)
                }
                if (!pack.isBuiltIn) {
                    IconButton(onClick = onDelete, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete imported model", tint = CoralError)
                    }
                }
            }

            Text(
                text = "Input: ${pack.inputName} ${pack.inputShape} → Output: ${pack.outputName} ${pack.outputShape}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(
                text = "STFT: n_fft=${pack.nFft}, hop=${pack.hopLength} • Size: $sizeMb • SHA256: ${pack.sha256.take(12)}...",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
            Text(
                text = "License: ${pack.licenseSummary}",
                style = MaterialTheme.typography.bodySmall,
                color = EmeraldSuccess
            )
            if (pack.notes.isNotBlank()) {
                Text(pack.notes, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onActivateForVocals,
                    modifier = Modifier.weight(1f)
                ) {
                    if (pack.isActiveForVocals) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = CyanPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(if (pack.isActiveForVocals) "Active Vocals" else "Use for Vocals")
                }
                OutlinedButton(
                    onClick = onActivateForFullStems,
                    modifier = Modifier.weight(1f)
                ) {
                    if (pack.isActiveForFullStems) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DrumsAmber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(if (pack.isActiveForFullStems) "Active 3-Stem" else "Use 3-Stem")
                }
            }
        }
    }
}

@Composable
private fun OpenSourceAuditCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("ARCHITECTURE & LICENSE COMPLIANCE", style = MaterialTheme.typography.labelMedium, color = EmeraldSuccess)
            }
            val items = listOf(
                "• BS-RoFormer & MelBand-RoFormer (lucidrains / ZFTurbo): MIT-licensed architectures; external checkpoints verified via tensor shape inspection ([1,2,1025,801] or [1,2,352800]).",
                "• HTDemucs (facebookresearch/demucs • sevagh/demucs.onnx): MIT license; maps 4-stem output [drums, bass, other, vocals] to VOCALS, DRUMS, and MELODY (bass + other).",
                "• UVR MDX-Net & audio-separator (Anjok07 / nomadkaraoke): MIT wrappers; auto-parses embedded sep_meta (n_fft, hop_length, dim_f, dim_t) on import.",
                "• Essentia & Librosa DSP Algorithms: Native C++17 NDK STFT/iSTFT, 2D Median HPSS, multi-band spectral flux beat tracking, and 12-bin HPCP modal/scale theory.",
                "• Microsoft ONNX Runtime Android: MIT license; runs strictly on-device with XNNPACK/NNAPI."
            )
            items.forEach { line ->
                Text(text = line, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
    }
}
