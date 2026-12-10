package com.telugudubber

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var apiKeyInput: EditText
    private lateinit var permissionStatus: TextView
    private lateinit var speedLabel: TextView
    private var voiceSpeed = 1.0f

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissionStatus() }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val key = apiKeyInput.text.toString().trim()
            getSharedPreferences("dub_settings", Context.MODE_PRIVATE).edit()
                .putString("openai_key", key)
                .putFloat("voice_speed", voiceSpeed)
                .apply()

            val serviceIntent = Intent(this, DubbingOverlayService::class.java).apply {
                putExtra(DubbingOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(DubbingOverlayService.EXTRA_RESULT_DATA, result.data)
                putExtra(DubbingOverlayService.EXTRA_API_KEY, key)
                putExtra(DubbingOverlayService.EXTRA_VOICE_SPEED, voiceSpeed)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            Toast.makeText(this, "Telugu Dub Copilot is running over other apps.", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "System audio capture permission was not granted.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        apiKeyInput = findViewById(R.id.editApiKey)
        permissionStatus = findViewById(R.id.tvPermStatus)
        speedLabel = findViewById(R.id.tvSpeedLabel)

        val prefs = getSharedPreferences("dub_settings", Context.MODE_PRIVATE)
        apiKeyInput.setText(prefs.getString("openai_key", ""))
        voiceSpeed = prefs.getFloat("voice_speed", 1.0f)

        val speed = findViewById<SeekBar>(R.id.seekVoiceSpeed)
        speed.progress = ((voiceSpeed - 0.8f) * 100f).toInt().coerceIn(0, 100)
        updateSpeedLabel()
        speed.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                voiceSpeed = 0.8f + progress / 100f
                updateSpeedLabel()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        findViewById<MaterialButton>(R.id.btnGrantOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "Floating window permission is already enabled.", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<MaterialButton>(R.id.btnStartDubbing).setOnClickListener { startDubbing() }
        findViewById<MaterialButton>(R.id.btnStopDubbing).setOnClickListener {
            stopService(Intent(this, DubbingOverlayService::class.java))
            Toast.makeText(this, "Dubbing stopped.", Toast.LENGTH_SHORT).show()
        }

        askRuntimePermissions()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
    }

    private fun updateSpeedLabel() {
        speedLabel.text = String.format(Locale.US, "Telugu voice speed  %.2fx", voiceSpeed)
    }

    private fun askRuntimePermissions() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun refreshPermissionStatus() {
        val overlay = Settings.canDrawOverlays(this)
        val audioPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        permissionStatus.text = "Floating window: " + if (overlay) "Ready" else "Needs permission"
        permissionStatus.append("\nSystem playback capture permission: " + if (audioPermission) "Ready" else "Needs permission")
    }

    private fun startDubbing() {
        val key = apiKeyInput.text.toString().trim()
        if (key.isBlank()) {
            apiKeyInput.error = "Enter an OpenAI API key to transcribe captured system audio."
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "First allow Display over other apps.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askRuntimePermissions()
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }
}
