package dev.mytop.pythia.ui

import dev.droidtop.shell.gamepad.GamingNetwork
import kotlin.math.roundToInt

/** Uses the host routing table without probing a remote service. */
internal actual fun readPythiaNetworkStatus(): PythiaNetworkState? {
    val ipv4 = readNetworkFile("/proc/net/route")
    val ipv6 = readNetworkFile("/proc/net/ipv6_route")
    if (ipv4 == null && ipv6 == null) return null

    val devices = (defaultInterfaces(ipv4, ipv6 = false) + defaultInterfaces(ipv6, ipv6 = true)).distinct()
    if (devices.isEmpty()) return PythiaNetworkState(GamingNetwork.NONE)
    val wireless = readNetworkFile("/proc/net/wireless").orEmpty().lineSequence()
        .filter { ':' in it }.associateBy { it.substringBefore(':').trim() }
    for (device in devices) {
        if ('/' in device || device == "." || device == "..") continue
        val uevent = readNetworkFile("/sys/class/net/$device/uevent").orEmpty()
        val kind = when {
            device in wireless || "DEVTYPE=wlan" in uevent.lineSequence() -> GamingNetwork.WIFI
            "DEVTYPE=wwan" in uevent.lineSequence() -> GamingNetwork.CELLULAR
            readNetworkFile("/sys/class/net/$device/type")?.trim() == "1" -> GamingNetwork.ETHERNET
            else -> continue
        }
        val wifi = wireless[device]?.substringAfter(':')?.trim()?.split(spaces)?.getOrNull(1)
            ?.trimEnd('.')?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            ?.let { (it * 4 / 70).roundToInt().coerceIn(1, 4) }
        return PythiaNetworkState(kind, wifi)
    }
    return null
}

private val spaces = Regex("""\s+""")

private fun readNetworkFile(path: String): String? = readFileBytes(path, 256 * 1024)?.decodeToString()

private fun defaultInterfaces(routes: String?, ipv6: Boolean): List<String> =
    routes.orEmpty().lineSequence().mapNotNull { line ->
        val fields = line.trim().split(spaces)
        val device: String
        val flags: Int?
        val metric: Long?
        if (ipv6) {
            if (fields.size < 10 || fields[0].length != 32 || fields[0].any { it != '0' } || fields[1] != "00") return@mapNotNull null
            device = fields[9]
            flags = fields[8].toIntOrNull(16)
            metric = fields[5].toLongOrNull(16)
        } else {
            if (fields.size < 8 || fields[1] != "00000000" || fields[7] != "00000000") return@mapNotNull null
            device = fields[0]
            flags = fields[3].toIntOrNull(16)
            metric = fields[6].toLongOrNull()
        }
        // RTF_UP must be present and reject routes do not describe a connection.
        if (device == "lo" || flags == null || (flags and 1) == 0 || (flags and 0x200) != 0 || metric == null) return@mapNotNull null
        metric to device
    }.sortedBy { it.first }.map { it.second }.toList()
