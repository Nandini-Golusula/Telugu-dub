package com.telugudubber

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DubbingOverlayService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_API_KEY = "api_key"
        const val EXTRA_VOICE_SPEED = "voice_speed"
        const val ACTION_STOP = "com.telugudubber.STOP"
        private const val CHANNEL_ID = "telugu_dub_v4"
        private const val NOTIFICATION_ID = 104
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SECONDS = 8
    }

    private var projection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private lateinit var windowManager: WindowManager
    private var overlay: View? = null
    private var originalText: TextView? = null
    private var teluguText: TextView? = null
    private var stateText: TextView? = null
    private var badgeText: TextView? = null
    private var body: View? = null
    private var pauseButton: TextView? = null
    private var minimized = false
    @Volatile private var running = false
    @Volatile private var paused = false
    private var apiKey = ""
    private var voiceSpeed = 1.0f
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val pendingSpeech = ArrayDeque<String>()
    private lateinit var englishTranslator: Translator
    private lateinit var hindiTranslator: Translator
    private val languageId = LanguageIdentification.getClient()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioQueue = ArrayBlockingQueue<ByteArray>(2)
    private var captureThread: Thread? = null
    private var processor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastTranscript = ""

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this, this)
        englishTranslator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.TELUGU).build()
        )
        hindiTranslator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.HINDI)
                .setTargetLanguage(TranslateLanguage.TELUGU).build()
        )
        createNotificationChannel()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("te", "IN"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            // Prefer an installed Telugu voice whose engine name indicates a female voice, if available.
            val teluguVoices = tts?.voices?.filter { it.locale.language == "te" }.orEmpty()
            val preferredVoice = teluguVoices.firstOrNull {
                it.name.contains("female", ignoreCase = true) || it.name.contains("tef", ignoreCase = true)
            }
            if (preferredVoice != null) tts?.voice = preferredVoice
            tts?.setSpeechRate(voiceSpeed)
            if (ttsReady) synchronized(pendingSpeech) {
                while (pendingSpeech.isNotEmpty()) speakNow(pendingSpeech.removeFirst())
            } else updateState("Install a Telugu voice in Android Text-to-speech settings.")
        } else updateState("Telugu text-to-speech could not start.")
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        apiKey = intent?.getStringExtra(EXTRA_API_KEY).orEmpty()
        voiceSpeed = intent?.getFloatExtra(EXTRA_VOICE_SPEED, 1.0f) ?: 1.0f
        tts?.setSpeechRate(voiceSpeed)
        startAsForeground()
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (resultCode != Activity.RESULT_OK || resultData == null || apiKey.isBlank()) {
            updateState("Missing system audio permission or API key.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            setupOverlay()
            startPlaybackCapture(resultCode, resultData)
        }
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Telugu live dubbing", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun startAsForeground() {
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Telugu Dub Copilot is active")
            .setContentText("Listening to eligible system playback audio")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(NOTIFICATION_ID, notification)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOverlay() {
        overlay = LayoutInflater.from(this).inflate(R.layout.overlay_captions, null)
        originalText = overlay?.findViewById(R.id.tvOriginalCaption)
        teluguText = overlay?.findViewById(R.id.tvTeluguCaption)
        stateText = overlay?.findViewById(R.id.tvOverlayStatus)
        badgeText = overlay?.findViewById(R.id.tvBadge)
        body = overlay?.findViewById(R.id.captionBody)
        pauseButton = overlay?.findViewById(R.id.btnOverlayPause)

        val params = WindowManager.LayoutParams(
            dp(360), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(100)
        }

        // Drag only from the header; the caption controls remain tappable.
        val dragHandle = overlay?.findViewById<View>(R.id.dragHandle)
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        dragHandle?.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - downX).toInt()
                    params.y = startY + (event.rawY - downY).toInt()
                    try { windowManager.updateViewLayout(overlay, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }

        pauseButton?.setOnClickListener {
            paused = !paused
            pauseButton?.text = if (paused) "Resume" else "Pause"
            badgeText?.text = if (paused) "PAUSED" else "SYSTEM AUDIO → TELUGU"
            if (paused) tts?.stop()
            updateState(if (paused) "Translation paused; capture remains active." else "Translation resumed.")
        }
        overlay?.findViewById<TextView>(R.id.btnOverlayMinimize)?.setOnClickListener {
            minimized = !minimized
            body?.visibility = if (minimized) View.GONE else View.VISIBLE
            overlay?.findViewById<TextView>(R.id.btnOverlayMinimize)?.text = if (minimized) "Expand" else "Minimize"
        }
        overlay?.findViewById<TextView>(R.id.btnOverlayCopy)?.setOnClickListener {
            val value = teluguText?.text?.toString().orEmpty()
            if (value.isNotBlank()) {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Telugu translation", value))
                updateState("Telugu translation copied.")
            }
        }
        overlay?.findViewById<TextView>(R.id.btnOverlayClose)?.setOnClickListener { stopSelf() }
        try {
            windowManager.addView(overlay, params)
        } catch (_: Exception) {
            updateState("Allow Display over other apps, then start again.")
            stopSelf()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun startPlaybackCapture(resultCode: Int, resultData: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
            val p = projection ?: throw IllegalStateException("Android did not create an audio capture session.")
            projectionCallback = object : MediaProjection.Callback() {
                override fun onStop() {
                    updateState("Android stopped capture. Start a new session to continue.")
                    stopSelf()
                }
            }
            p.registerCallback(projectionCallback!!, mainHandler)

            val config = AudioPlaybackCaptureConfiguration.Builder(p)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuffer * 2, SAMPLE_RATE * 4))
                .setAudioPlaybackCaptureConfig(config)
                .build()
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                throw IllegalStateException("Android could not initialize system playback capture.")
            }
            audioRecord = record
            record.startRecording()
            updateState("Ready. Switch to a video or lecture app and play its audio.")
            startAudioWorkers()
        } catch (e: Exception) {
            updateState("System audio capture failed: " + (e.message ?: "Unknown error"))
            stopSelf()
        }
    }

    private fun startAudioWorkers() {
        val chunkBytes = SAMPLE_RATE * 2 * CHUNK_SECONDS
        captureThread = thread(name = "system-playback-capture") {
            val buffer = ByteArray(8192)
            var chunk = ByteArrayOutputStream(chunkBytes)
            while (running) {
                val count = try {
                    audioRecord?.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING) ?: -1
                } catch (_: Exception) { -1 }
                if (count < 0) {
                    updateState("Playback capture ended. Start the session again.")
                    break
                }
                if (count > 0) {
                    chunk.write(buffer, 0, count)
                    if (chunk.size() >= chunkBytes) {
                        val pcm = chunk.toByteArray().copyOf(chunkBytes)
                        chunk = ByteArrayOutputStream(chunkBytes)
                        if (hasAudioSignal(pcm)) {
                            if (!audioQueue.offer(pcm)) {
                                audioQueue.poll()
                                audioQueue.offer(pcm)
                            }
                            updateState("System audio detected. Translating short segments…")
                        } else {
                            updateState("No capturable audio yet. The source app may block capture or be muted.")
                        }
                    }
                }
            }
        }
        processor.execute {
            while (running) {
                try {
                    val pcm = audioQueue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    if (!paused) processAudioChunk(pcm)
                } catch (_: InterruptedException) {
                    break
                } catch (e: Exception) {
                    updateState("Translation error: " + (e.message ?: "Check network and API key."))
                }
            }
        }
    }

    private fun hasAudioSignal(pcm: ByteArray): Boolean {
        var sum = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xff)).toShort().toInt()
            sum += sample.toDouble() * sample.toDouble()
            samples++
            i += 2
        }
        return samples > 0 && kotlin.math.sqrt(sum / samples) > 90.0
    }

    private fun processAudioChunk(pcm: ByteArray) {
        val transcript = transcribe(toWav(pcm))
        if (transcript.isBlank() || transcript == lastTranscript) return
        lastTranscript = transcript
        val language = try {
            Tasks.await(languageId.identifyLanguage(transcript), 25, TimeUnit.SECONDS)
        } catch (_: Exception) { "en" }
        val translator = if (language == "hi") hindiTranslator else englishTranslator
        Tasks.await(translator.downloadModelIfNeeded(), 90, TimeUnit.SECONDS)
        val telugu = Tasks.await(translator.translate(transcript), 45, TimeUnit.SECONDS).trim()
        if (telugu.isNotBlank() && !paused) {
            mainHandler.post {
                originalText?.text = transcript
                teluguText?.text = telugu
                badgeText?.text = if (language == "hi") "HINDI → TELUGU" else "ENGLISH → TELUGU"
                speak(telugu)
            }
        }
    }

    private fun transcribe(wav: ByteArray): String {
        val boundary = "----TeluguDubCopilot" + System.currentTimeMillis()
        val connection = URL("https://api.openai.com/v1/audio/transcriptions").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 25000
        connection.readTimeout = 65000
        connection.setRequestProperty("Authorization", "Bearer " + apiKey)
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary)
        DataOutputStream(connection.outputStream).use { output ->
            fun field(name: String, value: String) {
                output.writeBytes("--" + boundary + "\r\n")
                output.writeBytes("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
                output.writeBytes(value + "\r\n")
            }
            field("model", "whisper-1")
            field("response_format", "json")
            output.writeBytes("--" + boundary + "\r\n")
            output.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"lecture.wav\"\r\n")
            output.writeBytes("Content-Type: audio/wav\r\n\r\n")
            output.write(wav)
            output.writeBytes("\r\n--" + boundary + "--\r\n")
        }
        val code = connection.responseCode
        val response = if (code in 200..299) {
            connection.inputStream.bufferedReader().use { it.readText() }
        } else {
            val error = connection.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP " + code
            connection.disconnect()
            throw IllegalStateException(error)
        }
        connection.disconnect()
        return JSONObject(response).optString("text").trim()
    }

    private fun toWav(pcm: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + pcm.size)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray())
        header.putInt(pcm.size)
        return ByteArrayOutputStream().apply {
            write(header.array())
            write(pcm)
        }.toByteArray()
    }

    private fun speak(text: String) {
        if (ttsReady) speakNow(text) else synchronized(pendingSpeech) { pendingSpeech.addLast(text) }
    }

    private fun speakNow(text: String) {
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, android.media.AudioManager.STREAM_ALARM)
        }
        tts?.speak(text, TextToSpeech.QUEUE_ADD, params, "te_" + System.currentTimeMillis())
    }

    private fun updateState(message: String) {
        mainHandler.post { stateText?.text = message }
    }

    override fun onDestroy() {
        running = false
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { projectionCallback?.let { projection?.unregisterCallback(it) } } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        try { captureThread?.interrupt() } catch (_: Exception) {}
        processor.shutdownNow()
        try { englishTranslator.close() } catch (_: Exception) {}
        try { hindiTranslator.close() } catch (_: Exception) {}
        try { languageId.close() } catch (_: Exception) {}
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        try { overlay?.let { windowManager.removeView(it) } } catch (_: Exception) {}
        overlay = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
