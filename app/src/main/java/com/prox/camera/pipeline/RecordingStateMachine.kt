package com.prox.camera.pipeline

import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe recording state machine with valid transition enforcement.
 *
 * States: IDLE → PREPARING → RECORDING → STOPPING → IDLE
 */
class RecordingStateMachine {

    enum class State {
        IDLE, PREPARING, RECORDING, STOPPING
    }

    interface Listener {
        fun onStateChanged(oldState: State, newState: State)
    }

    private val currentState = AtomicReference(State.IDLE)
    private var listener: Listener? = null

    val state: State get() = currentState.get()
    val isRecording: Boolean get() = state == State.RECORDING
    val isIdle: Boolean get() = state == State.IDLE

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun prepare(): Boolean = transition(State.IDLE, State.PREPARING)
    fun startRecording(): Boolean = transition(State.PREPARING, State.RECORDING)
    fun stopRecording(): Boolean = transition(State.RECORDING, State.STOPPING)
    fun finalize(): Boolean = transition(State.STOPPING, State.IDLE)
    fun reset(): Boolean {
        val old = currentState.getAndSet(State.IDLE)
        if (old != State.IDLE) {
            listener?.onStateChanged(old, State.IDLE)
        }
        return true
    }

    private fun transition(expected: State, next: State): Boolean {
        val success = currentState.compareAndSet(expected, next)
        if (success) {
            listener?.onStateChanged(expected, next)
        }
        return success
    }
}
