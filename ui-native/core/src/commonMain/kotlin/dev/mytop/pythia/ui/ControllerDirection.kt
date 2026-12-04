package dev.mytop.pythia.ui

/** SDL D-pad input takes priority over the stick on the same axis. */
fun controllerDirectionDown(dpad: Boolean, oppositeDpad: Boolean, signedStick: Int, held: Boolean): Boolean {
    if (oppositeDpad) return false
    val threshold = if (held) 12_000 else 18_000
    return dpad || signedStick >= threshold
}
