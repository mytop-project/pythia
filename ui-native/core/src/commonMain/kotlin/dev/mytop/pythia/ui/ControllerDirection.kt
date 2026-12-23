package dev.mytop.pythia.ui

/**
 * SDL D-pad input takes priority over the stick on the same axis. The stick counts once it leans [press] of SDL's
 * 32767 (Settings > Controls' dead zone) and keeps counting until it falls back under two thirds of that.
 */
fun controllerDirectionDown(dpad: Boolean, oppositeDpad: Boolean, signedStick: Int, held: Boolean, press: Int = 18_000): Boolean {
    if (oppositeDpad) return false
    val threshold = if (held) press * 2 / 3 else press
    return dpad || signedStick >= threshold
}
