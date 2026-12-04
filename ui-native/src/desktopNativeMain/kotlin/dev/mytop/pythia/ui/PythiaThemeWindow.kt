package dev.mytop.pythia.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import dev.droidtop.library.theme.esDeScopeAllows
import dev.droidtop.shell.gamepad.GamingNetwork
import dev.droidtop.shell.gamepad.GamingStatus
import dev.droidtop.shell.gamepad.theme.EsDeThemedSystemStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal expect fun readPythiaPowerStatus(): GamingStatus?

@Composable
internal fun PythiaThemeWindow(layers: List<ThemeBackdropLayer>, width: Dp, height: Dp, menuOpen: Boolean) {
    PythiaThemeClocks(layers, width, height, menuOpen)
    val visible = layers.filter { it.element.type == "systemstatus" && esDeScopeAllows(it.element, menuOpen) }
    if (visible.isEmpty()) return
    val device = rememberPythiaDeviceStatus()
    val snapshot = device.status ?: return
    for ((element, _, _, font) in visible) {
        EsDeThemedSystemStatus(element, width, height, snapshot, font, showNetworkStatus = device.networkAvailable) { path, tint, alpha, modifier ->
            val bitmap by produceState<ImageBitmap?>(null, path) {
                value = withContext(Dispatchers.Default) { loadThemedHomeImage(path) }
            }
            val image = bitmap
            if (image != null) {
                Image(
                    image, null, modifier = modifier, contentScale = ContentScale.Fit,
                    alpha = alpha, colorFilter = ColorFilter.tint(tint, BlendMode.Modulate),
                )
            }
            image != null
        }
    }
}

internal data class PythiaNetworkState(val kind: GamingNetwork, val wifiLevel: Int? = null)

internal expect fun readPythiaNetworkStatus(): PythiaNetworkState?

internal data class PythiaDeviceStatus(val status: GamingStatus?, val networkAvailable: Boolean)

@Composable
internal fun rememberPythiaDeviceStatus(): PythiaDeviceStatus {
    val device by produceState(PythiaDeviceStatus(null, false)) {
        while (true) {
            value = withContext(Dispatchers.Default) {
                val power = readPythiaPowerStatus()
                val network = readPythiaNetworkStatus()
                val status = if (power == null && network == null) null else GamingStatus(
                    network = network?.kind ?: GamingNetwork.NONE,
                    validated = false,
                    wifiLevel = network?.wifiLevel,
                    batteryPercent = power?.batteryPercent,
                    charging = power?.charging ?: false,
                    networkValidationKnown = false,
                )
                PythiaDeviceStatus(status, network != null)
            }
            delay(15_000)
        }
    }
    return device
}
