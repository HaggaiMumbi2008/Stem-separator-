package com.example.audio.ai

import android.content.Context
import android.net.Uri
import com.example.audio.io.AudioDecoder
import com.example.domain.model.ModelPackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object OfflineModelImporter {

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        modelsDir: File
    ): ModelPackInfo = withContext(Dispatchers.IO) {
        modelsDir.mkdirs()
        val displayName = AudioDecoder.queryDisplayName(context, uri)
        val lower = displayName.lowercase()

        var importedOnnxFile: File? = null
        var licenseNote: String? = null

        if (lower.endsWith(".zip") || lower.endsWith(".stemxpack")) {
            context.contentResolver.openInputStream(uri)?.use { rawIn ->
                ZipInputStream(rawIn).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val entryName = File(entry.name).name
                            val entryLower = entryName.lowercase()
                            if (entryLower.endsWith(".onnx")) {
                                val outFile = File(modelsDir, "${System.currentTimeMillis()}_$entryName")
                                FileOutputStream(outFile).use { out -> zis.copyTo(out) }
                                importedOnnxFile = outFile
                            } else if (entryLower.contains("license") || entryLower.contains("notice")) {
                                val text = zis.readBytes().toString(Charsets.UTF_8).trim()
                                if (text.isNotEmpty()) {
                                    licenseNote = text.lineSequence().take(3).joinToString(" ").take(140)
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: throw IllegalStateException("Unable to read model pack archive")
        } else if (lower.endsWith(".onnx")) {
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val outFile = File(modelsDir, "${System.currentTimeMillis()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, 65536)
                }
            } ?: throw IllegalStateException("Unable to read ONNX file")
            importedOnnxFile = outFile
        } else {
            throw IllegalArgumentException("Unsupported model pack format. Select a .onnx, .zip, or .stemxpack file.")
        }

        val onnxFile = importedOnnxFile
            ?: throw IllegalArgumentException("Archive did not contain an .onnx model checkpoint")

        return@withContext try {
            OnnxModelInspector.inspectOnnxFile(
                file = onnxFile,
                displayName = displayName.removeSuffix(".onnx").removeSuffix(".zip").removeSuffix(".stemxpack"),
                isBuiltIn = false,
                customLicense = licenseNote
            )
        } catch (t: Throwable) {
            onnxFile.delete()
            throw IllegalArgumentException("Invalid or unsupported ONNX checkpoint: ${t.message}", t)
        }
    }
}
