package dev.mytop.pythia.ui

import dev.droidtop.lib.ui.contract.Answer
import dev.droidtop.library.settings.ActionItem
import dev.droidtop.library.settings.CatalogGroup
import dev.droidtop.library.settings.CatalogItem
import dev.droidtop.library.settings.CatalogScreen
import dev.droidtop.library.settings.ChoiceItem
import dev.droidtop.library.settings.ChoiceOption
import dev.droidtop.library.settings.SliderItem
import dev.droidtop.library.settings.TextBlockItem
import kotlinx.coroutines.flow.merge

/*
 * Controls in Pythia's Settings (tracker #1002, the Settings categories screen parity found missing against OniiDroid's
 * Controls): the controllers connected now with their battery and button labels, which face button confirms, and the
 * stick's dead zone, as OniiDroid's Controls group has them (its button labels, mytop-project/tracker#723). What the
 * pad adapter reports is in PythiaControllers; what is set is kept by the backend and read back here.
 */

/** The controllers, their labels, the confirm button and the dead zone. */
internal fun controlsScreen(state: PythiaSettingsState) = CatalogScreen(
    "pythia.controls", "Controls",
    live = merge(state.changes, PythiaControllers.pads),
    groups = { _ ->
        val config = state.connection.call { getUiConfig() }
        config.okFields?.let { PythiaControllers.prefs.value = PythiaControllerPrefs.of(it) }
        val prefs = PythiaControllers.prefs.value
        listOf(
            CatalogGroup("controllers", "Connected now", controllerRows(state, prefs)),
            CatalogGroup("buttons", "Buttons", listOf(confirmRow(state, prefs))),
            CatalogGroup("sticks", "Sticks", listOf(deadZoneRow(state, prefs))),
        )
    },
)

private fun controllerRows(state: PythiaSettingsState, prefs: PythiaControllerPrefs): List<CatalogItem> {
    val pads = PythiaControllers.pads.value
    if (pads.isEmpty()) return listOf(TextBlockItem("pads-none", "No controller is connected."))
    return pads.distinctBy { it.name }.flatMapIndexed { index, pad ->
        val id = "pad-$index-labels"
        listOf(
            ActionItem("pad-$index", pad.name, value = pad.batteryPercent?.let { "Battery $it%" } ?: "Connected"),
            ChoiceItem(
                id, "Button labels on ${pad.name}",
                state.failureOf(id) ?: "The glyphs Pythia shows for its buttons. Which button confirms stays as set below.",
                options = listOf(ChoiceOption("", "As it reports (${pad.reported.title})")) +
                    PadLabels.entries.map { ChoiceOption(it.id, it.title) },
                current = state.shown(id, prefs.labels[pad.name]?.id.orEmpty()),
                onSelect = { _, value ->
                    state.change(id, value) {
                        state.connection.call { setControllerLabels(pad.name, value) }.applied {
                            val labels = PadLabels.of(value)
                            copy(labels = if (labels == null) this.labels - pad.name else this.labels + (pad.name to labels))
                        }
                    }
                },
            ),
        )
    }
}

private val confirmOptions = listOf(
    ChoiceOption("south", "The bottom button"),
    ChoiceOption("east", "The right button"),
)

private fun confirmRow(state: PythiaSettingsState, prefs: PythiaControllerPrefs): CatalogItem = ChoiceItem(
    "confirm", "Confirm with",
    state.failureOf("confirm") ?: "The other one goes back. The right button is how Nintendo's consoles confirm.",
    options = confirmOptions,
    current = state.shown("confirm", if (prefs.confirmEast) "east" else "south"),
    onSelect = { _, value ->
        state.change("confirm", value) {
            state.connection.call { setControllerConfirm(value) }.applied { copy(confirmEast = value == "east") }
        }
    },
)

private fun deadZoneRow(state: PythiaSettingsState, prefs: PythiaControllerPrefs): CatalogItem = SliderItem(
    "dead-zone", "Stick dead zone",
    state.failureOf("dead-zone") ?: "How far a stick leans, in percent, before it moves. Raise it if the selection drifts.",
    min = PythiaControllerPrefs.MIN_DEAD_ZONE, max = PythiaControllerPrefs.MAX_DEAD_ZONE,
    current = state.shown("dead-zone", prefs.deadZonePercent.toString())?.toIntOrNull() ?: prefs.deadZonePercent,
    onChange = { _, value ->
        state.change("dead-zone", value.toString()) {
            state.connection.call { setControllerDeadZone(value.toLong()) }.applied { copy(deadZonePercent = value) }
        }
    },
)

/** Once the backend has kept a change, the pad adapter uses it at once (before the screen is read again). */
private fun Answer.applied(change: PythiaControllerPrefs.() -> PythiaControllerPrefs): Answer = also {
    if (it is Answer.Ok) PythiaControllers.prefs.value = PythiaControllers.prefs.value.change()
}
