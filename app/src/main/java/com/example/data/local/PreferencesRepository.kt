package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.SeparationQuality
import com.example.domain.model.WavBitDepth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.stemxDataStore: DataStore<Preferences> by preferencesDataStore(name = "stemx_settings")

data class EngineSettings(
    val quality: SeparationQuality = SeparationQuality.HIGH_QUALITY,
    val exportBitDepth: WavBitDepth = WavBitDepth.PCM_24,
    val preserveOriginalSampleRate: Boolean = true,
    val executionProvider: ExecutionProvider = ExecutionProvider.CPU_XNNPACK,
    val inferenceThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val QUALITY = stringPreferencesKey("separation_quality")
        val BIT_DEPTH = stringPreferencesKey("export_bit_depth")
        val PRESERVE_SR = booleanPreferencesKey("preserve_original_sr")
        val EXEC_PROVIDER = stringPreferencesKey("execution_provider")
        val THREADS = intPreferencesKey("inference_threads")
    }

    val settingsFlow: Flow<EngineSettings> = context.stemxDataStore.data.map { prefs ->
        EngineSettings(
            quality = prefs[Keys.QUALITY]?.let {
                runCatching { SeparationQuality.valueOf(it) }.getOrNull()
            } ?: SeparationQuality.HIGH_QUALITY,
            exportBitDepth = prefs[Keys.BIT_DEPTH]?.let {
                runCatching { WavBitDepth.valueOf(it) }.getOrNull()
            } ?: WavBitDepth.PCM_24,
            preserveOriginalSampleRate = prefs[Keys.PRESERVE_SR] ?: true,
            executionProvider = prefs[Keys.EXEC_PROVIDER]?.let {
                runCatching { ExecutionProvider.valueOf(it) }.getOrNull()
            } ?: ExecutionProvider.CPU_XNNPACK,
            inferenceThreads = prefs[Keys.THREADS]
                ?: Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        )
    }

    suspend fun setQuality(quality: SeparationQuality) {
        context.stemxDataStore.edit { it[Keys.QUALITY] = quality.name }
    }

    suspend fun setExportBitDepth(bitDepth: WavBitDepth) {
        context.stemxDataStore.edit { it[Keys.BIT_DEPTH] = bitDepth.name }
    }

    suspend fun setPreserveOriginalSampleRate(preserve: Boolean) {
        context.stemxDataStore.edit { it[Keys.PRESERVE_SR] = preserve }
    }

    suspend fun setExecutionProvider(provider: ExecutionProvider) {
        context.stemxDataStore.edit { it[Keys.EXEC_PROVIDER] = provider.name }
    }

    suspend fun setInferenceThreads(threads: Int) {
        context.stemxDataStore.edit { it[Keys.THREADS] = threads.coerceIn(1, 8) }
    }
}
