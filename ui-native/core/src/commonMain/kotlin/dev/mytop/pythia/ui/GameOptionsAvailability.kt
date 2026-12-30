package dev.mytop.pythia.ui

/**
 * The running-game sheet is read-only until its own actions become available.
 * A confirmed running game can open that sheet while launch refresh is still
 * completing; a busy non-running page must not open its ordinary options.
 */
fun gameOptionsMayOpen(detailReady: Boolean, busy: Boolean, alreadyRunning: Boolean): Boolean =
    detailReady && (!busy || alreadyRunning)
