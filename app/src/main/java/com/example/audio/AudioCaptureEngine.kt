package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import com.example.core.model.AudioInputDevice
import com.example.core.model.AudioMeterState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

class AudioCaptureEngine(private val context: Context) {

    companion object {
        const val SAMPLE_RATE = 48_000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _availableDevices = MutableStateFlow<List<AudioInputDevice>>(emptyList())
    val availableDevices: StateFlow<List<AudioInputDevice>> = _availableDevices.asStateFlow()

    private val _meterState = MutableStateFlow(AudioMeterState())
    val meterState: StateFlow<AudioMeterState> = _meterState.asStateFlow()

    private var selectedDeviceId: Int? = null
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null

    @Volatile
    private var pcmSink: ((ByteArray, Int, Long) -> Unit)? = null

    fun refreshInputDevices() {
        val raw = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val mapped = raw.mapNotNull { info ->
            val typeLabel = when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Internal Mic"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset"
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Audio"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
                else -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        info.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    ) "BLE Headset" else null
                }
            } ?: return@mapNotNull null

            val isExternal = info.type != AudioDeviceInfo.TYPE_BUILTIN_MIC
            val name = info.productName?.toString()?.takeIf { it.isNotBlank() } ?: typeLabel
            AudioInputDevice(
                id = info.id,
                name = name,
                typeLabel = typeLabel,
                isExternal = isExternal
            )
        }.distinctBy { it.id }

        _availableDevices.value = mapped
        updateActiveDeviceLabel()
    }

    fun selectInputDevice(deviceId: Int?) {
        selectedDeviceId = deviceId
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val targetInfo = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.id == deviceId }
            audioRecord?.preferredDevice = targetInfo
        }
        updateActiveDeviceLabel()
    }

    private fun updateActiveDeviceLabel() {
        val current = _availableDevices.value.firstOrNull { it.id == selectedDeviceId }
            ?: _availableDevices.value.firstOrNull { !it.isExternal }
            ?: _availableDevices.value.firstOrNull()
        _meterState.value = _meterState.value.copy(
            activeDeviceName = current?.name ?: "Internal Mic"
        )
    }

    @SuppressLint("MissingPermission")
    fun startMonitoring() {
        if (captureJob?.isActive == true) return
        refreshInputDevices()

        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
            .coerceAtLeast(4096)
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                minBuf * 2
            )
        }.getOrNull() ?: return

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && selectedDeviceId != null) {
            val targetInfo = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.id == selectedDeviceId }
            record.preferredDevice = targetInfo
        }

        audioRecord = record
        runCatching { record.startRecording() }.onFailure {
            record.release()
            audioRecord = null
            return
        }

        captureJob = scope.launch {
            val bufferSize = 2048
            val shortBuf = ShortArray(bufferSize)
            val byteBuf = ByteArray(bufferSize * 2)

            while (isActive) {
                val read = record.read(shortBuf, 0, bufferSize)
                if (read > 0) {
                    val timestampNs = System.nanoTime()
                    var sumSq = 0.0
                    var peak = 0
                    for (i in 0 until read) {
                        val s = shortBuf[i].toInt()
                        val absVal = abs(s)
                        if (absVal > peak) peak = absVal
                        sumSq += (s * s).toDouble()
                        byteBuf[i * 2] = (s and 0xFF).toByte()
                        byteBuf[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    val rms = sqrt(sumSq / read)
                    val rmsDb = if (rms > 1.0) (20.0 * log10(rms / 32767.0)).toFloat().coerceIn(-60f, 0f) else -60f
                    val peakDb = if (peak > 1) (20.0 * log10(peak / 32767.0)).toFloat().coerceIn(-60f, 0f) else -60f

                    _meterState.value = _meterState.value.copy(
                        rmsDb = rmsDb,
                        peakDb = peakDb,
                        isClipping = peak >= 32400
                    )

                    pcmSink?.invoke(byteBuf, read * 2, timestampNs)
                }
            }
        }
    }

    fun attachPcmSink(sink: ((ByteArray, Int, Long) -> Unit)?) {
        pcmSink = sink
    }

    fun stopMonitoring() {
        pcmSink = null
        captureJob?.cancel()
        captureJob = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        _meterState.value = _meterState.value.copy(peakDb = -60f, rmsDb = -60f, isClipping = false)
    }
}
