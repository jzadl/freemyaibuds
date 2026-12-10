package io.github.jzadl.betterglasses.data.ble

import java.util.UUID

object TransportSpec {
    const val SERVICE_UUID_PREFIX = "fdb3"

    val SERVICE_UUID: UUID = UUID.fromString("0000fdb3-0000-1000-8000-00805f9b34fb")
    val WRITE_UUID: UUID = UUID.fromString("0000ff17-0000-1000-8000-00805f9b34fb")
    val NOTIFY_UUID: UUID = UUID.fromString("0000ff18-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val TARGET_MTU = 247

    /**
     * Advertised-name hints for the target glasses. The AiBuds hardware
     * (confirmed on a physical pair, 2026-12-09) advertises as "Ray-Ban
     * Meta", so the Ray-Ban spellings are first-class hints, alongside the
     * stock-app brandings. Used only to badge/sort rows — never to gate
     * connecting: the `fdb3` service check at GATT time is authoritative.
     */
    private val GLASSES_NAME_HINTS = listOf(
        "glass", "aibuds", "ai buds", "ai glass", "abmate", "ray-ban", "rayban",
    )

    fun isLikelyGlassesName(name: String?): Boolean {
        val candidate = name?.lowercase() ?: return false
        return GLASSES_NAME_HINTS.any { candidate.contains(it) }
    }
}
