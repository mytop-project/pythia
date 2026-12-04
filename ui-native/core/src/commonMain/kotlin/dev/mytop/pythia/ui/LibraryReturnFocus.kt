package dev.mytop.pythia.ui

/** A missing card is provisional while the library refreshes. Once settled, -1 means use fallback focus. */
fun libraryReturnFocusIndex(cardIndex: Int?, refreshing: Boolean): Int? =
    cardIndex ?: if (refreshing) null else -1
