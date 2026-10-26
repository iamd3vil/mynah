package dev.mynah.app

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal fun connectTestAccessibility() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    val app = instrumentation.targetContext.applicationContext as MynahApp
    val connected = CountDownLatch(1)
    val observer: (Boolean) -> Unit = { if (it) connected.countDown() }
    instrumentation.runOnMainSync { app.accessibilityConnected.observe(observer) }
    if (DictationAccessibilityService.instance == null &&
        InstrumentationRegistry.getArguments().getString("enableService") == "true") {
        // Instrumentation force-stops the app. The external driver must rebind its service.
        instrumentation.sendStatus(0, android.os.Bundle().apply {
            putString("stream", "\nMYNAH_CONNECT_ACCESSIBILITY\n")
        })
    }
    try {
        assertTrue("Enable Mynah accessibility service before the tests", connected.await(10, TimeUnit.SECONDS))
    } finally {
        instrumentation.runOnMainSync { app.accessibilityConnected.remove(observer) }
    }
}

internal fun loadTinyModel(): ModelSpec {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val app = instrumentation.targetContext.applicationContext as MynahApp
    val model = ModelCatalog.models.first { it.id == "tiny" }
    val downloaded = CountDownLatch(1)
    val listener: (ModelState) -> Unit = { if (it !is ModelState.Working) downloaded.countDown() }
    instrumentation.runOnMainSync {
        if (!app.models.installed(model)) app.models.download(model)
        app.models.state.observe(listener)
    }
    try {
        assertTrue("Model download timed out", downloaded.await(180, TimeUnit.SECONDS))
        assertTrue("Model download failed: ${app.models.state.value}", app.models.installed(model))
    } finally {
        instrumentation.runOnMainSync { app.models.state.remove(listener) }
    }
    awaitModelOperation<Unit> { app.models.load(model, it) }
    return model
}

internal fun <T> awaitModelOperation(start: ((Result<T>) -> Unit) -> Unit): T {
    val latch = CountDownLatch(1)
    val result = AtomicReference<Result<T>>()
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        start { result.set(it); latch.countDown() }
    }
    check(latch.await(120, TimeUnit.SECONDS)) { "Native operation timed out" }
    return result.get().getOrThrow()
}
