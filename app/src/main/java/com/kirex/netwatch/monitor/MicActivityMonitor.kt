package com.kirex.netwatch.monitor

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.HandlerThread
import com.kirex.netwatch.data.ResearchEventEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors global microphone recording start/stop events using Android's AudioRecordingCallback
 * without requiring the RECORD_AUDIO permission.
 */
class MicActivityMonitor(
    context: Context,
    private val deviceContextMonitor: DeviceContextMonitor,
    private val onEvent: (ResearchEventEntity) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var handlerThread: HandlerThread? = null
    private var lastActiveCount = 0

    private val callback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            val activeConfigs = configs.filter { !it.isClientSilenced }
            val currentActive = activeConfigs.size
            val state = deviceContextMonitor.snapshot()

            if (currentActive > 0 && lastActiveCount == 0) {
                _isMicActive.value = true
                val sources = activeConfigs.joinToString(", ") { "src=${it.clientAudioSource}" }
                onEvent(
                    ResearchEventEntity(
                        timestampMs = System.currentTimeMillis(),
                        eventType = "MIC_START",
                        label = "Microphone recording started",
                        details = "active_sessions=$currentActive ($sources)",
                        screenOn = state.screenOn,
                        deviceLocked = state.deviceLocked
                    )
                )
            } else if (currentActive == 0 && lastActiveCount > 0) {
                _isMicActive.value = false
                onEvent(
                    ResearchEventEntity(
                        timestampMs = System.currentTimeMillis(),
                        eventType = "MIC_STOP",
                        label = "Microphone recording stopped",
                        details = "active_sessions=0",
                        screenOn = state.screenOn,
                        deviceLocked = state.deviceLocked
                    )
                )
            }
            lastActiveCount = currentActive
        }
    }

    fun start() {
        val thread = HandlerThread("NetWatch-MicMonitor").apply { start() }
        handlerThread = thread
        try {
            val initialActive = audioManager.activeRecordingConfigurations.count { !it.isClientSilenced }
            lastActiveCount = initialActive
            _isMicActive.value = initialActive > 0
            audioManager.registerAudioRecordingCallback(callback, Handler(thread.looper))
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            audioManager.unregisterAudioRecordingCallback(callback)
        } catch (_: Exception) {
        }
        handlerThread?.quitSafely()
        handlerThread = null
        lastActiveCount = 0
        _isMicActive.value = false
    }

    companion object {
        private val _isMicActive = MutableStateFlow(false)
        val isMicActive: StateFlow<Boolean> = _isMicActive.asStateFlow()
    }
}
