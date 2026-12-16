package dev.mytop.pythia.ui

/** One menu button supplies both a tap and a trigger on controllers without triggers. */
class MenuButtonHold(private val holdMillis: Long = 500) {
    enum class Edge { TAP, HOLD }

    private var pressed = false
    private var pendingAt: Long? = null

    fun sample(down: Boolean, acceptsInput: Boolean, now: Long): Edge? {
        if (!acceptsInput) {
            pressed = down
            pendingAt = null
            return null
        }
        if (down && !pressed) pendingAt = now
        pressed = down
        val start = pendingAt ?: return null
        return when {
            now - start >= holdMillis -> Edge.HOLD
            !down -> Edge.TAP
            else -> null
        }?.also { pendingAt = null }
    }
}
