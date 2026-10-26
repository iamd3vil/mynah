package dev.mynah.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

class DictationService : Service() {
    private val app get() = application as MynahApp
    private var capture: AudioCapture? = null
    private var generation = 0
    private var destroyed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> {
                if (app.session.value == DictationState.Recording) {
                    app.session.set(DictationState.Transcribing)
                    capture?.stop()
                    notifyState("Transcribing locally")
                } else if (!app.session.value.active) {
                    stopSelf()
                }
            }
            CANCEL -> cancel()
            START -> if (!app.session.value.active) start()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        val id = ++generation
        app.session.set(DictationState.Starting)
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Dictation", NotificationManager.IMPORTANCE_LOW))
            startForeground(1, notification("Starting microphone"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (error: RuntimeException) {
            fail(error.message ?: "Android blocked microphone access. Open Mynah and try again.")
            return
        }
        app.models.load(app.models.selected) { loaded ->
            if (!current(id)) return@load
            loaded.onFailure { fail(it.message ?: "Model could not load") }
            if (loaded.isFailure) return@load
            capture = AudioCapture().also { recorder ->
                recorder.start(started = {
                    if (current(id)) {
                        app.session.set(DictationState.Recording)
                        notifyState("Listening. Tap Stop when finished.")
                    }
                }, finished = { result ->
                    if (current(id)) {
                        capture = null
                        result.onSuccess { transcribe(id, it) }
                            .onFailure { fail(it.message ?: "Recording failed") }
                    }
                })
            }
        }
    }

    private fun transcribe(id: Int, samples: FloatArray) {
        app.session.set(DictationState.Transcribing)
        notifyState("Transcribing locally")
        app.models.transcribe(samples) { result ->
            if (!current(id)) return@transcribe
            result.onSuccess { text ->
                if (text.isBlank()) {
                    fail("No speech recognized")
                } else {
                    val inserted = DictationAccessibilityService.instance?.insert(text) == true
                    app.session.set(DictationState.Result(text, inserted))
                    finish()
                }
            }.onFailure { fail(it.message ?: "Transcription failed") }
        }
    }

    private fun current(id: Int): Boolean = !destroyed && generation == id && app.session.value.active

    private fun fail(message: String) {
        DictationAccessibilityService.instance?.clearTarget()
        app.session.set(DictationState.Failed(message))
        finish()
    }

    private fun cancel() {
        ++generation
        capture?.stop()
        capture = null
        DictationAccessibilityService.instance?.clearTarget()
        app.session.set(DictationState.Idle)
        finish()
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notifyState(message: String) {
        getSystemService(NotificationManager::class.java).notify(1, notification(message))
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String, request: Int) = PendingIntent.getService(this, request,
            Intent(this, DictationService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Mynah")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", action(STOP, 1)).build())
            .addAction(Notification.Action.Builder(null, "Cancel", action(CANCEL, 2)).build())
            .build()
    }

    override fun onDestroy() {
        destroyed = true
        ++generation
        capture?.stop()
        capture = null
        if (app.session.value.active) {
            DictationAccessibilityService.instance?.clearTarget()
            app.session.set(DictationState.Idle)
        }
        super.onDestroy()
    }

    companion object {
        const val START = "dev.mynah.START"
        const val STOP = "dev.mynah.STOP"
        const val CANCEL = "dev.mynah.CANCEL"
        private const val CHANNEL = "dictation"

        fun command(context: Context, action: String) {
            context.startService(Intent(context, DictationService::class.java).setAction(action))
        }
    }
}
