package dev.mynah.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

class MainActivity : Activity() {
    private val app get() = application as MynahApp
    private lateinit var modelStatus: TextView
    private lateinit var setupStatus: TextView
    private lateinit var transcript: TextView
    private lateinit var spinner: Spinner
    private lateinit var download: Button
    private lateinit var load: Button
    private lateinit var unload: Button
    private lateinit var test: Button
    private val modelListener: (ModelState) -> Unit = { refresh() }
    private val sessionListener: (DictationState) -> Unit = { refresh() }
    private val accessibilityListener: (Boolean) -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(32))
            setBackgroundColor(Color.rgb(246, 245, 240))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(dp(24) + bars.left, dp(24) + bars.top, dp(24) + bars.right, dp(32) + bars.bottom)
                insets
            }
        }
        fun label(text: String, size: Float = 16f): TextView = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.rgb(27, 42, 33))
            setPadding(0, dp(12), 0, dp(8))
            content.addView(this)
        }
        fun button(text: String, click: () -> Unit): Button = Button(this).apply {
            this.text = text
            isAllCaps = false
            setOnClickListener { click() }
            content.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        label("Mynah", 32f)
        label("Offline dictation. Your usual keyboard stays put.")
        label("Speech model", 20f)
        spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, ModelCatalog.models)
            setSelection(ModelCatalog.models.indexOf(app.models.selected))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    app.models.selected = ModelCatalog.models[position]
                    refresh()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        content.addView(spinner)
        modelStatus = label("")
        download = button("Download model") { app.models.download(app.models.selected) }
        load = button("Load model") {
            app.models.load(app.models.selected) { result ->
                result.onFailure { app.session.set(DictationState.Failed(it.message ?: "Model load failed")) }
            }
        }
        unload = button("Unload model") { app.models.unload() }
        label("Parakeet is the desktop default. Whisper tiny English is a smaller first test. Phone speed is not measured.", 14f)
        label("Setup", 20f)
        setupStatus = label("")
        button("Allow microphone") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 10)
        }
        if (Build.VERSION.SDK_INT >= 33) button("Allow recording notifications") {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
        }
        button("Enable accessibility shortcut") {
            AlertDialog.Builder(this)
                .setTitle("Allow focused-field access")
                .setMessage("Mynah needs accessibility access to read the focused text field and insert your transcript after Stop. It skips passwords and protected fields. Audio and field text stay on your phone.\n\nEnable Mynah in accessibility settings, then enable its accessibility button shortcut. You can turn it off there at any time.")
                .setPositiveButton("Open settings") { _, _ -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .setNegativeButton("Cancel", null).show()
        }
        label("Focus a text field in any app, then tap the system's Mynah accessibility button. A short start panel opens, then the listening overlay appears. Tap Stop to insert, or Cancel to discard. Recording stops after 60 seconds.", 14f)
        label("Try it here", 20f)
        content.addView(EditText(this).apply {
            hint = "Tap here to place the cursor"
            minLines = 2
            id = View.generateViewId()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        })
        test = button("Test dictation") {
            val service = DictationAccessibilityService.instance
            if (service == null) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) else service.launch()
        }
        transcript = label("")
        transcript.setTextIsSelectable(true)
        button("Copy last transcript") {
            val result = app.session.value as? DictationState.Result ?: return@button
            val clip = ClipData.newPlainText("Mynah transcript", result.text)
            if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        }
        button("Clear last transcript") {
            if (!app.session.value.active) app.session.set(DictationState.Idle)
        }
        setContentView(ScrollView(this).apply { addView(content) })
    }

    override fun onStart() {
        super.onStart()
        app.models.state.observe(modelListener)
        app.session.observe(sessionListener)
        app.accessibilityConnected.observe(accessibilityListener)
    }

    override fun onResume() { super.onResume(); refresh() }

    override fun onStop() {
        app.models.state.remove(modelListener)
        app.session.remove(sessionListener)
        app.accessibilityConnected.remove(accessibilityListener)
        super.onStop()
    }

    private fun refresh() {
        if (!::modelStatus.isInitialized || !::test.isInitialized) return
        val state = app.models.state.value
        val selected = app.models.selected
        val working = state is ModelState.Working
        val active = app.session.value.active
        modelStatus.text = when (state) {
            ModelState.Empty -> if (app.models.installed(selected)) "Downloaded. Tap Load model." else "Not downloaded."
            is ModelState.Working -> state.message
            is ModelState.Ready -> "Loaded: ${state.model.title}"
            is ModelState.Failed -> state.message
        }
        setupStatus.text = "Microphone: ${if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) "allowed" else "not allowed"}\nAccessibility service: ${if (DictationAccessibilityService.instance != null) "connected" else "off"}"
        spinner.isEnabled = !working && !active
        download.isEnabled = !working && !active && !app.models.installed(selected)
        load.isEnabled = !working && !active && app.models.installed(selected)
        unload.isEnabled = state is ModelState.Ready && !active
        test.isEnabled = !working && !active && app.models.installed(selected)
        transcript.text = when (val session = app.session.value) {
            DictationState.Idle -> ""
            DictationState.Starting -> "Starting…"
            DictationState.Recording -> "Listening. Use Stop in the overlay or notification."
            DictationState.Transcribing -> "Transcribing…"
            is DictationState.Failed -> session.message
            is DictationState.Result -> if (session.inserted) "Inserted:\n${session.text}" else "The field changed or does not support insertion. Copy your transcript:\n${session.text}"
        }
        if (working) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
