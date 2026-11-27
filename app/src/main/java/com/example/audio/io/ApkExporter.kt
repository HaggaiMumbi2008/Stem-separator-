package com.example.audio.io

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

data class ApkExportResult(
    val fileName: String,
    val sizeBytes: Long,
    val destinationLabel: String
)

object ApkExporter {

    suspend fun exportCurrentApkToDownloads(context: Context): ApkExportResult =
        withContext(Dispatchers.IO) {
            val sourceApk = File(context.applicationInfo.sourceDir)
            if (!sourceApk.exists() || !sourceApk.canRead()) {
                throw IllegalStateException("Installed APK package is not readable on this device.")
            }

            val fileName = "STEMX_AI_offline.apk"
            val sizeBytes = sourceApk.length()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Unable to create APK entry in Downloads.")

                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceApk).use { input ->
                        input.copyTo(out, 65536)
                    }
                } ?: throw IllegalStateException("Unable to open output stream for APK.")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                ApkExportResult(
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    destinationLabel = "Downloads/$fileName"
                )
            } else {
                val destDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: context.filesDir
                destDir.mkdirs()
                val destFile = File(destDir, fileName)
                sourceApk.copyTo(destFile, overwrite = true)

                ApkExportResult(
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    destinationLabel = destFile.absolutePath
                )
            }
        }
}
