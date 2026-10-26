package dev.mynah.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button

class StartDictationActivity : Activity() {
    private val app get() = application as MynahApp
    private var launched = false
    private var permissionRequested = false
    private var canStart = false
    private lateinit var message: TextView
    private val listener: (DictationState) -> Unit = { state ->
        when (state) {
            DictationState.Recording -> finish()
            is DictationState.Failed -> { message.text = state.message }
            DictationState.Idle -> if (launched) finish()
            else -> Unit
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 24)
        }
        message = TextView(this).apply { text = "Starting Mynah…"; textSize = 18f }
        layout.addView(message)
        layout.addView(Button(this).apply {
            text = "Cancel"
            setOnClickListener { cancel() }
        })
        setContentView(layout)
        launched = app.session.value.active
        app.session.observe(listener)
    }

    override fun onResume() {
        super.onResume()
        canStart = true
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            // Run after the activity has drawn, not from an invisible shortcut callback.
            window.decorView.post { if (canStart && !isFinishing) startRecording() }
        } else if (!permissionRequested) {
            permissionRequested = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
    }

    override fun onPause() {
        canStart = false
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            DictationAccessibilityService.instance?.clearTarget()
            message.text = "Microphone permission is required. Grant it in Android app settings, then try again."
        } else if (requestCode == 1) {
            window.decorView.post { if (canStart && !isFinishing) startRecording() }
        }
    }

    private fun startRecording() {
        if (launched) return
        launched = true
        try {
            startForegroundService(Intent(this, DictationService::class.java).setAction(DictationService.START))
        } catch (error: RuntimeException) {
            DictationAccessibilityService.instance?.clearTarget()
            app.session.set(DictationState.Failed(error.message ?: "Microphone start was blocked"))
        }
    }

    private fun cancel() {
        if (app.session.value.active) DictationService.command(this, DictationService.CANCEL)
        DictationAccessibilityService.instance?.clearTarget()
        finish()
    }

    @Deprecated("Legacy back handling for the platform Activity")
    override fun onBackPressed() { cancel() }

    override fun onDestroy() {
        app.session.remove(listener)
        super.onDestroy()
    }
}
