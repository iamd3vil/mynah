package dev.mynah.app

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.util.concurrent.atomic.AtomicBoolean

class AudioCapture {
    private val running = AtomicBoolean(true)

    fun stop() { running.set(false) }

    @SuppressLint("MissingPermission") // The visible start activity checks RECORD_AUDIO.
    fun start(started: () -> Unit, finished: (Result<FloatArray>) -> Unit) {
        Thread({
            val result = runCatching {
                val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                check(minimum > 0) { "This device cannot record 16 kHz audio" }
                val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, 6400))
                try {
                    check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone initialization failed" }
                    check(running.get()) { "Recording cancelled" }
                    recorder.startRecording()
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone could not start" }
                    mainHandler.post { started() }
                    val samples = FloatArray(16000 * 60)
                    val buffer = ShortArray(1600)
                    var length = 0
                    while (running.get() && length < samples.size) {
                        val count = recorder.read(buffer, 0, minOf(buffer.size, samples.size - length), AudioRecord.READ_BLOCKING)
                        check(count > 0) { "Microphone read failed. Check microphone privacy settings." }
                        for (i in 0 until count) samples[length++] = buffer[i] / 32768f
                    }
                    check(length >= 4000) { "Recording was too short" }
                    check((0 until length).any { kotlin.math.abs(samples[it]) > 0.001f }) { "No microphone audio. Check microphone privacy settings." }
                    samples.copyOf(length)
                } finally {
                    try {
                        if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
                    } finally {
                        recorder.release()
                    }
                }
            }
            mainHandler.post { finished(result) }
        }, "mynah-microphone").start()
    }
}
