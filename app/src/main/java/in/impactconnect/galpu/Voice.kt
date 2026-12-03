package `in`.impactconnect.galpu

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.whispercpp.whisper.WhisperContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Microphone capture (16 kHz mono) and on-device speech to text with whisper.cpp. */
class Voice(private val ctx: Context) {
    companion object {
        const val RATE = 16000
        const val MAX_SECONDS = 20
        const val BASE_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin"
        const val BASE_SHA256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"
        const val BASE_FILE = "ggml-base-q5_1.bin"
    }

    @Volatile private var whisper: WhisperContext? = null
    @Volatile var modelName: String = ""
        private set
    @Volatile private var recording = false
    /** Current mic level 0..1 for the waveform. */
    @Volatile var level: Float = 0f
        private set
    private var recordThread: Thread? = null
    private val samples = ArrayList<ShortArray>()

    private fun baseFile() = File(ctx.filesDir, BASE_FILE)
    fun betterVoiceInstalled() = baseFile().exists()

    /** Load the better model when present, otherwise the small one built into the app. */
    @Synchronized
    fun loadModel() {
        whisper?.release()
        whisper = null
        whisper = if (betterVoiceInstalled()) {
            try { modelName = "base"; WhisperContext.fromFile(baseFile().absolutePath) }
            catch (e: Exception) { baseFile().delete(); modelName = "tiny"; WhisperContext.fromAsset(ctx.assets, "models/ggml-tiny-q5_1.bin") }
        } else {
            modelName = "tiny"
            WhisperContext.fromAsset(ctx.assets, "models/ggml-tiny-q5_1.bin")
        }
    }

    fun ready() = whisper != null

    @Suppress("MissingPermission")
    fun start(): Boolean {
        if (recording) return false
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE))
        } catch (e: Exception) { return false }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        samples.clear()
        recording = true
        rec.startRecording()
        recordThread = Thread {
            val buf = ShortArray(RATE / 4)
            var total = 0
            while (recording && total < RATE * MAX_SECONDS) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) {
                    samples.add(buf.copyOf(n)); total += n
                    var sum = 0.0; for (i in 0 until n) { val v = buf[i] / 32768.0; sum += v * v }
                    level = Math.min(1.0, Math.sqrt(sum / n) * 6.0).toFloat()
                } else if (n < 0) break
            }
            try { rec.stop() } catch (_: Exception) {}
            rec.release()
            recording = false
            level = 0f
        }.also { it.start() }
        return true
    }

    fun isRecording() = recording

    /** Stop and return the captured audio as floats, or null when it was too short. */
    fun stop(): FloatArray? {
        recording = false
        recordThread?.join(2000)
        val total = samples.sumOf { it.size }
        if (total < RATE / 2) return null
        val out = FloatArray(total)
        var i = 0
        for (s in samples) for (v in s) out[i++] = v / 32768f
        return out
    }

    /** lang is "en" or "hi". Runs on the calling thread, keep it off the UI thread. */
    fun transcribe(audio: FloatArray, lang: String): String {
        val w = whisper ?: return ""
        return w.transcribe(audio, lang)
    }

    /** Download the optional base model once, check its SHA-256, then switch to it. */
    fun downloadBetter(onProgress: (Int) -> Unit): Boolean {
        val tmp = File(ctx.filesDir, "$BASE_FILE.part")
        return try {
            val c = URL(BASE_URL).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            if (c.responseCode != 200) return false
            val size = c.contentLength.toLong()
            val md = MessageDigest.getInstance("SHA-256")
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (size > 0) onProgress((done * 100 / size).toInt())
                    }
                }
            }
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (hex != BASE_SHA256) { tmp.delete(); return false }
            tmp.renameTo(baseFile())
            loadModel()
            true
        } catch (e: Exception) {
            tmp.delete()
            false
        }
    }
}
