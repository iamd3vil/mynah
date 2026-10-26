package dev.mynah.app

import android.Manifest
import android.app.UiAutomation
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RecordingTest {
    @Test fun visibleStartPanelReturnsToAnOverlayAndCancelDiscardsTheSession() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("modelSmoke") == "true")
        connectTestAccessibility()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as MynahApp
        val model = loadTinyModel()
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        automation.grantRuntimePermission("dev.mynah.app", Manifest.permission.RECORD_AUDIO)
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun findField(group: ViewGroup): EditText? {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is EditText) return child
                if (child is ViewGroup) findField(child)?.let { return it }
            }
            return null
        }
        lateinit var field: EditText
        instrumentation.runOnMainSync {
            app.models.selected = model
            field = findField(activity.window.decorView as ViewGroup) ?: error("Test editor missing")
            field.requestFocus()
            field.setText("unchanged")
            field.setSelection(9)
        }
        instrumentation.waitForIdleSync()
        automation.waitForIdle(300, 5000)
        val recording = CountDownLatch(1)
        val idle = CountDownLatch(1)
        val listener: (DictationState) -> Unit = {
            if (it == DictationState.Recording) recording.countDown()
            if (it == DictationState.Idle && recording.count == 0L) idle.countDown()
        }
        try {
            instrumentation.runOnMainSync {
                app.session.observe(listener)
                checkNotNull(DictationAccessibilityService.instance).launch()
            }
            assertTrue("Microphone did not start: ${app.session.value}", recording.await(60, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            automation.waitForIdle(300, 5000)
            val overlay = automation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
            assertNotNull("Listening overlay is missing", overlay)
            val cancel = overlay!!.root.findAccessibilityNodeInfosByText("Cancel").first()
            assertTrue(cancel.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue("Cancel did not end the session", idle.await(10, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { assertEquals("unchanged", field.text.toString()) }
        } finally {
            instrumentation.runOnMainSync {
                app.session.remove(listener)
                if (app.session.value.active) DictationService.command(activity, DictationService.CANCEL)
                activity.finish()
            }
        }
    }
}
