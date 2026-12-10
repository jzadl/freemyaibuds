package io.github.jzadl.betterglasses.data.ble

import java.util.UUID

object TransportSpec {
    const val SERVICE_UUID_PREFIX = "fdb3"

    val SERVICE_UUID: UUID = UUID.fromString("0000fdb3-0000-1000-8000-00805f9b34fb")
    val WRITE_UUID: UUID = UUID.fromString("0000ff17-0000-1000-8000-00805f9b34fb")
    val NOTIFY_UUID: UUID = UUID.fromString("0000ff18-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val TARGET_MTU = 247
}
