package dev.mynah.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class NativeSmokeTest {
    @Test fun downloadsLoadsAndTranscribesUsingTheRealNativeEngine() {
        assumeTrue("Pass -e modelSmoke true and wavFile for the model smoke test",
            InstrumentationRegistry.getArguments().getString("modelSmoke") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as MynahApp
        loadTinyModel()
        val path = InstrumentationRegistry.getArguments().getString("wavFile") ?: error("Missing wavFile")
        val wav = ByteBuffer.wrap(File(path).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        require(wav.getInt(0) == 0x46464952 && wav.getInt(8) == 0x45564157) { "Not a WAV file" }
        var pcm: FloatArray? = null
        var offset = 12
        while (offset + 8 <= wav.limit()) {
            val id = wav.getInt(offset)
            val size = wav.getInt(offset + 4)
            require(size >= 0 && offset + 8L + size <= wav.limit())
            if (id == 0x20746d66) {
                require(wav.getShort(offset + 8).toInt() == 1)
                require(wav.getShort(offset + 10).toInt() == 1)
                require(wav.getInt(offset + 12) == 16000)
                require(wav.getShort(offset + 22).toInt() == 16)
            }
            if (id == 0x61746164) pcm = FloatArray(size / 2) { i -> wav.getShort(offset + 8 + i * 2) / 32768f }
            offset += 8 + size + size % 2
        }
        val text = awaitModelOperation<String> { done -> app.models.transcribe(pcm ?: error("No PCM data"), done) }
        assertTrue("Unexpected transcript", text.lowercase().contains("ask not"))
        assertTrue("Unexpected transcript", text.lowercase().contains("country"))
    }

}
