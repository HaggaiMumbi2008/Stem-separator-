package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.model.JobStatus
import com.example.domain.model.MusicTheoryAnalysis
import com.example.domain.model.SeparationProject
import com.example.domain.model.TempoAnalysis
import com.example.ui.components.ChromagramVisualizer
import com.example.ui.theme.ConsoleBorder
import com.example.ui.theme.ConsoleSurface
import com.example.ui.theme.ConsoleSurfaceHigh
import com.example.ui.theme.ConsoleSurfaceLowest
import com.example.ui.theme.CyanPrimary
import com.example.ui.theme.DrumsAmber
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MelodyViolet
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisScreen(
    project: SeparationProject?,
    onAdjustBpm: (Float) -> Unit,
    onResetBpm: () -> Unit,
    onTapTempo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (project == null || project.status != JobStatus.COMPLETED || project.tempoAnalysis == null || project.theoryAnalysis == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MelodyViolet,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Offline BPM & Music Theory Engine",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Separate an audio track in Studio to inspect its multi-band BPM, beat grid, tempo shifts, key, scale type (Major, Natural/Harmonic/Melodic Minor, Dorian, Mixolydian), and chord progression.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            return@Box
        }

        val tempo = project.tempoAnalysis
        val theory = project.theoryAnalysis

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = "Theory & Tempo Analysis",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Text(
                    text = project.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CyanPrimary
                )
            }

            // BPM & Tempo Detection Card
            item {
                TempoAnalysisCard(
                    tempo = tempo,
                    onAdjustBpm = onAdjustBpm,
                    onResetBpm = onResetBpm,
                    onTapTempo = onTapTempo
                )
            }

            // Music Theory Key & Scale Card
            item {
                KeyAndScaleCard(theory = theory)
            }

            // Chromagram & Detected Notes Card
            item {
                ChromagramAndNotesCard(theory = theory)
            }

            // Chord Progression Card
            item {
                ChordProgressionCard(theory = theory)
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun TempoAnalysisCard(
    tempo: TempoAnalysis,
    onAdjustBpm: (Float) -> Unit,
    onResetBpm: () -> Unit,
    onTapTempo: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = DrumsAmber, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("BPM & BEAT-GRID ENGINE", style = MaterialTheme.typography.labelMedium, color = DrumsAmber)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "${tempo.effectiveBpm}",
                        style = MaterialTheme.typography.displaySmall,
                        color = TextPrimary
                    )
                    Text(
                        text = if (tempo.manualBpmOverride != null) {
                            "Manual BPM (Detected: ${tempo.primaryBpm})"
                        } else {
                            "Detected BPM • ${tempo.confidencePercent}% confidence"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "½× ${tempo.halfTimeBpm}  |  2× ${tempo.doubleTimeBpm}",
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanPrimary
                    )
                    Text(
                        text = "${tempo.beatPositionsSec.size} tracked beats",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // Manual BPM Correction & Tap Tempo
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onAdjustBpm(tempo.effectiveBpm - 1f) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.testTag("bpm_minus_button")
                ) { Text("-1") }

                OutlinedButton(
                    onClick = { onAdjustBpm(tempo.effectiveBpm + 1f) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.testTag("bpm_plus_button")
                ) { Text("+1") }

                OutlinedButton(
                    onClick = { onAdjustBpm(tempo.effectiveBpm * 0.5f) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.testTag("bpm_half_button")
                ) { Text("½×") }

                OutlinedButton(
                    onClick = { onAdjustBpm(tempo.effectiveBpm * 2f) },
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.testTag("bpm_double_button")
                ) { Text("2×") }

                Button(
                    onClick = onTapTempo,
                    colors = ButtonDefaults.buttonColors(containerColor = DrumsAmber, contentColor = ObsidianBg),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tap_tempo_button")
                ) {
                    Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("TAP", fontWeight = FontWeight.Bold)
                }
            }

            if (tempo.manualBpmOverride != null) {
                TextButton(onClick = onResetBpm, modifier = Modifier.align(Alignment.End)) {
                    Text("Reset to Auto-Detected BPM (${tempo.primaryBpm})")
                }
            }

            // Tempo Variation Segments
            if (tempo.tempoSegments.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (tempo.hasTempoVariation) {
                            "TEMPO VARIATIONS DETECTED"
                        } else {
                            "LOCAL TEMPO TIMELINE (STEADY)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (tempo.hasTempoVariation) DrumsAmber else EmeraldSuccess
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tempo.tempoSegments.take(6).forEach { seg ->
                            Surface(
                                color = ConsoleSurfaceLowest,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, ConsoleBorder, RoundedCornerShape(8.dp))
                            ) {
                                Column(
                                    modifier = Modifier.padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("${seg.bpm}", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                                    Text(
                                        "${seg.startSec.toInt()}s-${seg.endSec.toInt()}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyAndScaleCard(theory: MusicTheoryAnalysis) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("TONAL & MODAL ANALYSIS", style = MaterialTheme.typography.labelMedium, color = MelodyViolet)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = theory.keyLabel,
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Root: ${theory.rootNote} • Scale: ${theory.scaleType}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CyanPrimary
                    )
                }
                Surface(
                    color = MelodyViolet.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.border(1.dp, MelodyViolet.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "${theory.confidencePercent}%",
                            style = MaterialTheme.typography.titleLarge,
                            color = MelodyViolet
                        )
                        Text("Confidence", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }

            val sign = if (theory.tuningCentsOffset >= 0f) "+" else ""
            Text(
                text = "Estimated Reference Tuning: A4 = 440 Hz ($sign${theory.tuningCentsOffset} cents)",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )

            // Ambiguity / Uncertainty Alert
            Surface(
                color = if (theory.isAmbiguous) DrumsAmber.copy(alpha = 0.12f) else EmeraldSuccess.copy(alpha = 0.10f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (theory.isAmbiguous) DrumsAmber.copy(alpha = 0.35f) else EmeraldSuccess.copy(alpha = 0.3f),
                        RoundedCornerShape(10.dp)
                    )
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (theory.isAmbiguous) {
                        Icon(
                            Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = DrumsAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = theory.uncertaintyNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }

            if (theory.alternativeScales.isNotEmpty()) {
                Text("PLAUSIBLE ALTERNATIVE SCALES", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    theory.alternativeScales.forEach { alt ->
                        Surface(
                            color = ConsoleSurfaceHigh,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, ConsoleBorder, RoundedCornerShape(8.dp))
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = "${alt.rootNote} ${alt.scaleType}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "${alt.confidencePercent}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChromagramAndNotesCard(theory: MusicTheoryAnalysis) {
    val notes = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("12-NOTE HARMONIC PITCH CLASS PROFILE (HPCP)", style = MaterialTheme.typography.labelMedium, color = CyanPrimary)
            ChromagramVisualizer(bins = theory.chromagram12, rootNote = theory.rootNote)
            Row(modifier = Modifier.fillMaxWidth()) {
                notes.forEach { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (note == theory.rootNote) CyanPrimary else TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text("DETECTED PROMINENT NOTES", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                theory.detectedNotes.forEach { note ->
                    Surface(
                        color = if (note == theory.rootNote) CyanPrimary.copy(alpha = 0.2f) else ConsoleSurfaceHigh,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.border(
                            1.dp,
                            if (note == theory.rootNote) CyanPrimary else ConsoleBorder,
                            RoundedCornerShape(6.dp)
                        )
                    ) {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (note == theory.rootNote) CyanPrimary else TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChordProgressionCard(theory: MusicTheoryAnalysis) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ConsoleSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, ConsoleBorder, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("DETECTED CHORD PROGRESSION", style = MaterialTheme.typography.labelMedium, color = EmeraldSuccess)
            if (theory.chordProgression.isEmpty()) {
                Text(
                    text = "No distinct harmonic chord changes detected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    theory.chordProgression.forEach { chord ->
                        Surface(
                            color = ConsoleSurfaceHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.border(1.dp, ConsoleBorder, RoundedCornerShape(10.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = chord.chordLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "${chord.startSec.toInt()}s-${chord.endSec.toInt()}s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
