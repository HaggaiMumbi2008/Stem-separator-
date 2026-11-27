package com.example.audio.io

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.audio.dsp.NativeDspBridge
import com.example.domain.model.SeparationProject
import com.example.domain.model.StemType
import com.example.domain.model.WavBitDepth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

data class ExportResult(
    val exportedFiles: List<String>,
    val destinationLabel: String
)

object WavExporter {

    suspend fun exportStems(
        context: Context,
        project: SeparationProject,
        stemsToExport: List<StemType>,
        bitDepth: WavBitDepth,
        preserveOriginalSampleRate: Boolean
    ): ExportResult = withContext(Dispatchers.IO) {
        val safeTitle = project.title
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .take(40)
            .ifBlank { "stemx_track" }
        val targetRate = if (preserveOriginalSampleRate && project.sourceSampleRate > 0) {
            project.sourceSampleRate
        } else {
            AudioDecoder.TARGET_INFERENCE_SAMPLE_RATE
        }

        val exportedNames = mutableListOf<String>()
        val tempDir = File(context.cacheDir, "export_tmp").apply { mkdirs() }

        for (stem in stemsToExport) {
            val srcPath = when (stem) {
                StemType.VOCALS -> project.vocalsPath
                StemType.DRUMS -> project.drumsPath
                StemType.MELODY -> project.melodyPath
            }
            val srcFile = File(srcPath)
            if (!srcFile.exists()) continue

            val decoded = WavCodec.readWav(srcFile)
            val (outL, outR) = if (decoded.sampleRate != targetRate) {
                NativeDspBridge.resampleStereo(decoded.left, decoded.right, decoded.sampleRate, targetRate)
            } else {
                decoded.left to decoded.right
            }

            val bitTag = when (bitDepth) {
                WavBitDepth.PCM_16 -> "16bit"
                WavBitDepth.PCM_24 -> "24bit"
                WavBitDepth.FLOAT_32 -> "32f"
            }
            val fileName = "${safeTitle}_${stem.label}_${targetRate}Hz_${bitTag}.wav"
            val tmpWav = File(tempDir, fileName)
            WavCodec.writeWav(tmpWav, outL, outR, targetRate, bitDepth)

            saveToMusicCollection(context, tmpWav, fileName, safeTitle)
            tmpWav.delete()
            exportedNames.add(fileName)
        }

        val folderLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Music/STEMX AI/$safeTitle"
        } else {
            "${context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.absolutePath}/STEMX_AI/$safeTitle"
        }

        ExportResult(exportedFiles = exportedNames, destinationLabel = folderLabel)
    }

    private fun saveToMusicCollection(
        context: Context,
        sourceFile: File,
        displayName: String,
        projectSubfolder: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(
                    MediaStore.Audio.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MUSIC}/STEMX AI/$projectSubfolder"
                )
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore entry for $displayName")

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, 65536)
                }
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: context.filesDir
            val destDir = File(baseDir, "STEMX_AI/$projectSubfolder").apply { mkdirs() }
            sourceFile.copyTo(File(destDir, displayName), overwrite = true)
        }
    }
}
