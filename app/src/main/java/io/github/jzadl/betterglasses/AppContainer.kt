package io.github.jzadl.betterglasses

import android.content.Context
import io.github.jzadl.betterglasses.data.ble.BleScanner
import io.github.jzadl.betterglasses.data.bluetooth.ClassicBluetoothRepository
import io.github.jzadl.betterglasses.data.device.GlassesRepository
import io.github.jzadl.betterglasses.data.media.MediaClient
import io.github.jzadl.betterglasses.data.settings.SettingsStore
import io.github.jzadl.betterglasses.data.wifi.WifiP2pController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(appContext)
    val scanner = BleScanner(appContext, scope)
    val glasses = GlassesRepository(appContext, scope, settings)
    val classic = ClassicBluetoothRepository(appContext, scope)
    val wifi = WifiP2pController(appContext, scope) { message -> glasses.logDiagnostic(message) }
    val media = MediaClient(appContext)
}
