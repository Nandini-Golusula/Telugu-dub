package com.telugudubber

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var running = false
    private var speaking = false
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var translated: TextView
    private lateinit var startButton: Button
    private lateinit var language: Spinner
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildScreen()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "Speech recognition is not available on this phone."
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
            gravity = Gravity.TOP
        }
        val title = TextView(this).apply {
            text = "తెలుగు Lecture Dubber"
            textSize = 27f
            setTextColor(0xFF4527A0.toInt())
        }
        root.addView(title)
        root.addView(TextView(this).apply {
            text = "Play a lecture aloud near your phone. I’ll listen, translate and speak Telugu."
            textSize = 16f
            setPadding(0, 16, 0, 18)
        })
        root.addView(TextView(this).apply { text = "Lecture language"; textSize = 15f })
        language = Spinner(this)
        language.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            listOf("Hindi", "English"))
        root.addView(language)
        startButton = Button(this).apply {
            text = "Start live Telugu dubbing"
            setOnClickListener { if (running) stopListening() else requestAndStart() }
        }
        root.addView(startButton)
        status = TextView(this).apply {
            text = "Status: Ready"
            textSize = 15f
            setPadding(0, 14, 0, 14)
        }
        root.addView(status)
        root.addView(TextView(this).apply { text = "Heard"; textSize = 18f })
        heard = TextView(this).apply { text = "Your lecture words will appear here."; textSize = 16f; setPadding(0, 6, 0, 16) }
        root.addView(heard)
        root.addView(TextView(this).apply { text = "Telugu translation"; textSize = 18f })
        translated = TextView(this).apply { text = "తెలుగు అనువాదం ఇక్కడ కనిపిస్తుంది."; textSize = 20f; setPadding(0, 6, 0, 16) }
        root.addView(translated)
        root.addView(TextView(this).apply {
            text = "Note: Keep lecture audio audible near the phone microphone. Internet and Google speech recognition are required. This first version listens through the microphone; it does not capture protected in-app audio directly."
            textSize = 13f
            setTextColor(0xFF666666.toInt())
            setPadding(0, 16, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val langResult = tts?.setLanguage(Locale("te", "IN"))
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                status.text = "Telugu voice data is missing. Install Telugu speech data in Android Text-to-Speech settings."
            }
            tts?.setSpeechRate(0.94f)
        }
    }

    private fun requestAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 44)
        } else startListening()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startListening()
        else status.text = "Microphone permission is required."
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "No speech recognition service found. Enable Google app voice recognition."
            return
        }
        running = true
        startButton.text = "Stop dubbing"
        status.text = "Listening… play the lecture aloud."
        listenAgain()
    }

    private fun listenAgain() {
        if (!running || speaking) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { sr ->
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "Listening…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "Processing speech…" }
                override fun onError(error: Int) {
                    if (running && !speaking) srRetry()
                }
                override fun onResults(results: Bundle?) {
                    val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (phrase.isNotBlank()) translateAndSpeak(phrase) else srRetry()
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (language.selectedItemPosition == 0) "hi-IN" else "en-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (language.selectedItemPosition == 0) "hi-IN" else "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            try { sr.startListening(intent) } catch (_: Exception) { srRetry() }
        }
    }

    private fun srRetry() {
        if (running && !speaking) {
            status.postDelayedSafe { listenAgain() }
        }
    }

    private fun translateAndSpeak(phrase: String) {
        heard.text = phrase
        status.text = "Translating…"
        worker.execute {
            try {
                val from = if (language.selectedItemPosition == 0) "hi" else "en"
                val encoded = URLEncoder.encode(phrase, "UTF-8")
                val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$from|te")
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 12000
                    requestMethod = "GET"
                }
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val telugu = JSONObject(response).getJSONObject("responseData").getString("translatedText")
                runOnUiThread {
                    translated.text = telugu
                    if (running && telugu.isNotBlank()) {
                        speaking = true
                        recognizer?.cancel()
                        status.text = "Speaking Telugu…"
                        tts?.speak(telugu, TextToSpeech.QUEUE_FLUSH, null, "telugu_line")
                    } else srRetry()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Translation failed. Check internet and try again."
                    srRetry()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                speaking = false
                runOnUiThread { if (running) listenAgain() }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking = false
                runOnUiThread { if (running) listenAgain() }
            }
        })
    }

    private fun stopListening() {
        running = false
        speaking = false
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        startButton.text = "Start live Telugu dubbing"
        status.text = "Stopped"
    }

    private fun TextView.postDelayedSafe(action: () -> Unit) {
        postDelayed({ if (running && !speaking) action() }, 700)
    }

    override fun onDestroy() {
        stopListening()
        tts?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }
}
