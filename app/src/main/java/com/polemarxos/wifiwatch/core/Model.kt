package com.polemarxos.wifiwatch.core

import org.json.JSONArray
import org.json.JSONObject

enum class DeviceType {
    ROUTER, PHONE, COMPUTER, TV, SPEAKER, PRINTER, CAMERA, CONSOLE, TABLET, WATCH, NAS, IOT, UNKNOWN
}

/** One device seen on a network. [key] is the most stable identity found (see [Identity]). */
data class Device(
    val key: String,
    val ip: String,
    val name: String? = null,
    val hostname: String? = null,
    val vendor: String? = null,
    val model: String? = null,
    val mac: String? = null,
    val type: DeviceType = DeviceType.UNKNOWN,
    val services: List<String> = emptyList(),
    val openPorts: List<Int> = emptyList(),
    val pingMs: Int? = null,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    /** Set by the user. */
    val label: String? = null,
    val userType: DeviceType? = null,
    val trusted: Boolean = false,
    val isSelf: Boolean = false,
    val isGateway: Boolean = false,
    /** Seen in the most recent scan. */
    val online: Boolean = true,
    /** [type] is a guess (the device answered nothing but ping). */
    val guessed: Boolean = false,
) {
    val shownName: String get() = label?.takeIf { it.isNotBlank() } ?: name ?: hostname ?: model ?: vendor ?: ip
    val shownType: DeviceType get() = userType ?: type

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key); put("ip", ip)
        name?.let { put("name", it) }; hostname?.let { put("hostname", it) }
        vendor?.let { put("vendor", it) }; model?.let { put("model", it) }; mac?.let { put("mac", it) }
        put("type", type.name)
        put("services", JSONArray(services)); put("ports", JSONArray(openPorts))
        pingMs?.let { put("ping", it) }
        put("first", firstSeen); put("last", lastSeen)
        label?.let { put("label", it) }; userType?.let { put("userType", it.name) }
        put("trusted", trusted); put("self", isSelf); put("gateway", isGateway); put("online", online)
        if (guessed) put("guessed", true)
    }

    companion object {
        fun fromJson(o: JSONObject) = Device(
            key = o.getString("key"),
            ip = o.getString("ip"),
            name = o.optStr("name"), hostname = o.optStr("hostname"), vendor = o.optStr("vendor"),
            model = o.optStr("model"), mac = o.optStr("mac"),
            type = enumOr(o.optString("type"), DeviceType.UNKNOWN),
            services = o.optJSONArray("services").strings(),
            openPorts = o.optJSONArray("ports").ints(),
            pingMs = if (o.has("ping")) o.getInt("ping") else null,
            firstSeen = o.optLong("first"), lastSeen = o.optLong("last"),
            label = o.optStr("label"),
            userType = o.optStr("userType")?.let { enumOr(it, DeviceType.UNKNOWN) },
            trusted = o.optBoolean("trusted"), isSelf = o.optBoolean("self"),
            isGateway = o.optBoolean("gateway"), online = o.optBoolean("online", false),
            guessed = o.optBoolean("guessed"),
        )
    }
}

/** A Wi-Fi network the app has seen, recognised by its router (see [NetworkId]). */
data class NetworkProfile(
    val id: String,
    val gatewayIp: String,
    val prefix: Int,
    val routerUdn: String? = null,
    val routerName: String? = null,
    val label: String? = null,
    /** Background scans + new-device notifications for this network. */
    val watched: Boolean = false,
    /** First scan after turning on watching only records what is there, without notifying. */
    val baselineDone: Boolean = false,
    val dnsServers: List<String> = emptyList(),
    val routerPorts: List<Int> = emptyList(),
    val routerServer: String? = null,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    val devices: List<Device> = emptyList(),
) {
    val shownName: String get() = label?.takeIf { it.isNotBlank() } ?: routerName ?: "Wi-Fi $gatewayIp"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("gw", gatewayIp); put("prefix", prefix)
        routerUdn?.let { put("udn", it) }; routerName?.let { put("routerName", it) }; label?.let { put("label", it) }
        put("watched", watched); put("baseline", baselineDone)
        put("dns", JSONArray(dnsServers)); put("routerPorts", JSONArray(routerPorts))
        routerServer?.let { put("routerServer", it) }
        put("first", firstSeen); put("last", lastSeen)
        put("devices", JSONArray().apply { devices.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject) = NetworkProfile(
            id = o.getString("id"), gatewayIp = o.getString("gw"), prefix = o.optInt("prefix", 24),
            routerUdn = o.optStr("udn"), routerName = o.optStr("routerName"), label = o.optStr("label"),
            watched = o.optBoolean("watched"), baselineDone = o.optBoolean("baseline"),
            dnsServers = o.optJSONArray("dns").strings(), routerPorts = o.optJSONArray("routerPorts").ints(),
            routerServer = o.optStr("routerServer"),
            firstSeen = o.optLong("first"), lastSeen = o.optLong("last"),
            devices = o.optJSONArray("devices")?.let { a -> (0 until a.length()).map { Device.fromJson(a.getJSONObject(it)) } }
                ?: emptyList(),
        )
    }
}

internal fun JSONObject.optStr(k: String): String? = if (has(k) && !isNull(k)) optString(k).takeIf { it.isNotEmpty() } else null
internal fun JSONArray?.strings(): List<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
internal fun JSONArray?.ints(): List<Int> = this?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: emptyList()
internal inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
    enumValues<E>().firstOrNull { it.name == name } ?: default
