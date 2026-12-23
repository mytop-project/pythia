package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.droidtop.shell.gamepad.GamingStatus
import dev.droidtop.shell.gamepad.GamingThermal
import dev.droidtop.shell.gamepad.host.GamingDeviceStatus
import kotlinx.coroutines.delay
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** The clock, network, battery and warmth of this computer, as the shared Gaming Mode draws them. */
internal class PythiaGamingDevice(private val connection: PythiaConnection? = null) : GamingDeviceStatus {
    @Composable
    override fun status(): GamingStatus? {
        val base = rememberPythiaDeviceStatus().status
        val thermal = rememberPythiaThermal(connection)
        return if (base != null && thermal != null) base.copy(thermal = thermal) else base
    }

    @Composable
    override fun clock(): String {
        val text by produceState(nowAsClock()) {
            while (true) {
                value = nowAsClock()
                delay(15_000)
            }
        }
        return text
    }

    private fun nowAsClock(): String {
        val time = Clock.System.now().toLocalDateTime(pythiaTimeZone)
        return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
    }
}

/** How warm this computer runs, read from the backend every 30 seconds; null while unknown or disconnected. */
@Composable
internal fun rememberPythiaThermal(connection: PythiaConnection?): GamingThermal? {
    val thermal by produceState<GamingThermal?>(null, connection) {
        if (connection == null) return@produceState
        while (true) {
            val read = connection.ask { getPerformanceStatus() }
            value = (read as? TypedAnswer.Ok)?.value?.let { pythiaThermal(it.thermal, it.celsius) }
            delay(30_000)
        }
    }
    return thermal
}
