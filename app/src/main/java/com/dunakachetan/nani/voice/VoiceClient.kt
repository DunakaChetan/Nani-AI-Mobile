package com.dunakachetan.nani.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.dunakachetan.nani.config.NaniConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Voice & OCR client matching Nani's Colab architecture:
 * - Records 16kHz PCM mic audio + reports real-time amplitude for the 120Hz Voice Orb
 * - Sends audio to Colab `STT_URL` (`voice.naniai.me/transcribe`)
 * - Speaks answers via Colab `TTS_URL` (`voice.naniai.me/speak`), falling back cleanly to Android TTS
 * - Extracts document/image text via Colab `OCR_URL` (`voice.naniai.me/ocr`)
 */
class VoiceClient(
    private val context: Context,
    private val config: NaniConfig,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private var androidTts: TextToSpeech? = null
    private var androidTtsReady = false
    private val recording = AtomicBoolean(false)
    private var pcmBuffer = ByteArrayOutputStream()
    private var activeTrack: AudioTrack? = null

    init {
        Handler(Looper.getMainLooper()).post {
            androidTts = TextToSpeech(context.applicationContext) { status ->
                androidTtsReady = status == TextToSpeech.SUCCESS
                if (androidTtsReady) {
                    androidTts?.language = Locale.US
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startRecording(onAmplitude: (Float) -> Unit) {
        if (recording.getAndSet(true)) return
        pcmBuffer = ByteArrayOutputStream()
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3200)

        Thread {
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf,
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recording.set(false)
                return@Thread
            }
            val buf = ByteArray(minBuf)
            recorder.startRecording()
            try {
                while (recording.get()) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read > 0) {
                        synchronized(pcmBuffer) { pcmBuffer.write(buf, 0, read) }
                        var sumSq = 0.0
                        val shorts = read / 2
                        val bb = ByteBuffer.wrap(buf, 0, read).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until shorts) {
                            val s = bb.short.toDouble() / 32768.0
                            sumSq += s * s
                        }
                        val rms = if (shorts > 0) sqrt(sumSq / shorts).toFloat() else 0f
                        onAmplitude((rms * 4.5f).coerceIn(0f, 1f))
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                onAmplitude(0f)
            }
        }.start()
    }

    fun stopAndTranscribe(): String {
        recording.set(false)
        Thread.sleep(90)
        val pcm = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (pcm.size < 1600) return ""
        val wav = wrapPcmAsWav(pcm, 16000, 1, 16)

        val sttUrl = config.getEndpoints().sttUrl
        if (sttUrl.isNotBlank()) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "voice.wav",
                    wav.toRequestBody("audio/wav".toMediaType()),
                )
                .build()
            val req = Request.Builder().url(sttUrl).post(body).build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val txt = JSONObject(resp.body?.string().orEmpty()).optString("text", "").trim()
                        if (txt.isNotEmpty()) return txt
                    }
                }
            }
        }
        return ""
    }

    fun speak(text: String, onDone: () -> Unit = {}) {
        val clean = text
            .replace(Regex("`+[^`]*`+"), " ")
            .replace(Regex("[*_#>]"), "")
            .trim()
        if (clean.isEmpty()) {
            onDone()
            return
        }
        stopSpeaking()

        val ttsUrl = config.getEndpoints().ttsUrl
        if (ttsUrl.isNotBlank()) {
            val payload = JSONObject().apply { put("text", clean.take(1200)) }
            val req = Request.Builder()
                .url(ttsUrl)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val played = runCatching {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val wavBytes = resp.body?.bytes() ?: return@use false
                    playWavBytes(wavBytes)
                    true
                }
            }.getOrDefault(false)
            if (played) {
                onDone()
                return
            }
        }

        if (androidTtsReady) {
            androidTts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "nani_tts")
        }
        onDone()
    }

    fun stopSpeaking() {
        runCatching { activeTrack?.stop() }
        runCatching { activeTrack?.release() }
        activeTrack = null
        runCatching { androidTts?.stop() }
    }

    fun ocrImageBytes(jpegBytes: ByteArray): String {
        val ocrUrl = config.getEndpoints().ocrUrl
        if (ocrUrl.isBlank()) return ""
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "image.jpg", jpegBytes.toRequestBody("image/jpeg".toMediaType()))
            .build()
        val req = Request.Builder().url(ocrUrl).post(body).build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val obj = JSONObject(resp.body?.string().orEmpty())
                obj.optString("text", obj.optString("ocr_text", "")).trim()
            }
        }.getOrDefault("")
    }

    private fun playWavBytes(wav: ByteArray) {
        if (wav.size <= 44) return
        val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        val channels = bb.getShort(22).toInt().coerceAtLeast(1)
        val sampleRate = bb.getInt(24).coerceIn(8000, 48000)
        val pcmOffset = 44
        val pcmLen = wav.size - pcmOffset
        val chCfg = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, chCfg, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(pcmLen)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(chCfg)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        activeTrack = track
        track.write(wav, pcmOffset, pcmLen)
        track.play()
        val durationMs = ((pcmLen.toDouble() / (sampleRate * channels * 2)) * 1000.0).toLong() + 120L
        Thread.sleep(durationMs.coerceIn(100L, 45000L))
        runCatching { track.stop(); track.release() }
        if (activeTrack === track) activeTrack = null
    }

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(pcm.size)
        }.array()
        return header + pcm
    }

    fun shutdown() {
        recording.set(false)
        stopSpeaking()
        runCatching { androidTts?.shutdown() }
    }
}
