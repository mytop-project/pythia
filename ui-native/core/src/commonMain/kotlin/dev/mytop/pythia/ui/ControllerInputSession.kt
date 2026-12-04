package dev.mytop.pythia.ui

/** A single controller attachment. Queued input can outlive the handle that produced it. */
class ControllerInputSession(private val isConnected: () -> Boolean) {
    private var detached = false
    private var sampled = false

    fun canDeliver(): Boolean = !detached && isConnected()

    fun acceptsInput(sameWindow: Boolean): Boolean = sameWindow && sampled && canDeliver()

    fun finishSample() {
        sampled = true
    }

    fun detach() {
        detached = true
    }
}
