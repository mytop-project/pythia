package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/*
 * Settings > Controls (tracker #1002): what the SDL pad adapter (PythiaController) reports about the controllers
 * connected now, and the three things a person sets there, kept by the backend (get_ui_config's controller_*,
 * set_controller_confirm, set_controller_dead_zone, set_controller_labels). The adapter reads [PythiaControllers.prefs]
 * on every sample, so a change applies at once.
 */

/** One controller connected now: its name as SDL gives it, its battery where it reports one, its printed labels. */
internal data class PythiaPad(val name: String, val batteryPercent: Int?, val reported: PadLabels)

/** Which glyphs are printed on a controller's face buttons, by position (bottom, right, left, top). */
internal enum class PadLabels(val id: String, val title: String, val south: String, val east: String, val west: String, val north: String) {
    XBOX("xbox", "Xbox (A B X Y)", "A", "B", "X", "Y"),
    PLAYSTATION("playstation", "PlayStation (✕ ○ □ △)", "✕", "○", "□", "△"),
    NINTENDO("nintendo", "Nintendo (B A Y X)", "B", "A", "Y", "X");

    companion object {
        fun of(id: String?): PadLabels? = entries.firstOrNull { it.id == id }
    }
}

/** What Settings > Controls sets: which face button confirms, the stick's dead zone, labels chosen per controller. */
internal data class PythiaControllerPrefs(
    val confirmEast: Boolean = false,
    val deadZonePercent: Int = DEFAULT_DEAD_ZONE,
    val labels: Map<String, PadLabels> = emptyMap(),
) {
    /** How far the stick leans, of SDL's 32767, before it counts as a press. */
    val stickPress: Int get() = deadZonePercent.coerceIn(MIN_DEAD_ZONE, MAX_DEAD_ZONE) * 32_767 / 100

    companion object {
        const val MIN_DEAD_ZONE = 10
        const val MAX_DEAD_ZONE = 90
        const val DEFAULT_DEAD_ZONE = 55

        /** Read from get_ui_config's fields; anything missing reads as Pythia always behaved. */
        fun of(config: JsonObject?): PythiaControllerPrefs = PythiaControllerPrefs(
            confirmEast = config?.get("controller_confirm")?.text() == "east",
            deadZonePercent = (config?.get("controller_dead_zone") as? JsonPrimitive)?.intOrNull ?: DEFAULT_DEAD_ZONE,
            labels = (config?.get("controller_labels") as? JsonObject).orEmpty()
                .mapNotNull { (name, family) -> PadLabels.of(family.text())?.let { name to it } }.toMap(),
        )
    }
}

internal object PythiaControllers {
    /** The controllers connected now, as the pad adapter last found them. */
    val pads = MutableStateFlow<List<PythiaPad>>(emptyList())

    /** What Settings > Controls has set; the pad adapter reads it on every sample. */
    val prefs = MutableStateFlow(PythiaControllerPrefs())
}

/** Reads Settings > Controls from the backend once it is ready, so the pad adapter starts with what was set. */
@Composable
internal fun LoadPythiaControllerPrefs(connection: PythiaConnection) {
    LaunchedEffect(connection) {
        connection.state.first { it is PythiaState.Ready }
        connection.call { getUiConfig() }.okFields?.let { PythiaControllers.prefs.value = PythiaControllerPrefs.of(it) }
    }
}
