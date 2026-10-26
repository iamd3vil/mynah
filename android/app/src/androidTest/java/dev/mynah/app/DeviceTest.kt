package dev.mynah.app

import android.app.UiAutomation
import android.content.Intent
import android.text.InputType
import android.view.ViewGroup
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: MainActivity
    private lateinit var field: EditText

    @Before fun open() {
        connectTestAccessibility()
        activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun findField(group: ViewGroup): EditText? {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is EditText) return child
                if (child is ViewGroup) findField(child)?.let { return it }
            }
            return null
        }
        instrumentation.runOnMainSync {
            field = findField(activity.window.decorView as ViewGroup) ?: error("Test editor missing")
            field.requestFocus()
            field.setText("hello world")
            field.setSelection(6)
        }
        idle()
    }

    @After fun close() {
        if (::activity.isInitialized) instrumentation.runOnMainSync { activity.finish() }
    }

    @Test fun insertsIntoTheOriginalEditorAtItsCursorOnlyOnce() {
        val service = service()
        instrumentation.runOnMainSync { assertTrue(service.captureTarget()) }
        instrumentation.runOnMainSync {
            assertTrue(service.insert("there "))
            assertFalse(service.insert("duplicate"))
            assertEquals("hello there world", field.text.toString())
            assertEquals(12, field.selectionStart)
        }
    }

    @Test fun refusesToOverwriteAnEditorChangedDuringDictation() {
        val service = service()
        instrumentation.runOnMainSync { assertTrue(service.captureTarget()); field.setText("changed") }
        idle()
        instrumentation.runOnMainSync {
            assertFalse(service.insert("dictation"))
            assertEquals("changed", field.text.toString())
        }
    }

    @Test fun refusesAnEditorWhoseCursorMoved() {
        val service = service()
        instrumentation.runOnMainSync { assertTrue(service.captureTarget()); field.setSelection(0) }
        idle()
        instrumentation.runOnMainSync {
            assertFalse(service.insert("dictation"))
            assertEquals("hello world", field.text.toString())
        }
    }

    @Test fun refusesPasswordFields() {
        val service = service()
        instrumentation.runOnMainSync {
            field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        idle()
        instrumentation.runOnMainSync { assertFalse(service.captureTarget()) }
    }

    @Test fun refusesRichTextInsteadOfStrippingItsFormatting() {
        val service = service()
        instrumentation.runOnMainSync {
            field.setText(android.text.SpannableString("formatted").apply {
                setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, 9, 0)
            })
            field.setSelection(9)
        }
        idle()
        instrumentation.runOnMainSync { assertFalse(service.captureTarget()) }
    }

    @Test fun insertsIntoAnEmptyHintFieldWithoutAnExposedCursor() {
        val service = service()
        instrumentation.runOnMainSync {
            field.setText("")
            field.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.setTextSelection(-1, -1)
                }
            }
        }
        idle()
        instrumentation.runOnMainSync {
            assertTrue("Empty hint fields can report no cursor on Samsung", service.captureTarget())
            assertTrue(service.insert("dictated text"))
            assertEquals("dictated text", field.text.toString())
            assertEquals(13, field.selectionStart)
        }
    }

    @Test fun refusesNonemptyFieldsWithoutAnExposedCursor() {
        val service = service()
        instrumentation.runOnMainSync {
            field.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.setTextSelection(-1, -1)
                }
            }
        }
        idle()
        instrumentation.runOnMainSync {
            assertFalse(service.captureTarget())
            assertFalse(service.insert("must not overwrite"))
            assertEquals("hello world", field.text.toString())
        }
    }

    private fun service(): DictationAccessibilityService = DictationAccessibilityService.instance
        ?: error("Enable Mynah accessibility service before the device tests")

    private fun idle() {
        instrumentation.waitForIdleSync()
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).waitForIdle(300, 5000)
    }
}
