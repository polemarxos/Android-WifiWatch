package com.polemarxos.wifiwatch.data

import android.content.Context
import com.polemarxos.wifiwatch.core.Device
import com.polemarxos.wifiwatch.core.NetworkProfile
import com.polemarxos.wifiwatch.core.Subnet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.io.File

/** All known networks and their devices, in filesDir/networks.json. */
object Store {
    private var file: File? = null
    private val state = MutableStateFlow<List<NetworkProfile>>(emptyList())
    val networks: StateFlow<List<NetworkProfile>> = state

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "networks.json")
        file = f
        state.value = runCatching {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { NetworkProfile.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        // 1.0.0 could save the VPN tunnel as a network ("Wi-Fi 0.0.0.0"); drop it.
        val bad = state.value.filter { !Subnet.usableGateway(it.gatewayIp) }
        if (bad.isNotEmpty()) {
            state.value = state.value - bad.toSet()
            save()
        }
    }

    fun get(id: String): NetworkProfile? = state.value.firstOrNull { it.id == id }

    @Synchronized
    fun put(n: NetworkProfile) {
        state.value = state.value.filter { it.id != n.id } + n
        save()
    }

    @Synchronized
    fun update(id: String, change: (NetworkProfile) -> NetworkProfile) {
        val cur = get(id) ?: return
        put(change(cur))
    }

    fun updateDevice(networkId: String, key: String, change: (Device) -> Device) =
        update(networkId) { n -> n.copy(devices = n.devices.map { if (it.key == key) change(it) else it }) }

    fun removeDevice(networkId: String, key: String) =
        update(networkId) { n -> n.copy(devices = n.devices.filter { it.key != key }) }

    @Synchronized
    fun remove(id: String) {
        state.value = state.value.filter { it.id != id }
        save()
    }

    fun watchedCount() = state.value.count { it.watched }

    private fun save() {
        val f = file ?: return
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(JSONArray().apply { state.value.forEach { put(it.toJson()) } }.toString())
        tmp.renameTo(f)
    }

    fun setForTest(list: List<NetworkProfile>) {
        state.value = list
    }
}
