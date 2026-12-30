package com.shahid.jarvis.wakeword

/**
 * Common interface for on-device wake word detection ("Hey Shahid").
 * Audio stays completely on device until the wake word triggers.
 */
interface WakeWordEngine {
    val name: String
    fun start(
        onWakeWordDetected: () -> Unit,
        onStatusChanged: (String) -> Unit
    ): Boolean
    fun stop()
    fun release()
}
