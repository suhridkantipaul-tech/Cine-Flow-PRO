package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.ColorProfileMode
import com.example.core.model.RecordingConfig
import com.example.core.model.StabilizationMode
import com.example.core.model.VideoCodec
import com.example.core.model.VideoResolution
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.cineDataStore: DataStore<Preferences> by preferencesDataStore(name = "cineflow_settings")

data class PersistedSettings(
    val recordingConfig: RecordingConfig = RecordingConfig(),
    val showRuleOfThirdsGrid: Boolean = true,
    val showHistogramOverlay: Boolean = true,
    val preferredAudioDeviceId: Int? = null
)

class CinePreferences(private val context: Context) {

    private object Keys {
        val RESOLUTION = stringPreferencesKey("resolution")
        val FPS = intPreferencesKey("fps")
        val CODEC = stringPreferencesKey("codec")
        val BITRATE_MBPS = intPreferencesKey("bitrate_mbps")
        val STABILIZATION = stringPreferencesKey("stabilization")
        val COLOR_PROFILE = stringPreferencesKey("color_profile")
        val APPLY_LUT_TO_REC = booleanPreferencesKey("apply_lut_to_rec")
        val RECORD_MASK_SIDECAR = booleanPreferencesKey("record_mask_sidecar")
        val SHOW_GRID = booleanPreferencesKey("show_grid")
        val SHOW_HISTOGRAM = booleanPreferencesKey("show_histogram")
        val AUDIO_DEVICE_ID = intPreferencesKey("audio_device_id")
    }

    val settingsFlow: Flow<PersistedSettings> = context.cineDataStore.data.map { prefs ->
        val res = runCatching {
            VideoResolution.valueOf(prefs[Keys.RESOLUTION] ?: VideoResolution.FHD_1080P.name)
        }.getOrDefault(VideoResolution.FHD_1080P)

        val codec = runCatching {
            VideoCodec.valueOf(prefs[Keys.CODEC] ?: VideoCodec.H264.name)
        }.getOrDefault(VideoCodec.H264)

        val stab = runCatching {
            StabilizationMode.valueOf(prefs[Keys.STABILIZATION] ?: StabilizationMode.EIS.name)
        }.getOrDefault(StabilizationMode.EIS)

        val profile = runCatching {
            ColorProfileMode.valueOf(prefs[Keys.COLOR_PROFILE] ?: ColorProfileMode.STANDARD.name)
        }.getOrDefault(ColorProfileMode.STANDARD)

        PersistedSettings(
            recordingConfig = RecordingConfig(
                resolution = res,
                fps = prefs[Keys.FPS] ?: 30,
                codec = codec,
                bitrateMbps = prefs[Keys.BITRATE_MBPS] ?: 35,
                stabilization = stab,
                colorProfile = profile,
                applyLutToRecording = prefs[Keys.APPLY_LUT_TO_REC] ?: false,
                recordPortraitMaskSidecar = prefs[Keys.RECORD_MASK_SIDECAR] ?: true
            ),
            showRuleOfThirdsGrid = prefs[Keys.SHOW_GRID] ?: true,
            showHistogramOverlay = prefs[Keys.SHOW_HISTOGRAM] ?: true,
            preferredAudioDeviceId = prefs[Keys.AUDIO_DEVICE_ID]
        )
    }

    suspend fun updateRecordingConfig(config: RecordingConfig) {
        context.cineDataStore.edit { prefs ->
            prefs[Keys.RESOLUTION] = config.resolution.name
            prefs[Keys.FPS] = config.fps
            prefs[Keys.CODEC] = config.codec.name
            prefs[Keys.BITRATE_MBPS] = config.bitrateMbps
            prefs[Keys.STABILIZATION] = config.stabilization.name
            prefs[Keys.COLOR_PROFILE] = config.colorProfile.name
            prefs[Keys.APPLY_LUT_TO_REC] = config.applyLutToRecording
            prefs[Keys.RECORD_MASK_SIDECAR] = config.recordPortraitMaskSidecar
        }
    }

    suspend fun updateGridOverlay(enabled: Boolean) {
        context.cineDataStore.edit { it[Keys.SHOW_GRID] = enabled }
    }

    suspend fun updateHistogramOverlay(enabled: Boolean) {
        context.cineDataStore.edit { it[Keys.SHOW_HISTOGRAM] = enabled }
    }

    suspend fun updatePreferredAudioDevice(deviceId: Int?) {
        context.cineDataStore.edit {
            if (deviceId == null) it.remove(Keys.AUDIO_DEVICE_ID)
            else it[Keys.AUDIO_DEVICE_ID] = deviceId
        }
    }
}
