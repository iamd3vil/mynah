package dev.mynah.app

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.ParagraphStyle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference

class DictationAccessibilityService : AccessibilityService() {
    private val app get() = application as MynahApp
    private var target: Target? = null
    private var overlay: View? = null
    private val listener: (DictationState) -> Unit = { showOverlay(it) }
    private val buttonCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) { launch() }
    }

    private data class Target(val node: AccessibilityNodeInfo, val snapshot: EditSnapshot)

    override fun onServiceConnected() {
        reference = WeakReference(this)
        app.accessibilityConnected.set(true)
        accessibilityButtonController.registerAccessibilityButtonCallback(buttonCallback)
        app.session.observe(listener)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() {
        if (app.session.value.active) DictationService.command(this, DictationService.CANCEL)
        clearTarget()
    }

    fun launch() {
        if (app.session.value == DictationState.Recording) {
            DictationService.command(this, DictationService.STOP)
            return
        }
        if (app.session.value.active) return
        if (app.models.state.value is ModelState.Working) {
            toast("Wait for the current model operation")
            return
        }
        if (!app.models.installed(app.models.selected)) {
            toast("Download a model in Mynah first")
            openSettings()
            return
        }
        if (!captureTarget()) {
            toast("Focus a supported, non-password text field first")
            return
        }
        app.session.set(DictationState.Idle)
        try {
            startActivity(Intent(this, StartDictationActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        } catch (_: RuntimeException) {
            clearTarget()
            toast("Android blocked the start panel. Open Mynah and try Test dictation.")
        }
    }

    internal fun captureTarget(): Boolean {
        clearTarget()
        val node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val snapshot = snapshot(node) ?: return false
        if (!snapshot.valid || !node.isVisibleToUser) return false
        target = Target(node, snapshot)
        return true
    }

    fun clearTarget() { target = null }

    fun insert(text: String): Boolean {
        val captured = target ?: return false
        clearTarget()
        val node = captured.node
        if (!node.refresh() || !node.isFocused || !node.isVisibleToUser) return false
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        if (focused != node || focused.windowId != node.windowId) return false
        if (snapshot(node) != captured.snapshot) return false
        val next = captured.snapshot.insert(text) ?: return false
        val changed = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next.text)
        })
        if (changed) node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, next.start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, next.end)
        })
        return changed
    }

    private fun snapshot(node: AccessibilityNodeInfo): EditSnapshot? {
        if (!node.isEditable || !node.isEnabled || node.isPassword) return null
        val type = node.inputType
        val variation = type and InputType.TYPE_MASK_VARIATION
        val kind = type and InputType.TYPE_MASK_CLASS
        if (kind == InputType.TYPE_CLASS_TEXT && variation in listOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) return null
        if (kind == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return null
        if (android.os.Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive) return null
        if (!node.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT)) return null
        val content = node.text
        // ACTION_SET_TEXT rewrites the full field. Refuse formatting we cannot preserve.
        if (content is Spanned && (
                content.getSpans(0, content.length, CharacterStyle::class.java).isNotEmpty() ||
                content.getSpans(0, content.length, ParagraphStyle::class.java).isNotEmpty())) return null
        val text = if (node.isShowingHintText) "" else content?.toString().orEmpty()
        val start = node.textSelectionStart
        val end = node.textSelectionEnd
        // Empty editors can expose a hint but no selection until the first edit.
        return if (text.isEmpty() && start == -1 && end == -1) {
            EditSnapshot(text, 0, 0)
        } else {
            EditSnapshot(text, start, end)
        }
    }

    private fun showOverlay(state: DictationState) {
        val manager = getSystemService(WindowManager::class.java)
        overlay?.let { manager.removeView(it) }
        overlay = null
        if (state == DictationState.Idle || state == DictationState.Starting) return
        if (state is DictationState.Result && state.inserted) return
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply { setColor(Color.rgb(244, 246, 240)); cornerRadius = dp(20).toFloat() }
            elevation = dp(8).toFloat()
        }
        row.addView(TextView(this).apply {
            text = when (state) {
                DictationState.Recording -> "Listening"
                DictationState.Transcribing -> "Transcribing…"
                is DictationState.Result -> "Text not inserted"
                is DictationState.Failed -> "Dictation failed"
                else -> "Mynah"
            }
            setTextColor(Color.rgb(20, 40, 30))
        })
        fun button(label: String, click: () -> Unit) {
            row.addView(Button(this).apply { text = label; setOnClickListener { click() } })
        }
        if (state == DictationState.Recording) button("Stop") { DictationService.command(this, DictationService.STOP) }
        if (state.active) {
            button("Cancel") { DictationService.command(this, DictationService.CANCEL) }
        } else {
            button("Review") { openSettings() }
            button("Close") { app.session.set(DictationState.Idle) }
        }
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(64)
        }
        try {
            manager.addView(row, params)
            overlay = row
        } catch (_: RuntimeException) {
            if (state.active) {
                toast("Overlay unavailable. Use Stop or Cancel in the Mynah notification.")
            }
        }
    }

    private fun openSettings() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }

    override fun onDestroy() {
        app.session.remove(listener)
        accessibilityButtonController.unregisterAccessibilityButtonCallback(buttonCallback)
        if (app.session.value.active) DictationService.command(this, DictationService.CANCEL)
        clearTarget()
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        overlay = null
        if (instance === this) {
            reference.clear()
            app.accessibilityConnected.set(false)
        }
        super.onDestroy()
    }

    companion object {
        private var reference = WeakReference<DictationAccessibilityService>(null)
        val instance: DictationAccessibilityService? get() = reference.get()
    }
}
