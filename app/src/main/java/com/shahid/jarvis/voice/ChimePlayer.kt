package com.shahid.jarvis.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates short synthesized futuristic chimes (no external audio assets needed).
 */
object ChimePlayer {

    fun playWakeChime() {
        playNotes(listOf(660.0 to 70, 990.0 to 110))
    }

    fun playDoneChime() {
        playNotes(listOf(880.0 to 65, 1175.0 to 90))
    }

    fun playCancelChime() {
        playNotes(listOf(440.0 to 80, 310.0 to 100))
    }

    private fun playNotes(notes: List<Pair<Double, Int>>) {
        Thread {
            try {
                val sampleRate = 22050
                val totalSamples = notes.sumOf { (sampleRate * it.second) / 1000 }
                val pcm = ShortArray(totalSamples)
                var offset = 0
                for ((freq, durationMs) in notes) {
                    val count = (sampleRate * durationMs) / 1000
                    for (i in 0 until count) {
                        val env = when {
                            i < count * 0.12 -> i / (count * 0.12)
                            i > count * 0.72 -> (count - i) / (count * 0.28)
                            else -> 1.0
                        }.coerceIn(0.0, 1.0)
                        val sample = sin(2.0 * PI * freq * i / sampleRate) * env * 0.28
                        pcm[offset + i] = (sample * Short.MAX_VALUE).toInt().toShort()
                    }
                    offset += count
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                val totalMs = notes.sumOf { it.second }.toLong()
                Thread.sleep(totalMs + 60)
                track.stop()
                track.release()
            } catch (_: Exception) {
                // Ignore audio output errors silently on devices without sound
            }
        }.start()
    }
}
