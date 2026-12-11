package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.util.Log
import com.example.BuildConfig
import com.example.ai.FreeLlmProviderCatalog
import com.example.model.VoiceGender
import com.example.model.VoiceToneStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "ElevenLabsTtsClient"

object ElevenLabsVoiceCatalog {
    const val DEFAULT_BASE_URL = "https://api.elevenlabs.io"
    const val DEFAULT_MODEL_ID = "eleven_flash_v2_5"

    // Curated ultra-natural premade voices tuned for Italian via eleven_flash_v2_5 (~75ms inference)
    const val DEFAULT_MALE_VOICE_ID = "onwK4e9ZLuTAKqWW03F9"
    const val DEFAULT_MALE_VOICE_NAME = "Daniel (Caldo & Autorevole)"
    const val DEFAULT_FEMALE_VOICE_ID = "EXAVITQu4vr4xnSDxMaL"
    const val DEFAULT_FEMALE_VOICE_NAME = "Sarah (Naturale & Chiara)"

    val malePresets: List<Pair<String, String>> = listOf(
        "onwK4e9ZLuTAKqWW03F9" to "Daniel (Baritono Elegante)",
        "JBFqnCBsd6RMkjVDRZzb" to "George (Caldo Narratore)",
        "nPczCjzI2devNBz1zQrb" to "Brian (Profondo Rassicurante)",
        "iP95p4xoKVk53GoZ742B" to "Chris (Conversazionale Dinamico)"
    )

    val femalePresets: List<Pair<String, String>> = listOf(
        "EXAVITQu4vr4xnSDxMaL" to "Sarah (Naturale Conversazionale)",
        "Xb7hH8MSUJpSbSDYk0k2" to "Alice (Raffinata & Espressiva)",
        "FGY2WhTYpPnrIDTdsKH5" to "Laura (Calda & Moderna)",
        "XB0fDUnXU5powFXDhCwa" to "Charlotte (Elegante & Morbida)"
    )
}

data class ElevenLabsVoiceConfig(
    val enabled: Boolean = true,
    val apiKey: String = FreeLlmProviderCatalog.sanitizeBuildSecret(BuildConfig.ELEVENLABS_API_KEY),
    val maleVoiceId: String = ElevenLabsVoiceCatalog.DEFAULT_MALE_VOICE_ID,
    val femaleVoiceId: String = ElevenLabsVoiceCatalog.DEFAULT_FEMALE_VOICE_ID,
    val maleVoiceName: String = ElevenLabsVoiceCatalog.DEFAULT_MALE_VOICE_NAME,
    val femaleVoiceName: String = ElevenLabsVoiceCatalog.DEFAULT_FEMALE_VOICE_NAME,
    val modelId: String = ElevenLabsVoiceCatalog.DEFAULT_MODEL_ID,
    val optimizeLatencyLevel: Int = 4,
    val stability: Float = 0.42f,
    val similarityBoost: Float = 0.80f,
    val style: Float = 0.25f,
    val speed: Float = 1.03f,
    val autoDiscoveredAccountVoices: Boolean = false
) {
    val isConfigured: Boolean
        get() = enabled && apiKey.isNotBlank()

    fun voiceIdFor(gender: VoiceGender): String = when (gender) {
        VoiceGender.MALE -> maleVoiceId.ifBlank { ElevenLabsVoiceCatalog.DEFAULT_MALE_VOICE_ID }
        VoiceGender.FEMALE -> femaleVoiceId.ifBlank { ElevenLabsVoiceCatalog.DEFAULT_FEMALE_VOICE_ID }
    }

    fun voiceNameFor(gender: VoiceGender): String = when (gender) {
        VoiceGender.MALE -> maleVoiceName.ifBlank { ElevenLabsVoiceCatalog.DEFAULT_MALE_VOICE_NAME }
        VoiceGender.FEMALE -> femaleVoiceName.ifBlank { ElevenLabsVoiceCatalog.DEFAULT_FEMALE_VOICE_NAME }
    }
}

data class ElevenLabsRemoteVoice(
    val voiceId: String,
    val name: String,
    val category: String,
    val gender: String,
    val accent: String,
    val language: String,
    val useCase: String,
    val supportsItalianNative: Boolean
)

data class ElevenLabsDiscoveredPair(
    val maleVoiceId: String,
    val maleVoiceName: String,
    val femaleVoiceId: String,
    val femaleVoiceName: String,
    val totalAccountVoices: Int,
    val nativeItalianCount: Int
)

interface PcmAudioSink {
    fun write(buffer: ByteArray, length: Int)
    fun stopAndRelease()
}

private class AndroidAudioTrackSink(
    sampleRateHz: Int = 24_000,
    volume: Float = 1.0f
) : PcmAudioSink {
    private val track: AudioTrack? = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply {
                setVolume(volume.coerceIn(0.05f, 1.0f))
                play()
            }
    }.getOrNull()

    override fun write(buffer: ByteArray, length: Int) {
        val audioTrack = track ?: return
        if (length <= 0) return
        var offset = 0
        while (offset < length) {
            val written = audioTrack.write(buffer, offset, length - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
        }
    }

    override fun stopAndRelease() {
        runCatching {
            track?.pause()
            track?.flush()
            track?.stop()
        }
        runCatching {
            track?.release()
        }
    }
}

class ElevenLabsTtsClient(
    private val appContext: Context? = null,
    private val baseUrl: String = ElevenLabsVoiceCatalog.DEFAULT_BASE_URL,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val sinkFactory: (sampleRateHz: Int, volume: Float) -> PcmAudioSink = { rate, vol ->
        AndroidAudioTrackSink(rate, vol)
    }
) {
    private val pcmAllowedPerKey = ConcurrentHashMap<String, Boolean>()
    private val discoveredPairCache = ConcurrentHashMap<String, ElevenLabsDiscoveredPair>()

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var activeSink: PcmAudioSink? = null

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var playbackAborted = false

    fun stopPlayback() {
        playbackAborted = true
        runCatching { activeCall?.cancel() }
        activeCall = null
        runCatching { activeSink?.stopAndRelease() }
        activeSink = null
        runCatching {
            activeMediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        activeMediaPlayer = null
    }

    suspend fun fetchVoices(apiKey: String): Result<List<ElevenLabsRemoteVoice>> =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            if (key.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Chiave API ElevenLabs mancante."))
            }
            try {
                val request = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/v1/voices")
                    .get()
                    .header("xi-api-key", key)
                    .header("Accept", "application/json")
                    .build()
                http.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("ElevenLabs /v1/voices HTTP ${resp.code}: ${raw.take(180)}")
                        )
                    }
                    Result.success(parseVoicesResponse(raw))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun discoverBestItalianPair(apiKey: String): Result<ElevenLabsDiscoveredPair> =
        fetchVoices(apiKey).map { voices ->
            val pair = pickBestItalianPairFromVoices(voices)
            discoveredPairCache[apiKey.trim()] = pair
            pair
        }

    /**
     * Synthesizes & streams speech with ultra-low latency (~0.35s-0.5s TTFB on pcm_24000,
     * with automatic Free/Starter-tier mp3_44100_128 fast-start fallback).
     */
    suspend fun streamSpeak(
        text: String,
        gender: VoiceGender,
        toneStyle: VoiceToneStyle,
        config: ElevenLabsVoiceConfig,
        volume: Float,
        onFirstAudioStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val key = config.apiKey.trim()
        if (key.isBlank() || !config.enabled) {
            return@withContext Result.failure(IllegalStateException("ElevenLabs non configurato."))
        }
        playbackAborted = false
        var voiceId = config.voiceIdFor(gender)
        val allowPcm = pcmAllowedPerKey[key] != false

        if (allowPcm) {
            val pcmResult = streamPcm24000(
                text = text,
                voiceId = voiceId,
                toneStyle = toneStyle,
                config = config,
                volume = volume,
                onFirstAudioStarted = onFirstAudioStarted,
                onAudioLevel = onAudioLevel
            )
            if (pcmResult.isSuccess) {
                return@withContext Result.success("elevenlabs_pcm_24000")
            }
            val err = pcmResult.exceptionOrNull()
            if (err is CancellationException || playbackAborted) {
                throw CancellationException("Playback interrupted")
            }
            if (err is ElevenLabsHttpException) {
                if (err.code == 404 || err.message.orEmpty().contains("voice_not_found", ignoreCase = true)) {
                    val discovered = discoveredPairCache[key] ?: discoverBestItalianPair(key).getOrNull()
                    if (discovered != null) {
                        voiceId = if (gender == VoiceGender.MALE) discovered.maleVoiceId else discovered.femaleVoiceId
                        val retryPcm = streamPcm24000(
                            text = text,
                            voiceId = voiceId,
                            toneStyle = toneStyle,
                            config = config,
                            volume = volume,
                            onFirstAudioStarted = onFirstAudioStarted,
                            onAudioLevel = onAudioLevel
                        )
                        if (retryPcm.isSuccess) return@withContext Result.success("elevenlabs_pcm_24000")
                    }
                }
                if (err.code == 403 || err.message.orEmpty().contains("output_format", ignoreCase = true)) {
                    // Free / Starter tiers allow mp3_44100_128 instead of pcm_24000
                    pcmAllowedPerKey[key] = false
                    Log.i(TAG, "ElevenLabs tier uses mp3_44100_128 fallback instead of pcm_24000")
                } else if (err.code == 401 || err.code == 429) {
                    return@withContext Result.failure(err)
                }
            }
        }

        if (playbackAborted) {
            throw CancellationException("Playback interrupted")
        }

        val mp3Result = streamMp3SegmentedFastStart(
            text = text,
            voiceId = voiceId,
            toneStyle = toneStyle,
            config = config,
            volume = volume,
            onFirstAudioStarted = onFirstAudioStarted,
            onAudioLevel = onAudioLevel
        )
        if (mp3Result.isFailure) {
            val err = mp3Result.exceptionOrNull()
            if (err is ElevenLabsHttpException &&
                (err.code == 404 || err.message.orEmpty().contains("voice_not_found", ignoreCase = true))
            ) {
                val discovered = discoveredPairCache[key] ?: discoverBestItalianPair(key).getOrNull()
                if (discovered != null) {
                    val fallbackVoice = if (gender == VoiceGender.MALE) discovered.maleVoiceId else discovered.femaleVoiceId
                    return@withContext streamMp3SegmentedFastStart(
                        text = text,
                        voiceId = fallbackVoice,
                        toneStyle = toneStyle,
                        config = config,
                        volume = volume,
                        onFirstAudioStarted = onFirstAudioStarted,
                        onAudioLevel = onAudioLevel
                    ).map { "elevenlabs_mp3_44100_128" }
                }
            }
        }
        mp3Result.map { "elevenlabs_mp3_44100_128" }
    }

    private suspend fun streamPcm24000(
        text: String,
        voiceId: String,
        toneStyle: VoiceToneStyle,
        config: ElevenLabsVoiceConfig,
        volume: Float,
        onFirstAudioStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit
    ): Result<Unit> {
        val url = buildStreamUrl(
            baseUrl = baseUrl,
            voiceId = voiceId,
            outputFormat = "pcm_24000",
            optimizeStreamingLatency = config.optimizeLatencyLevel
        )
        val bodyJson = buildRequestPayloadJson(text, config, toneStyle)
        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("xi-api-key", config.apiKey.trim())
            .header("Accept", "audio/pcm, application/octet-stream")
            .build()

        val call = http.newCall(req)
        activeCall = call
        var sink: PcmAudioSink? = null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    return Result.failure(ElevenLabsHttpException(resp.code, errBody.take(240)))
                }
                val stream = resp.body?.byteStream()
                    ?: return Result.failure(IllegalStateException("Empty ElevenLabs PCM stream"))
                sink = sinkFactory(24_000, volume)
                activeSink = sink

                // 2048 bytes (~42ms at 24kHz mono 16-bit) gives immediate ~0.35s start of playback
                val buffer = ByteArray(2048)
                var leftoverByte: Byte? = null
                var startedNotified = false
                var lastLevelEmitMs = 0L

                while (true) {
                    coroutineContext.ensureActive()
                    if (playbackAborted) throw CancellationException("Playback stopped")
                    val read = stream.read(buffer)
                    if (read <= 0) break

                    // Ensure even byte count (16-bit PCM frame alignment)
                    val combined: ByteArray
                    val combinedLen: Int
                    if (leftoverByte != null) {
                        combined = ByteArray(read + 1)
                        combined[0] = leftoverByte
                        System.arraycopy(buffer, 0, combined, 1, read)
                        leftoverByte = null
                        combinedLen = combined.size
                    } else {
                        combined = buffer
                        combinedLen = read
                    }

                    val usableLen = if (combinedLen % 2 != 0) {
                        leftoverByte = combined[combinedLen - 1]
                        combinedLen - 1
                    } else {
                        combinedLen
                    }

                    if (usableLen > 0) {
                        if (!startedNotified) {
                            startedNotified = true
                            onFirstAudioStarted()
                        }
                        sink?.write(combined, usableLen)
                        val now = System.currentTimeMillis()
                        if (now - lastLevelEmitMs >= 45L) {
                            lastLevelEmitMs = now
                            onAudioLevel(computePcm16Rms(combined, usableLen))
                        }
                    }
                }
                onAudioLevel(0f)
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (playbackAborted) Result.failure(CancellationException("Interrupted"))
            else Result.failure(e)
        } finally {
            activeCall = null
            runCatching { sink?.stopAndRelease() }
            if (activeSink === sink) activeSink = null
            onAudioLevel(0f)
        }
    }

    private suspend fun streamMp3SegmentedFastStart(
        text: String,
        voiceId: String,
        toneStyle: VoiceToneStyle,
        config: ElevenLabsVoiceConfig,
        volume: Float,
        onFirstAudioStarted: () -> Unit,
        onAudioLevel: (Float) -> Unit
    ): Result<Unit> {
        val context = appContext
            ?: return Result.failure(IllegalStateException("Context missing for MP3 playback"))
        val segments = AurelVoiceEngine.splitIntoNaturalSegments(text)
            .ifEmpty { listOf(text) }

        return try {
            coroutineScope {
                var notified = false
                var nextPrefetch = async {
                    fetchMp3Bytes(segments.first(), voiceId, toneStyle, config)
                }

                for (idx in segments.indices) {
                    ensureActive()
                    if (playbackAborted) throw CancellationException("Playback stopped")

                    val bytesRes = nextPrefetch.await()
                    val bytes = bytesRes.getOrElse { return@coroutineScope Result.failure(it) }

                    // Start downloading the next sentence immediately while current sentence plays
                    if (idx + 1 < segments.size) {
                        val upcomingText = segments[idx + 1]
                        nextPrefetch = async {
                            fetchMp3Bytes(upcomingText, voiceId, toneStyle, config)
                        }
                    }

                    if (!notified) {
                        notified = true
                        onFirstAudioStarted()
                    }
                    playMp3BytesWithMediaPlayer(
                        context = context,
                        audioBytes = bytes,
                        volume = volume,
                        levelScope = this,
                        onAudioLevel = onAudioLevel
                    )
                }
                Result.success(Unit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            onAudioLevel(0f)
        }
    }

    private fun fetchMp3Bytes(
        segmentText: String,
        voiceId: String,
        toneStyle: VoiceToneStyle,
        config: ElevenLabsVoiceConfig
    ): Result<ByteArray> {
        val url = buildStreamUrl(
            baseUrl = baseUrl,
            voiceId = voiceId,
            outputFormat = "mp3_44100_128",
            optimizeStreamingLatency = config.optimizeLatencyLevel
        )
        val bodyJson = buildRequestPayloadJson(segmentText, config, toneStyle)
        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("xi-api-key", config.apiKey.trim())
            .header("Accept", "audio/mpeg")
            .build()

        val call = http.newCall(req)
        activeCall = call
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    return Result.failure(ElevenLabsHttpException(resp.code, errBody.take(240)))
                }
                val bytes = resp.body?.bytes()
                    ?: return Result.failure(IllegalStateException("Empty MP3 response"))
                if (bytes.isEmpty()) Result.failure(IllegalStateException("Empty MP3 bytes"))
                else Result.success(bytes)
            }
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    private suspend fun playMp3BytesWithMediaPlayer(
        context: Context,
        audioBytes: ByteArray,
        volume: Float,
        levelScope: CoroutineScope,
        onAudioLevel: (Float) -> Unit
    ) {
        val tempFile = File.createTempFile("aurel_el_", ".mp3", context.cacheDir)
        try {
            FileOutputStream(tempFile).use { it.write(audioBytes) }
            val meterJob = levelScope.launch(Dispatchers.Default) {
                var phase = 0.0
                while (isActive && !playbackAborted) {
                    phase += 0.35
                    val amp = (0.38f + 0.32f * abs(sin(phase)).toFloat()).coerceIn(0.15f, 0.92f)
                    onAudioLevel(amp)
                    delay(45L)
                }
            }
            try {
                suspendCancellableCoroutine { cont ->
                    val mp = MediaPlayer()
                    activeMediaPlayer = mp
                    cont.invokeOnCancellation {
                        runCatching {
                            if (mp.isPlaying) mp.stop()
                            mp.release()
                        }
                        if (activeMediaPlayer === mp) activeMediaPlayer = null
                    }
                    try {
                        mp.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        mp.setDataSource(tempFile.absolutePath)
                        mp.setVolume(volume.coerceIn(0.05f, 1.0f), volume.coerceIn(0.05f, 1.0f))
                        mp.setOnCompletionListener { player ->
                            runCatching { player.release() }
                            if (activeMediaPlayer === player) activeMediaPlayer = null
                            if (cont.isActive) cont.resume(Unit)
                        }
                        mp.setOnErrorListener { player, _, _ ->
                            runCatching { player.release() }
                            if (activeMediaPlayer === player) activeMediaPlayer = null
                            if (cont.isActive) cont.resume(Unit)
                            true
                        }
                        mp.prepare()
                        mp.start()
                    } catch (e: Exception) {
                        runCatching { mp.release() }
                        if (activeMediaPlayer === mp) activeMediaPlayer = null
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            } finally {
                meterJob.cancel()
            }
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    companion object {
        fun buildStreamUrl(
            baseUrl: String = ElevenLabsVoiceCatalog.DEFAULT_BASE_URL,
            voiceId: String,
            outputFormat: String = "pcm_24000",
            optimizeStreamingLatency: Int = 4
        ): String {
            val cleanBase = baseUrl.trimEnd('/')
            val latency = optimizeStreamingLatency.coerceIn(0, 4)
            return "$cleanBase/v1/text-to-speech/${voiceId.trim()}/stream?output_format=$outputFormat&optimize_streaming_latency=$latency"
        }

        fun buildRequestPayloadJson(
            text: String,
            config: ElevenLabsVoiceConfig,
            toneStyle: VoiceToneStyle = VoiceToneStyle.WARM_CALM
        ): String {
            val toneStabilityDelta = when (toneStyle) {
                VoiceToneStyle.WARM_CALM -> 0.04f
                VoiceToneStyle.CRISP_EXECUTIVE -> 0.08f
                VoiceToneStyle.EMPATHETIC -> -0.04f
                VoiceToneStyle.WITTY -> -0.05f
                VoiceToneStyle.URGENT -> -0.07f
            }
            val toneSpeedDelta = when (toneStyle) {
                VoiceToneStyle.WARM_CALM -> 0.0f
                VoiceToneStyle.CRISP_EXECUTIVE -> 0.04f
                VoiceToneStyle.EMPATHETIC -> -0.03f
                VoiceToneStyle.WITTY -> 0.02f
                VoiceToneStyle.URGENT -> 0.06f
            }
            val finalStability = (config.stability + toneStabilityDelta).coerceIn(0.05f, 1.0f).toDouble()
            val finalSimilarity = config.similarityBoost.coerceIn(0.10f, 1.0f).toDouble()
            val finalStyle = config.style.coerceIn(0.0f, 1.0f).toDouble()
            val finalSpeed = (config.speed + toneSpeedDelta).coerceIn(0.70f, 1.20f).toDouble()

            val payload = JSONObject().apply {
                put("text", text)
                put("model_id", config.modelId.ifBlank { ElevenLabsVoiceCatalog.DEFAULT_MODEL_ID })
                put("language_code", "it")
                put(
                    "voice_settings",
                    JSONObject().apply {
                        put("stability", finalStability)
                        put("similarity_boost", finalSimilarity)
                        put("style", finalStyle)
                        put("use_speaker_boost", true)
                        put("speed", finalSpeed)
                    }
                )
            }
            return payload.toString()
        }

        fun parseVoicesResponse(rawJson: String): List<ElevenLabsRemoteVoice> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
            val arr = root.optJSONArray("voices") ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("voice_id").trim()
                    if (id.isEmpty()) continue
                    val name = obj.optString("name", id).trim()
                    val category = obj.optString("category", "premade").trim()
                    val labels = obj.optJSONObject("labels")
                    val gender = labels?.optString("gender", "")?.trim().orEmpty().lowercase(Locale.ROOT)
                    val accent = labels?.optString("accent", "")?.trim().orEmpty().lowercase(Locale.ROOT)
                    val language = labels?.optString("language", "")?.trim().orEmpty().lowercase(Locale.ROOT)
                    val useCase = labels?.optString("use_case", "")?.trim().orEmpty().lowercase(Locale.ROOT)

                    val verified = obj.optJSONArray("verified_languages")
                    var supportsIt = language == "it" || accent.contains("ital")
                    if (!supportsIt && verified != null) {
                        for (j in 0 until verified.length()) {
                            val vObj = verified.optJSONObject(j) ?: continue
                            val vLang = vObj.optString("language", "").lowercase(Locale.ROOT)
                            val vLocale = vObj.optString("locale", "").lowercase(Locale.ROOT)
                            if (vLang == "it" || vLocale.startsWith("it")) {
                                supportsIt = true
                                break
                            }
                        }
                    }

                    add(
                        ElevenLabsRemoteVoice(
                            voiceId = id,
                            name = name,
                            category = category,
                            gender = gender,
                            accent = accent,
                            language = language,
                            useCase = useCase,
                            supportsItalianNative = supportsIt
                        )
                    )
                }
            }
        }

        fun pickBestItalianPairFromVoices(voices: List<ElevenLabsRemoteVoice>): ElevenLabsDiscoveredPair {
            val bestMale = voices.maxByOrNull { scoreRemoteVoice(it, VoiceGender.MALE) }
            val bestFemale = voices
                .filter { it.voiceId != bestMale?.voiceId }
                .maxByOrNull { scoreRemoteVoice(it, VoiceGender.FEMALE) }
                ?: voices.maxByOrNull { scoreRemoteVoice(it, VoiceGender.FEMALE) }

            val nativeCount = voices.count { it.supportsItalianNative }
            return ElevenLabsDiscoveredPair(
                maleVoiceId = bestMale?.voiceId ?: ElevenLabsVoiceCatalog.DEFAULT_MALE_VOICE_ID,
                maleVoiceName = bestMale?.let { formatDisplayName(it) } ?: ElevenLabsVoiceCatalog.DEFAULT_MALE_VOICE_NAME,
                femaleVoiceId = bestFemale?.voiceId ?: ElevenLabsVoiceCatalog.DEFAULT_FEMALE_VOICE_ID,
                femaleVoiceName = bestFemale?.let { formatDisplayName(it) } ?: ElevenLabsVoiceCatalog.DEFAULT_FEMALE_VOICE_NAME,
                totalAccountVoices = voices.size,
                nativeItalianCount = nativeCount
            )
        }

        private fun formatDisplayName(voice: ElevenLabsRemoteVoice): String {
            val tag = when {
                voice.supportsItalianNative -> "IT Nativa"
                voice.useCase.contains("conversational") -> "Conversazionale"
                voice.category.equals("cloned", ignoreCase = true) -> "Clonata"
                else -> "Multilingua HD"
            }
            return "${voice.name} ($tag)"
        }

        private fun scoreRemoteVoice(voice: ElevenLabsRemoteVoice, targetGender: VoiceGender): Int {
            var score = 0
            val g = voice.gender
            val isMale = g == "male" || g == "m" || g == "man"
            val isFemale = g == "female" || g == "f" || g == "woman"

            when (targetGender) {
                VoiceGender.MALE -> {
                    if (isMale) score += 1000
                    if (isFemale) score -= 900
                }
                VoiceGender.FEMALE -> {
                    if (isFemale) score += 1000
                    if (isMale) score -= 900
                }
            }

            if (voice.supportsItalianNative) score += 550
            if (voice.accent.contains("ital")) score += 300
            if (voice.category.equals("cloned", ignoreCase = true) ||
                voice.category.equals("professional", ignoreCase = true)
            ) {
                score += 180
            }
            if (voice.useCase.contains("conversational") ||
                voice.useCase.contains("narrative") ||
                voice.useCase.contains("assistant")
            ) {
                score += 140
            }

            val lowerName = voice.name.lowercase(Locale.ROOT)
            val preferredNames = if (targetGender == VoiceGender.MALE) {
                listOf("daniel", "george", "matteo", "marco", "antonio", "luca", "lorenzo", "alessandro", "brian", "chris", "adam")
            } else {
                listOf("sarah", "alice", "chiara", "giulia", "sofia", "elena", "laura", "charlotte", "bella", "rachel")
            }
            if (preferredNames.any { it in lowerName }) score += 90
            return score
        }

        fun computePcm16Rms(pcmBytes: ByteArray, length: Int): Float {
            if (length < 2) return 0f
            var sumSq = 0.0
            var samples = 0
            var i = 0
            while (i + 1 < length) {
                val lo = pcmBytes[i].toInt() and 0xFF
                val hi = pcmBytes[i + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
                sumSq += sample * sample
                samples++
                i += 2
            }
            if (samples == 0) return 0f
            val rms = sqrt(sumSq / samples).toFloat()
            return (rms * 3.4f).coerceIn(0f, 1f)
        }
    }
}

class ElevenLabsHttpException(val code: Int, message: String) : Exception("HTTP $code: $message")
