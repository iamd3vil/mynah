package dev.mynah.app

import android.app.Application
import android.os.Handler
import android.os.Looper

class MynahApp : Application() {
    val session = ObservableState<DictationState>(DictationState.Idle)
    val accessibilityConnected = ObservableState(false)
    val models by lazy { ModelManager(this) }
}

// Observers and state changes run on the main thread. Native work never does.
class ObservableState<T>(initial: T) {
    var value: T = initial
        private set
    private val listeners = mutableSetOf<(T) -> Unit>()

    fun set(next: T) {
        check(Looper.myLooper() == Looper.getMainLooper())
        value = next
        listeners.toList().forEach { it(next) }
    }

    fun observe(listener: (T) -> Unit) {
        listeners.add(listener)
        listener(value)
    }

    fun remove(listener: (T) -> Unit) { listeners.remove(listener) }
}

sealed interface DictationState {
    data object Idle : DictationState
    data object Starting : DictationState
    data object Recording : DictationState
    data object Transcribing : DictationState
    data class Result(val text: String, val inserted: Boolean) : DictationState
    data class Failed(val message: String) : DictationState

    val active: Boolean
        get() = this == Starting || this == Recording || this == Transcribing
}

internal val mainHandler = Handler(Looper.getMainLooper())
