package dev.mytop.pythia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.droidtop.shell.gamepad.host.GamingDeviceStatus
import dev.droidtop.shell.gamepad.GamingStatus
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** The clock, network and battery of this computer, as the shared Gaming Mode draws them. */
internal class PythiaGamingDevice : GamingDeviceStatus {
    @Composable
    override fun status(): GamingStatus? = rememberPythiaDeviceStatus().status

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
        val time = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
    }
}
